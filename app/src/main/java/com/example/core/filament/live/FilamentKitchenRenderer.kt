package com.example.core.filament.live

import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.filamat.MaterialBuilder
import com.example.core.filament.ProceduralTexture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/**
 * Phase B Slice 3 — Filament renderer for the REAL kitchen scene.
 *
 * Generalises the Slice 1 spike ([com.example.core.filament.spike.FilamentSpikeRenderer]):
 * the same Engine + Renderer + Scene + View + Choreographer loop and the
 * same procedural IBL cubemap, but the scene is built from
 * [LiveSceneParts] (mapped from the Room/project model) instead of one
 * demo box, and the camera follows the editor's orbit/walk camera.
 *
 * Structure:
 *  - ONE shared unit-box geometry for every part; each part is an entity
 *    with a TransformManager matrix (translation × rotation-Y × scale).
 *  - ONE shared lit PBR material; [MaterialInstance]s are cached by
 *    finish (colour + roughness + metallic) so a kitchen of 60 parts
 *    typically needs only a handful of instances.
 *  - ACES tone mapping + FXAA + PCF shadows on the View; the sun and the
 *    LED point lights cast shadows, so walls and cabinets occlude them
 *    (audit finding 3 — the old view's LED shone through everything).
 *  - The runtime filamat compile time is measured and reported in
 *    [Status.Running.initMs]: that number is the evidence for whether
 *    build-time `matc` precompilation is ever needed (see
 *    [FilamentLiveConfig]).
 *
 * Failure is surfaced, never swallowed: any exception during engine
 * setup lands in [status] as [Status.Failed], and the viewport falls
 * back to the old Canvas view (see [FilamentLiveConfig.shouldUseFilamentLive]).
 */
class FilamentKitchenRenderer : SurfaceHolder.Callback {

    sealed interface Status {
        data object Initializing : Status
        data class Running(val framesRendered: Long, val initMs: Long) : Status
        data class Failed(val message: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Initializing)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val choreographer: Choreographer = Choreographer.getInstance()
    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var material: Material? = null
    private var unitVertexBuffer: VertexBuffer? = null
    private var unitIndexBuffer: IndexBuffer? = null
    private var envTexture: Texture? = null
    private var skybox: Skybox? = null
    private var indirectLight: IndirectLight? = null

    /** Material instances cached by "colorHex_roughness_metallic_textureKind_anisotropy_bumpDepth". */
    private val instanceCache = mutableMapOf<String, MaterialInstance>()

    /**
     * Slice 4 — procedural textures, generated ONCE per finish and
     * cached beside the material instances (never per frame, never per
     * part). One entry holds the base-colour modulation map and the
     * roughness map for one finish.
     */
    private data class CachedTextures(val baseColor: Texture, val roughness: Texture)

    private val textureCache = mutableMapOf<String, CachedTextures>()

    /** Repeat-wrapped linear filtering: uvScale tiles the texture across a face. */
    private val textureSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    /** Entities created by the last [rebuildSceneParts] (destroyed on rebuild). */
    private val sceneEntities = mutableListOf<Int>()

    // Buffers are kept alive for the engine's lifetime: Filament may read
    // them asynchronously, so dropping the reference is not safe.
    private val retainedBuffers = mutableListOf<java.nio.Buffer>()

    private var attached: Boolean = false
    private var destroyed: Boolean = false
    private var viewportWidth: Int = 1
    private var viewportHeight: Int = 1
    private var framesRendered: Long = 0L
    private var engineReady: Boolean = false
    private var initMs: Long = -1L
    private var pendingParts: LiveSceneParts? = null
    private var pendingCamera: LiveCamera? = null
    private var lastCamera: LiveCamera? = null

    private val frameCallback: Choreographer.FrameCallback = Choreographer.FrameCallback {
        if (!attached || destroyed) return@FrameCallback
        choreographer.postFrameCallback(frameCallback)
        drawFrame()
    }

    // -- SurfaceHolder.Callback -------------------------------------------------

    override fun surfaceCreated(holder: SurfaceHolder) {
        attach(holder.surface, holder.surfaceFrame.width(), holder.surfaceFrame.height())
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        onSizeChanged(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        detach()
    }

    // -- Public API (called from Compose) ----------------------------------------

    /**
     * Replaces the whole scene (parts + sun + LEDs). Safe to call before
     * the engine exists: the parts are applied once it is ready.
     */
    fun setSceneParts(parts: LiveSceneParts) {
        pendingParts = parts
        if (engineReady) rebuildSceneParts()
    }

    /** Moves the camera. Safe to call before the engine exists. */
    fun setCamera(camera: LiveCamera) {
        pendingCamera = camera
        if (engineReady) applyCamera()
    }

    // -- Lifecycle --------------------------------------------------------------

    fun attach(surface: Surface, width: Int, height: Int) {
        if (destroyed) return
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        if (!engineReady) {
            try {
                ensureEngine()
                engineReady = true
            } catch (e: Exception) {
                Log.e(TAG, "Filament live init failed", e)
                _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
                return
            }
        }
        try {
            val engine = this.engine ?: return
            swapChain?.let { engine.destroySwapChain(it) }
            swapChain = engine.createSwapChain(surface)
            updateViewportAndCamera()
            attached = true
            _status.value = Status.Running(framesRendered, initMs)
            choreographer.postFrameCallback(frameCallback)
        } catch (e: Exception) {
            Log.e(TAG, "Filament live attach failed", e)
            _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    fun detach() {
        attached = false
        choreographer.removeFrameCallback(frameCallback)
        try {
            val engine = engine
            swapChain?.let { engine?.destroySwapChain(it) }
        } catch (_: Exception) {
        }
        swapChain = null
    }

    fun onSizeChanged(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        viewportWidth = width
        viewportHeight = height
        updateViewportAndCamera()
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        detach()
        try {
            val engine = engine
            if (engine != null) {
                for (entity in sceneEntities) {
                    try {
                        engine.destroyEntity(entity)
                    } catch (_: Exception) {
                    }
                }
                sceneEntities.clear()
                for (instance in instanceCache.values) {
                    try {
                        engine.destroyMaterialInstance(instance)
                    } catch (_: Exception) {
                    }
                }
                instanceCache.clear()
                // Slice 4: destroy the cached procedural textures too.
                for (textures in textureCache.values) {
                    try {
                        engine.destroyTexture(textures.baseColor)
                    } catch (_: Exception) {
                    }
                    try {
                        engine.destroyTexture(textures.roughness)
                    } catch (_: Exception) {
                    }
                }
                textureCache.clear()
                unitVertexBuffer?.let { engine.destroyVertexBuffer(it) }
                unitIndexBuffer?.let { engine.destroyIndexBuffer(it) }
                view?.let { engine.destroyView(it) }
                scene?.let { engine.destroyScene(it) }
                renderer?.let { engine.destroyRenderer(it) }
                material?.let { engine.destroyMaterial(it) }
                envTexture?.let { engine.destroyTexture(it) }
                skybox?.let { engine.destroySkybox(it) }
                indirectLight?.let { engine.destroyIndirectLight(it) }
                engine.destroy()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Filament live destroy failed", e)
        } finally {
            engine = null
            renderer = null
            scene = null
            view = null
            camera = null
            retainedBuffers.clear()
        }
    }

    // -- Frame ------------------------------------------------------------------

    private fun drawFrame() {
        val renderer = renderer ?: return
        val view = view ?: return
        val swapChain = swapChain ?: return
        try {
            if (renderer.beginFrame(swapChain)) {
                renderer.render(view)
                renderer.endFrame()
                framesRendered++
                if (framesRendered % 30L == 0L) {
                    _status.value = Status.Running(framesRendered, initMs)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Filament live frame failed", e)
            attached = false
            choreographer.removeFrameCallback(frameCallback)
            _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    // -- Scene rebuild ------------------------------------------------------------

    private fun rebuildSceneParts() {
        val engine = engine ?: return
        val scene = scene ?: return
        val parts = pendingParts ?: return
        // Destroy the previous scene's entities (material instances are
        // cached by finish and survive rebuilds).
        for (entity in sceneEntities) {
            try {
                engine.destroyEntity(entity)
            } catch (_: Exception) {
            }
        }
        sceneEntities.clear()
        val entities = EntityManager.get()
        val transformManager = engine.transformManager

        for (part in parts.parts) {
            val entity = entities.create()
            val instance = materialInstanceFor(part)
            val half = FilamentLiveSceneMapper.aabbHalfExtentsM(part)
            RenderableManager.Builder(1)
                .boundingBox(
                    Box(
                        part.centerM[0], part.centerM[1], part.centerM[2],
                        half[0], half[1], half[2],
                    )
                )
                .geometry(
                    0,
                    RenderableManager.PrimitiveType.TRIANGLES,
                    unitVertexBuffer!!,
                    unitIndexBuffer!!,
                )
                .material(0, instance)
                .castShadows(part.castShadows)
                .receiveShadows(part.receiveShadows)
                .build(engine, entity)
            val transformInstance = transformManager.getInstance(entity)
            transformManager.setTransform(
                transformInstance,
                FilamentLiveSceneMapper.composeTransform(part.centerM, part.sizeM, part.rotationYDeg),
            )
            scene.addEntity(entity)
            sceneEntities.add(entity)
        }

        // Sun (directional, shadow-casting). Recreated per rebuild because
        // LightManager has no set-direction call — the entity is cheap.
        val sunEntity = entities.create()
        val sunDir = parts.sun.directionM ?: floatArrayOf(-0.45f, -1f, -0.3f)
        LightManager.Builder(LightManager.Type.SUN)
            .color(parts.sun.color[0], parts.sun.color[1], parts.sun.color[2])
            .intensity(parts.sun.intensity)
            .direction(sunDir[0], sunDir[1], sunDir[2])
            .castShadows(parts.sun.castShadows)
            .build(engine, sunEntity)
        scene.addEntity(sunEntity)
        sceneEntities.add(sunEntity)

        // LED point lights (shadow-casting, so they cannot shine through
        // walls or cabinets — the occlusion the old view faked).
        for (led in parts.leds) {
            val ledEntity = entities.create()
            LightManager.Builder(LightManager.Type.POINT)
                .position(led.positionM[0], led.positionM[1], led.positionM[2])
                .color(led.color[0], led.color[1], led.color[2])
                .intensity(led.intensity)
                .falloff(led.falloffM)
                .castShadows(led.castShadows)
                .build(engine, ledEntity)
            scene.addEntity(ledEntity)
            sceneEntities.add(ledEntity)
        }
    }

    private fun materialInstanceFor(part: LivePart): MaterialInstance {
        val material = material ?: error("material not ready")
        val key = "${part.colorHex}_${part.roughness}_${part.metallic}_${part.textureKind}_${part.anisotropy}_${part.bumpDepth}"
        return instanceCache.getOrPut(key) {
            material.createInstance().apply {
                val c = part.baseColorLinear
                setParameter("baseColor", c[0], c[1], c[2])
                setParameter("roughness", part.roughness)
                setParameter("metallic", part.metallic)
                // Slice 4: brushed-metal anisotropy + per-part UV tiling.
                setParameter("anisotropy", part.anisotropy)
                setParameter("uvScale", uvScaleU(part), uvScaleV(part))
                val textures = textureFor(part)
                setParameter("baseColorMap", textures.baseColor, textureSampler)
                setParameter("roughnessMap", textures.roughness, textureSampler)
            }
        }
    }

    /**
     * Slice 4 — UV tiling for one part, in tiles per face (one tile ≈
     * 1 m, so grain scale is the same on a 60 cm door and a 4 m wall).
     * U follows the face's long horizontal extent; V follows its height
     * — except for near-flat slabs (floor, countertop), whose visible
     * face is the top, so V follows the other horizontal extent instead
     * of the 20–38 mm thickness (which would smear the texture).
     */
    private fun uvScaleU(part: LivePart): Float =
        maxOf(part.sizeM[0], part.sizeM[2]).coerceAtLeast(0.05f)

    private fun uvScaleV(part: LivePart): Float =
        if (part.sizeM[1] >= 0.1f) {
            part.sizeM[1]
        } else {
            minOf(part.sizeM[0], part.sizeM[2])
        }.coerceAtLeast(0.05f)

    /**
     * Slice 4 — procedural textures for one part's finish, generated
     * once and cached. The finish is rebuilt from the part's stored
     * colour/roughness/metallic/anisotropy/bumpDepth (the mapper already
     * resolved the catalogue finish, so the renderer needs no model
     * access here).
     */
    private fun textureFor(part: LivePart): CachedTextures {
        val key = "${part.colorHex}_${part.textureKind}_${part.bumpDepth}"
        return textureCache.getOrPut(key) {
            val engine = engine ?: error("engine not ready")
            val finish = com.example.domain.model.MaterialFinish(
                id = "live_${part.textureKind.name.lowercase()}",
                name = part.textureKind.name,
                category = com.example.domain.model.FinishCategory.SOLID_COLOR,
                colorHex = part.colorHex,
                roughness = part.roughness,
                metallic = part.metallic,
                anisotropy = part.anisotropy,
                bumpDepth = part.bumpDepth,
            )
            val size = ProceduralTexture.TEXTURE_SIZE_PX
            val baseBytes = ProceduralTexture.generateBaseColorTexture(part.textureKind, finish, size)
            val roughBytes = ProceduralTexture.generateRoughnessTexture(part.textureKind, finish, size)
            CachedTextures(
                baseColor = uploadTexture(engine, baseBytes, size),
                roughness = uploadTexture(engine, roughBytes, size),
            )
        }
    }

    /** Uploads one RGBA8 2D texture; the buffer is retained for the engine's lifetime. */
    private fun uploadTexture(engine: Engine, bytes: ByteArray, size: Int): Texture {
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            .apply { put(bytes); flip() }
        retainedBuffers.add(buffer)
        val texture = Texture.Builder()
            .width(size)
            .height(size)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .build(engine)
        texture.setImage(
            engine, 0,
            Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE),
        )
        return texture
    }

    private fun applyCamera() {
        val camera = camera ?: return
        val live = pendingCamera ?: return
        lastCamera = live
        camera.lookAt(
            live.eyeM[0].toDouble(), live.eyeM[1].toDouble(), live.eyeM[2].toDouble(),
            live.targetM[0].toDouble(), live.targetM[1].toDouble(), live.targetM[2].toDouble(),
            0.0, 1.0, 0.0,
        )
        updateViewportAndCamera()
    }

    // -- Engine setup -----------------------------------------------------------

    private fun ensureEngine() {
        val t0 = SystemClock.uptimeMillis()
        Filament.init()
        val engine = Engine.create()
        this.engine = engine
        val renderer = engine.createRenderer()
        val scene = engine.createScene()
        val view = engine.createView()
        this.renderer = renderer
        this.scene = scene
        this.view = view

        // Runtime material compile (filamat), timed for the phone pass.
        val materialPackage = MaterialBuilder()
            .name("kitchenLive")
            .shading(MaterialBuilder.Shading.LIT)
            .material(FilamentLiveMaterial.SOURCE)
            .build()
        check(materialPackage.isValid) { "filamat could not compile the live material" }
        val material = Material.Builder()
            .payload(materialPackage.buffer)
            .build(engine)
        this.material = material

        // One shared unit-box geometry for the whole kitchen.
        val vertices = directFloatBuffer(FilamentLiveMesh.unitBoxVertices())
        val indices = directShortBuffer(FilamentLiveMesh.unitBoxIndices())
        val vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(FilamentLiveMesh.UNIT_BOX_VERTEX_COUNT)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, FilamentLiveMesh.STRIDE_BYTES)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, FilamentLiveMesh.STRIDE_BYTES)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, FilamentLiveMesh.UV_OFFSET_BYTES, FilamentLiveMesh.STRIDE_BYTES)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, vertices)
        unitVertexBuffer = vertexBuffer
        val indexBuffer = IndexBuffer.Builder()
            .indexCount(FilamentLiveMesh.UNIT_BOX_INDEX_COUNT)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, indices)
        unitIndexBuffer = indexBuffer

        // Procedural IBL: the same gradient cubemap as the spike — skybox
        // + indirect (diffuse) light, no asset files needed.
        val env = buildEnvironmentCubemap(engine)
        envTexture = env
        skybox = Skybox.Builder().environment(env).showSun(false).build(engine)
        scene.skybox = skybox
        indirectLight = IndirectLight.Builder()
            .irradiance(env)
            .intensity(1.2f)
            .build(engine)
        scene.indirectLight = indirectLight

        val cameraEntity = EntityManager.get().create()
        val camera = engine.createCamera(cameraEntity)
        this.camera = camera

        // ACES tone mapping (filmic, no blown highlights), FXAA and PCF
        // shadows — the realistic look the old Canvas projector faked.
        view.toneMapping = View.ToneMapping.ACES
        view.antiAliasing = View.AntiAliasing.FXAA
        view.shadowType = View.ShadowType.PCF
        view.scene = scene
        view.camera = camera
        updateViewportAndCamera()

        // Apply anything Compose already asked for before the engine existed.
        if (pendingParts != null) rebuildSceneParts()
        if (pendingCamera != null) applyCamera()

        initMs = SystemClock.uptimeMillis() - t0
        Log.i(TAG, "Filament ${FilamentLiveConfig.FILAMENT_VERSION} live engine ready in ${initMs}ms")
    }

    private fun updateViewportAndCamera() {
        val view = view ?: return
        val camera = camera ?: return
        view.viewport = Viewport(0, 0, viewportWidth, viewportHeight)
        val aspect = viewportWidth.toDouble() / viewportHeight.toDouble()
        val fov = lastCamera?.fovDeg?.toDouble()
            ?: FilamentLiveSceneMapper.CAMERA_FOV_DEG.toDouble()
        camera.setProjection(fov, aspect, 0.05, 100.0)
    }

    /**
     * 16×16 RGBA8 cubemap, faces +X, -X, +Y, -Y, +Z, -Z. Side faces blend
     * sky blue at the top into dark ground at the bottom; +Y is all sky,
     * -Y is all ground. (Same environment as the Slice 1 spike.)
     */
    private fun buildEnvironmentCubemap(engine: Engine): Texture {
        val size = 16
        val texture = Texture.Builder()
            .width(size)
            .height(size)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_CUBEMAP)
            .format(Texture.InternalFormat.RGBA8)
            .build(engine)
        for (face in 0 until 6) {
            val buffer = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
            for (row in 0 until size) {
                val t = when (face) {
                    2 -> 0f // +Y: sky
                    3 -> 1f // -Y: ground
                    else -> row.toFloat() / (size - 1).toFloat()
                }
                val r = lerp(190, 45, t)
                val g = lerp(210, 42, t)
                val b = lerp(235, 38, t)
                for (col in 0 until size) {
                    buffer.put(r.toByte())
                    buffer.put(g.toByte())
                    buffer.put(b.toByte())
                    buffer.put(255.toByte())
                }
            }
            buffer.flip()
            retainedBuffers.add(buffer)
            texture.setImage(
                engine, 0, 0, 0, face, size, size, 1,
                Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE),
            )
        }
        return texture
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).toInt().coerceIn(0, 255)

    /**
     * Filament's JNI reads buffers via GetDirectBufferAddress — heap
     * buffers (FloatBuffer.wrap) would come back NULL. Always direct.
     */
    private fun directFloatBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply { put(data); flip() }.also { retainedBuffers.add(it) }

    private fun directShortBuffer(data: ShortArray): ShortBuffer =
        ByteBuffer.allocateDirect(data.size * 2).order(ByteOrder.nativeOrder())
            .asShortBuffer().apply { put(data); flip() }.also { retainedBuffers.add(it) }

    companion object {
        private const val TAG: String = "FilamentLive"
    }
}

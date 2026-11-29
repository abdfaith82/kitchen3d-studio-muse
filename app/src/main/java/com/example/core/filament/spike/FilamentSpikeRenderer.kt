package com.example.core.filament.spike

import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.PixelBufferDescriptor
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.VertexBuffer
import com.google.android.filament.IndexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.filamat.MaterialBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/**
 * Phase B Slice 1 — minimal Filament host: Engine + Renderer + Scene
 * rendering ONE cabinet-sized box on a ground plane, with a procedural
 * IBL cubemap (skybox + irradiance) and a shadow-casting sun.
 *
 * Everything runs on the main thread (SurfaceHolder callbacks and the
 * Choreographer frame loop are main-thread). The renderer IS the
 * SurfaceHolder.Callback: attach it to a SurfaceView holder.
 *
 * Failure is surfaced, never swallowed: any exception during engine
 * setup lands in [status] as [Status.Failed] with the message, so the
 * phone pass can report exactly what happened instead of a black screen.
 */
class FilamentSpikeRenderer : SurfaceHolder.Callback {

    sealed interface Status {
        data object Initializing : Status
        data class Running(val framesRendered: Long) : Status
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
    private var envTexture: Texture? = null
    private var skybox: Skybox? = null
    private var indirectLight: IndirectLight? = null

    // Buffers are kept alive for the engine's lifetime: Filament may read
    // them asynchronously, so dropping the reference is not safe.
    private val retainedBuffers = mutableListOf<java.nio.Buffer>()

    private var attached: Boolean = false
    private var destroyed: Boolean = false
    private var viewportWidth: Int = 1
    private var viewportHeight: Int = 1
    private var framesRendered: Long = 0L
    private var engineReady: Boolean = false

    private val frameCallback = Choreographer.FrameCallback {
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
                Log.e(TAG, "Filament spike init failed", e)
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
            _status.value = Status.Running(framesRendered)
            choreographer.postFrameCallback(frameCallback)
        } catch (e: Exception) {
            Log.e(TAG, "Filament spike attach failed", e)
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
            Log.w(TAG, "Filament spike destroy failed", e)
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
                    _status.value = Status.Running(framesRendered)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Filament spike frame failed", e)
            attached = false
            choreographer.removeFrameCallback(frameCallback)
            _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    // -- Engine setup -----------------------------------------------------------

    private fun ensureEngine() {
        Filament.init()
        val engine = Engine.create()
        this.engine = engine
        val renderer = engine.createRenderer()
        val scene = engine.createScene()
        val view = engine.createView()
        this.renderer = renderer
        this.scene = scene
        this.view = view

        // Runtime material compile (filamat). If this throws, the spike
        // reports Failed — the phone pass then tells us exactly why.
        val materialPackage = MaterialBuilder()
            .name("spikeBox")
            .shading(MaterialBuilder.Shading.LIT)
            .material(FilamentSpikeMaterial.SOURCE)
            .build()
        check(materialPackage.isValid) { "filamat could not compile the spike material" }
        val material = Material.Builder()
            .payload(materialPackage.buffer)
            .build(engine)
        this.material = material

        val boxInstance = material.createInstance().apply {
            val c = FilamentSpikeMaterial.BOX_BASE_COLOR
            setParameter("baseColor", c[0], c[1], c[2])
        }
        val groundInstance = material.createInstance().apply {
            val c = FilamentSpikeMaterial.GROUND_BASE_COLOR
            setParameter("baseColor", c[0], c[1], c[2])
        }

        val entities = EntityManager.get()
        val boxEntity = entities.create()
        val boxBuffers = buildBoxBuffers(engine)
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0.45f, 0f, 0.3f, 0.45f, 0.3f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, boxBuffers.first, boxBuffers.second)
            .material(0, boxInstance)
            .castShadows(true)
            .receiveShadows(true)
            .build(engine, boxEntity)
        scene.addEntity(boxEntity)

        val groundEntity = entities.create()
        val groundBuffers = buildGroundBuffers(engine)
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 2f, 0.01f, 2f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, groundBuffers.first, groundBuffers.second)
            .material(0, groundInstance)
            .castShadows(false)
            .receiveShadows(true)
            .build(engine, groundEntity)
        scene.addEntity(groundEntity)

        // Sun: warm directional light that casts the box shadow.
        val spec = FilamentSpikeConfig.SCENE_SPEC
        val sunEntity = entities.create()
        LightManager.Builder(LightManager.Type.SUN)
            .color(1f, 0.98f, 0.92f)
            .intensity(spec.sunIntensityLux)
            .direction(-0.45f, -1f, -0.3f)
            .castShadows(spec.sunCastsShadows)
            .build(engine, sunEntity)
        scene.addEntity(sunEntity)

        // Procedural IBL: one small cubemap feeds both the skybox and the
        // indirect (diffuse) light — real IBL, no asset files needed.
        val env = buildEnvironmentCubemap(engine)
        envTexture = env
        skybox = Skybox.Builder().environment(env).showSun(false).build(engine)
        scene.skybox = skybox
        indirectLight = IndirectLight.Builder()
            .irradiance(env)
            .intensity(spec.iblIntensity)
            .build(engine)
        scene.indirectLight = indirectLight

        val cameraEntity = entities.create()
        val camera = engine.createCamera(cameraEntity)
        this.camera = camera
        val eye = spec.cameraEye
        val target = spec.cameraTarget
        camera.lookAt(
            eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(),
            target[0].toDouble(), target[1].toDouble(), target[2].toDouble(),
            0.0, 1.0, 0.0,
        )

        view.scene = scene
        view.camera = camera
        updateViewportAndCamera()
        Log.i(TAG, "Filament ${FilamentSpikeConfig.FILAMENT_VERSION} spike engine ready")
    }

    private fun updateViewportAndCamera() {
        val view = view ?: return
        val camera = camera ?: return
        view.viewport = Viewport(0, 0, viewportWidth, viewportHeight)
        val aspect = viewportWidth.toDouble() / viewportHeight.toDouble()
        camera.setProjection(
            FilamentSpikeConfig.SCENE_SPEC.cameraFovDeg.toDouble(),
            aspect, 0.1, 50.0,
        )
    }

    // -- Geometry ---------------------------------------------------------------

    private fun buildBoxBuffers(engine: Engine): Pair<VertexBuffer, IndexBuffer> {
        val vertices = directFloatBuffer(FilamentSpikeMesh.boxVertices())
        val indices = directShortBuffer(FilamentSpikeMesh.boxIndices())
        retainedBuffers.add(vertices)
        retainedBuffers.add(indices)
        val vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(FilamentSpikeMesh.BOX_VERTEX_COUNT)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, vertices)
        val indexBuffer = IndexBuffer.Builder()
            .indexCount(FilamentSpikeMesh.BOX_INDEX_COUNT)
            .bufferType(IndexBuffer.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, indices)
        return vertexBuffer to indexBuffer
    }

    private fun buildGroundBuffers(engine: Engine): Pair<VertexBuffer, IndexBuffer> {
        val vertices = directFloatBuffer(FilamentSpikeMesh.groundVertices())
        val indices = directShortBuffer(FilamentSpikeMesh.groundIndices())
        retainedBuffers.add(vertices)
        retainedBuffers.add(indices)
        val vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(FilamentSpikeMesh.GROUND_VERTEX_COUNT)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, vertices)
        val indexBuffer = IndexBuffer.Builder()
            .indexCount(FilamentSpikeMesh.GROUND_INDEX_COUNT)
            .bufferType(IndexBuffer.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, indices)
        return vertexBuffer to indexBuffer
    }

    /**
     * 16×16 RGBA8 cubemap, faces +X, -X, +Y, -Y, +Z, -Z. Side faces blend
     * sky blue at the top into dark ground at the bottom; +Y is all sky,
     * -Y is all ground.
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
                PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE),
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
        private const val TAG: String = "FilamentSpike"
    }
}

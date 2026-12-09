package com.example.core.filament.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import com.google.android.filament.utils.HDRLoader
import com.google.android.filament.utils.IBLPrefilterContext
import com.example.core.filament.ProceduralTexture
import com.example.core.filament.ProceduralTextureKind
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
 *
 * Phase F Slice 1 — photoreal foundation: the procedural IBL is replaced
 * by a real HDRI ([PhotorealAssets.HDRI_ASSET], loaded with [HDRLoader]
 * and prefiltered at runtime by [IBLPrefilterContext], procedural
 * fallback on any failure); parts whose finish maps to a real Poly Haven
 * set get real albedo/normal/roughness textures with mipmaps; LED-strip
 * parts carry an HDR emissive the bloom picks up; and the view applies
 * the photoreal quality tier ([setQuality]: SSAO + bloom + MSAA).
 *
 * Phase F Slice 3 — reflections + glass: the view applies SSR (HIGH
 * only) and screen-space refraction (MEDIUM/HIGH) in [applyQuality];
 * glass-front parts ([LivePart.isGlass]) render with the second,
 * transmission-glass material ([FilamentLiveGlassMaterial]) with a
 * blend order of 1, falling back to the lit material when the glass
 * compile failed; floor/countertop parts carry a clear-coat top layer
 * ([LivePart.clearCoat]) for the wet/glossy look.
 */
class FilamentKitchenRenderer(
    private val appContext: Context,
) : SurfaceHolder.Callback {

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
     *
     * Phase F Slice 1 — a third slot, the normal map, joins them. Real
     * PBR sets carry a real normal map; procedural kinds share one flat
     * normal texture (no bump). [mipmapped] is true for the real sets
     * (uploaded with mipmaps) and false for the procedural ones.
     */
    private data class CachedTextures(
        val baseColor: Texture,
        val roughness: Texture,
        val normal: Texture,
        val mipmapped: Boolean,
    )

    private val textureCache = mutableMapOf<String, CachedTextures>()

    /** Repeat-wrapped linear filtering: uvScale tiles the texture across a face. */
    private val textureSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    /** Phase F Slice 1 — repeat-wrapped trilinear filtering for the real PBR sets. */
    private val mipmapSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    /** Phase F Slice 1 — shared flat normal texture for procedural kinds (one 4×4 upload). */
    private var flatNormalTexture: Texture? = null

    /** Phase F Slice 1 — photoreal quality tier (applied in [applyQuality]). */
    private var pendingQuality: PhotorealQuality = FilamentLiveConfig.DEFAULT_QUALITY

    /**
     * Phase F Slice 4 — DOF user toggle (persisted in DataStore, default
     * true). DOF is really on only when the tier is HIGH and this is
     * true — see [dofActive]. Applied in [applyQuality] like the tier.
     */
    private var pendingDofEnabled: Boolean = true

    /** Phase F Slice 1 — HDRI IBL objects (null while the procedural IBL is active). */
    private var prefilterContext: IBLPrefilterContext? = null
    private var iblCubemap: Texture? = null
    private var iblPrefiltered: Texture? = null

    /** Phase F Slice 2 — gltfio loader (null until [ensureEngine] creates it). */
    private var modelLoader: GltfModelLoader? = null

    /**
     * Phase F Slice 3 — transmission-glass material (null when the
     * filamat compile failed or the engine is not ready). Glass parts
     * fall back to the lit material when it is null — glossy, not
     * see-through — so a failed glass compile can never black out
     * the view.
     */
    private var glassMaterial: Material? = null
    private val glassInstanceCache = mutableMapOf<String, MaterialInstance>()

    /**
     * Phase F Slice 2 — one pooled glTF instance per [LiveModel.label].
     * A placement that survives a rebuild keeps its instance and only
     * its root transform moves; a placement that disappears loses its
     * instance (and its asset when nothing else uses it). Model
     * entities are NOT in [sceneEntities] — the pool owns them.
     */
    private data class PooledModel(
        val modelId: GltfModelId,
        val asset: FilamentAsset,
        val instance: FilamentInstance,
        val rootEntity: Int,
    )

    private val modelPool = mutableMapOf<String, PooledModel>()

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

    /**
     * Phase F Slice 1 — applies the photoreal quality tier (SSAO, bloom,
     * MSAA, vignette). Safe to call before the engine exists: the tier
     * is stored and applied in [ensureEngine].
     */
    fun setQuality(quality: PhotorealQuality) {
        pendingQuality = quality
        if (engineReady) applyQuality()
    }

    /**
     * Phase F Slice 4 — DOF user toggle. Safe to call before the engine
     * exists: the toggle is stored and applied in [applyQuality].
     * Turning it off leaves the view exactly as it was, minus DOF.
     */
    fun setDofEnabled(enabled: Boolean) {
        pendingDofEnabled = enabled
        if (engineReady) applyQuality()
    }

    private fun applyQuality() {
        val view = view ?: return
        val s = settingsForQuality(pendingQuality)
        view.sampleCount = s.sampleCount
        view.ambientOcclusion = if (s.ssaoEnabled) {
            View.AmbientOcclusion.SSAO
        } else {
            View.AmbientOcclusion.NONE
        }
        if (s.ssaoEnabled) {
            view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply {
                radius = s.ssaoRadius
                power = s.ssaoPower
                intensity = s.ssaoIntensity
            }
        }
        view.bloomOptions = View.BloomOptions().apply {
            enabled = s.bloomEnabled
            strength = s.bloomStrength
            // Threshold on: only HDR-bright pixels bloom (LED strips, sun
            // glints) — the white marble must not glow.
            threshold = true
        }
        // Phase F Slice 4 — vignette shape per tier (MEDIUM uses the
        // Filament defaults, HIGH a slightly stronger cinematic frame).
        view.vignetteOptions = View.VignetteOptions().apply {
            enabled = s.vignetteEnabled
            midPoint = s.vignetteMidPoint
            roundness = s.vignetteRoundness
            feather = s.vignetteFeather
        }
        // Phase F Slice 3 — screen-space reflections (HIGH only: the
        // most expensive single effect) and screen-space refraction
        // (MEDIUM/HIGH: the glass material needs it to refract the
        // scene behind the panel).
        view.screenSpaceReflectionsOptions = View.ScreenSpaceReflectionsOptions().apply {
            enabled = s.ssrEnabled
            thickness = s.ssrThickness
            bias = s.ssrBias
            maxDistance = s.ssrMaxDistance
            stride = s.ssrStride
        }
        view.setScreenSpaceRefractionEnabled(s.refractionEnabled)
        // Phase F Slice 4 — depth of field (HIGH + user toggle; the
        // focus distance is set in applyCamera and follows the camera
        // target) and temporal anti-aliasing (HIGH only; 1.81 has no
        // AntiAliasing.TAA value — TAA comes from these options alone).
        view.depthOfFieldOptions = View.DepthOfFieldOptions().apply {
            enabled = dofActive(pendingQuality, pendingDofEnabled)
            maxApertureDiameter = s.dofMaxApertureDiameter
            cocScale = s.dofCocScale
            filter = View.DepthOfFieldOptions.Filter.MEDIAN
        }
        view.temporalAntiAliasingOptions = View.TemporalAntiAliasingOptions().apply {
            enabled = s.taaEnabled
        }
        // Phase F Slice 4 — exposure follows the sun (day/night) and
        // the tier; see applyExposure.
        applyExposure()
    }

    /**
     * Phase F Slice 4 — exposure from the live sun: Filament's default
     * camera at day, a one-notch ISO lift at night on MEDIUM/HIGH so
     * the LED strips still read. Called from [applyQuality] (tier
     * changed) and [rebuildSceneParts] (sun changed — the time-of-day
     * slider). Safe before the engine exists (no camera yet).
     */
    private fun applyExposure() {
        val camera = camera ?: return
        val sunLux = pendingParts?.sun?.intensity ?: Float.MAX_VALUE
        val exposure = exposureFor(sunLux, pendingQuality)
        camera.setExposure(
            exposure.aperture,
            exposure.shutterSpeed,
            exposure.sensitivity,
        )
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
                // Phase F Slice 3 — glass material instances + material.
                for (instance in glassInstanceCache.values) {
                    try {
                        engine.destroyMaterialInstance(instance)
                    } catch (_: Exception) {
                    }
                }
                glassInstanceCache.clear()
                glassMaterial?.let { engine.destroyMaterial(it) }
                glassMaterial = null
                // Phase F Slice 2 — pooled glTF instances first (their
                // assets die with the loader), then the loader itself.
                // The loader must die before engine.destroy() — it calls
                // AssetLoader.destroy() against the live engine.
                for (pooled in modelPool.values) {
                    try {
                        scene?.removeEntities(pooled.instance.entities)
                    } catch (_: Exception) {
                    }
                }
                modelPool.clear()
                try {
                    modelLoader?.destroy()
                } catch (_: Exception) {
                }
                modelLoader = null
                // Slice 4: destroy the cached textures too (Phase F: the
                // normal slot joins them; the shared flat normal is
                // destroyed once, not once per cache entry).
                val destroyedNormals = mutableSetOf<Texture>()
                for (textures in textureCache.values) {
                    try {
                        engine.destroyTexture(textures.baseColor)
                    } catch (_: Exception) {
                    }
                    try {
                        engine.destroyTexture(textures.roughness)
                    } catch (_: Exception) {
                    }
                    if (destroyedNormals.add(textures.normal)) {
                        try {
                            engine.destroyTexture(textures.normal)
                        } catch (_: Exception) {
                        }
                    }
                }
                textureCache.clear()
                flatNormalTexture = null
                // Phase F Slice 1 — HDRI IBL objects (null on the procedural path).
                iblCubemap?.let { engine.destroyTexture(it) }
                iblPrefiltered?.let { engine.destroyTexture(it) }
                try {
                    prefilterContext?.destroy()
                } catch (_: Exception) {
                }
                prefilterContext = null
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
        for (part in parts.parts) {
            createBoxPartEntity(engine, scene, part)
        }

        // Phase F Slice 2 — glTF models (islands, bars, stools) with
        // box fallback for any asset that failed to load.
        syncModelPlacements(engine, scene, parts.models)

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
        // Phase F Slice 4 — the sun just changed (time-of-day slider),
        // so the exposure follows it (day defaults / night ISO lift).
        applyExposure()
    }

    /**
     * Phase F Slice 2 — one box part entity: the shared unit-box
     * geometry with the part's material instance and transform. Shared
     * by the rebuild loop and the model-fallback path, so a fallback
     * box is exactly the box the scene would have drawn anyway.
     */
    private fun createBoxPartEntity(engine: Engine, scene: Scene, part: LivePart) {
        val entities = EntityManager.get()
        val transformManager = engine.transformManager
        val entity = entities.create()
        val instance = materialInstanceFor(part)
        val half = FilamentLiveSceneMapper.aabbHalfExtentsM(part)
        val builder = RenderableManager.Builder(1)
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
        // Phase F Slice 3 — glass renders after other transparent
        // objects (glTF models can carry transparent parts), so a
        // vitrine never hides behind a model it should be in front of.
        if (part.isGlass) builder.blendOrder(0, 1)
        builder.build(engine, entity)
        val transformInstance = transformManager.getInstance(entity)
        transformManager.setTransform(
            transformInstance,
            FilamentLiveSceneMapper.composeTransform(part.centerM, part.sizeM, part.rotationYDeg),
        )
        scene.addEntity(entity)
        sceneEntities.add(entity)
    }

    /**
     * Phase F Slice 2 — reconciles the pooled glTF instances with the
     * current model placements. A placement whose label is already
     * pooled keeps its instance and only its root transform moves; a
     * new label loads (or reuses) the asset and creates an instance; a
     * label that disappeared loses its instance — and its asset when
     * nothing else uses it. A placement whose asset failed renders its
     * fallback box parts instead. When the loader is null (gltfio
     * unavailable) every placement falls back to boxes.
     */
    private fun syncModelPlacements(engine: Engine, scene: Scene, models: List<LiveModel>) {
        val loader = modelLoader
        val loadedIds: Set<GltfModelId> = if (loader == null) {
            emptySet()
        } else {
            models.mapNotNull { model ->
                loader.loadAsset(model.modelId)?.let { model.modelId }
            }.toSet()
        }
        val resolved = GltfModelRegistry.resolvePlacements(models, loadedIds)

        // Remove pooled instances whose label is gone (or whose asset failed).
        val keepLabels = resolved.toInstance.map { it.label }.toSet()
        val stale = modelPool.filterKeys { it !in keepLabels }
        for ((label, pooled) in stale) {
            modelPool.remove(label)
            try {
                scene.removeEntities(pooled.instance.entities)
            } catch (_: Exception) {
            }
            if (modelPool.values.none { it.asset == pooled.asset }) {
                loader?.destroyAsset(pooled.modelId)
            }
        }

        // Fallback box parts for models whose asset failed.
        for (part in resolved.fallbackParts) {
            createBoxPartEntity(engine, scene, part)
        }

        if (loader == null) return
        val transformManager = engine.transformManager
        for (model in resolved.toInstance) {
            val pooled = modelPool[model.label]
            if (pooled != null) {
                // Reuse: only the root transform moves.
                val transform = modelFitTransform(model, pooled.asset)
                val rootInstance = transformManager.getInstance(pooled.rootEntity)
                transformManager.setTransform(rootInstance, transform)
                continue
            }
            val asset = loader.loadAsset(model.modelId) ?: continue
            val instance = loader.createInstance(asset) ?: continue
            val root = instance.root
            val transform = modelFitTransform(model, asset)
            val rootInstance = transformManager.getInstance(root)
            transformManager.setTransform(rootInstance, transform)
            scene.addEntities(instance.entities)
            modelPool[model.label] = PooledModel(model.modelId, asset, instance, root)
        }
    }

    /**
     * Phase F Slice 2 — the root transform for one placed model: the
     * asset's runtime AABB (authoritative over the registry constants)
     * is fitted onto the element's size at the element's centre — see
     * [GltfModelRegistry.fitTransform]. A prop ([LiveModel.fitSizeM]
     * null) keeps its natural size.
     */
    private fun modelFitTransform(model: LiveModel, asset: FilamentAsset): FloatArray {
        val box = asset.boundingBox
        val center = box.center
        val half = box.halfExtent
        val aabbCenterM = floatArrayOf(center[0], center[1], center[2])
        val aabbSizeM = floatArrayOf(half[0] * 2f, half[1] * 2f, half[2] * 2f)
        val fitSizeM = model.fitSizeM
            ?: floatArrayOf(aabbSizeM[0], aabbSizeM[1], aabbSizeM[2])
        return GltfModelRegistry.fitTransform(
            model.centerM, fitSizeM, model.rotationYDeg, aabbCenterM, aabbSizeM,
        )
    }

    private fun materialInstanceFor(part: LivePart): MaterialInstance {
        // Phase F Slice 3 — a glass part uses the transmission material
        // (or the lit material when the glass compile failed — glossy,
        // never a hole).
        if (part.isGlass) {
            glassMaterial?.let { return glassMaterialInstanceFor(it, part) }
        }
        val material = material ?: error("material not ready")
        val key = "${part.colorHex}_${part.roughness}_${part.metallic}_${part.textureKind}_${part.anisotropy}_${part.bumpDepth}_${part.emissive.joinToString(",")}_${part.clearCoat}"
        return instanceCache.getOrPut(key) {
            material.createInstance().apply {
                // Phase F Slice 1 — a real PBR set carries its own colour,
                // so the tint is white and the albedo shows true; a
                // procedural part keeps the finish-colour modulation.
                val hasRealSet = PhotorealAssets.realTextureSetFor(part.textureKind) != null
                val c = part.baseColorLinear
                if (hasRealSet) {
                    setParameter("baseColor", 1f, 1f, 1f)
                } else {
                    setParameter("baseColor", c[0], c[1], c[2])
                }
                setParameter("roughness", part.roughness)
                setParameter("metallic", part.metallic)
                // Slice 4: brushed-metal anisotropy + per-part UV tiling.
                setParameter("anisotropy", part.anisotropy)
                setParameter("uvScale", uvScaleU(part), uvScaleV(part))
                val textures = textureFor(part)
                val sampler = if (textures.mipmapped) mipmapSampler else textureSampler
                setParameter("baseColorMap", textures.baseColor, sampler)
                setParameter("roughnessMap", textures.roughness, sampler)
                setParameter("normalMap", textures.normal, sampler)
                setParameter("emissive", part.emissive[0], part.emissive[1], part.emissive[2])
                setParameter("useRealAlbedo", if (hasRealSet) 1f else 0f)
                // Phase F Slice 3 — clear-coat top layer on glossy
                // floor/countertop parts (0 for everything else).
                setParameter("clearCoat", part.clearCoat)
                setParameter("clearCoatRoughness", FilamentLiveMaterial.CLEAR_COAT_ROUGHNESS)
            }
        }
    }

    /**
     * Phase F Slice 3 — one glass material instance per tint: pale
     * blue-grey, near-mirror roughness, 95% transmission through an
     * 18 mm panel (IOR 1.5). The base colour tints the transmitted
     * light, so a vitrine reads as clear glass, not paint.
     */
    private fun glassMaterialInstanceFor(material: Material, part: LivePart): MaterialInstance {
        val key = "glass_${part.colorHex}"
        return glassInstanceCache.getOrPut(key) {
            material.createInstance().apply {
                val c = FilamentLiveSceneMapper.linearizeColor(part.colorHex)
                setParameter("baseColor", c[0], c[1], c[2])
                setParameter("roughness", FilamentLiveGlassMaterial.ROUGHNESS)
                setParameter("transmission", FilamentLiveGlassMaterial.TRANSMISSION)
                setParameter("thickness", FilamentLiveGlassMaterial.THICKNESS_M)
                setParameter("ior", FilamentLiveGlassMaterial.IOR)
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
     *
     * Phase F Slice 1 — kinds with a real Poly Haven set load the real
     * albedo/normal/roughness maps from assets (cached per kind, shared
     * by every part of that kind); other kinds keep the procedural path
     * and share one flat normal texture (no bump).
     */
    private fun textureFor(part: LivePart): CachedTextures {
        val realSet = PhotorealAssets.realTextureSetFor(part.textureKind)
        if (realSet != null) {
            return textureCache.getOrPut("real_${part.textureKind}") {
                val engine = engine ?: error("engine not ready")
                CachedTextures(
                    baseColor = loadBitmapTexture(engine, realSet.albedoAsset, srgb = true),
                    roughness = loadBitmapTexture(engine, realSet.roughnessAsset, srgb = false),
                    normal = loadBitmapTexture(engine, realSet.normalAsset, srgb = false),
                    mipmapped = true,
                )
            }
        }
        // Realism fix (a) — per-element texture seed: WOOD/MARBLE are
        // the only kinds whose procedural sampling reads the seed, so
        // only they get a seeded cache entry; every other kind keeps
        // one shared texture per finish (seed 0) instead of one entry
        // per element for identical pixels.
        val effectiveSeed = if (part.textureKind == ProceduralTextureKind.WOOD ||
            part.textureKind == ProceduralTextureKind.MARBLE
        ) part.textureSeed else 0
        val key = "${part.colorHex}_${part.textureKind}_${part.bumpDepth}_$effectiveSeed"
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
            val baseBytes = ProceduralTexture.generateBaseColorTexture(part.textureKind, finish, size, effectiveSeed)
            val roughBytes = ProceduralTexture.generateRoughnessTexture(part.textureKind, finish, size, effectiveSeed)
            CachedTextures(
                baseColor = uploadTexture(engine, baseBytes, size),
                roughness = uploadTexture(engine, roughBytes, size),
                normal = flatNormalTexture(engine),
                mipmapped = false,
            )
        }
    }

    /**
     * Phase F Slice 1 — loads one bundled 512 px PBR map from assets and
     * uploads it with mipmaps. Albedo is sRGB ([Texture.InternalFormat.SRGB8_A8],
     * so the shader linearises it); normal and roughness are linear data.
     *
     * The pixels are converted by hand from the Bitmap's 0xAARRGGBB ints
     * to explicit RGBA bytes: [Bitmap.copyPixelsToBuffer] hands back the
     * platform's native byte order (BGRA on little-endian ARM), which
     * would swap red and blue under [Texture.Format.RGBA].
     */
    private fun loadBitmapTexture(engine: Engine, assetPath: String, srgb: Boolean): Texture {
        val bitmap = appContext.assets.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(
                stream, null,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
            )
        } ?: error("could not decode $assetPath")
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        if (!bitmap.isRecycled) bitmap.recycle()
        val bytes = ByteArray(w * h * 4)
        for (i in pixels.indices) {
            val p = pixels[i]
            bytes[i * 4] = ((p shr 16) and 0xFF).toByte()
            bytes[i * 4 + 1] = ((p shr 8) and 0xFF).toByte()
            bytes[i * 4 + 2] = (p and 0xFF).toByte()
            bytes[i * 4 + 3] = ((p ushr 24) and 0xFF).toByte()
        }
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            .apply { put(bytes); flip() }
        retainedBuffers.add(buffer)
        // Mip levels for a square texture: log2(size) + 1 (512 px -> 10).
        var levels = 1
        var s = minOf(w, h)
        while (s > 1) {
            s /= 2
            levels++
        }
        val texture = Texture.Builder()
            .width(w)
            .height(h)
            .levels(levels)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(
                if (srgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8
            )
            .build(engine)
        texture.setImage(
            engine, 0,
            Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE),
        )
        texture.generateMipmaps(engine)
        return texture
    }

    /**
     * Phase F Slice 1 — one shared 4×4 flat normal texture for the
     * procedural kinds: every texel (128, 128, 255, 255) is tangent-space
     * +Z, i.e. no bump at all.
     */
    private fun flatNormalTexture(engine: Engine): Texture {
        flatNormalTexture?.let { return it }
        val size = 4
        val bytes = ByteArray(size * size * 4) { i ->
            when (i % 4) {
                0, 1 -> 128.toByte()
                else -> 255.toByte()
            }
        }
        val texture = uploadTexture(engine, bytes, size)
        flatNormalTexture = texture
        return texture
    }

    /**
     * Phase F Slice 1 — loads the bundled HDRI and builds the IBL from
     * it at runtime: [HDRLoader] decodes the .hdr equirect, the
     * [IBLPrefilterContext] reprojects it to a cubemap and prefilters
     * the specular mipmaps (the gltf-viewer sample pattern). The two
     * helper classes are STATIC nested classes, so they are constructed
     * as `IBLPrefilterContext.EquirectangularToCubemap(prefilter)` — not
     * off the context instance — and destroyed right after use; the
     * equirect texture is freed once reprojected. Returns false on ANY
     * failure — the caller keeps the procedural IBL, so a bad asset can
     * never black out the view.
     */
    private fun loadHdriEnvironment(engine: Engine): Boolean {
        return try {
            val bytes = appContext.assets.open(PhotorealAssets.HDRI_ASSET).use { it.readBytes() }
            val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
                .apply { put(bytes); flip() }
            retainedBuffers.add(buffer)
            val equirect = HDRLoader.createTexture(engine, buffer) ?: return false
            val prefilter = IBLPrefilterContext(engine)
            prefilterContext = prefilter
            val equirectHelper = IBLPrefilterContext.EquirectangularToCubemap(prefilter)
            val cubemap = equirectHelper.run(equirect)
            equirectHelper.destroy()
            val specularFilter = IBLPrefilterContext.SpecularFilter(prefilter)
            val prefiltered = specularFilter.run(cubemap)
            specularFilter.destroy()
            // The equirect is consumed by the reprojection; free it now.
            engine.destroyTexture(equirect)
            iblCubemap = cubemap
            iblPrefiltered = prefiltered
            skybox = Skybox.Builder().environment(cubemap).showSun(false).build(engine)
            scene?.skybox = skybox
            indirectLight = IndirectLight.Builder()
                .irradiance(cubemap)
                .reflections(prefiltered)
                .intensity(1.0f)
                .build(engine)
            scene?.indirectLight = indirectLight
            true
        } catch (e: Exception) {
            Log.w(TAG, "HDRI IBL failed, keeping procedural IBL", e)
            false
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
        // Phase F Slice 4 — DOF focus follows the camera target: the
        // eye→target distance, recomputed on every orbit/pinch frame,
        // so zooming in pulls the focus with it. Harmless while DOF is
        // off (the value is only read by the DOF pass), and already
        // correct the moment the user turns DOF on.
        camera.setFocusDistance(focusDistanceMeters(live.eyeM, live.targetM))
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

        // Phase F Slice 3 — transmission-glass material. A failed
        // compile only disables real glass (parts fall back to the lit
        // material); it must never fail the whole engine.
        try {
            val glassPackage = MaterialBuilder()
                .name("kitchenLiveGlass")
                .shading(MaterialBuilder.Shading.LIT)
                .material(FilamentLiveGlassMaterial.SOURCE)
                .build()
            check(glassPackage.isValid) { "filamat could not compile the glass material" }
            glassMaterial = Material.Builder()
                .payload(glassPackage.buffer)
                .build(engine)
        } catch (e: Exception) {
            Log.w(TAG, "glass material unavailable, glass falls back to glossy", e)
            glassMaterial = null
        }

        // Phase F Slice 2 — gltfio model loader. Any failure here leaves
        // the loader null and every model falls back to its box parts,
        // so a broken gltfio can never black out the view.
        try {
            modelLoader = GltfModelLoader(appContext, engine)
        } catch (e: Exception) {
            Log.w(TAG, "gltfio loader unavailable, models fall back to boxes", e)
            modelLoader = null
        }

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

        // Phase F Slice 1 — real HDRI IBL first; the procedural gradient
        // cubemap stays as the fallback if the asset is missing or the
        // prefilter fails, so the view can never go black over an asset.
        if (!loadHdriEnvironment(engine)) {
            val env = buildEnvironmentCubemap(engine)
            envTexture = env
            skybox = Skybox.Builder().environment(env).showSun(false).build(engine)
            scene.skybox = skybox
            indirectLight = IndirectLight.Builder()
                .irradiance(env)
                .intensity(1.2f)
                .build(engine)
            scene.indirectLight = indirectLight
        }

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
        // Phase F Slice 1 — SSAO / bloom / MSAA / vignette for the tier.
        applyQuality()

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

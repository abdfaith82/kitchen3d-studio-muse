package com.example.core.filament

import android.content.Context
import android.graphics.Bitmap
import com.example.core.geometry.WallGeometryCutter
import com.example.core.math.AABB
import com.example.core.math.Vector3
import com.example.domain.model.ElementCategory
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomStructure
import com.example.domain.model.WallSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.*

/**
 * Resolution Presets for Offline Rendering.
 */
enum class RenderResolutionPreset(
    val titleAr: String,
    val titleEn: String,
    val width: Int,
    val height: Int
) {
    FHD_1080P("عالية الدقة 1080p (FHD)", "1080p Full HD", 1920, 1080),
    QHD_2K("فائقة الدقة 2K (QHD)", "2K Quad HD", 2560, 1440),
    UHD_4K("دقة سينمائية 4K (UHD)", "4K Ultra HD", 3840, 2160),
    UHD_8K("دقة فائقة 8K", "8K Ultra HD", 7680, 4320)
}

/**
 * Render progress notification for UI updates.
 */
data class RenderProgress(
    val percent: Int, // 0..100
    val currentTile: Int,
    val totalTiles: Int,
    val timeElapsedMs: Long,
    val estimatedTimeRemainingMs: Long,
    val stageDescription: String
)

/**
 * Cinematic Post-Processing & Lens Effects configuration for 4K Photorealistic Output.
 */
data class CinematicPostProcessConfig(
    val bloomIntensity: Float = 0.68f,     // 0.0..1.5 (HDR Specular & LED Glow Halo)
    val vignetteStrength: Float = 0.36f,   // 0.0..1.0 (Optical 24mm f/1.4 Lens Vignette)
    val warmthShift: Float = 0.14f,        // -0.5..0.5 (Golden Hour / 3000K Warmth Shift)
    val contrastBoost: Float = 1.14f,      // 0.8..1.5 (Filmic S-Curve Contrast)
    val cinematicLetterbox: Boolean = false, // 2.39:1 CinemaScope Aspect Ratio Framing Bars
    val includeCountertopStaging: Boolean = true, // Subtle Kettle, Indoor Plant & Glass Jars staging
    val filmGrain: Float = 0f, // 0.0..0.3 (v1.12: film grain from Cinematic Pro, applied in the final pixel loop)
    // v1.13: depth of field from Cinematic Pro (aperture). null = DoF off —
    // plain renders behave exactly as before.
    val depthOfField: DepthOfFieldConfig? = null
)

/**
 * Ready-made Cinematic Architectural Mood Presets for one-tap 4K/8K studio configuration.
 * (CPU ray tracer — no V-Ray/Corona engine exists in this app; Slice 7.)
 */
enum class CinematicMoodPreset(
    val titleAr: String,
    val subtitleAr: String,
    val sunElevation: Float,
    val sunAzimuth: Float,
    val sunIntensityLux: Float,
    val sunTempKelvin: Float,
    val envPreset: EnvironmentPreset,
    val ledEnabled: Boolean,
    val ledFluxLumens: Float,
    val ledTempKelvin: Float,
    val apertureFStop: Float,
    val iso: Float,
    val postConfig: CinematicPostProcessConfig
) {
    ARCHITECTURAL_ULTRA_8K(
        titleAr = "معماري فائق 8K (إضاءة شاملة GI)",
        subtitleAr = "إضاءة شاملة GI + رخام كلكتا وخشب طبيعي + إكسسوارات الرخامة الواقعية",
        sunElevation = 36f,
        sunAzimuth = 138f,
        sunIntensityLux = 95000f,
        sunTempKelvin = 5100f,
        envPreset = EnvironmentPreset.ARCHITECTURAL_GI,
        ledEnabled = true,
        ledFluxLumens = 1150f,
        ledTempKelvin = 3000f,
        apertureFStop = 5.6f,
        iso = 125f,
        postConfig = CinematicPostProcessConfig(
            bloomIntensity = 0.64f,
            vignetteStrength = 0.28f,
            warmthShift = 0.14f,
            contrastBoost = 1.16f,
            cinematicLetterbox = false,
            includeCountertopStaging = true
        )
    ),
    GOLDEN_HOUR_CINEMATIC(
        titleAr = "غروب ذهبي سينمائي (Golden Hour 4K)",
        subtitleAr = "أشعة شمس دافئة بزاوية منخفضة مع توهج LED وظلال ناعمة",
        sunElevation = 24f,
        sunAzimuth = 148f,
        sunIntensityLux = 92000f,
        sunTempKelvin = 4300f,
        envPreset = EnvironmentPreset.WARM_INTERIOR,
        ledEnabled = true,
        ledFluxLumens = 980f,
        ledTempKelvin = 3000f,
        apertureFStop = 5.6f,
        iso = 160f,
        postConfig = CinematicPostProcessConfig(
            bloomIntensity = 0.78f,
            vignetteStrength = 0.40f,
            warmthShift = 0.22f,
            contrastBoost = 1.18f,
            cinematicLetterbox = false
        )
    ),
    LUXURY_NIGHT_LED_3000K(
        titleAr = "فخامة ليلية 3000K (Luxury Night LED)",
        subtitleAr = "إضاءة مخفية دافئة وانعكاسات رخام وزجاج مدخن درامية",
        // Phase B Slice 7 — label honesty: a night preset has no sun.
        // NOAA/DaylightSimulation give 0 lux below the horizon, so the
        // old 18000-lux "night sun" is gone; the LEDs carry the scene.
        sunElevation = -6f,
        sunAzimuth = 160f,
        sunIntensityLux = 0f,
        sunTempKelvin = 3600f,
        envPreset = EnvironmentPreset.LUXURY_NIGHT,
        ledEnabled = true,
        ledFluxLumens = 1450f,
        ledTempKelvin = 2850f,
        apertureFStop = 4.0f,
        iso = 250f,
        postConfig = CinematicPostProcessConfig(
            bloomIntensity = 0.95f,
            vignetteStrength = 0.48f,
            warmthShift = 0.18f,
            contrastBoost = 1.24f,
            cinematicLetterbox = true
        )
    ),
    EDITORIAL_DAYLIGHT_MAGAZINE(
        titleAr = "إضاءة مجلات معمارية (Editorial Daylight)",
        subtitleAr = "توازن لوني نقي يبرز عروق الرخام وتفاصيل الخشب الطبيعي",
        sunElevation = 52f,
        sunAzimuth = 130f,
        sunIntensityLux = 98000f,
        sunTempKelvin = 5600f,
        envPreset = EnvironmentPreset.DAYLIGHT_WINDOW,
        ledEnabled = true,
        ledFluxLumens = 750f,
        ledTempKelvin = 3200f,
        apertureFStop = 8.0f,
        iso = 100f,
        postConfig = CinematicPostProcessConfig(
            bloomIntensity = 0.52f,
            vignetteStrength = 0.26f,
            warmthShift = 0.06f,
            contrastBoost = 1.12f,
            cinematicLetterbox = false
        )
    ),
    MOODY_CHIAROSCURO_CINEMA(
        titleAr = "دراما سينمائية (Moody Chiaroscuro)",
        subtitleAr = "تباين سينمائي عميق مع شريط CinemaScope وتوهج سبوتات السقف",
        sunElevation = 19f,
        sunAzimuth = 115f,
        sunIntensityLux = 54000f,
        sunTempKelvin = 4100f,
        envPreset = EnvironmentPreset.WARM_INTERIOR,
        ledEnabled = true,
        ledFluxLumens = 1250f,
        ledTempKelvin = 2900f,
        apertureFStop = 4.5f,
        iso = 200f,
        postConfig = CinematicPostProcessConfig(
            bloomIntensity = 0.88f,
            vignetteStrength = 0.52f,
            warmthShift = 0.15f,
            contrastBoost = 1.28f,
            cinematicLetterbox = true
        )
    )
}

/**
 * Render execution result.
 *
 * Phase B Slice 7 — dimension truth: [width]/[height] are the ACTUAL
 * rendered dimensions (the heap guard in [OffscreenRenderer4K.resolveRenderSize]
 * may step an 8K request down to 4K/2K/FHD); [resolutionPreset] is only the
 * requested preset, so filenames and progress text must use [width]/[height],
 * never the preset's dimensions.
 */
data class RenderResult(
    val bitmap: Bitmap,
    val savedFile: File?,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val resolutionPreset: RenderResolutionPreset
)

/**
 * Dedicated 100% Offline 4K Physically Based Offscreen Renderer.
 * Runs in background threads using Kotlin Coroutines without blocking the Android UI thread.
 * Generates photorealistic architectural renders with Cook-Torrance GGX, Marble Clearcoat,
 * Glass Refraction, Sunlight Shadows, Under-Cabinet LED glow, HDR Specular Bloom, and ACES Filmic Grading.
 */
object OffscreenRenderer4K {

    // v1.11: 2x2 jittered sub-pixel offsets for anti-aliasing (photographic edges).
    private val AA_OFFSETS = arrayOf(
        0.25f to 0.25f, 0.75f to 0.25f, 0.25f to 0.75f, 0.75f to 0.75f
    )

    // Internal ray representation for 3D scene traversal
    private data class Ray(val origin: Vector3, val direction: Vector3)

    private data class RayHit(
        val distance: Float,
        val hitPoint: Vector3,
        val normal: Vector3,
        val material: PbrMaterial
    )

    internal data class BoxCollider(
        val aabb: AABB,
        val material: PbrMaterial
    )

    /**
     * Executes the offscreen render pass asynchronously in a background coroutine.
     */
    suspend fun renderScene(
        context: Context?,
        room: RoomStructure,
        elements: List<KitchenElement>,
        cameraEye: Vector3,
        cameraTarget: Vector3,
        fovDegrees: Float = 45f,
        sunLight: DirectionalSunLight = DirectionalSunLight(),
        envPreset: EnvironmentPreset = EnvironmentPreset.WARM_INTERIOR,
        ledStrips: List<LedSpotLight> = emptyList(),
        exposure: CameraExposure = CameraExposure(),
        resolutionPreset: RenderResolutionPreset = RenderResolutionPreset.FHD_1080P,
        postProcessConfig: CinematicPostProcessConfig = CinematicPostProcessConfig(),
        enableAntiAliasing: Boolean = true,
        // v1.17 — equirectangular 360° panorama: the ray for each pixel comes
        // from spherical coordinates instead of the perspective camera basis,
        // and the output is a fixed 2048x1024 (2:1) image. DoF is disabled —
        // a depth-of-field blur makes no sense on a panorama.
        equirectangular: Boolean = false,
        onProgress: (RenderProgress) -> Unit = {}
    ): RenderResult {
        val (width, height) = resolveRenderSize(resolutionPreset, equirectangular)
        return renderSceneSized(
            context = context,
            room = room,
            elements = elements,
            cameraEye = cameraEye,
            cameraTarget = cameraTarget,
            fovDegrees = fovDegrees,
            sunLight = sunLight,
            envPreset = envPreset,
            ledStrips = ledStrips,
            exposure = exposure,
            resolutionPreset = resolutionPreset,
            postProcessConfig = postProcessConfig,
            enableAntiAliasing = enableAntiAliasing,
            equirectangular = equirectangular,
            width = width,
            height = height,
            useBvh = true,
            onProgress = onProgress
        )
    }

    /**
     * Phase B Slice 2 — heap guard: the render buffers (3 HDR float
     * channels + 1 int pixel plane + the DoF depth plane, ~20 bytes/px)
     * must fit in half the max heap, so a 4K render can no longer OOM a
     * small-heap phone: the preset steps down (8K -> 4K -> 2K -> FHD)
     * until the buffers fit. FHD always fits. The requested preset is
     * kept in RenderResult.resolutionPreset; the actual size is in
     * RenderResult width/height and in the saved filename (Slice 7).
     */
    internal fun resolveRenderSize(
        preset: RenderResolutionPreset,
        equirectangular: Boolean,
        maxHeapBytes: Long = Runtime.getRuntime().maxMemory()
    ): Pair<Int, Int> {
        if (equirectangular) {
            return PanoramaEngine.PANORAMA_WIDTH to PanoramaEngine.PANORAMA_HEIGHT
        }
        val ordered = listOf(
            RenderResolutionPreset.UHD_8K,
            RenderResolutionPreset.UHD_4K,
            RenderResolutionPreset.QHD_2K,
            RenderResolutionPreset.FHD_1080P
        )
        var idx = ordered.indexOf(preset).coerceAtLeast(0)
        while (idx < ordered.size - 1) {
            val w = ordered[idx].width
            val h = ordered[idx].height
            val bytesNeeded = w.toLong() * h.toLong() * 20L
            if (bytesNeeded <= maxHeapBytes / 2L) break
            idx++
        }
        return ordered[idx].width to ordered[idx].height
    }

    /**
     * Phase B Slice 7 — dimension truth: the saved file is named after
     * the ACTUAL rendered size, never the requested preset — a 3840x2160
     * render stepped down from the 8K preset must not be called 8K.
     */
    internal fun renderFileName(width: Int, height: Int, timestampMs: Long): String =
        "kitchen_render_${timestampMs}_${width}x${height}.png"


    // Phase B Slice 2 — render-buffer pool: one cached set of HDR/pixel/
    // depth planes, reused across renders when the size matches and no
    // other render is using it; a concurrent render just allocates fresh
    // planes instead of sharing. Every plane is fully overwritten each
    // render, so reuse can never leak stale pixels.
    private class RenderBuffers(val width: Int, val height: Int, val dof: Boolean) {
        val hdrR = FloatArray(width * height)
        val hdrG = FloatArray(width * height)
        val hdrB = FloatArray(width * height)
        val pixels = IntArray(width * height)
        val depthMm: FloatArray? = if (dof) FloatArray(width * height) { Float.MAX_VALUE } else null
    }

    private val bufferPoolLock = Any()
    private var pooledBuffers: RenderBuffers? = null
    private var pooledBuffersInUse = false

    private fun acquireRenderBuffers(width: Int, height: Int, dof: Boolean): RenderBuffers {
        synchronized(bufferPoolLock) {
            val cached = pooledBuffers
            if (!pooledBuffersInUse && cached != null &&
                cached.width == width && cached.height == height && cached.dof == dof
            ) {
                pooledBuffersInUse = true
                return cached
            }
        }
        return RenderBuffers(width, height, dof)
    }

    private fun releaseRenderBuffers(buffers: RenderBuffers) {
        synchronized(bufferPoolLock) {
            if (pooledBuffers === buffers) {
                pooledBuffersInUse = false
                return
            }
            if (pooledBuffers == null) {
                pooledBuffers = buffers
            }
        }
    }

    /**
     * Internal render entry point with an explicit pixel size (tests render
     * small reference scenes through it) and a BVH switch (the benchmark
     * renders the same scene with the linear scan for comparison). The
     * public renderScene() always uses the BVH.
     */
    internal suspend fun renderSceneSized(
        context: Context?,
        room: RoomStructure,
        elements: List<KitchenElement>,
        cameraEye: Vector3,
        cameraTarget: Vector3,
        fovDegrees: Float = 45f,
        sunLight: DirectionalSunLight = DirectionalSunLight(),
        envPreset: EnvironmentPreset = EnvironmentPreset.WARM_INTERIOR,
        ledStrips: List<LedSpotLight> = emptyList(),
        exposure: CameraExposure = CameraExposure(),
        resolutionPreset: RenderResolutionPreset = RenderResolutionPreset.FHD_1080P,
        postProcessConfig: CinematicPostProcessConfig = CinematicPostProcessConfig(),
        enableAntiAliasing: Boolean = true,
        equirectangular: Boolean = false,
        width: Int,
        height: Int,
        useBvh: Boolean = true,
        statsOut: RayTraceStats? = null,
        onProgress: (RenderProgress) -> Unit = {}
    ): RenderResult {
        val dofRadiusPx = postProcessConfig.depthOfField?.exportBlurRadiusPx(width) ?: 0f
        val dofEnabled = dofRadiusPx >= 0.75f && !equirectangular
        val buffers = acquireRenderBuffers(width, height, dofEnabled)
        try {
            return withContext(Dispatchers.Default) {
        val startTime = System.currentTimeMillis()

        val envSH = SphericalHarmonics.createPreset(envPreset)

        // 1. Compile 3D Scene Geometry into Spatial Bounding Boxes (Strictly preserving structure + optional countertop staging)
        val colliders = buildSceneColliders(room, elements, postProcessConfig.includeCountertopStaging)

        // Phase B Slice 2 — BVH over the colliders, built once per render;
        // every primary/shadow/AO/reflection ray traverses it instead of
        // scanning the whole list. stats counts AABB tests for the benchmark.
        val stats = statsOut ?: RayTraceStats()
        val bvh = if (useBvh) ColliderBvh(colliders.map { it.aabb }) else null

        // 2. Camera Basis Vectors
        val forward = (cameraTarget - cameraEye).normalized()
        val worldUp = Vector3.UNIT_Y
        val right = forward.cross(worldUp).normalized()
        val up = right.cross(forward).normalized()

        val fovRad = Math.toRadians(fovDegrees.toDouble()).toFloat()
        val halfHeight = tan(fovRad * 0.5f)
        val halfWidth = halfHeight * (width.toFloat() / height.toFloat())

        // 3. Tile-based Multi-threaded Rendering into Linear HDR Buffer
        // v1.11: tile ROWS render in parallel (one async per row on
        // Dispatchers.Default) instead of one tile at a time — roughly 3-4x
        // faster on multi-core phones. The speed-up pays for 2x2 jittered
        // anti-aliasing, so edges finally look photographic instead of jagged.
        // Each row writes disjoint HDR regions, so no locks are needed; only
        // progress reporting is shared (AtomicInteger, reported on % change).
        val tileSize = 64
        val tilesX = (width + tileSize - 1) / tileSize
        val tilesY = (height + tileSize - 1) / tileSize
        val totalTiles = tilesX * tilesY

        // Phase B Slice 2 — HDR/pixel planes come from the render buffer
        // pool (reused across renders when the size matches).
        val hdrR = buffers.hdrR
        val hdrG = buffers.hdrG
        val hdrB = buffers.hdrB
        val pixels = buffers.pixels
        // v1.13 (DoF) — per-pixel hit distance for the depth-of-field pass.
        // f/2.8 → ~10 px blur radius at 4K, f/5.6 → ~4 px, f/8+ → off.
        // Only allocated when DoF is actually enabled; plain renders pay nothing.
        // DoF radius/enabled were hoisted above (the buffer pool needs
        // them); the depth plane comes from the pooled buffers.
        val depthMm: FloatArray? = buffers.depthMm
        val completedTiles = AtomicInteger(0)
        val lastReportedPercent = AtomicInteger(-1)

        fun traceAt(fx: Float, fy: Float, depthOut: FloatArray? = null): Vector3 {
            val normY = 1.0f - 2.0f * fy / height.toFloat()
            val normX = 2.0f * fx / width.toFloat() - 1.0f
            // v1.17 — panorama: spherical ray from the pixel's (u, v) position;
            // otherwise the usual perspective ray from the camera basis.
            val rayDir = if (equirectangular) {
                PanoramaEngine.equirectDirection(fx / width.toFloat(), fy / height.toFloat())
            } else {
                (forward + right * (normX * halfWidth) + up * (normY * halfHeight)).normalized()
            }
            return traceRay(
                ray = Ray(cameraEye, rayDir),
                colliders = colliders,
                sunLight = sunLight,
                ledStrips = ledStrips,
                envSH = envSH,
                exposure = exposure,
                bounce = 0,
                depthOut = depthOut,
                bvh = bvh,
                stats = stats
            )
        }

        coroutineScope {
            (0 until tilesY).map { ty ->
                async {
                    // v1.13 — one reusable depth scratch per worker (no
                    // allocation per pixel/sample in the hot loop).
                    val sampleDepth = if (depthMm != null) FloatArray(1) { Float.MAX_VALUE } else null
                    for (tx in 0 until tilesX) {
                        coroutineContext.ensureActive() // Cancellation check

                        val startX = tx * tileSize
                        val endX = min(startX + tileSize, width)
                        val startY = ty * tileSize
                        val endY = min(startY + tileSize, height)

                        for (y in startY until endY) {
                            for (x in startX until endX) {
                                val idx = y * width + x
                                if (enableAntiAliasing) {
                                    var ar = 0f
                                    var ag = 0f
                                    var ab = 0f
                                    var depthSum = 0f
                                    var depthCount = 0
                                    for ((ox, oy) in AA_OFFSETS) {
                                        if (sampleDepth != null) sampleDepth[0] = Float.MAX_VALUE
                                        val c = traceAt(x + ox, y + oy, sampleDepth)
                                        ar += c.x
                                        ag += c.y
                                        ab += c.z
                                        if (sampleDepth != null && sampleDepth[0] < Float.MAX_VALUE) {
                                            depthSum += sampleDepth[0]
                                            depthCount++
                                        }
                                    }
                                    hdrR[idx] = ar * 0.25f
                                    hdrG[idx] = ag * 0.25f
                                    hdrB[idx] = ab * 0.25f
                                    if (depthMm != null) {
                                        depthMm[idx] = if (depthCount > 0) depthSum / depthCount else Float.MAX_VALUE
                                    }
                                } else {
                                    if (sampleDepth != null) sampleDepth[0] = Float.MAX_VALUE
                                    val c = traceAt(x + 0.5f, y + 0.5f, sampleDepth)
                                    hdrR[idx] = c.x
                                    hdrG[idx] = c.y
                                    hdrB[idx] = c.z
                                    if (depthMm != null) depthMm[idx] = sampleDepth!![0]
                                }
                            }
                        }

                        val done = completedTiles.incrementAndGet()
                        val percent = ((done.toFloat() / totalTiles.toFloat()) * 92f).toInt()
                        if (lastReportedPercent.getAndSet(percent) != percent) {
                            val elapsed = System.currentTimeMillis() - startTime
                            val estimatedRemaining = if (done > 0) {
                                ((elapsed.toFloat() / done.toFloat()) * (totalTiles - done)).toLong()
                            } else 0L
                            onProgress(
                                RenderProgress(
                                    percent = percent,
                                    currentTile = done,
                                    totalTiles = totalTiles,
                                    timeElapsedMs = elapsed,
                                    estimatedTimeRemainingMs = estimatedRemaining,
                                    stageDescription = "تتبع الأشعة الفيزيائي PBR: البلاطة $done من $totalTiles (${width}×${height})"
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        // 3B. Cinematic Post-Processing Pass (HDR Specular Bloom, Warmth Shift, Filmic Contrast, Optical Vignette)
        onProgress(
            RenderProgress(
                percent = 96,
                currentTile = totalTiles,
                totalTiles = totalTiles,
                timeElapsedMs = System.currentTimeMillis() - startTime,
                estimatedTimeRemainingMs = 120L,
                stageDescription = "المعالجة السينمائية النهائية (HDR Bloom + ACES Filmic + Optical Vignette)..."
            )
        )

        val letterboxBarHeight = if (postProcessConfig.cinematicLetterbox) (height * 0.095f).toInt() else 0
        val bloomStrength = postProcessConfig.bloomIntensity.coerceIn(0f, 1.5f)
        val vignetteStrength = postProcessConfig.vignetteStrength.coerceIn(0f, 1.0f)
        val warmth = postProcessConfig.warmthShift.coerceIn(-0.5f, 0.5f)
        val contrast = postProcessConfig.contrastBoost.coerceIn(0.8f, 1.5f)
        val filmGrain = postProcessConfig.filmGrain.coerceIn(0f, 0.3f)

        for (y in 0 until height) {
            if (postProcessConfig.cinematicLetterbox && (y < letterboxBarHeight || y >= height - letterboxBarHeight)) {
                val rowOffset = y * width
                for (x in 0 until width) {
                    pixels[rowOffset + x] = 0xFF05070B.toInt()
                }
                continue
            }

            val ny = (y.toFloat() / height.toFloat()) * 2f - 1f
            val rowOffset = y * width
            for (x in 0 until width) {
                val idx = rowOffset + x
                var r = hdrR[idx]
                var g = hdrG[idx]
                var b = hdrB[idx]

                // Fast neighborhood HDR Bloom accumulation from bright specular/LED emitters
                if (bloomStrength > 0.02f) {
                    var bloomR = 0f
                    var bloomG = 0f
                    var bloomB = 0f
                    val step = 6
                    var samples = 0
                    val y0 = (y - step).coerceAtLeast(0)
                    val y1 = (y + step).coerceAtMost(height - 1)
                    val x0 = (x - step).coerceAtLeast(0)
                    val x1 = (x + step).coerceAtMost(width - 1)

                    val sIdx1 = y0 * width + x
                    val sIdx2 = y1 * width + x
                    val sIdx3 = y * width + x0
                    val sIdx4 = y * width + x1
                    val sIdx5 = y0 * width + x0
                    val sIdx6 = y1 * width + x1

                    val neighborIndices = intArrayOf(sIdx1, sIdx2, sIdx3, sIdx4, sIdx5, sIdx6)
                    for (nIdx in neighborIndices) {
                        val nr = hdrR[nIdx]
                        val ng = hdrG[nIdx]
                        val nb = hdrB[nIdx]
                        val lum = nr * 0.2126f + ng * 0.7152f + nb * 0.0722f
                        if (lum > 0.85f) {
                            val excess = (lum - 0.85f).coerceAtMost(3.5f)
                            bloomR += nr * excess
                            bloomG += ng * excess
                            bloomB += nb * excess
                        }
                        samples++
                    }
                    if (samples > 0) {
                        val factor = (bloomStrength * 0.14f) / samples.toFloat()
                        r += bloomR * factor
                        g += bloomG * factor
                        b += bloomB * factor
                    }
                }

                // Cinematic Color Temperature Warmth Shift
                if (abs(warmth) > 0.005f) {
                    r *= (1f + warmth * 0.28f)
                    g *= (1f + warmth * 0.08f)
                    b *= (1f - warmth * 0.22f).coerceAtLeast(0.4f)
                }

                // ACES Filmic Tone Mapping
                val toneMapped = exposure.toneMapAces(Vector3(r, g, b))

                // Filmic Contrast S-Curve around mid-grey (0.5)
                var cr = ((toneMapped.x - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
                var cg = ((toneMapped.y - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
                var cb = ((toneMapped.z - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)

                // Optical Lens Vignette
                if (vignetteStrength > 0.01f) {
                    val nx = (x.toFloat() / width.toFloat()) * 2f - 1f
                    val radialSq = (nx * nx * 0.75f + ny * ny * 0.75f)
                    val vig = (1f - radialSq * vignetteStrength * 0.55f).coerceIn(0.28f, 1f)
                    cr *= vig
                    cg *= vig
                    cb *= vig
                }

                // v1.13 — film grain moved AFTER the DoF blur below (grain lives
                // on the film plane, not the scene, so it must stay sharp).
                val hex = PbrMaterial.linearRgbToHex(Vector3(cr, cg, cb))
                pixels[idx] = hex.toInt()
            }
        }

        // v1.13 — depth of field (aperture from Cinematic Pro; focus is the
        // camera target, i.e. the subject of the shot): one separable box blur
        // at the max radius, blended per-pixel by |depth - focal| so the
        // subject stays sharp and the background/foreground melts away.
        if (dofEnabled && depthMm != null) {
            applyDepthOfField(
                pixels = pixels,
                depthMm = depthMm,
                width = width,
                height = height,
                letterboxBarHeight = letterboxBarHeight,
                radiusPx = dofRadiusPx,
                focalMm = (cameraTarget - cameraEye).length()
            )
        }

        // Film grain (v1.12, moved out of the pixel loop in v1.13 so it stays
        // sharp after the DoF blur): deterministic per-pixel hash noise.
        if (filmGrain > 0.001f) {
            for (y in 0 until height) {
                if (postProcessConfig.cinematicLetterbox && (y < letterboxBarHeight || y >= height - letterboxBarHeight)) continue
                val rowOffset = y * width
                for (x in 0 until width) {
                    val idx = rowOffset + x
                    val packed = pixels[idx]
                    val hash = (x * 374761393 + y * 668265263) * 974634211
                    val noise = ((((hash and 0x7FFFFFFF) % 1000) / 1000f - 0.5f) * filmGrain * 255f).toInt()
                    val r = (((packed shr 16) and 0xFF) + noise).coerceIn(0, 255)
                    val g = (((packed shr 8) and 0xFF) + noise).coerceIn(0, 255)
                    val b = ((packed and 0xFF) + noise).coerceIn(0, 255)
                    pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }

        // 4. Create Bitmap on Android Graphic thread
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

        // 5. Save to local storage cache if context available
        var savedFile: File? = null
        if (context != null) {
            try {
                val outputDir = File(context.cacheDir, "renders")
                if (!outputDir.exists()) outputDir.mkdirs()
                val file = File(outputDir, renderFileName(width, height, System.currentTimeMillis()))
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                savedFile = file
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        val totalTime = System.currentTimeMillis() - startTime
        RenderResult(
            bitmap = bitmap,
            savedFile = savedFile,
            width = width,
            height = height,
            durationMs = totalTime,
            resolutionPreset = resolutionPreset
        )
            }
        } finally {
            releaseRenderBuffers(buffers)
        }
    }

    /**
     * Evaluates procedural 3D surface detail (Calacatta marble veining, natural wood grain fibers,
     * and 600mm porcelain tile grout seams) at the exact 3D hit point.
     */
    private fun evaluateProceduralSurfaceAlbedo(hit: RayHit): Vector3 {
        val p = hit.hitPoint
        val id = hit.material.id.lowercase()
        var albedo = hit.material.baseColor

        // 1. 600x600mm Floor Porcelain Tile Grout Seams & Calacatta Marble Veins
        // (Slice 4: the grout grid is real 600 mm tiling and stays; the
        // vein wave is now ridged fBm, not a periodic sin(), so it never
        // repeats every ~1 m.)
        if (abs(hit.normal.y) > 0.9f && p.y in -5f..5f) {
            val gx = abs(p.x % 600f)
            val gz = abs(p.z % 600f)
            if (gx < 3.0f || gx > 597.0f || gz < 3.0f || gz > 597.0f) {
                return albedo * 0.42f // Recessed dark grout line
            }
            val veinMask = ProceduralTexture.marbleVeins(p, ProceduralTexture.SEED_FLOOR_MARBLE).first
            albedo = albedo * (1f - veinMask * 0.22f) + Vector3(0.76f, 0.62f, 0.36f) * (veinMask * 0.22f)
        }

        // 2. Calacatta / Carrara Marble Countertops & Backsplashes
        // (Slice 4: ridged-fBm veins replace the periodic sin() stripes.)
        if (id.contains("carrara") || id.contains("calacatta") || id.contains("marble")) {
            val (primaryVein, secondaryVein, fineVein) = ProceduralTexture.marbleVeins(p)
            val goldTint = Vector3(0.76f, 0.60f, 0.34f)
            val greyTint = Vector3(0.45f, 0.48f, 0.52f)
            albedo = albedo * (1f - primaryVein * 0.30f) + goldTint * (primaryVein * 0.30f)
            albedo = albedo * (1f - secondaryVein * 0.22f) + greyTint * (secondaryVein * 0.22f)
            albedo = albedo * (1f - fineVein * 0.14f) + goldTint * (fineVein * 0.14f)
        }

        // 2B. Polished Black Galaxy Granite Countertops (Subtle Gold/Silver Mineral Flecks)
        // (Slice 4: thresholded fBm flecks replace the periodic sin() product.)
        if (id.contains("granite")) {
            val fleckNoise = ProceduralTexture.graniteFleck(p)
            if (fleckNoise > 0f) {
                albedo = albedo + Vector3(0.55f, 0.44f, 0.26f) * (fleckNoise * 0.35f)
            }
        }

        // 3. Natural Wood Grain Fibers & Cathedral Grain Arches (Oak / Walnut)
        // (Slice 4: domain-warped fBm grain replaces the periodic sin()
        // rings. hit.material.bumpDepth is the relief amplitude — this is
        // the read that retires the "stored but never read" finding.)
        if (id.contains("oak") || id.contains("walnut") || id.contains("wood")) {
            val grainFactor = ProceduralTexture.woodGrainFactor(p, hit.material.bumpDepth)
            albedo = Vector3(
                (albedo.x * grainFactor).coerceIn(0f, 1f),
                (albedo.y * grainFactor).coerceIn(0f, 1f),
                (albedo.z * grainFactor).coerceIn(0f, 1f)
            )
        }

        // 4. Brushed Stainless Steel Anisotropic Micro-Grain (Appliances & Kettle)
        // (Slice 4: fBm streaks replace the periodic sin() brush. The
        // streak strength grows with hit.material.anisotropy — the other
        // half of the "stored but never read" finding.)
        if (id.contains("stainless") || id.contains("chrome") || id.contains("kettle")) {
            val brush = ProceduralTexture.brushedStreak(p, hit.material.anisotropy)
            albedo = Vector3(
                (albedo.x + brush).coerceIn(0f, 1f),
                (albedo.y + brush).coerceIn(0f, 1f),
                (albedo.z + brush).coerceIn(0f, 1f)
            )
        }

        // 5. Organic Botanical Indoor Plant Foliage Variation
        // (Slice 4: fBm speckle replaces the periodic sin() leaf pattern.)
        if (id.contains("plant_foliage")) {
            val leafVar = ProceduralTexture.foliageVariation(p)
            albedo = Vector3(
                (albedo.x + leafVar * 0.5f).coerceIn(0f, 1f),
                (albedo.y + leafVar).coerceIn(0f, 1f),
                (albedo.z + leafVar * 0.4f).coerceIn(0f, 1f)
            )
        }

        return albedo
    }

    /**
     * Traces a physical light ray through the scene, evaluating PBR Cook-Torrance,
     * procedural marble/wood textures, shadows, clearcoat, and dielectric transmission.
     */
    /**
     * v1.13 (P1-3) — contact ambient occlusion: 4 rays at 45° around the
     * normal, 500 mm range. Returns 1.0 (open) down to 0.45 (fully enclosed).
     */
    private fun computeContactAo(
        point: Vector3,
        normal: Vector3,
        colliders: List<BoxCollider>,
        bvh: ColliderBvh? = null,
        stats: RayTraceStats? = null
    ): Float {
        val up = if (abs(normal.y) > 0.9f) Vector3(1f, 0f, 0f) else Vector3.UNIT_Y
        val tangent = normal.cross(up).normalized()
        val bitangent = normal.cross(tangent).normalized()
        val dirs = arrayOf(
            (normal * 0.7071f + tangent * 0.7071f).normalized(),
            (normal * 0.7071f - tangent * 0.7071f).normalized(),
            (normal * 0.7071f + bitangent * 0.7071f).normalized(),
            (normal * 0.7071f - bitangent * 0.7071f).normalized()
        )
        var hits = 0
        for (d in dirs) {
            if (intersectScene(Ray(point + normal * 2.0f, d), colliders, maxDist = 500f, bvh = bvh, stats = stats) != null) hits++
        }
        return 1f - 0.55f * (hits / 4f)
    }

    /**
     * v1.13 (DoF) — depth of field on the tonemapped pixels. Horizontal box
     * blur into a temp buffer, then a vertical pass that blends the blurred
     * value back by a depth-based factor (smoothstepped), so only
     * out-of-focus depths blur. Letterbox bars are copied sharp.
     */
    private fun applyDepthOfField(
        pixels: IntArray,
        depthMm: FloatArray,
        width: Int,
        height: Int,
        letterboxBarHeight: Int,
        radiusPx: Float,
        focalMm: Float
    ) {
        val radius = radiusPx.roundToInt().coerceAtLeast(1)
        val win = radius * 2 + 1
        val tmp = IntArray(width * height)
        // Horizontal box blur (sliding window, channel-wise).
        for (y in 0 until height) {
            val row = y * width
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (kx in -radius..radius) {
                val px = pixels[row + kx.coerceIn(0, width - 1)]
                rSum += (px shr 16) and 0xFF
                gSum += (px shr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (x in 0 until width) {
                tmp[row + x] = (0xFF shl 24) or ((rSum / win) shl 16) or ((gSum / win) shl 8) or (bSum / win)
                val xOut = (x - radius).coerceIn(0, width - 1)
                val xIn = (x + radius + 1).coerceIn(0, width - 1)
                val pOut = pixels[row + xOut]
                val pIn = pixels[row + xIn]
                rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
        // Vertical pass + depth-based blend back into pixels.
        val sharpBand = focalMm * 0.12f
        val falloff = focalMm * 0.5f
        for (x in 0 until width) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (ky in -radius..radius) {
                val px = tmp[ky.coerceIn(0, height - 1) * width + x]
                rSum += (px shr 16) and 0xFF
                gSum += (px shr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (y in 0 until height) {
                val idx = y * width + x
                if (letterboxBarHeight == 0 || (y >= letterboxBarHeight && y < height - letterboxBarHeight)) {
                    val depth = depthMm[idx]
                    val defocus = if (depth >= Float.MAX_VALUE / 2f) 1f
                        else ((abs(depth - focalMm) - sharpBand) / falloff).coerceIn(0f, 1f)
                    val t = defocus * defocus * (3f - 2f * defocus)
                    if (t > 0.001f) {
                        val br = rSum / win
                        val bg = gSum / win
                        val bb = bSum / win
                        val sharp = pixels[idx]
                        val sr = (sharp shr 16) and 0xFF
                        val sg = (sharp shr 8) and 0xFF
                        val sb = sharp and 0xFF
                        val r = (sr + (br - sr) * t).toInt().coerceIn(0, 255)
                        val g = (sg + (bg - sg) * t).toInt().coerceIn(0, 255)
                        val b = (sb + (bb - sb) * t).toInt().coerceIn(0, 255)
                        pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                val yOut = (y - radius).coerceIn(0, height - 1)
                val yIn = (y + radius + 1).coerceIn(0, height - 1)
                val pOut = tmp[yOut * width + x]
                val pIn = tmp[yIn * width + x]
                rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    /**
     * Phase B Slice 5 — LED occlusion: one shadow ray from the surface
     * point toward the LED. True when an opaque collider blocks the
     * segment, so LED light can no longer leak through walls and
     * cabinets (audit finding 5). Glass (transmission >= 0.5) does not
     * block, mirroring the sun shadow test. The ray stops 2 mm short
     * of the LED so a strip mounted flush on a surface is not blocked
     * by the surface it sits on.
     */
    internal fun isLedOccluded(
        surfacePoint: Vector3,
        surfaceNormal: Vector3,
        led: LedSpotLight,
        colliders: List<BoxCollider>,
        bvh: ColliderBvh? = null,
        stats: RayTraceStats? = null
    ): Boolean {
        val toLed = led.positionMm - surfacePoint
        val distToLed = toLed.length()
        if (distToLed < 1f) return false
        val shadowRay = Ray(surfacePoint + surfaceNormal * 2.0f, toLed.normalized())
        val hit = intersectScene(shadowRay, colliders, maxDist = distToLed - 2.0f, bvh = bvh, stats = stats)
        return hit != null && hit.material.transmission < 0.5f
    }

    private fun traceRay(
        ray: Ray,
        colliders: List<BoxCollider>,
        sunLight: DirectionalSunLight,
        ledStrips: List<LedSpotLight>,
        envSH: SphericalHarmonics,
        exposure: CameraExposure,
        bounce: Int,
        depthOut: FloatArray? = null,
        bvh: ColliderBvh? = null,
        stats: RayTraceStats? = null
    ): Vector3 {
        val hit = intersectScene(ray, colliders, bvh = bvh, stats = stats) ?: run {
            // Environment background / sky radiance
            if (bounce == 0) depthOut?.let { it[0] = Float.MAX_VALUE }
            val dirY = ray.direction.y.coerceIn(0f, 1f)
            val skyColor = Vector3(0.5f, 0.7f, 1.0f) * dirY + Vector3(0.9f, 0.95f, 1.0f) * (1f - dirY)
            // Phase B Slice 6 — the sky must follow the sun: at night
            // (0 lux) this used to return a daylight-blue sky at full
            // 0.2 strength, so a night panorama showed blue sky through
            // the window. Full daylight sky at >= 10k lux, near-black
            // night sky at 0 lux (a faint 8% floor so it never reads as
            // a void). Day renders are unchanged: every day preset is
            // >= 12k lux, and the default sun is 45k.
            val sunFactor = (sunLight.illuminanceLux / 10_000f).coerceIn(0f, 1f)
            val skyScale = 0.2f * (0.08f + 0.92f * sunFactor)
            return skyColor * (skyScale * exposure.displayScale)
        }
        // v1.13 (DoF) — the primary hit distance, for the depth buffer.
        if (bounce == 0) depthOut?.let { it[0] = hit.distance }

        val mat = hit.material
        val surfaceAlbedo = evaluateProceduralSurfaceAlbedo(hit)
        val n = hit.normal
        val v = -ray.direction
        val nDotV = n.dot(v).coerceAtLeast(0.001f)

        var finalRgb = Vector3.ZERO

        // Add self-emissive light (LED strip emitters)
        if (mat.emissiveIntensity > 0f) {
            finalRgb = finalRgb + mat.emissiveColor * mat.emissiveIntensity
        }

        // 1. Direct Sunlight (skipped entirely at night: 0 lux means no
        // directional light and no sun shadows — the exporter must not
        // trace sun shadow rays for a sun that is off).
        val lSun = sunLight.directionToLight
        val nDotLSun = n.dot(lSun)
        if (sunLight.illuminanceLux > 0f && nDotLSun > 0.001f) {
            // v1.11: 2-tap soft shadow — two slightly jittered shadow rays
            // (perpendicular to the sun) averaged, so shadow edges feather
            // instead of cutting hard. 0 = fully shadowed, 1 = fully lit.
            val perpRaw = lSun.cross(Vector3.UNIT_Y)
            val perp = if (perpRaw.dot(perpRaw) < 0.0001f) {
                lSun.cross(Vector3(1f, 0f, 0f)).normalized()
            } else {
                perpRaw.normalized()
            }
            var sunVisibility = 0f
            for (tap in 0 until 2) {
                val jitter = if (tap == 0) -0.014f else 0.014f
                val tapDir = (lSun + perp * jitter).normalized()
                val shadowRay = Ray(hit.hitPoint + n * 2.0f, tapDir)
                val shadowHit = intersectScene(shadowRay, colliders, maxDist = 15000f, bvh = bvh, stats = stats)
                if (shadowHit == null || shadowHit.material.transmission >= 0.5f) {
                    sunVisibility += 0.5f
                }
            }

            if (sunVisibility > 0f) {
                val h = (v + lSun).normalized()
                val nDotH = n.dot(h).coerceAtLeast(0f)
                val vDotH = v.dot(h).coerceAtLeast(0f)

                // Cook-Torrance Specular BRDF
                val f0 = PbrShadingMath.computeF0(surfaceAlbedo, mat.metallic, mat.reflectance)
                val d = PbrShadingMath.distributionGgx(nDotH, mat.roughness)
                val g = PbrShadingMath.visibilitySmithGgx(nDotV, nDotLSun, mat.roughness)
                val f = PbrShadingMath.fresnelSchlick(vDotH, f0)

                val specular = f * (d * g)

                // Diffuse component (Lambertian with energy conservation)
                val kd = (Vector3.ONE - f) * (1.0f - mat.metallic)
                val diffuse = kd * (surfaceAlbedo * (1.0f / Math.PI.toFloat()))

                // Marble Clearcoat Lobe (Secondary specular reflection)
                var clearcoatSpecular = Vector3.ZERO
                if (mat.clearcoat > 0f) {
                    val dCc = PbrShadingMath.distributionGgx(nDotH, mat.clearcoatRoughness)
                    val gCc = PbrShadingMath.visibilitySmithGgx(nDotV, nDotLSun, mat.clearcoatRoughness)
                    val fCc = PbrShadingMath.fresnelSchlick(vDotH, Vector3(0.04f, 0.04f, 0.04f))
                    clearcoatSpecular = fCc * (dCc * gCc * mat.clearcoat * 0.25f)
                }

                val sunColor = sunLight.linearRgbColor * (sunLight.illuminanceLux / 10000f)
                finalRgb = finalRgb + (diffuse + specular + clearcoatSpecular) * sunColor * nDotLSun * sunVisibility
            }
        }

        // 2. Under-Cabinet & In-Cabinet LED Spot Lights
        ledStrips.forEach { led ->
            val atten = led.computeAttenuation(hit.hitPoint, n)
            if (atten > 0.001f) {
                // Phase B Slice 5 — LED occlusion: one shadow ray per LED,
                // so the light cannot leak through walls or cabinets.
                if (isLedOccluded(hit.hitPoint, n, led, colliders, bvh, stats)) return@forEach
                val toLed = (led.positionMm - hit.hitPoint).normalized()
                val h = (v + toLed).normalized()
                val nDotH = n.dot(h).coerceAtLeast(0f)
                val vDotH = v.dot(h).coerceAtLeast(0f)

                val f0 = PbrShadingMath.computeF0(surfaceAlbedo, mat.metallic, mat.reflectance)
                val d = PbrShadingMath.distributionGgx(nDotH, mat.roughness)
                val g = PbrShadingMath.visibilitySmithGgx(nDotV, n.dot(toLed).coerceAtLeast(0.001f), mat.roughness)
                val f = PbrShadingMath.fresnelSchlick(vDotH, f0)

                val specular = f * (d * g)
                val kd = (Vector3.ONE - f) * (1.0f - mat.metallic)
                val diffuse = kd * (surfaceAlbedo * (1.0f / Math.PI.toFloat()))

                val ledColor = led.linearRgbColor * (led.luminousFluxLumens / 600f)
                finalRgb = finalRgb + (diffuse + specular) * ledColor * atten
            }
        }

        // 3. Global Illumination (GI) & Indirect Ambient Irradiance from Spherical Harmonics
        val irradiance = envSH.evaluateIrradiance(n)
        val floorAo = if (hit.hitPoint.y < 140f && abs(n.y) < 0.5f) {
            (0.62f + 0.38f * (hit.hitPoint.y / 140f)).coerceIn(0.62f, 1.0f)
        } else 1.0f
        // Warm indirect GI bounce from floor and wood surfaces onto walls, countertops, and upper cabinets
        val giWarmBounce = Vector3(1.04f, 0.96f, 0.86f) * (0.10f * (1.0f - n.y.coerceIn(-1f, 1f) * 0.35f))
        // v1.13 (P1-3) — real contact ambient occlusion: 4 short rays in a
        // cone around the normal. A surface under a cabinet or in a corner
        // gets less ambient than an open wall, so cabinets stop looking
        // like they float. Primary rays only; 500 mm range = contact-only.
        val contactAo = if (bounce == 0) computeContactAo(hit.hitPoint, n, colliders, bvh, stats) else 1.0f
        val ambientDiffuse = surfaceAlbedo * (irradiance + giWarmBounce) * (1.0f - mat.metallic) * (0.38f * floorAo * contactAo)
        finalRgb = finalRgb + ambientDiffuse

        // 4. Optical Refraction / Transmission for Glass Cabinets, Vitrines & Countertop Glass Jars
        if (mat.transmission > 0f && bounce < 2) {
            val eta = 1.0f / mat.ior
            val refrDir = PbrShadingMath.refract(ray.direction, n, eta)
            if (refrDir != null) {
                val refrRay = Ray(hit.hitPoint + refrDir * 2.0f, refrDir)
                val refrColor = traceRay(
                    ray = refrRay,
                    colliders = colliders,
                    sunLight = sunLight,
                    ledStrips = ledStrips,
                    envSH = envSH,
                    exposure = exposure,
                    bounce = bounce + 1,
                    bvh = bvh,
                    stats = stats
                )
                // Add subtle Fresnel glass surface reflection on tinted glass cabinets & jars
                val glassFresnel = (1.0f - nDotV).pow(4f) * 0.28f
                val glassReflColor = Vector3(0.95f, 0.97f, 1.0f) * glassFresnel
                finalRgb = finalRgb * (1f - mat.transmission) + refrColor * mat.transmission + glassReflColor
            }
        } else if ((mat.roughness <= 0.22f || mat.clearcoat >= 0.6f) && bounce < 1) {
            // 5. Specular Mirror & Clearcoat Reflection Bounce on Glossy Floors, Veined Marble Countertops, Acrylic & Stainless Appliances
            val reflDir = (ray.direction - n * (2.0f * ray.direction.dot(n))).normalized()
            val reflRay = Ray(hit.hitPoint + n * 2.5f, reflDir)
            val reflColor = traceRay(
                ray = reflRay,
                colliders = colliders,
                sunLight = sunLight,
                ledStrips = ledStrips,
                envSH = envSH,
                exposure = exposure,
                bounce = bounce + 1,
                bvh = bvh,
                stats = stats
            )
            val fresnelWeight = (0.14f + (1f - mat.roughness) * 0.20f + mat.clearcoat * 0.08f).coerceIn(0f, 0.38f)
            finalRgb = finalRgb * (1f - fresnelWeight) + reflColor * fresnelWeight
        }

        // v1.12 — scale by the display-referred factor, NOT the Filament
        // photometric multiplier: the light terms above are display-referred
        // (sun ≈ lux/10000), so the photometric value (≈0.0009) crushed
        // every render to near-black. displayScale is 1.0 at the default
        // camera settings and follows aperture/shutter/ISO/EV from there.
        return finalRgb * exposure.displayScale
    }

    /**
     * Ray-Scene intersection test against all box colliders.
     */
    private fun intersectScene(
        ray: Ray,
        colliders: List<BoxCollider>,
        maxDist: Float = Float.MAX_VALUE,
        bvh: ColliderBvh? = null,
        stats: RayTraceStats? = null
    ): RayHit? {
        // Phase B Slice 2 — BVH path: one traversal replaces the linear
        // scan. The tie rule (later index wins an exact-distance tie) and
        // the 0.1 mm near cut match the linear scan exactly, so the
        // closest hit — and therefore the pixel — is identical.
        if (bvh != null) {
            val packed = bvh.intersectClosest(ray.origin, ray.direction, maxDist, stats)
            val idx = packed.toInt()
            if (idx < 0) return null
            val dist = Float.fromBits((packed shr 32).toInt())
            val collider = colliders[idx]
            val hitPoint = ray.origin + ray.direction * dist
            return RayHit(
                distance = dist,
                hitPoint = hitPoint,
                normal = collider.aabb.getNormalAt(hitPoint),
                material = collider.material
            )
        }
        var closestDist = maxDist
        var closestHit: RayHit? = null

        for (collider in colliders) {
            stats?.aabbTests?.incrementAndGet()
            val dist = intersectAabb(ray, collider.aabb)
            if (dist != null && dist in 0.1f..closestDist) {
                closestDist = dist
                val hitPoint = ray.origin + ray.direction * dist
                val normal = collider.aabb.getNormalAt(hitPoint)
                closestHit = RayHit(
                    distance = dist,
                    hitPoint = hitPoint,
                    normal = normal,
                    material = collider.material
                )
            }
        }

        return closestHit
    }

    /**
     * Slab method for fast Ray-AABB intersection.
     */
    // Phase B Slice 2 — the slab test now lives in ColliderBvh.kt as the
    // shared rayAabbIntersect() so the linear scan and the BVH can never
    // drift apart; this wrapper keeps the old call site working.
    private fun intersectAabb(ray: Ray, aabb: AABB): Float? =
        rayAabbIntersect(ray.origin, ray.direction, aabb)

    private fun AABB.getNormalAt(point: Vector3): Vector3 {
        val eps = 2.0f
        return when {
            abs(point.x - min.x) < eps -> Vector3(-1f, 0f, 0f)
            abs(point.x - max.x) < eps -> Vector3(1f, 0f, 0f)
            abs(point.y - min.y) < eps -> Vector3(0f, -1f, 0f)
            abs(point.y - max.y) < eps -> Vector3(0f, 1f, 0f)
            abs(point.z - min.z) < eps -> Vector3(0f, 0f, -1f)
            abs(point.z - max.z) < eps -> Vector3(0f, 0f, 1f)
            else -> Vector3.UNIT_Y
        }
    }

    /**
     * Phase B Slice 5 — the floor's PBR material, built from the room's
     * floor finish with its roughness honoured as-is (no forced gloss).
     * Clearcoat is a polished finish, so only polished floors
     * (roughness <= 0.25) get it; a matte floor gets none, otherwise
     * the clearcoat lobe would keep it glossy despite the roughness.
     */
    internal fun floorPbrMaterial(room: RoomStructure): PbrMaterial {
        val finish = room.floorMaterial
        return PbrMaterial(
            id = finish.id,
            nameAr = finish.name,
            nameEn = finish.id,
            baseColor = PbrMaterial.hexToLinearRgb(finish.colorHex),
            roughness = finish.roughness,
            metallic = finish.metallic,
            clearcoat = if (finish.roughness <= 0.25f) 0.88f else 0.0f,
            clearcoatRoughness = 0.05f
        )
    }

    /**
     * Converts room structure and kitchen elements into physical PBR colliders.
     * Strictly preserves the exact structural layout, cabinet proportions, and appliance placements.
     */
    private fun buildSceneColliders(
        room: RoomStructure,
        elements: List<KitchenElement>,
        includeStagingProps: Boolean = true
    ): List<BoxCollider> {
        val colliders = mutableListOf<BoxCollider>()

        // 1. Room Floor — the material's own roughness (Phase B Slice 5:
        // the old 0.14 roughness cap forced every floor glossy; a matte
        // concrete floor at 0.55 rendered like polished marble).
        colliders.add(
            BoxCollider(
                aabb = AABB(
                    min = Vector3(0f, -20f, 0f),
                    max = Vector3(room.widthMm, 0f, room.depthMm)
                ),
                material = floorPbrMaterial(room)
            )
        )

        // 2. Room Ceiling + Emissive Ceiling Recessed Spotlights (for realistic floor & countertop reflections)
        colliders.add(
            BoxCollider(
                aabb = AABB(
                    min = Vector3(0f, room.heightMm, 0f),
                    max = Vector3(room.widthMm, room.heightMm + 20f, room.depthMm)
                ),
                material = PbrMaterial(
                    id = "ceiling",
                    nameAr = "سقف جبس بورد أبيض",
                    nameEn = "White Gypsum Ceiling",
                    baseColor = Vector3(0.95f, 0.95f, 0.96f),
                    roughness = 0.78f,
                    metallic = 0.0f
                )
            )
        )

        val ceilingSpotlightEmitterMat = PbrMaterial(
            id = "ceiling_spotlight_emitter",
            nameAr = "سبوت سقف معماري",
            nameEn = "Ceiling Recessed Spotlight",
            baseColor = Vector3(1.0f, 0.96f, 0.84f),
            roughness = 0.05f,
            metallic = 0.0f,
            emissiveColor = Vector3(1.0f, 0.92f, 0.72f),
            emissiveIntensity = 4.2f
        )
        val spotCoords = listOf(
            Vector3(room.widthMm * 0.25f, room.heightMm - 6f, 420f),
            Vector3(room.widthMm * 0.50f, room.heightMm - 6f, 420f),
            Vector3(room.widthMm * 0.75f, room.heightMm - 6f, 420f),
            Vector3(420f, room.heightMm - 6f, room.depthMm * 0.45f),
            Vector3(room.widthMm * 0.50f, room.heightMm - 6f, room.depthMm * 0.50f)
        )
        spotCoords.forEach { sp ->
            colliders.add(
                BoxCollider(
                    aabb = AABB(
                        min = Vector3(sp.x - 45f, sp.y - 4f, sp.z - 45f),
                        max = Vector3(sp.x + 45f, sp.y + 2f, sp.z + 45f)
                    ),
                    material = ceilingSpotlightEmitterMat
                )
            )
        }

        // 3. Walls with dynamic cutouts + Veined Calacatta Marble Backsplash Cladding (y = 850..1450mm)
        room.walls.forEach { wall ->
            val solidBlocks = WallGeometryCutter.decomposeWall(wall)
            solidBlocks.forEach { block ->
                val centerPos = WallGeometryCutter.localBlockToWorldCenter(
                    wall = wall,
                    block = block,
                    roomWidth = room.widthMm,
                    roomDepth = room.depthMm
                )
                val dims = when (wall.side) {
                    WallSide.NORTH, WallSide.SOUTH -> Vector3(block.lengthMm, block.heightMm, wall.thicknessMm)
                    WallSide.WEST, WallSide.EAST -> Vector3(wall.thicknessMm, block.heightMm, block.lengthMm)
                }
                val half = dims * 0.5f
                colliders.add(
                    BoxCollider(
                        aabb = AABB(min = centerPos - half, max = centerPos + half),
                        material = PbrMaterial(
                            id = "wall_${wall.id}",
                            nameAr = "جدار ناصع",
                            nameEn = "Off-White Wall",
                            baseColor = PbrMaterial.hexToLinearRgb(room.wallFinish.colorHex),
                            roughness = 0.68f,
                            metallic = 0.0f
                        )
                    )
                )
            }
        }

        // Calacatta Veined Marble Backsplash Slab on North & West walls (between base countertops and upper cabinets)
        colliders.add(
            BoxCollider(
                aabb = AABB(
                    min = Vector3(20f, 850f, 2f),
                    max = Vector3(room.widthMm - 20f, 1450f, 14f)
                ),
                material = PbrMaterial.POLISHED_CARRARA_MARBLE
            )
        )
        colliders.add(
            BoxCollider(
                aabb = AABB(
                    min = Vector3(2f, 850f, 20f),
                    max = Vector3(14f, 1450f, room.depthMm - 20f)
                ),
                material = PbrMaterial.POLISHED_CARRARA_MARBLE
            )
        )

        // 4. Kitchen Elements (Toe-kicks, Carcasses, Countertops, Smoked Glass Doors, Emissive LED Strips, Staging Props)
        val blackPlinthMat = PbrMaterial(
            id = "toe_kick_black",
            nameAr = "وزرة سفلية سوداء",
            nameEn = "Black Toe Kick",
            baseColor = Vector3(0.05f, 0.06f, 0.08f),
            roughness = 0.75f,
            metallic = 0.1f
        )
        val warmLedEmitterMat = PbrMaterial(
            id = "warm_led_emitter",
            nameAr = "شريط ليد دافئ 3000K",
            nameEn = "Warm 3000K LED Strip",
            baseColor = Vector3(1.0f, 0.88f, 0.55f),
            roughness = 0.1f,
            metallic = 0.0f,
            emissiveColor = Vector3(1.0f, 0.82f, 0.42f),
            emissiveIntensity = 3.4f
        )
        val kettleMatteBlackMat = PbrMaterial(
            id = "kettle_stainless_black",
            nameAr = "غلاية قهوة مينيماليست",
            nameEn = "Minimalist Matte Black & Steel Kettle",
            baseColor = Vector3(0.08f, 0.10f, 0.13f),
            roughness = 0.18f,
            metallic = 0.75f,
            clearcoat = 0.6f
        )
        val ceramicPotMat = PbrMaterial(
            id = "ceramic_pot_white",
            nameAr = "أصيص سيراميك أبيض",
            nameEn = "Matte Ceramic Planter Pot",
            baseColor = Vector3(0.92f, 0.93f, 0.94f),
            roughness = 0.32f,
            metallic = 0.0f
        )
        val plantFoliageMat = PbrMaterial(
            id = "plant_foliage_green",
            nameAr = "نبتة داخلية طبيعية",
            nameEn = "Botanical Indoor Plant Foliage",
            baseColor = Vector3(0.08f, 0.42f, 0.24f),
            roughness = 0.45f,
            metallic = 0.0f
        )

        elements.filter { it.isVisible }.forEach { el ->
            val obb = el.getOBB()
            val aabb = obb.toAABB()

            val pbrMat = when (el.material.id) {
                "carrara", "calacatta_gold" -> PbrMaterial.POLISHED_CARRARA_MARBLE
                "stainless" -> PbrMaterial.BRUSHED_STAINLESS_STEEL
                "brass" -> PbrMaterial.MIRROR_CHROME
                "oak" -> PbrMaterial.CARVED_NATURAL_OAK
                "walnut" -> PbrMaterial.DARK_WALNUT_SATIN
                else -> PbrMaterial(
                    id = el.material.id,
                    nameAr = el.material.name,
                    nameEn = el.material.id,
                    baseColor = PbrMaterial.hexToLinearRgb(el.material.colorHex),
                    roughness = el.material.roughness,
                    metallic = el.material.metallic,
                    clearcoat = if (el.material.roughness <= 0.18f) 0.92f else 0f
                )
            }

            if (el.position.y <= 20f && el.type.category != ElementCategory.APPLIANCE) {
                // Recessed 95mm black toe-kick plinth at bottom + cabinet body above 95mm
                val toeAabb = AABB(
                    min = Vector3(aabb.min.x + 25f, aabb.min.y, aabb.min.z + 25f),
                    max = Vector3(aabb.max.x - 25f, (aabb.min.y + 95f).coerceAtMost(aabb.max.y), aabb.max.z - 25f)
                )
                val bodyAabb = AABB(
                    min = Vector3(aabb.min.x, (aabb.min.y + 95f).coerceAtMost(aabb.max.y), aabb.min.z),
                    max = aabb.max
                )
                colliders.add(BoxCollider(aabb = toeAabb, material = blackPlinthMat))
                colliders.add(BoxCollider(aabb = bodyAabb, material = pbrMat))
            } else {
                colliders.add(BoxCollider(aabb = aabb, material = pbrMat))
            }

            // v1.12 — door panel + handle: a cabinet used to render as one
            // flat slab. A thin inset front panel (slightly darker than the
            // body) plus a steel handle bar breaks the slab and reads as a
            // real door. Only for axis-aligned cabinets (rotationY a multiple
            // of 90°): for odd angles an axis-aligned panel could protrude,
            // so those keep the single box. The front is the local +Z face
            // rotated by rotationY — the same convention as frontPoint() in
            // the live renderer.
            if (el.type.category == ElementCategory.BASE_CABINET ||
                el.type.category == ElementCategory.WALL_CABINET ||
                el.type.category == ElementCategory.TALL_UNIT
            ) {
                val rotNorm = ((el.rotationY % 360f) + 360f) % 360f
                val rotSteps = (rotNorm / 90f).roundToInt()
                if (abs(rotNorm - rotSteps * 90f) <= 1f) {
                    val front = when (rotSteps % 4) {
                        0 -> Vector3(0f, 0f, 1f)
                        1 -> Vector3(1f, 0f, 0f)
                        2 -> Vector3(0f, 0f, -1f)
                        else -> Vector3(-1f, 0f, 0f)
                    }
                    val hasToeKick = el.position.y <= 20f && el.type.category != ElementCategory.APPLIANCE
                    val bodyBottomY = if (hasToeKick) (aabb.min.y + 95f).coerceAtMost(aabb.max.y) else aabb.min.y
                    val isWall = el.type.category == ElementCategory.WALL_CABINET
                    val panelBottomY = if (isWall) bodyBottomY + 12f else bodyBottomY + 8f
                    val panelTopY = aabb.max.y - 12f
                    if (panelTopY - panelBottomY > 120f) {
                        val panelMat = pbrMat.copy(
                            id = pbrMat.id + "_door",
                            baseColor = pbrMat.baseColor * 0.88f
                        )
                        val inset = 25f
                        val panelAabb = when {
                            front.z > 0.5f -> AABB(
                                min = Vector3(aabb.min.x + inset, panelBottomY, aabb.max.z + 2f),
                                max = Vector3(aabb.max.x - inset, panelTopY, aabb.max.z + 14f)
                            )
                            front.z < -0.5f -> AABB(
                                min = Vector3(aabb.min.x + inset, panelBottomY, aabb.min.z - 14f),
                                max = Vector3(aabb.max.x - inset, panelTopY, aabb.min.z - 2f)
                            )
                            front.x > 0.5f -> AABB(
                                min = Vector3(aabb.max.x + 2f, panelBottomY, aabb.min.z + inset),
                                max = Vector3(aabb.max.x + 14f, panelTopY, aabb.max.z - inset)
                            )
                            else -> AABB(
                                min = Vector3(aabb.min.x - 14f, panelBottomY, aabb.min.z + inset),
                                max = Vector3(aabb.min.x - 2f, panelTopY, aabb.max.z - inset)
                            )
                        }
                        // Guard against degenerate panels on very narrow units.
                        if (panelAabb.max.x - panelAabb.min.x > 40f && panelAabb.max.z - panelAabb.min.z > 40f) {
                            colliders.add(BoxCollider(aabb = panelAabb, material = panelMat))
                            // Steel handle bar on the panel's front face.
                            val panelWidth = if (front.z != 0f) panelAabb.max.x - panelAabb.min.x else panelAabb.max.z - panelAabb.min.z
                            val handleLen = (panelWidth * 0.35f).coerceIn(90f, 220f)
                            val handleY = if (isWall) panelBottomY + 70f else panelTopY - 70f
                            val handleCenter = Vector3(
                                (panelAabb.min.x + panelAabb.max.x) * 0.5f,
                                handleY,
                                (panelAabb.min.z + panelAabb.max.z) * 0.5f
                            )
                            val handleAabb = when {
                                front.z > 0.5f -> AABB(
                                    min = Vector3(handleCenter.x - handleLen / 2f, handleY - 7f, panelAabb.max.z + 1f),
                                    max = Vector3(handleCenter.x + handleLen / 2f, handleY + 7f, panelAabb.max.z + 15f)
                                )
                                front.z < -0.5f -> AABB(
                                    min = Vector3(handleCenter.x - handleLen / 2f, handleY - 7f, panelAabb.min.z - 15f),
                                    max = Vector3(handleCenter.x + handleLen / 2f, handleY + 7f, panelAabb.min.z - 1f)
                                )
                                front.x > 0.5f -> AABB(
                                    min = Vector3(panelAabb.max.x + 1f, handleY - 7f, handleCenter.z - handleLen / 2f),
                                    max = Vector3(panelAabb.max.x + 15f, handleY + 7f, handleCenter.z + handleLen / 2f)
                                )
                                else -> AABB(
                                    min = Vector3(panelAabb.min.x - 15f, handleY - 7f, handleCenter.z - handleLen / 2f),
                                    max = Vector3(panelAabb.min.x - 1f, handleY + 7f, handleCenter.z + handleLen / 2f)
                                )
                            }
                            colliders.add(BoxCollider(aabb = handleAabb, material = PbrMaterial.BRUSHED_STAINLESS_STEEL))
                        }
                    }
                }
            }

            // Countertop slab (if present) + Tasteful 3D Countertop Staging Props
            el.countertopMaterial?.let { topMat ->
                val topMaxY = aabb.max.y + 38f
                val topAabb = AABB(
                    min = Vector3(aabb.min.x - 18f, aabb.max.y, aabb.min.z - 18f),
                    max = Vector3(aabb.max.x + 18f, topMaxY, aabb.max.z + 22f)
                )
                val topPbr = if (topMat.id == "black_granite") {
                    PbrMaterial(
                        id = "black_granite_pbr",
                        nameAr = "جرانيت جالاكسي أسود لامع",
                        nameEn = "Polished Black Galaxy Granite",
                        baseColor = Vector3(0.03f, 0.035f, 0.04f),
                        roughness = 0.08f,
                        metallic = 0.15f,
                        clearcoat = 1.0f,
                        clearcoatRoughness = 0.04f
                    )
                } else {
                    PbrMaterial.POLISHED_CARRARA_MARBLE
                }
                colliders.add(BoxCollider(aabb = topAabb, material = topPbr))

                // Subtle 3D Countertop Staging Props (Minimalist Kettle, Small Indoor Plant, Glass Canister Jars)
                if (includeStagingProps &&
                    el.type != KitchenElementType.COOKTOP_INDUCTION &&
                    el.type != KitchenElementType.COOKTOP_GAS_90 &&
                    el.type != KitchenElementType.BASE_UNDER_OVEN &&
                    el.dimensions.x >= 450f
                ) {
                    val cx = (aabb.min.x + aabb.max.x) * 0.5f
                    val cz = (aabb.min.z + aabb.max.z) * 0.5f
                    val isIsland = el.type == KitchenElementType.ISLAND_COUNTER ||
                            el.type == KitchenElementType.PENINSULA_LIT_NICHES ||
                            el.type == KitchenElementType.BREAKFAST_BAR
                    val isSink = el.type == KitchenElementType.BASE_SINK_UNIT ||
                            el.type == KitchenElementType.BASE_SINK_VENTED_100
                    val variant = abs(el.id.hashCode() + (el.position.x.toInt() / 100)) % 3

                    if (isIsland) {
                        // Small Indoor Plant in Ceramic Pot + Minimalist Kettle on Island
                        val px = cx - 180f
                        colliders.add(
                            BoxCollider(
                                aabb = AABB(Vector3(px - 55f, topMaxY, cz - 55f), Vector3(px + 55f, topMaxY + 110f, cz + 55f)),
                                material = ceramicPotMat
                            )
                        )
                        // v1.12 — foliage as a small cluster of offset boxes instead of
                        // one big green slab, so it reads as leaves, not a box.
                        listOf(
                            Triple(-45f, 0f, -30f) to 95f,
                            Triple(40f, 55f, 25f) to 80f,
                            Triple(-5f, 105f, -45f) to 70f
                        ).forEach { (off, size) ->
                            val half = size / 2f
                            colliders.add(
                                BoxCollider(
                                    aabb = AABB(
                                        Vector3(px + off.first - half, topMaxY + 110f + off.second, cz + off.third - half),
                                        Vector3(px + off.first + half, topMaxY + 110f + off.second + size, cz + off.third + half)
                                    ),
                                    material = plantFoliageMat
                                )
                            )
                        }
                        val kx = cx + 180f
                        // v1.12 — kettle with a spout and lid instead of a plain black box.
                        colliders.add(
                            BoxCollider(
                                aabb = AABB(Vector3(kx - 55f, topMaxY, cz - 55f), Vector3(kx + 55f, topMaxY + 150f, cz + 55f)),
                                material = kettleMatteBlackMat
                            )
                        )
                        colliders.add(
                            BoxCollider(
                                aabb = AABB(Vector3(kx + 55f, topMaxY + 55f, cz - 12f), Vector3(kx + 115f, topMaxY + 80f, cz + 12f)),
                                material = kettleMatteBlackMat
                            )
                        )
                        colliders.add(
                            BoxCollider(
                                aabb = AABB(Vector3(kx - 45f, topMaxY + 150f, cz - 45f), Vector3(kx + 45f, topMaxY + 162f, cz + 45f)),
                                material = PbrMaterial.BRUSHED_STAINLESS_STEEL
                            )
                        )
                    } else if (!isSink && el.type.category == ElementCategory.BASE_CABINET) {
                        when (variant) {
                            0 -> {
                                // Minimalist Pour-Over Kettle (v1.12: body + spout + lid)
                                colliders.add(
                                    BoxCollider(
                                        aabb = AABB(
                                            Vector3(cx + 45f, topMaxY, cz - 50f),
                                            Vector3(cx + 145f, topMaxY + 145f, cz + 50f)
                                        ),
                                        material = kettleMatteBlackMat
                                    )
                                )
                                colliders.add(
                                    BoxCollider(
                                        aabb = AABB(
                                            Vector3(cx + 145f, topMaxY + 50f, cz - 12f),
                                            Vector3(cx + 200f, topMaxY + 75f, cz + 12f)
                                        ),
                                        material = kettleMatteBlackMat
                                    )
                                )
                                colliders.add(
                                    BoxCollider(
                                        aabb = AABB(
                                            Vector3(cx + 55f, topMaxY + 145f, cz - 40f),
                                            Vector3(cx + 135f, topMaxY + 157f, cz + 40f)
                                        ),
                                        material = PbrMaterial.BRUSHED_STAINLESS_STEEL
                                    )
                                )
                            }
                            1 -> {
                                // Pair of Glass Canister Jars with Wooden Lids
                                for (j in 0..1) {
                                    val jx = cx - 90f + j * 115f
                                    val jh = if (j == 0) 145f else 115f
                                    colliders.add(
                                        BoxCollider(
                                            aabb = AABB(
                                                Vector3(jx - 38f, topMaxY, cz - 80f),
                                                Vector3(jx + 38f, topMaxY + jh, cz - 4f)
                                            ),
                                            material = PbrMaterial.CLEAR_FLOAT_GLASS
                                        )
                                    )
                                    colliders.add(
                                        BoxCollider(
                                            aabb = AABB(
                                                Vector3(jx - 40f, topMaxY + jh, cz - 82f),
                                                Vector3(jx + 40f, topMaxY + jh + 18f, cz - 2f)
                                            ),
                                            material = PbrMaterial.CARVED_NATURAL_OAK
                                        )
                                    )
                                }
                            }
                            else -> {
                                // Small Indoor Botanical Plant in Ceramic Pot
                                colliders.add(
                                    BoxCollider(
                                        aabb = AABB(
                                            Vector3(cx - 110f, topMaxY, cz - 75f),
                                            Vector3(cx - 10f, topMaxY + 105f, cz + 25f)
                                        ),
                                        material = ceramicPotMat
                                    )
                                )
                                // v1.12 — foliage cluster instead of one green slab.
                                listOf(
                                    Triple(-60f, 0f, -25f) to 85f,
                                    Triple(35f, 50f, 20f) to 70f,
                                    Triple(-10f, 95f, -40f) to 60f
                                ).forEach { (off, size) ->
                                    val half = size / 2f
                                    colliders.add(
                                        BoxCollider(
                                            aabb = AABB(
                                                Vector3(cx - 60f + off.first - half, topMaxY + 105f + off.second, cz - 25f + off.third - half),
                                                Vector3(cx - 60f + off.first + half, topMaxY + 105f + off.second + size, cz - 25f + off.third + half)
                                            ),
                                            material = plantFoliageMat
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Glass door & emissive vertical LED strips for Vitrines and Glass Wall/Bridge Cabinets
            // Slice 4: explicit type property — a renamed vitrine stays
            // glass, a plain cabinet renamed to contain "زجاج" does not.
            if (el.type.isGlassFront) {
                val glassAabb = AABB(
                    min = Vector3(aabb.min.x + 18f, aabb.min.y + 18f, aabb.max.z + 1f),
                    max = Vector3(aabb.max.x - 18f, aabb.max.y - 18f, aabb.max.z + 10f)
                )
                colliders.add(BoxCollider(aabb = glassAabb, material = PbrMaterial.CLEAR_FLOAT_GLASS))

                // Glowing vertical LED strip inside vitrine
                val ledStripAabb = AABB(
                    min = Vector3(aabb.min.x + 28f, aabb.min.y + 30f, aabb.max.z - 12f),
                    max = Vector3(aabb.min.x + 48f, aabb.max.y - 30f, aabb.max.z - 2f)
                )
                colliders.add(BoxCollider(aabb = ledStripAabb, material = warmLedEmitterMat))
            }

            // Glowing Under-Cabinet LED bar for Wall Cabinets
            if (el.type.category == ElementCategory.WALL_CABINET) {
                val underLedAabb = AABB(
                    min = Vector3(aabb.min.x + 20f, aabb.min.y - 8f, aabb.min.z + 40f),
                    max = Vector3(aabb.max.x - 20f, aabb.min.y - 1f, aabb.max.z - 40f)
                )
                colliders.add(BoxCollider(aabb = underLedAabb, material = warmLedEmitterMat))
            }
        }

        return colliders
    }
}

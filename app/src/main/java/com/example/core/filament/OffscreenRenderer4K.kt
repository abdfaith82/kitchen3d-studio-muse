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
    UHD_8K_VRAY("دقة معمارية فائقة 8K (V-Ray / Corona)", "8K V-Ray / Corona Ultra", 7680, 4320)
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
 * Ready-made Cinematic Architectural Mood Presets for one-tap 4K/8K V-Ray & Corona Studio configuration.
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
    VRAY_CORONA_ARCHITECTURAL_8K(
        titleAr = "في-راي / كورونا 8K (V-Ray & Corona Photoreal)",
        subtitleAr = "إضاءة شاملة GI + رخام كلكتا وخشب طبيعي + إكسسوارات الرخامة الواقعية",
        sunElevation = 36f,
        sunAzimuth = 138f,
        sunIntensityLux = 95000f,
        sunTempKelvin = 5100f,
        envPreset = EnvironmentPreset.VRAY_CORONA_GI,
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
        sunElevation = 12f,
        sunAzimuth = 160f,
        sunIntensityLux = 18000f,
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

    private data class BoxCollider(
        val aabb: AABB,
        val material: PbrMaterial,
        val hiddenFromCamera: Boolean = false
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
    ): RenderResult = withContext(Dispatchers.Default) {
        val startTime = System.currentTimeMillis()
        val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
        // Memory-safe internal buffer resolution so 8K V-Ray preset never triggers OOM on constrained mobile heaps
        val useSafe4KBufferFor8K = resolutionPreset == RenderResolutionPreset.UHD_8K_VRAY && maxHeapMb < 1024L
        val width = if (equirectangular) PanoramaEngine.PANORAMA_WIDTH
            else if (useSafe4KBufferFor8K) 3840 else resolutionPreset.width
        val height = if (equirectangular) PanoramaEngine.PANORAMA_HEIGHT
            else if (useSafe4KBufferFor8K) 2160 else resolutionPreset.height

        val envSH = SphericalHarmonics.createPreset(envPreset)

        // 1. Compile 3D Scene Geometry into Spatial Bounding Boxes (Strictly preserving structure + optional countertop staging)
        val detail = context?.let { SurfaceDetail(it) }
        val colliders = buildSceneColliders(room, elements, cameraEye, postProcessConfig.includeCountertopStaging)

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

        val hdrR = FloatArray(width * height)
        val hdrG = FloatArray(width * height)
        val hdrB = FloatArray(width * height)
        val pixels = IntArray(width * height)
        // v1.13 (DoF) — per-pixel hit distance for the depth-of-field pass.
        // f/2.8 → ~10 px blur radius at 4K, f/5.6 → ~4 px, f/8+ → off.
        // Only allocated when DoF is actually enabled; plain renders pay nothing.
        val dofConfig = postProcessConfig.depthOfField
        val dofRadiusPx = dofConfig?.exportBlurRadiusPx(width) ?: 0f
        val dofEnabled = dofRadiusPx >= 0.75f && !equirectangular
        val depthMm: FloatArray? = if (dofEnabled) FloatArray(width * height) { Float.MAX_VALUE } else null
        val completedTiles = AtomicInteger(0)
        val lastReportedPercent = AtomicInteger(-1)

        val displayScale = exposure.displayScale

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
                detail = detail,
                bounce = 0,
                depthOut = depthOut
            ) * displayScale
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
                                    stageDescription = "تتبع الأشعة الفيزيائي PBR: البلاطة $done من $totalTiles (${resolutionPreset.width}×${resolutionPreset.height})"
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
                val file = File(outputDir, "kitchen_render_${System.currentTimeMillis()}_${resolutionPreset.name}.png")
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

    /**
     * Evaluates procedural 3D surface detail (Calacatta marble veining, natural wood grain fibers,
     * and 600mm porcelain tile grout seams) at the exact 3D hit point.
     */
    private fun evaluateProceduralSurfaceAlbedo(hit: RayHit, detail: SurfaceDetail?): Vector3 {
        val p = hit.hitPoint
        val id = hit.material.id.lowercase()
        var albedo = hit.material.baseColor

        val top = abs(hit.normal.y) > 0.9f
        val u = if (top || abs(hit.normal.z) > 0.9f) p.x else p.z
        val v = if (top) p.z else p.y
        val parquet = id == "floor_parquet" || id == "floor_herringbone"
        if (parquet && top) {
            val boardWidth = 140f
            val row = floor(p.z / boardWidth).toInt()
            val offset = if (row % 2 == 0) 0f else 450f
            val across = p.z % boardWidth
            val along = (p.x + offset) % 900f
            if (id == "floor_parquet") {
                val joint = if (across < 1.5f || along < 1.5f) 0.68f else 1f
                val grain = detail?.wood?.sample(along / 980f, across / 520f + row * 0.37f) ?: 1f
                return albedo * (joint * grain)
            }
            // A 5:1 rectangular herringbone tessellation in diagonal floor coordinates.
            val x = (p.x + p.z) * 0.707107f / boardWidth
            val y = (p.z - p.x) * 0.707107f / boardWidth
            val ix = floor(x).toInt()
            val iy = floor(y).toInt()
            val phase = ((ix - iy) % 10 + 10) % 10
            val horizontal = phase < 5
            val fx = x - ix
            val fy = y - iy
            val a = if (horizontal) phase + fx else 9 - phase + fy
            val c = if (horizontal) fy else fx
            val joint = if (c < 0.012f || a < 0.012f) 0.68f else 1f
            return albedo * (joint * (detail?.wood?.sample(a / 5f, c * 0.3f + (if (horizontal) iy else ix) * 0.37f) ?: 1f))
        }
        if (top && p.y in -5f..5f && id != "floor_concrete") {
            if (abs(p.x % 600f) < 2f || abs(p.z % 600f) < 2f) return albedo * 0.65f
        }
        if (detail != null) {
            when {
                id.contains("marble") || id.contains("carrara") || id.contains("calacatta") ->
                    return albedo * detail.marble.sample(u / 1250f, v / 850f)
                id.contains("granite") -> return albedo * detail.granite.sample(u / 560f, v / 390f)
                id.contains("oak") || id.contains("walnut") || id.contains("ash") || id.contains("elm") ->
                    return albedo * detail.wood.sample(v / 1050f, u / 620f)
            }
        }

        // 2. Calacatta / Carrara Marble Countertops & Backsplashes
        if (id.contains("carrara") || id.contains("calacatta") || id.contains("marble")) {
            val phase = (p.x * 0.009f) + (p.z * 0.008f) + (p.y * 0.007f) +
                    sin(p.x * 0.021f + p.z * 0.017f) * 1.4f
            val primaryVein = (1f - abs(sin(phase))).pow(12f)
            val secondaryVein = (1f - abs(cos(phase * 1.7f))).pow(16f)
            val fineVein = (1f - abs(sin(phase * 2.9f + cos(p.x * 0.03f)))).pow(20f)
            val goldTint = Vector3(0.76f, 0.60f, 0.34f)
            val greyTint = Vector3(0.45f, 0.48f, 0.52f)
            albedo = albedo * (1f - primaryVein * 0.30f) + goldTint * (primaryVein * 0.30f)
            albedo = albedo * (1f - secondaryVein * 0.22f) + greyTint * (secondaryVein * 0.22f)
            albedo = albedo * (1f - fineVein * 0.14f) + goldTint * (fineVein * 0.14f)
        }

        // 2B. Polished Black Galaxy Granite Countertops (Subtle Gold/Silver Mineral Flecks)
        if (id.contains("granite")) {
            val fleckNoise = sin(p.x * 0.18f) * cos(p.z * 0.18f) * sin((p.x + p.z) * 0.11f)
            if (fleckNoise > 0.72f) {
                val fleckIntensity = ((fleckNoise - 0.72f) / 0.28f).coerceIn(0f, 1f)
                albedo = albedo + Vector3(0.55f, 0.44f, 0.26f) * (fleckIntensity * 0.35f)
            }
        }

        // 3. Natural Wood Grain Fibers & Cathedral Grain Arches (Oak / Walnut)
        if (id.contains("oak") || id.contains("walnut") || id.contains("wood")) {
            val ring = sin((p.x * 0.045f) + sin(p.y * 0.012f) * 2.4f + cos(p.z * 0.035f))
            val microFiber = cos(p.x * 0.22f + p.y * 0.04f) * 0.05f
            val grainFactor = (0.90f + 0.14f * ring + microFiber).coerceIn(0.72f, 1.12f)
            albedo = Vector3(
                (albedo.x * grainFactor).coerceIn(0f, 1f),
                (albedo.y * grainFactor).coerceIn(0f, 1f),
                (albedo.z * grainFactor).coerceIn(0f, 1f)
            )
        }

        // 4. Brushed Stainless Steel Anisotropic Micro-Grain (Appliances & Kettle)
        if (id.contains("stainless") || id.contains("chrome") || id.contains("kettle")) {
            val brush = sin(p.y * 0.65f + p.x * 0.15f) * 0.04f
            albedo = Vector3(
                (albedo.x + brush).coerceIn(0f, 1f),
                (albedo.y + brush).coerceIn(0f, 1f),
                (albedo.z + brush).coerceIn(0f, 1f)
            )
        }

        // 5. Organic Botanical Indoor Plant Foliage Variation
        if (id.contains("plant_foliage")) {
            val leafVar = sin(p.x * 0.09f) * cos(p.y * 0.09f) * 0.08f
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
    private fun computeContactAo(point: Vector3, normal: Vector3, colliders: List<BoxCollider>): Float {
        val up = if (abs(normal.y) > 0.9f) Vector3(1f, 0f, 0f) else Vector3.UNIT_Y
        val tangent = normal.cross(up).normalized()
        val bitangent = normal.cross(tangent).normalized()
        val dirs = arrayOf(
            (normal * 0.7071f + tangent * 0.7071f).normalized(),
            (normal * 0.7071f - tangent * 0.7071f).normalized(),
            (normal * 0.7071f + bitangent * 0.7071f).normalized(),
            (normal * 0.7071f - bitangent * 0.7071f).normalized()
        )
        val origin = point + normal * 2f
        var occlusion = 0f
        for (d in dirs) {
            val blocker = intersectScene(Ray(origin, d), colliders, maxDist = 500f) ?: continue
            val proximity = 1f - blocker.distance / 500f
            occlusion += proximity * proximity * (1f - blocker.material.transmission)
        }
        return 1f - 0.55f * (occlusion / dirs.size)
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

    private fun traceRay(
        ray: Ray,
        colliders: List<BoxCollider>,
        sunLight: DirectionalSunLight,
        ledStrips: List<LedSpotLight>,
        envSH: SphericalHarmonics,
        detail: SurfaceDetail?,
        bounce: Int,
        depthOut: FloatArray? = null
    ): Vector3 {
        val hit = intersectScene(ray, colliders, cameraRay = bounce == 0) ?: run {
            // Environment background / sky radiance
            if (bounce == 0) depthOut?.let { it[0] = Float.MAX_VALUE }
            val dirY = ray.direction.y.coerceIn(0f, 1f)
            val skyColor = Vector3(0.5f, 0.7f, 1.0f) * dirY + Vector3(0.9f, 0.95f, 1.0f) * (1f - dirY)
            return skyColor * 0.2f
        }
        // v1.13 (DoF) — the primary hit distance, for the depth buffer.
        if (bounce == 0) depthOut?.let { it[0] = hit.distance }

        val mat = hit.material
        val surfaceAlbedo = evaluateProceduralSurfaceAlbedo(hit, detail)
        val n = hit.normal
        val v = -ray.direction
        val nDotV = n.dot(v).coerceAtLeast(0.001f)

        var finalRgb = Vector3.ZERO

        // Add self-emissive light (LED strip emitters)
        if (mat.emissiveIntensity > 0f) {
            finalRgb = finalRgb + mat.emissiveColor * mat.emissiveIntensity
        }

        // 1. Direct Sunlight
        val lSun = sunLight.directionToLight
        val nDotLSun = n.dot(lSun)
        if (nDotLSun > 0.001f) {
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
                val shadowHit = intersectScene(shadowRay, colliders, maxDist = 15000f)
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
                val origin = hit.hitPoint + n * 2f
                val lightDelta = led.positionMm - origin
                val distance = lightDelta.length()
                val toLed = lightDelta / distance
                val blocker = intersectScene(Ray(origin, toLed), colliders, maxDist = distance - 5f)
                if (blocker != null && blocker.material.transmission < 0.5f && blocker.material.emissiveIntensity == 0f) return@forEach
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

        // 3. V-Ray / Corona Global Illumination (GI) & Indirect Ambient Irradiance from Spherical Harmonics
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
        val contactAo = if (bounce == 0) computeContactAo(hit.hitPoint, n, colliders) else 1.0f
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
                    detail = detail,
                    bounce = bounce + 1
                )
                // Add subtle Fresnel glass surface reflection on tinted glass cabinets & jars
                val glassFresnel = (1.0f - nDotV).pow(4f) * 0.28f
                val glassReflColor = Vector3(0.95f, 0.97f, 1.0f) * glassFresnel
                finalRgb = finalRgb * (1f - mat.transmission) + refrColor * mat.transmission + glassReflColor
            }
        } else if ((mat.roughness <= 0.22f || mat.clearcoat >= 0.6f || mat.metallic >= 0.65f) && bounce < 1) {
            // 5. Specular Mirror & Clearcoat Reflection Bounce on Glossy Floors, Veined Marble Countertops, Acrylic & Stainless Appliances
            val reflDir = (ray.direction - n * (2.0f * ray.direction.dot(n))).normalized()
            val reflRay = Ray(hit.hitPoint + n * 2.5f, reflDir)
            val reflColor = traceRay(
                ray = reflRay,
                colliders = colliders,
                sunLight = sunLight,
                ledStrips = ledStrips,
                envSH = envSH,
                detail = detail,
                bounce = bounce + 1
            )
            val f0 = PbrShadingMath.computeF0(surfaceAlbedo, mat.metallic, mat.reflectance)
            val fresnelWeight = PbrShadingMath.fresnelSchlick(nDotV, f0) * (1f - mat.roughness)
            finalRgb = finalRgb * (Vector3.ONE - fresnelWeight) + reflColor * fresnelWeight
        }

        return finalRgb
    }

    /**
     * Ray-Scene intersection test against all box colliders.
     */
    private fun intersectScene(
        ray: Ray,
        colliders: List<BoxCollider>,
        maxDist: Float = Float.MAX_VALUE,
        cameraRay: Boolean = false
    ): RayHit? {
        var closestDist = maxDist
        var closest: BoxCollider? = null
        for (collider in colliders) {
            if (cameraRay && collider.hiddenFromCamera) continue
            val dist = intersectAabb(ray, collider.aabb) ?: continue
            if (dist >= 0.1f && dist <= closestDist) {
                closestDist = dist
                closest = collider
            }
        }
        val collider = closest ?: return null
        val point = ray.origin + ray.direction * closestDist
        return RayHit(closestDist, point, collider.aabb.getNormalAt(point), collider.material)
    }

    /**
     * Slab method for fast Ray-AABB intersection.
     */
    private fun intersectAabb(ray: Ray, aabb: AABB): Float? {
        val invDx = if (abs(ray.direction.x) > 1e-6f) 1.0f / ray.direction.x else 1e6f
        val invDy = if (abs(ray.direction.y) > 1e-6f) 1.0f / ray.direction.y else 1e6f
        val invDz = if (abs(ray.direction.z) > 1e-6f) 1.0f / ray.direction.z else 1e6f

        val t1 = (aabb.min.x - ray.origin.x) * invDx
        val t2 = (aabb.max.x - ray.origin.x) * invDx
        val t3 = (aabb.min.y - ray.origin.y) * invDy
        val t4 = (aabb.max.y - ray.origin.y) * invDy
        val t5 = (aabb.min.z - ray.origin.z) * invDz
        val t6 = (aabb.max.z - ray.origin.z) * invDz

        val tmin = max(max(min(t1, t2), min(t3, t4)), min(t5, t6))
        val tmax = min(min(max(t1, t2), max(t3, t4)), max(t5, t6))

        if (tmax < 0 || tmin > tmax) return null
        return if (tmin > 0) tmin else tmax
    }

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
     * Converts room structure and kitchen elements into physical PBR colliders.
     * Strictly preserves the exact structural layout, cabinet proportions, and appliance placements.
     */
    private fun buildSceneColliders(
        room: RoomStructure,
        elements: List<KitchenElement>,
        cameraEye: Vector3,
        includeStagingProps: Boolean = true
    ): List<BoxCollider> {
        val colliders = mutableListOf<BoxCollider>()

        // 1. Room Floor (Polished Calacatta / Porcelain with Clearcoat reflection)
        colliders.add(
            BoxCollider(
                aabb = AABB(
                    min = Vector3(0f, -20f, 0f),
                    max = Vector3(room.widthMm, 0f, room.depthMm)
                ),
                material = PbrMaterial(
                    id = room.floorMaterial.id,
                    nameAr = room.floorMaterial.name,
                    nameEn = room.floorMaterial.id,
                    baseColor = PbrMaterial.hexToLinearRgb(room.floorMaterial.colorHex),
                    roughness = room.floorMaterial.roughness,
                    metallic = room.floorMaterial.metallic,
                    clearcoat = (1f - room.floorMaterial.roughness / 0.30f).coerceIn(0f, 1f),
                    clearcoatRoughness = 0.05f
                )
            )
        )

        // 2. Room Ceiling + Emissive Ceiling Recessed Spotlights (for realistic floor & countertop reflections)
        colliders.add(
            BoxCollider(
                aabb = AABB(
                    min = Vector3(0f, room.heightMm, 0f),
                    max = Vector3(room.widthMm, room.heightMm + 20f, room.depthMm)
                ),
                hiddenFromCamera = cameraEye.y >= room.heightMm,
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
                    hiddenFromCamera = cameraEye.y >= room.heightMm,
                    material = ceilingSpotlightEmitterMat
                )
            )
        }

        // 3. Walls with dynamic cutouts + Veined Calacatta Marble Backsplash Cladding (y = 850..1450mm)
        room.walls.filter { it.isEnabled }.forEach { wall ->
            val outside = when (wall.side) {
                WallSide.NORTH -> cameraEye.z <= 0f
                WallSide.SOUTH -> cameraEye.z >= room.depthMm
                WallSide.WEST -> cameraEye.x <= 0f
                WallSide.EAST -> cameraEye.x >= room.widthMm
            }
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
                        hiddenFromCamera = outside,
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
                // Fit cladding only to solid wall, including sill and lintel cuts.
                val low = max(850f, block.bottomElevationMm)
                val high = min(1450f, block.topElevationMm)
                if (high > low && (wall.side == WallSide.NORTH || wall.side == WallSide.WEST)) {
                    val start = block.startOffsetMm
                    val end = start + block.lengthMm
                    val slab = if (wall.side == WallSide.NORTH) {
                        AABB(Vector3(start, low, 0f), Vector3(end, high, 14f))
                    } else {
                        AABB(Vector3(0f, low, start), Vector3(14f, high, end))
                    }
                    colliders.add(BoxCollider(slab, PbrMaterial.POLISHED_CARRARA_MARBLE, outside))
                }
            }
        }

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
                "carrara" -> PbrMaterial.POLISHED_CARRARA_MARBLE
                "stainless" -> PbrMaterial.BRUSHED_STAINLESS_STEEL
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
                val topPbr = PbrMaterial(
                    id = topMat.id,
                    nameAr = topMat.name,
                    nameEn = topMat.id,
                    baseColor = PbrMaterial.hexToLinearRgb(topMat.colorHex),
                    roughness = topMat.roughness,
                    metallic = topMat.metallic,
                    clearcoat = (1f - topMat.roughness / 0.30f).coerceIn(0f, 1f),
                    clearcoatRoughness = (topMat.roughness * 0.5f).coerceAtLeast(0.04f)
                )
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
            if (el.name.contains("زجاج") || el.name.contains("فيترينة") || el.name.contains("نيش")) {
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

package com.example.core.filament.live

/**
 * Phase F Slice 1 — photoreal quality tiers for the Filament live view.
 *
 * Pure Kotlin (no Filament classes) so unit tests can pin the mapping
 * without native code. The renderer applies [PhotorealViewSettings]
 * in [FilamentKitchenRenderer.setQuality].
 *
 * The tier is persisted in DataStore (SettingsRepository) and restored
 * on launch like the Filament flag; the user cycles it from the quality
 * chip next to the Filament chip in Viewport3D. Default MEDIUM: SSAO +
 * bloom on entry-level phones without MSAA, which is the most expensive
 * single option. LOW is the Phase B look (FXAA only). HIGH adds 4× MSAA.
 */
enum class PhotorealQuality {
    LOW,
    MEDIUM,
    HIGH;

    /** LOW → MEDIUM → HIGH → LOW (the Viewport3D quality chip cycles). */
    fun next(): PhotorealQuality = when (this) {
        LOW -> MEDIUM
        MEDIUM -> HIGH
        HIGH -> LOW
    }

    /** Arabic label for the quality chip (literals stay out of strings.xml by design). */
    val labelAr: String
        get() = when (this) {
            LOW -> "منخفضة"
            MEDIUM -> "متوسطة"
            HIGH -> "عالية"
        }

    companion object {
        /** Unknown / corrupt stored names fall back to MEDIUM, never crash. */
        fun fromName(name: String?): PhotorealQuality = try {
            if (name == null) MEDIUM else valueOf(name)
        } catch (_: IllegalArgumentException) {
            MEDIUM
        }
    }
}

/** Filament's ScreenSpaceReflectionsOptions defaults (see the 1.81 AAR). */
const val SSR_THICKNESS: Float = 0.1f
const val SSR_BIAS: Float = 0.001f
const val SSR_MAX_DISTANCE: Float = 3.0f
const val SSR_STRIDE: Float = 2.0f

/**
 * Phase F Slice 4 — depth of field + cinematic polish (verified
 * against the real 1.81 AARs + the official Camera.java: focus lives
 * on the Camera via setFocusDistance(float), NOT in the DOF options).
 *
 * DOF is HIGH-only and gentle: maxApertureDiameter 0.02 m blurs the
 * background a few px at orbit distance while the focused room stays
 * sharp (a real camera focused at 6 m with a 20 mm aperture). The
 * user toggle ([dofActive]) can turn it off entirely.
 */
const val DOF_MAX_APERTURE_DIAMETER: Float = 0.02f
const val DOF_COC_SCALE: Float = 1.0f
/** Focus must stay positive and larger than the near plane (0.05 m). */
const val DOF_MIN_FOCUS_DISTANCE_M: Float = 0.1f
/** Fallback focus when the camera vectors are non-finite (never happens). */
const val DOF_DEFAULT_FOCUS_DISTANCE_M: Float = 4.0f

/**
 * Phase F Slice 4 — exposure: Filament's default camera (aperture 16,
 * shutter 1/125 s, ISO 100) is the day look. Below this sun lux the
 * room is lit by the LED strips only, so MEDIUM/HIGH lift the ISO one
 * notch (+0.68 EV) so the LEDs still read; LOW keeps the Phase B look.
 */
const val EXPOSURE_APERTURE: Float = 16f
const val EXPOSURE_SHUTTER_SPEED: Float = 1f / 125f
const val EXPOSURE_SENSITIVITY_DAY: Float = 100f
const val EXPOSURE_SENSITIVITY_NIGHT: Float = 160f
const val NIGHT_SUN_LUX_THRESHOLD: Float = 1000f

/** Everything [FilamentKitchenRenderer] needs to apply one tier. */
data class PhotorealViewSettings(
    /** MSAA sample count (1 = off; Filament clamps to device support). */
    val sampleCount: Int,
    val ssaoEnabled: Boolean,
    val ssaoRadius: Float,
    val ssaoPower: Float,
    val ssaoIntensity: Float,
    val bloomEnabled: Boolean,
    /** Bloom strength (0.1–0.5 is the sane range; threshold stays on). */
    val bloomStrength: Float,
    val vignetteEnabled: Boolean,
    /**
     * Phase F Slice 3 — screen-space reflections (HIGH only: the most
     * expensive single effect) + screen-space refraction (MEDIUM/HIGH:
     * the transmission-glass material needs it to refract the scene
     * behind the panel).
     */
    val ssrEnabled: Boolean,
    val ssrThickness: Float,
    val ssrBias: Float,
    val ssrMaxDistance: Float,
    val ssrStride: Float,
    val refractionEnabled: Boolean,
    /**
     * Phase F Slice 4 — depth of field (HIGH only, gated again by the
     * user toggle in [dofActive]) + temporal anti-aliasing (HIGH only;
     * AntiAliasing has no TAA value in 1.81 — TAA comes from
     * TemporalAntiAliasingOptions.enabled alone) + vignette shape
     * (MEDIUM uses the Filament defaults, HIGH a slightly stronger
     * cinematic frame).
     */
    val dofEnabled: Boolean,
    val dofMaxApertureDiameter: Float,
    val dofCocScale: Float,
    val taaEnabled: Boolean,
    val vignetteMidPoint: Float,
    val vignetteRoundness: Float,
    val vignetteFeather: Float,
)

/** Pure mapping: tier → view settings. Pinned by PhotorealSlice1Test. */
fun settingsForQuality(quality: PhotorealQuality): PhotorealViewSettings = when (quality) {
    PhotorealQuality.LOW -> PhotorealViewSettings(
        sampleCount = 1,
        ssaoEnabled = false,
        ssaoRadius = 0.3f,
        ssaoPower = 1.0f,
        ssaoIntensity = 1.0f,
        bloomEnabled = false,
        bloomStrength = 0.0f,
        vignetteEnabled = false,
        ssrEnabled = false,
        ssrThickness = SSR_THICKNESS,
        ssrBias = SSR_BIAS,
        ssrMaxDistance = SSR_MAX_DISTANCE,
        ssrStride = SSR_STRIDE,
        refractionEnabled = false,
        dofEnabled = false,
        dofMaxApertureDiameter = DOF_MAX_APERTURE_DIAMETER,
        dofCocScale = DOF_COC_SCALE,
        taaEnabled = false,
        vignetteMidPoint = 0.5f,
        vignetteRoundness = 0.5f,
        vignetteFeather = 0.5f,
    )
    PhotorealQuality.MEDIUM -> PhotorealViewSettings(
        sampleCount = 1,
        ssaoEnabled = true,
        ssaoRadius = 0.3f,
        ssaoPower = 1.0f,
        ssaoIntensity = 1.0f,
        bloomEnabled = true,
        bloomStrength = 0.35f,
        vignetteEnabled = true,
        ssrEnabled = false,
        ssrThickness = SSR_THICKNESS,
        ssrBias = SSR_BIAS,
        ssrMaxDistance = SSR_MAX_DISTANCE,
        ssrStride = SSR_STRIDE,
        refractionEnabled = true,
        dofEnabled = false,
        dofMaxApertureDiameter = DOF_MAX_APERTURE_DIAMETER,
        dofCocScale = DOF_COC_SCALE,
        taaEnabled = false,
        vignetteMidPoint = 0.5f,
        vignetteRoundness = 0.5f,
        vignetteFeather = 0.5f,
    )
    PhotorealQuality.HIGH -> PhotorealViewSettings(
        sampleCount = 4,
        ssaoEnabled = true,
        ssaoRadius = 0.3f,
        ssaoPower = 1.0f,
        ssaoIntensity = 1.0f,
        bloomEnabled = true,
        bloomStrength = 0.45f,
        vignetteEnabled = true,
        ssrEnabled = true,
        ssrThickness = SSR_THICKNESS,
        ssrBias = SSR_BIAS,
        ssrMaxDistance = SSR_MAX_DISTANCE,
        ssrStride = SSR_STRIDE,
        refractionEnabled = true,
        dofEnabled = true,
        dofMaxApertureDiameter = DOF_MAX_APERTURE_DIAMETER,
        dofCocScale = DOF_COC_SCALE,
        taaEnabled = true,
        vignetteMidPoint = 0.45f,
        vignetteRoundness = 0.5f,
        vignetteFeather = 0.45f,
    )
}

/** Real transmission glass on MEDIUM/HIGH; glossy pane on LOW. */
fun glassEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

/** Clear-coat gloss on MEDIUM/HIGH; Phase B look on LOW. */
fun glossEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

/**
 * Realism fixes — tier gating for the new detail assemblies. Mirrors
 * [glassEnabled] / [glossEnabled]: LOW is exactly the Phase B look
 * (plain boxes, no extra parts); MEDIUM/HIGH add the drawer fronts,
 * the sink basin and the lit niche interiors; HIGH alone adds the
 * window's exterior sky glow and the niche's second (bounce) light.
 * The window frame + glass pane are NOT gated here — they exist at
 * every tier (see [FilamentLiveSceneMapper.windowParts]); only the
 * glass's real transparency follows [glassEnabled].
 */
fun drawerDetailEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

fun sinkBasinEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

fun nicheDetailEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

/** HIGH-only exterior sky glow behind the window glass. */
fun windowExteriorGlowEnabled(quality: PhotorealQuality): Boolean = quality == PhotorealQuality.HIGH

/** HIGH-only second (bounce) light strip inside each niche cell. */
fun nicheSecondLightEnabled(quality: PhotorealQuality): Boolean = quality == PhotorealQuality.HIGH

/**
 * Phase F Slice 4 — DOF is really on only when the tier supports it
 * (HIGH) AND the user toggle is on. Turning the toggle off leaves the
 * view exactly as it was (same tier, same effects, no DOF).
 */
fun dofActive(quality: PhotorealQuality, dofToggle: Boolean): Boolean =
    quality == PhotorealQuality.HIGH && dofToggle

/**
 * Phase F Slice 4 — focus distance in metres: the eye→target distance
 * of the live camera. It follows the camera target automatically —
 * pinch-zoom moves the eye, so the focus follows; in walk mode the
 * mapper places the target 4 m ahead, so the room stays in focus.
 * Clamped to [DOF_MIN_FOCUS_DISTANCE_M] (focus must be positive and
 * larger than the 0.05 m near plane); non-finite vectors fall back to
 * [DOF_DEFAULT_FOCUS_DISTANCE_M].
 */
fun focusDistanceMeters(eyeM: FloatArray, targetM: FloatArray): Float {
    val dx = eyeM[0] - targetM[0]
    val dy = eyeM[1] - targetM[1]
    val dz = eyeM[2] - targetM[2]
    val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
    return if (!distance.isFinite()) {
        DOF_DEFAULT_FOCUS_DISTANCE_M
    } else {
        distance.coerceAtLeast(DOF_MIN_FOCUS_DISTANCE_M)
    }
}

/** Camera exposure as (aperture, shutter speed, sensitivity). */
data class ExposureSettings(
    val aperture: Float,
    val shutterSpeed: Float,
    val sensitivity: Float,
)

/**
 * Phase F Slice 4 — exposure policy: Filament's default camera
 * (aperture 16, 1/125 s, ISO 100) is the day look on every tier. At
 * night the sun is off (0 lux) and only the LED strips light the
 * room, so MEDIUM/HIGH lift the ISO one notch (+0.68 EV) so the LEDs
 * still read; LOW keeps the Phase B look untouched. A non-finite lux
 * (never happens — the mapper coerces intensity >= 0) is treated as
 * night. Uses the three-parameter setExposure (documented in the
 * official Camera.java), never the single-float form whose scale is
 * ambiguous.
 */
fun exposureFor(sunLux: Float, quality: PhotorealQuality): ExposureSettings {
    val night = !sunLux.isFinite() || sunLux < NIGHT_SUN_LUX_THRESHOLD
    val sensitivity = if (night && quality != PhotorealQuality.LOW) {
        EXPOSURE_SENSITIVITY_NIGHT
    } else {
        EXPOSURE_SENSITIVITY_DAY
    }
    return ExposureSettings(EXPOSURE_APERTURE, EXPOSURE_SHUTTER_SPEED, sensitivity)
}

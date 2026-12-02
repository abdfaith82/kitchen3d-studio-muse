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
    )
}

/**
 * Phase F Slice 3 — tier gating for real glass and the glossy
 * clear-coat. LOW is exactly the Phase B look (bright glossy glass
 * fronts, no clear-coat); MEDIUM/HIGH get the transmission-glass
 * material and clear-coated floor/countertop. Mirrors
 * GltfModelRegistry.detailedPartsEnabled — same tiers, same rule.
 */
fun glassEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

fun glossEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

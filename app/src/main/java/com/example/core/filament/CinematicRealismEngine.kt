package com.example.core.filament

import com.example.R
import kotlin.math.*

/**
 * Cinematic realism engine — the "photoreal / filmic" layer on top of the
 * existing PBR mood presets in [OffscreenRenderer4K].
 *
 * What it adds (all pure math, no Android dependency, so it cannot break
 * the build):
 *  - 8 times of day with physically plausible sun position, colour
 *    temperature (Kelvin), illuminance and LED balance.
 *  - 7 film looks (ACES filmic, teal & orange, golden hour, nordic…).
 *  - Real cinema lenses (24 / 35 / 50 / 85 / 135 mm) with the true
 *    full-frame field of view, instead of an arbitrary "zoom" number.
 *  - Depth of field (aperture + focus distance + a single-radius blur
 *    — no aperture-shaped bokeh) and film grain.
 *  - Cinema aspect ratios (16:9, 2.39:1 CinemaScope, 4:5, 1:1, 9:16).
 *
 * The engine maps every preset back to the values the app already knows
 * how to apply: [EnvironmentPreset], sun azimuth/elevation, the artificial
 * light intensity in the ViewModel, and [CinematicPostProcessConfig].
 */

/** Time of day / lighting mood for a cinematic render. */
enum class CinematicTimeOfDay(
    val titleAr: String,
    val titleRes: Int,
    val titleEn: String,
    val descriptionAr: String,
    val descriptionRes: Int,
    val sunAzimuth: Float,
    val sunElevation: Float,
    val sunKelvin: Float,
    val sunLux: Float,
    /** 0..1.5 — maps to the ViewModel artificialLightIntensity. */
    val ledIntensity: Float,
    val exposureEv: Float,
    val bloom: Float,
    val vignette: Float,
    val filmGrain: Float,
    val envPreset: EnvironmentPreset,
    val filmLook: FilmLook,
    val letterbox: Boolean
) {
    GOLDEN_HOUR(
        titleAr = "الساعة الذهبية 🌅",
        titleRes = R.string.cine_tod_golden,
        titleEn = "Golden Hour",
        descriptionAr = "شمس منخفضة دافئة 3200K مع توهج LED وظلال طويلة ناعمة — أفضل لقطة للعرض على العميل",
        descriptionRes = R.string.cine_tod_golden_desc,
        sunAzimuth = 148f, sunElevation = 18f, sunKelvin = 3200f, sunLux = 78000f,
        ledIntensity = 0.9f, exposureEv = -0.3f, bloom = 0.80f, vignette = 0.42f,
        filmGrain = 0.12f, envPreset = EnvironmentPreset.WARM_INTERIOR,
        filmLook = FilmLook.WARM_GOLDEN, letterbox = true
    ),
    BLUE_HOUR(
        titleAr = "الساعة الزرقاء 🌆",
        titleRes = R.string.cine_tod_blue,
        titleEn = "Blue Hour",
        descriptionAr = "سماء زرقاء باردة 7500K بعد الغروب مباشرة — الشمس تحت الأفق وإضاءتها خافتة، مع إضاءة داخلية دافئة تبرز من النوافذ",
        descriptionRes = R.string.cine_tod_blue_desc,
        // Phase B Slice 7 — label honesty: blue hour is AFTER sunset, so
        // the sun is below the horizon; the old 12000-lux "sun" contradicted
        // the NOAA model (0 lux at night). A faint 300-lux twilight fill remains.
        sunAzimuth = 200f, sunElevation = -4f, sunKelvin = 7500f, sunLux = 300f,
        ledIntensity = 1.3f, exposureEv = 0.3f, bloom = 0.95f, vignette = 0.50f,
        filmGrain = 0.15f, envPreset = EnvironmentPreset.LUXURY_NIGHT,
        filmLook = FilmLook.COOL_NORDIC, letterbox = true
    ),
    MIDDAY_SUN(
        titleAr = "شمس الظهيرة ☀️",
        titleRes = R.string.cine_tod_midday,
        titleEn = "Midday Sun",
        descriptionAr = "ضوء نهاري محايد 5600K بأعلى إضاءة — أوضح لقطة لمراجعة التفاصيل والخامات",
        descriptionRes = R.string.cine_tod_midday_desc,
        sunAzimuth = 135f, sunElevation = 62f, sunKelvin = 5600f, sunLux = 110000f,
        ledIntensity = 0.4f, exposureEv = 0.0f, bloom = 0.45f, vignette = 0.22f,
        filmGrain = 0.05f, envPreset = EnvironmentPreset.DAYLIGHT_WINDOW,
        filmLook = FilmLook.ACES_FILMIC, letterbox = false
    ),
    OVERCAST_SOFT(
        titleAr = "يوم غائم ناعم ☁️",
        titleRes = R.string.cine_tod_overcast,
        titleEn = "Soft Overcast",
        descriptionAr = "ضوء منتشر بلا ظلال قاسية 6500K — يظهر ألوان الخامات بأمانة تامة",
        descriptionRes = R.string.cine_tod_overcast_desc,
        sunAzimuth = 120f, sunElevation = 45f, sunKelvin = 6500f, sunLux = 45000f,
        ledIntensity = 0.7f, exposureEv = 0.2f, bloom = 0.50f, vignette = 0.25f,
        filmGrain = 0.06f, envPreset = EnvironmentPreset.STUDIO_NEUTRAL,
        filmLook = FilmLook.SOFT_PASTEL, letterbox = false
    ),
    SUNRISE(
        titleAr = "شروق الصباح 🌄",
        titleRes = R.string.cine_tod_sunrise,
        titleEn = "Sunrise",
        descriptionAr = "ضوء صباحي وردي-ذهبي 3800K بزاوية منخفضة من الشرق",
        descriptionRes = R.string.cine_tod_sunrise_desc,
        sunAzimuth = 95f, sunElevation = 12f, sunKelvin = 3800f, sunLux = 60000f,
        ledIntensity = 0.8f, exposureEv = -0.2f, bloom = 0.70f, vignette = 0.38f,
        filmGrain = 0.10f, envPreset = EnvironmentPreset.WARM_INTERIOR,
        filmLook = FilmLook.WARM_GOLDEN, letterbox = false
    ),
    NIGHT_LUXURY(
        titleAr = "فخامة ليلية ✨",
        titleRes = R.string.cine_tod_night,
        titleEn = "Luxury Night",
        descriptionAr = "ليل درامي 3000K بإضاءة مخفية قوية وانعكاسات رخام وزجاج مدخن — بلا شمس، الإضاءة من LED فقط",
        descriptionRes = R.string.cine_tod_night_desc,
        // Phase B Slice 7 — label honesty: true night, no sun at all
        // (NOAA/DaylightSimulation: 0 lux below the horizon). LEDs carry it.
        sunAzimuth = 160f, sunElevation = -8f, sunKelvin = 3000f, sunLux = 0f,
        ledIntensity = 1.5f, exposureEv = 0.5f, bloom = 1.0f, vignette = 0.55f,
        filmGrain = 0.18f, envPreset = EnvironmentPreset.LUXURY_NIGHT,
        filmLook = FilmLook.DRAMATIC_NOIR, letterbox = true
    ),
    STUDIO_PRODUCT(
        titleAr = "استوديو منتج 📸",
        titleRes = R.string.cine_tod_studio,
        titleEn = "Studio Product",
        descriptionAr = "إضاءة استوديو محايدة 5500K بلا ظلال ملونة — لقطة كتالوج نظيفة",
        descriptionRes = R.string.cine_tod_studio_desc,
        sunAzimuth = 90f, sunElevation = 50f, sunKelvin = 5500f, sunLux = 60000f,
        ledIntensity = 1.0f, exposureEv = 0.0f, bloom = 0.35f, vignette = 0.15f,
        filmGrain = 0.03f, envPreset = EnvironmentPreset.STUDIO_NEUTRAL,
        filmLook = FilmLook.ACES_FILMIC, letterbox = false
    ),
    CANDLELIT_DINNER(
        titleAr = "عشاء على الشموع 🕯️",
        titleRes = R.string.cine_tod_candle,
        titleEn = "Candlelit Dinner",
        descriptionAr = "دفء شمعي 2200K مع إضاءة خافتة وأجواء سينمائية حالمة — بلا شمس، الإضاءة من LED فقط",
        descriptionRes = R.string.cine_tod_candle_desc,
        // Phase B Slice 7 — label honesty: true night, no sun (0 lux).
        sunAzimuth = 180f, sunElevation = -12f, sunKelvin = 2200f, sunLux = 0f,
        ledIntensity = 1.2f, exposureEv = 0.7f, bloom = 0.90f, vignette = 0.60f,
        filmGrain = 0.20f, envPreset = EnvironmentPreset.LUXURY_NIGHT,
        filmLook = FilmLook.VINTAGE_FILM, letterbox = true
    )
}

/** Filmic colour grade applied on top of the render. */
enum class FilmLook(
    val titleAr: String,
    val titleRes: Int,
    val titleEn: String,
    val saturation: Float,
    val contrast: Float,
    val warmthShift: Float,
    val tealOrangeStrength: Float
) {
    ACES_FILMIC("سينمائي ACES", R.string.cine_look_aces, "ACES Filmic", 1.00f, 1.15f, 0.05f, 0.00f),
    TEAL_ORANGE("برتقالي-تركوازي 🎞️", R.string.cine_look_teal, "Teal & Orange", 1.08f, 1.22f, 0.08f, 0.85f),
    WARM_GOLDEN("ذهبي دافئ", R.string.cine_look_warm, "Warm Golden", 1.05f, 1.12f, 0.22f, 0.10f),
    COOL_NORDIC("شمالي بارد", R.string.cine_look_cool, "Cool Nordic", 0.95f, 1.08f, -0.18f, 0.35f),
    SOFT_PASTEL("باستيل ناعم", R.string.cine_look_pastel, "Soft Pastel", 0.90f, 0.95f, 0.05f, 0.00f),
    DRAMATIC_NOIR("درامي داكن", R.string.cine_look_noir, "Dramatic Noir", 0.85f, 1.35f, -0.05f, 0.15f),
    VINTAGE_FILM("فيلم قديم", R.string.cine_look_vintage, "Vintage Film", 0.92f, 1.05f, 0.15f, 0.00f)
}

/**
 * Real cinema lens. Field of view is the true full-frame value:
 * horizontal FOV = 2 * atan(sensorWidth / (2 * focal)), sensor = 36 mm.
 */
enum class CinematicLens(
    val focalMm: Float,
    val titleAr: String,
    val titleRes: Int,
    val titleEn: String,
    val useCaseAr: String,
    val useCaseRes: Int
) {
    FOCAL_24(24f, "عدسة 24mm واسعة", R.string.cine_lens_24, "24mm Wide", "لقطة معمارية واسعة تظهر الغرفة كاملة", R.string.cine_lens_24_use),
    FOCAL_35(35f, "عدسة 35mm", R.string.cine_lens_35, "35mm", "منظور طبيعي قريب من عين الإنسان", R.string.cine_lens_35_use),
    FOCAL_50(50f, "عدسة 50mm", R.string.cine_lens_50, "50mm", "العدسة القياسية — تفاصيل بلا تشويه", R.string.cine_lens_50_use),
    FOCAL_85(85f, "عدسة 85mm بورتريه", R.string.cine_lens_85, "85mm Portrait", "تركيز على الجزيرة والرخام — عزل الخلفية يأتي من فتحة العدسة لا من العدسة نفسها", R.string.cine_lens_85_use),
    FOCAL_135(135f, "عدسة 135mm مقرّبة", R.string.cine_lens_135, "135mm Tele", "تفاصيل دقيقة: مقابض، عروق رخام، إكسسوارات", R.string.cine_lens_135_use);

    /** True horizontal field of view in degrees (36 mm full-frame sensor). */
    val horizontalFovDeg: Float
        get() = Math.toDegrees(2.0 * atan(18.0 / focalMm.toDouble())).toFloat()

    /** True vertical field of view for a 16:9 frame (24 mm sensor height). */
    val verticalFovDeg: Float
        get() = Math.toDegrees(2.0 * atan(12.0 / focalMm.toDouble())).toFloat()

    /** Zoom factor that reproduces this lens from the app's 50 mm default view. */
    val zoomFactor: Float
        get() = (50f / focalMm).coerceIn(0.35f, 4.0f)
}

/** Cinema / social aspect ratios for the exported render. */
enum class RenderAspectRatio(
    val titleAr: String,
    val titleRes: Int,
    val label: String,
    val widthPart: Float,
    val heightPart: Float
) {
    WIDESCREEN_16_9("عريض 16:9", R.string.cine_aspect_169, "16:9", 16f, 9f),
    CINEMASCOPE_2_39_1("سينما سكوب 2.39:1 🎬", R.string.cine_aspect_239, "2.39:1", 2.39f, 1f),
    PORTRAIT_4_5("عمودي 4:5 إنستغرام", R.string.cine_aspect_45, "4:5", 4f, 5f),
    SQUARE_1_1("مربع 1:1", R.string.cine_aspect_11, "1:1", 1f, 1f),
    STORY_9_16("ستوري 9:16", R.string.cine_aspect_916, "9:16", 9f, 16f),
    PHOTO_3_2("صورة 3:2", R.string.cine_aspect_32, "3:2", 3f, 2f);

    val ratio: Float get() = widthPart / heightPart
    val isLetterboxed: Boolean get() = this == CINEMASCOPE_2_39_1
}

/**
 * Depth of field: aperture + focus distance + blur strength.
 *
 * Phase B Slice 6 — label honesty: the export blur is ONE separable box
 * blur at a single radius (see OffscreenRenderer4K.applyDepthOfField),
 * blended by depth. There is no aperture-shaped bokeh and no
 * circle-of-confusion discs, so nothing in this config is named
 * "bokeh" any more; [blurStrength] only scales that single-radius blur.
 */
data class DepthOfFieldConfig(
    val apertureFStop: Float = 5.6f,
    val focusDistanceMm: Float = 2400f,
    val blurStrength: Float = 0.5f
) {
    /** f/2.8 or faster = shallow, cinematic background separation. */
    val isShallow: Boolean get() = apertureFStop <= 2.8f

    /** Approximate background blur amount 0..1 for the preview overlay. */
    fun blurAmount(): Float {
        val aperturePart = ((8f - apertureFStop.coerceIn(1.4f, 16f)) / 6.6f).coerceIn(0f, 1f)
        val focusPart = (focusDistanceMm / 6000f).coerceIn(0f, 1f)
        return (aperturePart * 0.7f + focusPart * 0.3f).coerceIn(0f, 1f) * blurStrength.coerceIn(0f, 1f)
    }

    /**
     * v1.13 — blur radius (px) for the export depth-of-field pass. Aperture
     * only: f/8 and slower are truly sharp (radius 0), f/2.8 is ~9.5 px at
     * 4K. (blurAmount() mixes in the focus distance for the preview overlay
     * and must not drive the export, or f/8 would blur slightly.)
     */
    fun exportBlurRadiusPx(widthPx: Int): Float {
        val aperturePart = ((8f - apertureFStop.coerceIn(1.4f, 16f)) / 6.6f).coerceIn(0f, 1f)
        return (aperturePart * blurStrength.coerceIn(0f, 1f) * 24f * (widthPx / 3840f)).coerceIn(0f, 12f)
    }
}

/** One complete cinematic render setup — preset + fine tuning. */
data class CinematicRenderSettings(
    val timeOfDay: CinematicTimeOfDay = CinematicTimeOfDay.GOLDEN_HOUR,
    val filmLook: FilmLook = FilmLook.ACES_FILMIC,
    val lens: CinematicLens = CinematicLens.FOCAL_35,
    val aspect: RenderAspectRatio = RenderAspectRatio.WIDESCREEN_16_9,
    val depthOfField: DepthOfFieldConfig = DepthOfFieldConfig(),
    val exposureEv: Float = 0f,
    val bloom: Float = 0.65f,
    val vignette: Float = 0.35f,
    val filmGrain: Float = 0.10f,
    val letterbox: Boolean = false
) {
    /** Maps this setup onto the existing post-process config the renderer uses. */
    fun toPostProcessConfig(): CinematicPostProcessConfig = CinematicPostProcessConfig(
        bloomIntensity = bloom.coerceIn(0f, 1.5f),
        vignetteStrength = vignette.coerceIn(0f, 1f),
        warmthShift = filmLook.warmthShift,
        contrastBoost = filmLook.contrast,
        cinematicLetterbox = letterbox || aspect.isLetterboxed,
        includeCountertopStaging = true,
        filmGrain = filmGrain.coerceIn(0f, 0.3f),
        // v1.13 — DoF finally reaches the export (v1.12 dropped it here).
        depthOfField = depthOfField
    )

    fun summaryAr(resolve: ((Int, Array<out Any>) -> String)? = null): String {
        val dof = if (resolve != null) {
            val key = if (depthOfField.isShallow) R.string.cine_dof_shallow_fmt else R.string.cine_dof_deep_fmt
            resolve(key, arrayOf(depthOfField.apertureFStop.toString()))
        } else if (depthOfField.isShallow) "عمق ميدان ضحل f/${depthOfField.apertureFStop}" else "عمق ميدان عميق f/${depthOfField.apertureFStop}"
        return if (resolve != null) {
            "${resolve(timeOfDay.titleRes, emptyArray())} • ${resolve(filmLook.titleRes, emptyArray())} • ${resolve(lens.titleRes, emptyArray())} • ${aspect.label} • $dof"
        } else {
            "${timeOfDay.titleAr} • ${filmLook.titleAr} • ${lens.titleAr} • ${aspect.label} • $dof"
        }
    }

    companion object {
        fun fromTimeOfDay(time: CinematicTimeOfDay): CinematicRenderSettings =
            CinematicRenderSettings(
                timeOfDay = time,
                filmLook = time.filmLook,
                exposureEv = time.exposureEv,
                bloom = time.bloom,
                vignette = time.vignette,
                filmGrain = time.filmGrain,
                letterbox = time.letterbox
            )

        fun default(): CinematicRenderSettings = fromTimeOfDay(CinematicTimeOfDay.GOLDEN_HOUR)
    }
}

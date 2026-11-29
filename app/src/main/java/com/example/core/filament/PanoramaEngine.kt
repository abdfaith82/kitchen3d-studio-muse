package com.example.core.filament

import android.graphics.Bitmap
import com.example.core.math.Vector3
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * v1.17 — Chinese features, batch 3 (panorama + lighting + growth).
 *
 * Three pure, unit-testable pieces live here:
 *  1. [PanoramaEngine] — equirectangular ray directions for a 360° panorama
 *     render (same sun convention as [DirectionalSunLight.directionToLight]).
 *  2. [DaylightSimulation] — time-of-day → sun position/colour/intensity, so the
 *     render studio can offer a clock slider and named day scenarios instead
 *     of raw azimuth/elevation numbers.
 *  3. [FalseColorBrightnessMap] — a false-colour (pseudo-colour)
 *     relative-brightness map: the rendered bitmap's luminance is
 *     re-coloured blue → cyan → green → yellow → red, the way Kujiale's
 *     伪色图 shows light distribution at a glance. Slice 7: it measures
 *     post-tonemapping sRGB brightness, NOT physical lux — the UI calls
 *     it a relative brightness map and carries no lux numbers.
 */

/** Equirectangular (2:1) panorama directions. */
object PanoramaEngine {

    /** Ray direction for the pixel at normalized coordinates (u, v) in [0, 1]. */
    fun equirectDirection(u: Float, v: Float): Vector3 {
        val azimuthRad = (u.coerceIn(0f, 1f) * 2f * PI).toFloat()
        val polarRad = (v.coerceIn(0f, 1f) * PI).toFloat()
        val sinPolar = sin(polarRad)
        return Vector3(
            sinPolar * sin(azimuthRad),
            cos(polarRad),
            sinPolar * cos(azimuthRad)
        ).normalized()
    }

    /** Panorama render size: 2048 x 1024 (2:1 equirectangular). */
    const val PANORAMA_WIDTH = 2048
    const val PANORAMA_HEIGHT = 1024

    /** Eye-level camera position at the room centre, for the panorama render. */
    fun panoramaEye(roomWidthMm: Float, roomDepthMm: Float): Vector3 =
        Vector3(roomWidthMm * 0.5f, 1600f, roomDepthMm * 0.5f)
}

/**
 * Phase B Slice 5 — NOAA solar position (U.S. NOAA Solar Calculator
 * algorithm, after Meeus): latitude + longitude + date + local time
 * → true solar azimuth/elevation and sunrise/sunset. This replaces
 * the arbitrary daylight curves DaylightSimulation used before
 * (azimuth 70° + t*220°, elevation peak 64°, fixed dawn/dusk
 * 05:30/19:30, night as a fake 900-lux "sun"): the sun now rises,
 * sets and culminates where it really does for the room's location.
 *
 * Conventions: azimuth is clockwise from north (0° = north, 90° =
 * east, 180° = south, 270° = west) — the same convention the
 * exporter's [DirectionalSunLight.directionToLight] and the live
 * view already use, so NOAA azimuth plugs in directly. Elevation
 * is degrees above the horizon (negative at night) and includes
 * the NOAA atmospheric-refraction correction.
 *
 * Reference values (Amman, 31.95°N 35.93°E, UTC+3 — verified
 * against the NOAA algorithm in Python before this slice landed):
 * 2026-06-21 solar noon 12:37, sunrise 05:30, sunset 19:45,
 * noon elevation ≈ 81.5°; 2026-11-29 sunrise 07:16, sunset 17:32,
 * noon elevation ≈ 37.8°. Jordan stays on UTC+3 year-round since
 * 2022 (no DST) — that is why the default offset is +3.
 */
object SolarPosition {

    /** Amman, Jordan — the user's location; the default when no persisted location exists. */
    const val DEFAULT_LATITUDE_DEG = 31.95f

    /** Amman, Jordan — the user's location; the default when no persisted location exists. */
    const val DEFAULT_LONGITUDE_DEG = 35.93f

    /** Asia/Amman — UTC+3 year-round since 2022, no DST. */
    const val DEFAULT_TIMEZONE_OFFSET_HOURS = 3f

    /** Solar azimuth (clockwise from north) + elevation (above horizon, negative at night). */
    data class SunPosition(
        val azimuthDegrees: Float,
        val elevationDegrees: Float
    ) {
        /** True when the sun is above the horizon. */
        val isUp: Boolean get() = elevationDegrees > 0f
    }

    /** Sunrise / sunset / solar noon, in local hours (0..24). */
    data class SunTimes(
        val sunriseHour: Float,
        val sunsetHour: Float,
        val solarNoonHour: Float
    )

    private data class SolarEphemeris(
        val declinationDeg: Double,
        val equationOfTimeMinutes: Double,
        val solarNoonHour: Double,
        val sunriseHour: Double,
        val sunsetHour: Double
    )

    /** Sunrise / sunset / solar noon for [date] at the given location. */
    fun sunTimes(
        latitudeDeg: Float,
        longitudeDeg: Float,
        date: LocalDate,
        timeZoneOffsetHours: Float = DEFAULT_TIMEZONE_OFFSET_HOURS
    ): SunTimes {
        val eph = ephemeris(latitudeDeg.toDouble(), longitudeDeg.toDouble(), date, 12.0, timeZoneOffsetHours.toDouble())
        return SunTimes(
            sunriseHour = eph.sunriseHour.toFloat(),
            sunsetHour = eph.sunsetHour.toFloat(),
            solarNoonHour = eph.solarNoonHour.toFloat()
        )
    }

    /** Solar azimuth/elevation for [hourLocal] (0..24) on [date] at the given location. */
    fun sunPosition(
        latitudeDeg: Float,
        longitudeDeg: Float,
        date: LocalDate,
        hourLocal: Float,
        timeZoneOffsetHours: Float = DEFAULT_TIMEZONE_OFFSET_HOURS
    ): SunPosition {
        val latRad = Math.toRadians(latitudeDeg.toDouble())
        val eph = ephemeris(latitudeDeg.toDouble(), longitudeDeg.toDouble(), date, hourLocal.toDouble(), timeZoneOffsetHours.toDouble())
        val declRad = Math.toRadians(eph.declinationDeg)
        val hourAngleDeg = (hourLocal.toDouble() - eph.solarNoonHour) * 15.0
        val haRad = Math.toRadians(hourAngleDeg)
        val zenithArg = (sin(latRad) * sin(declRad) + cos(latRad) * cos(declRad) * cos(haRad))
            .coerceIn(-1.0, 1.0)
        val elevation = 90.0 - Math.toDegrees(acos(zenithArg))
        // NOAA atmospheric-refraction correction (degrees).
        val refraction = when {
            elevation > 85.0 -> 0.0
            elevation > 5.0 -> {
                val t = tan(Math.toRadians(elevation))
                (58.1 / t - 0.07 / (t * t * t) + 0.000086 / (t * t * t * t * t)) / 60.0
            }
            elevation > -0.575 ->
                (1735.0 + elevation * (-518.2 + elevation * (103.4 + elevation * (-12.79 + elevation * 0.711)))) / 3600.0
            else -> -20.772 / tan(Math.toRadians(elevation)) / 3600.0
        }
        // Azimuth clockwise from north (atan2 form — unambiguous at noon,
        // unlike the acos branch form, which flips near solar noon).
        val azimuth = (Math.toDegrees(
            atan2(
                sin(haRad),
                cos(haRad) * sin(latRad) - tan(declRad) * cos(latRad)
            )
        ) + 180.0) % 360.0
        return SunPosition(
            azimuthDegrees = azimuth.toFloat(),
            elevationDegrees = (elevation + refraction).toFloat()
        )
    }

    /** NOAA ephemeris: declination, equation of time, solar noon, sunrise, sunset. */
    private fun ephemeris(
        latitudeDeg: Double,
        longitudeDeg: Double,
        date: LocalDate,
        hourLocal: Double,
        timeZoneOffsetHours: Double
    ): SolarEphemeris {
        // Julian day (NOAA): Jan/Feb count as months 13/14 of the previous year.
        var y = date.year
        var m = date.monthValue
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = y / 100
        val b = 2 - a + a / 4
        val julianDay = (365.25 * (y + 4716)).toInt() + (30.6001 * (m + 1)).toInt() +
            date.dayOfMonth + b - 1524.5 + (hourLocal - timeZoneOffsetHours) / 24.0
        val julianCentury = (julianDay - 2451545.0) / 36525.0
        val geomMeanLongSun = (280.46646 + julianCentury * (36000.76983 + julianCentury * 0.0003032)) % 360.0
        val geomMeanAnomSun = 357.52911 + julianCentury * (35999.05029 - 0.0001537 * julianCentury)
        val eccentEarthOrbit = 0.016708634 - julianCentury * (0.000042037 + 0.0000001267 * julianCentury)
        val sunEqOfCtr = sin(Math.toRadians(geomMeanAnomSun)) * (1.914602 - julianCentury * (0.004817 + 0.000014 * julianCentury)) +
            sin(Math.toRadians(2 * geomMeanAnomSun)) * (0.019993 - 0.000101 * julianCentury) +
            sin(Math.toRadians(3 * geomMeanAnomSun)) * 0.000289
        val sunTrueLong = geomMeanLongSun + sunEqOfCtr
        val sunAppLong = sunTrueLong - 0.00569 - 0.00478 * sin(Math.toRadians(125.04 - 1934.136 * julianCentury))
        val meanObliqEcliptic = 23.0 + (26.0 + (21.448 - julianCentury * (46.815 + julianCentury * (0.00059 - julianCentury * 0.001813))) / 60.0) / 60.0
        val obliqCorr = meanObliqEcliptic + 0.00256 * cos(Math.toRadians(125.04 - 1934.136 * julianCentury))
        val sunDeclin = Math.toDegrees(asin(sin(Math.toRadians(obliqCorr)) * sin(Math.toRadians(sunAppLong))))
        val varY = tan(Math.toRadians(obliqCorr / 2.0)).let { it * it }
        val eqOfTime = 4.0 * Math.toDegrees(
            varY * sin(2.0 * Math.toRadians(geomMeanLongSun)) -
                2.0 * eccentEarthOrbit * sin(Math.toRadians(geomMeanAnomSun)) +
                4.0 * eccentEarthOrbit * varY * sin(Math.toRadians(geomMeanAnomSun)) * cos(2.0 * Math.toRadians(geomMeanLongSun)) -
                0.5 * varY * varY * sin(4.0 * Math.toRadians(geomMeanLongSun)) -
                1.25 * eccentEarthOrbit * eccentEarthOrbit * sin(2.0 * Math.toRadians(geomMeanAnomSun))
        )
        val latRad = Math.toRadians(latitudeDeg)
        val declRad = Math.toRadians(sunDeclin)
        val hourAngleSunrise = Math.toDegrees(
            acos(
                (cos(Math.toRadians(90.833)) / (cos(latRad) * cos(declRad)) - tan(latRad) * tan(declRad))
                    .coerceIn(-1.0, 1.0)
            )
        )
        val solarNoon = (720.0 - 4.0 * longitudeDeg - eqOfTime + timeZoneOffsetHours * 60.0) / 1440.0
        val sunrise = solarNoon - hourAngleSunrise * 4.0 / 1440.0
        val sunset = solarNoon + hourAngleSunrise * 4.0 / 1440.0
        return SolarEphemeris(
            declinationDeg = sunDeclin,
            equationOfTimeMinutes = eqOfTime,
            solarNoonHour = solarNoon * 24.0,
            sunriseHour = sunrise * 24.0,
            sunsetHour = sunset * 24.0
        )
    }
}

/** Time-of-day sun model: an hour of the day maps to a full sun setup. */
object DaylightSimulation {

    data class DaylightSettings(
        val azimuthDegrees: Float,
        val elevationDegrees: Float,
        val colorTemperatureKelvin: Float,
        val illuminanceLux: Float,
        val ledOn: Boolean,
        val labelAr: String,
        /** Real sunrise/sunset for the day, in local hours — shown next to the slider. */
        val sunriseHour: Float,
        val sunsetHour: Float
    )

    /** Named day scenarios shown as chips (hour in 24h clock). */
    val SCENARIOS: List<Pair<String, Float>> = listOf(
        "فجر" to 6.0f,
        "ظهر" to 12.0f,
        "غروب" to 17.5f,
        "ليل" to 21.0f
    )

    /**
     * Sun setup for [hour] (0..24) at the default location (Amman,
     * Jordan) today. Prefer the dated overload in tests and in UI
     * that knows the persisted location — this one is date-dependent
     * by design (the sun genuinely differs by date).
     */
    fun sunForHour(hour: Float): DaylightSettings =
        sunForHour(
            hour,
            SolarPosition.DEFAULT_LATITUDE_DEG,
            SolarPosition.DEFAULT_LONGITUDE_DEG,
            LocalDate.now(),
            SolarPosition.DEFAULT_TIMEZONE_OFFSET_HOURS
        )

    /**
     * Sun setup for [hour] (0..24) on [date] at the given location
     * (NOAA solar model). At night the sun is OFF — illuminance 0,
     * no directional light, no night shadows — and only the LEDs
     * remain (ledOn). LED on/off follows the real sunrise/sunset,
     * not fixed hours. Daytime lux scales with sin(elevation)
     * (≈100,000 lux at a high summer sun); colour temperature runs
     * golden (2800K) at a low sun to 6500K at noon.
     */
    fun sunForHour(
        hour: Float,
        latitudeDeg: Float,
        longitudeDeg: Float,
        date: LocalDate,
        timeZoneOffsetHours: Float = SolarPosition.DEFAULT_TIMEZONE_OFFSET_HOURS
    ): DaylightSettings {
        val h = hour.coerceIn(0f, 24f)
        val times = SolarPosition.sunTimes(latitudeDeg, longitudeDeg, date, timeZoneOffsetHours)
        val pos = SolarPosition.sunPosition(latitudeDeg, longitudeDeg, date, h, timeZoneOffsetHours)
        val sinEl = sin(Math.toRadians(pos.elevationDegrees.toDouble())).toFloat()
        val isNight = !pos.isUp
        val lux = if (isNight) 0f else (100_000f * sinEl).coerceIn(0f, 100_000f)
        val kelvin = if (isNight) 2700f else 2800f + sinEl * 3700f
        val label = when {
            h >= times.sunriseHour - 2f && h <= times.sunriseHour + 1.5f -> "فجر"
            h >= times.sunsetHour - 1.5f && h <= times.sunsetHour + 1f -> "غروب"
            isNight -> "ليل"
            h < 11f -> "صباح"
            h < 14f -> "ظهر"
            h < 16.5f -> "عصر"
            else -> "غروب"
        }
        return DaylightSettings(
            azimuthDegrees = pos.azimuthDegrees,
            elevationDegrees = pos.elevationDegrees,
            colorTemperatureKelvin = kelvin,
            illuminanceLux = lux,
            ledOn = isNight,
            labelAr = label,
            sunriseHour = times.sunriseHour,
            sunsetHour = times.sunsetHour
        )
    }

    /** "06:30"-style label for the slider. */
    fun hourLabel(hour: Float): String {
        val totalMinutes = (hour.coerceIn(0f, 24f) * 60f).toInt()
        val hh = (totalMinutes / 60) % 24
        val mm = totalMinutes % 60
        return "%02d:%02d".format(hh, mm)
    }
}

/** False-colour relative-brightness map: luminance → blue/cyan/green/yellow/red.
 * Slice 7 — the honest (qualified) option, not an HDR rebuild: the HDR
 * buffer's linear values are NOT calibrated to physical lux, so a lux
 * scale on the legend would invent numbers. The map stays a relative
 * distribution view and the UI never calls it lux. */
object FalseColorBrightnessMap {

    // Ramp stops: (t, r, g, b) — t in 0..1.
    private val STOPS = listOf(
        Quad(0.00f, 0, 0, 139), // dark blue — dimmest
        Quad(0.25f, 0, 191, 255), // cyan
        Quad(0.50f, 0, 200, 0), // green
        Quad(0.75f, 255, 215, 0), // yellow
        Quad(1.00f, 255, 0, 0) // red — brightest
    )

    private data class Quad(val t: Float, val r: Int, val g: Int, val b: Int)

    /** ARGB colour for a normalized luminance [t] in [0, 1]. Pure — unit-testable. */
    fun colorForLuminance(t: Float): Int {
        val x = t.coerceIn(0f, 1f)
        val hi = STOPS.indexOfFirst { it.t >= x }.coerceAtLeast(1)
        val lo = STOPS[hi - 1]
        val up = STOPS[hi]
        val f = if (up.t == lo.t) 0f else (x - lo.t) / (up.t - lo.t)
        val r = (lo.r + (up.r - lo.r) * f).toInt().coerceIn(0, 255)
        val g = (lo.g + (up.g - lo.g) * f).toInt().coerceIn(0, 255)
        val b = (lo.b + (up.b - lo.b) * f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Re-colours [source] by luminance. The source is first scaled down to
     * [maxWidth] — the map is about light distribution, not detail, and a
     * 4K bitmap would take seconds to recolour on a phone.
     */
    fun applyToBitmap(source: Bitmap, maxWidth: Int = 960): Bitmap {
        val scale = if (source.width > maxWidth) maxWidth.toFloat() / source.width else 1f
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val luminance = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            pixels[i] = colorForLuminance(luminance)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()
        return out
    }
}

package com.example

import com.example.core.filament.DaylightSimulation
import com.example.core.filament.FalseColorBrightnessMap
import com.example.core.filament.PanoramaEngine
import com.example.core.filament.SolarPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs

class PanoramaEngineTest {

    // Phase B Slice 5 — the sun is date-dependent now (NOAA), so every
    // daylight assertion pins its date. Amman (31.95°N 35.93°E, UTC+3):
    // 2026-06-21 sunrise 05:30 / sunset 19:45 / solar noon 12:37,
    // 2026-11-29 sunrise 07:16 / sunset 17:32 / solar noon 12:24.
    private val summerSolstice = LocalDate.of(2026, 6, 21)
    private val lateNovember = LocalDate.of(2026, 11, 29)
    private val winterSolstice = LocalDate.of(2026, 12, 21)
    private val ammanLat = SolarPosition.DEFAULT_LATITUDE_DEG
    private val ammanLon = SolarPosition.DEFAULT_LONGITUDE_DEG
    private val ammanTz = SolarPosition.DEFAULT_TIMEZONE_OFFSET_HOURS

    private fun sunForHour(hour: Float, date: LocalDate) =
        DaylightSimulation.sunForHour(hour, ammanLat, ammanLon, date, ammanTz)

    private fun assertDir(u: Float, v: Float, x: Float, y: Float, z: Float) {
        val d = PanoramaEngine.equirectDirection(u, v)
        assertEquals(x, d.x, 0.01f)
        assertEquals(y, d.y, 0.01f)
        assertEquals(z, d.z, 0.01f)
        val len = kotlin.math.sqrt(d.x * d.x + d.y * d.y + d.z * d.z)
        assertEquals(1f, len, 0.01f)
    }

    @Test
    fun `equirect horizon points around the compass`() {
        assertDir(0.00f, 0.5f, 0f, 0f, 1f) // azimuth 0 -> +Z
        assertDir(0.25f, 0.5f, 1f, 0f, 0f) // azimuth 90 -> +X
        assertDir(0.50f, 0.5f, 0f, 0f, -1f) // azimuth 180 -> -Z
        assertDir(0.75f, 0.5f, -1f, 0f, 0f) // azimuth 270 -> -X
    }

    @Test
    fun `equirect poles are straight up and down`() {
        assertDir(0.3f, 0.0f, 0f, 1f, 0f)
        assertDir(0.7f, 1.0f, 0f, -1f, 0f)
    }

    @Test
    fun `noon sun is high white and bright with LED off`() {
        // Solar noon in Amman on the solstice is 12:37, so 12:36 is noon.
        val noon = sunForHour(12.6f, summerSolstice)
        assertTrue(noon.elevationDegrees > 55f)
        assertTrue(noon.colorTemperatureKelvin > 6000f)
        assertTrue(noon.illuminanceLux > 80_000f)
        assertTrue(!noon.ledOn)
        assertEquals("ظهر", noon.labelAr)
        assertTrue(abs(noon.azimuthDegrees - 180f) < 12f)
    }

    @Test
    fun `dawn sun is low and golden with LED on`() {
        // 06:00 in late November is 76 minutes before sunrise (07:16).
        val dawn = sunForHour(6f, lateNovember)
        assertTrue(dawn.elevationDegrees < 15f)
        assertTrue(dawn.colorTemperatureKelvin < 3500f)
        assertTrue(dawn.ledOn)
        assertEquals("فجر", dawn.labelAr)
    }

    @Test
    fun `night sun is off and LED on`() {
        val night = sunForHour(21f, lateNovember)
        // Phase B Slice 5 — the night "sun" is gone: 0 lux, no
        // directional light, no night shadows; only the LEDs remain.
        assertEquals(0f, night.illuminanceLux, 0.01f)
        assertTrue(night.elevationDegrees < 0f)
        assertTrue(night.ledOn)
        assertEquals("ليل", night.labelAr)
    }

    @Test
    fun `sunset is in the west`() {
        // 19:30 on the solstice is 15 minutes before sunset (19:45).
        val sunset = sunForHour(19.5f, summerSolstice)
        assertTrue(sunset.azimuthDegrees > 240f)
        assertEquals("غروب", sunset.labelAr)
    }

    // -- Phase B Slice 5: NOAA solar model --------------------------------------

    @Test
    fun `solar noon elevation matches the solstices`() {
        // 90 - |lat - declination|: summer 90 - |31.95 - 23.44| = 81.5°,
        // winter 90 - |31.95 + 23.44| = 34.6°.
        val summerNoon = SolarPosition.sunPosition(ammanLat, ammanLon, summerSolstice, 12.6f, ammanTz)
        assertEquals(81.5f, summerNoon.elevationDegrees, 1.5f)
        assertEquals(177f, summerNoon.azimuthDegrees, 3f)
        val winterNoon = SolarPosition.sunPosition(ammanLat, ammanLon, winterSolstice, 12.6f, ammanTz)
        assertEquals(34.6f, winterNoon.elevationDegrees, 1.5f)
        assertEquals(180f, winterNoon.azimuthDegrees, 3f)
    }

    @Test
    fun `sunrise and sunset match known Amman times`() {
        val summer = SolarPosition.sunTimes(ammanLat, ammanLon, summerSolstice, ammanTz)
        assertEquals(5.5f, summer.sunriseHour, 0.2f) // 05:30
        assertEquals(19.75f, summer.sunsetHour, 0.2f) // 19:45
        assertEquals(12.62f, summer.solarNoonHour, 0.2f) // 12:37
        val autumn = SolarPosition.sunTimes(ammanLat, ammanLon, lateNovember, ammanTz)
        assertEquals(7.27f, autumn.sunriseHour, 0.2f) // 07:16
        assertEquals(17.53f, autumn.sunsetHour, 0.2f) // 17:32
    }

    @Test
    fun `LED follows the real sunrise not a fixed hour`() {
        // Late November sunrise is 07:16: the LED is on at 07:00 and
        // off at 07:30. (The old code switched at a fixed 07:30/17:30.)
        assertTrue(sunForHour(7f, lateNovember).ledOn)
        assertTrue(!sunForHour(7.5f, lateNovember).ledOn)
        // Late November sunset is 17:32: the LED is still off at 17:00
        // and on at 18:00. (The old code switched at a fixed 07:30/17:30.)
        assertTrue(!sunForHour(17f, lateNovember).ledOn)
        assertTrue(sunForHour(18f, lateNovember).ledOn)
        assertTrue(!sunForHour(17f, summerSolstice).ledOn)
    }

    @Test
    fun `daylight settings carry the real sunrise and sunset`() {
        val noon = sunForHour(12f, summerSolstice)
        assertEquals(5.5f, noon.sunriseHour, 0.2f)
        assertEquals(19.75f, noon.sunsetHour, 0.2f)
    }

    @Test
    fun `morning sun is in the east in summer`() {
        val morning = SolarPosition.sunPosition(ammanLat, ammanLon, summerSolstice, 6f, ammanTz)
        assertTrue(morning.elevationDegrees > 0f)
        assertTrue(morning.azimuthDegrees > 50f && morning.azimuthDegrees < 80f)
    }

    @Test
    fun `hour label formats HH MM`() {
        assertEquals("06:30", DaylightSimulation.hourLabel(6.5f))
        assertEquals("12:00", DaylightSimulation.hourLabel(12f))
        assertEquals("21:00", DaylightSimulation.hourLabel(21f))
    }

    @Test
    fun `false colour ramp endpoints`() {
        assertEquals(0xFF00008B.toInt(), FalseColorBrightnessMap.colorForLuminance(0f))
        assertEquals(0xFFFF0000.toInt(), FalseColorBrightnessMap.colorForLuminance(1f))
        assertEquals(0xFF00C800.toInt(), FalseColorBrightnessMap.colorForLuminance(0.5f))
    }

    @Test
    fun `false colour ramp is opaque and monotonic in red at the bright end`() {
        val mid = FalseColorBrightnessMap.colorForLuminance(0.75f)
        assertEquals(0xFF, (mid shr 24) and 0xFF)
        assertEquals(255, (mid shr 16) and 0xFF) // yellow: full red
        val bright = FalseColorBrightnessMap.colorForLuminance(0.9f)
        assertTrue(((bright shr 8) and 0xFF) < 215) // red takes over, green falls
    }
}

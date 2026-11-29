package com.example

import com.example.core.filament.DirectionalSunLight
import com.example.core.filament.LedSpotLight
import com.example.core.filament.OffscreenRenderer4K
import com.example.core.filament.PanoramaEngine
import com.example.core.filament.RenderResult
import com.example.core.math.Vector3
import com.example.domain.model.RoomLayoutShape
import com.example.domain.model.RoomStructure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase B Slice 6 — panorama night check (Slice 5's recommendation).
 *
 * The panorama render shares the dialog's sun/LED/exposure, and its CPU
 * path already has a ceiling collider — but nobody had verified a night
 * panorama end to end. This renders the same empty room as a small
 * equirectangular image at night (0-lux sun, LED-only) and at noon and
 * compares pixel statistics:
 *
 *  - night is NOT pitch black (LED + ambient + emissive ceiling spots
 *    reach the panorama path) and is dimmer than day (no sun patch);
 *  - the window region is dark at night — before the Slice 6 sky fix
 *    it showed the same daylight-blue sky as noon (the miss colour was
 *    a constant 0.2 regardless of the sun);
 *  - the ceiling (top rows, looking straight up) is visible, not black;
 *  - the LED strips actually light the floor (floor band brighter with
 *    LEDs than without).
 *
 * The night ambient is still the constant environment SH (Slice 5's
 * documented IBL night-dimming gap, no phone-pass verdict yet) — this
 * test pins the current behaviour, it does not bless it as correct.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Slice6NightPanoramaTest {

    private val room = RoomStructure(
        widthMm = 4200f,
        depthMm = 3600f,
        heightMm = 2700f,
        layoutShape = RoomLayoutShape.RECTANGULAR
    )

    // Two LED spots low in the room (900 mm up, pointing down) so their
    // 1400 mm range reaches the floor below them — a stand-in for the
    // under-cabinet/ceiling LEDs the dialog passes in production.
    private val nightLeds = listOf(
        LedSpotLight(id = "test_led_1", positionMm = Vector3(2100f, 900f, 1800f)),
        LedSpotLight(id = "test_led_2", positionMm = Vector3(1500f, 900f, 1500f))
    )

    private fun renderPanorama(
        sunLux: Float,
        leds: List<LedSpotLight>,
        sunAzimuthDeg: Float = 45f
    ) = runBlocking {
        OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = emptyList(),
            cameraEye = PanoramaEngine.panoramaEye(room.widthMm, room.depthMm),
            cameraTarget = Vector3(room.widthMm * 0.5f, room.heightMm * 0.34f, room.depthMm * 0.5f),
            sunLight = DirectionalSunLight(
                azimuthDegrees = sunAzimuthDeg,
                illuminanceLux = sunLux
            ),
            ledStrips = leds,
            enableAntiAliasing = false,
            equirectangular = true,
            width = 256,
            height = 128
        )
    }

    private fun meanLuminance(
        pixels: IntArray,
        width: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int
    ): Double {
        var sum = 0.0
        var count = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val px = pixels[y * width + x]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                sum += (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
                count++
            }
        }
        return sum / count
    }

    private fun pixelsOf(result: RenderResult): IntArray {
        val pixels = IntArray(result.bitmap.width * result.bitmap.height)
        result.bitmap.getPixels(pixels, 0, result.bitmap.width, 0, 0, result.bitmap.width, result.bitmap.height)
        return pixels
    }

    @Test
    fun `night panorama is lit by LED and ambient, not pitch black, and dimmer than day`() {
        // The day reference uses a NORTH sun (azimuth 0°): the default
        // 45° sun sits in the south, so its rays cannot enter through
        // the north window and a default-azimuth day interior is
        // ambient-only — dimmer than the LED night, which would flip
        // this comparison backwards. A north sun lights the north wall
        // and throws a real sun patch through the window.
        val night = pixelsOf(renderPanorama(sunLux = 0f, leds = nightLeds))
        val day = pixelsOf(renderPanorama(sunLux = 45000f, leds = emptyList(), sunAzimuthDeg = 0f))
        val nightMean = meanLuminance(night, 256, 0, 256, 0, 128)
        val dayMean = meanLuminance(day, 256, 0, 256, 0, 128)
        assertTrue("night panorama is pitch black (mean $nightMean)", nightMean > 0.005)
        assertTrue(
            "night panorama is not dimmer than day (night $nightMean, day $dayMean)",
            nightMean < dayMean
        )
    }

    @Test
    fun `night sky through the window is dark, not daylight blue`() {
        // The north window sits at u 0.45..0.55, v 0.41..0.60 from the
        // room-centre eye. Before the Slice 6 sky fix this region was
        // as bright at night as at noon (constant 0.2 sky).
        val night = pixelsOf(renderPanorama(sunLux = 0f, leds = nightLeds))
        val day = pixelsOf(renderPanorama(sunLux = 45000f, leds = emptyList()))
        val nightWindow = meanLuminance(night, 256, 113, 143, 51, 77)
        val dayWindow = meanLuminance(day, 256, 113, 143, 51, 77)
        assertTrue(
            "window region is as bright at night as at noon (night $nightWindow, day $dayWindow)",
            nightWindow < dayWindow * 0.7
        )
    }

    @Test
    fun `night panorama ceiling is visible when looking straight up`() {
        // Top rows (v 0..0.06) look steeply up at the ceiling slab.
        val night = pixelsOf(renderPanorama(sunLux = 0f, leds = nightLeds))
        val ceilingMean = meanLuminance(night, 256, 0, 256, 0, 8)
        assertTrue("night ceiling is black (mean $ceilingMean)", ceilingMean > 0.003)
    }

    @Test
    fun `LED strips light the panorama floor`() {
        // Floor band v 0.90..1.00 looks down at the floor around the eye.
        val withLed = pixelsOf(renderPanorama(sunLux = 0f, leds = nightLeds))
        val withoutLed = pixelsOf(renderPanorama(sunLux = 0f, leds = emptyList()))
        val ledMean = meanLuminance(withLed, 256, 0, 256, 115, 128)
        val darkMean = meanLuminance(withoutLed, 256, 0, 256, 115, 128)
        assertTrue(
            "LEDs do not reach the panorama floor (with $ledMean, without $darkMean)",
            ledMean > darkMean * 1.05
        )
    }
}

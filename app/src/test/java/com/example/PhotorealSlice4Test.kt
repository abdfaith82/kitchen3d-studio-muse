package com.example

import com.example.core.camera.CameraMode
import com.example.core.filament.live.DOF_COC_SCALE
import com.example.core.filament.live.DOF_MAX_APERTURE_DIAMETER
import com.example.core.filament.live.EXPOSURE_APERTURE
import com.example.core.filament.live.EXPOSURE_SENSITIVITY_DAY
import com.example.core.filament.live.EXPOSURE_SENSITIVITY_NIGHT
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.PhotorealQuality
import com.example.core.filament.live.dofActive
import com.example.core.filament.live.exposureFor
import com.example.core.filament.live.focusDistanceMeters
import com.example.core.filament.live.settingsForQuality
import com.example.core.math.Vector3
import com.example.domain.model.RoomStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase F Slice 4 — depth of field + cinematic polish, JVM-side checks.
 *
 * These run without native code: they pin the tier → DOF/TAA mapping,
 * the DOF toggle gating, the focus-distance math (eye→target, follows
 * the camera — never a fixed point), the walk-mode 4 m focus, the
 * exposure policy (Filament defaults at day, one ISO notch at night
 * on MEDIUM/HIGH, LOW untouched) and the vignette shape per tier.
 * The real proof (DOF actually blurring, TAA actually smoothing, the
 * night lift actually reading) is the phone pass — these tests only
 * guard the parts that can be checked without a GPU.
 */
class PhotorealSlice4Test {

    private fun orbitCamera(zoom: Float) =
        FilamentLiveSceneMapper.buildCamera(
            room = RoomStructure(), // 4200 x 3600, height 2700
            cameraMode = CameraMode.ORBIT,
            yawDeg = 35f,
            pitchDeg = 30f,
            zoom = zoom,
            panXMm = 0f,
            panYMm = 0f,
            walkPositionMm = Vector3(2500f, 1600f, 2500f),
            walkLookYawDeg = 0f,
            walkLookPitchDeg = 0f,
            isTweening = false,
        )

    private fun walkCamera() =
        FilamentLiveSceneMapper.buildCamera(
            room = RoomStructure(),
            cameraMode = CameraMode.FIRST_PERSON_WALK,
            yawDeg = 35f,
            pitchDeg = 30f,
            zoom = 1.0f,
            panXMm = 0f,
            panYMm = 0f,
            walkPositionMm = Vector3(2100f, 1600f, 1800f),
            walkLookYawDeg = 180f,
            walkLookPitchDeg = 0f,
            isTweening = false,
        )

    // -- DOF / TAA mapping ------------------------------------------------------

    @Test
    fun `LOW disables DOF and TAA`() {
        val s = settingsForQuality(PhotorealQuality.LOW)
        assertFalse(s.dofEnabled)
        assertFalse(s.taaEnabled)
    }

    @Test
    fun `MEDIUM disables DOF and TAA`() {
        // DOF and TAA are the most expensive effects and HIGH-only;
        // MEDIUM keeps the Slice 3 look (SSR off, refraction on).
        val s = settingsForQuality(PhotorealQuality.MEDIUM)
        assertFalse(s.dofEnabled)
        assertFalse(s.taaEnabled)
    }

    @Test
    fun `HIGH enables DOF and TAA with a gentle aperture`() {
        val s = settingsForQuality(PhotorealQuality.HIGH)
        assertTrue(s.dofEnabled)
        assertTrue(s.taaEnabled)
        assertEquals(0.02f, s.dofMaxApertureDiameter, 0.0001f)
        assertEquals(DOF_MAX_APERTURE_DIAMETER, s.dofMaxApertureDiameter, 0.0001f)
        assertEquals(1.0f, s.dofCocScale, 0.0001f)
        assertEquals(DOF_COC_SCALE, s.dofCocScale, 0.0001f)
    }

    @Test
    fun `dofActive gating - HIGH and toggle on only`() {
        assertTrue(dofActive(PhotorealQuality.HIGH, true))
        assertFalse(dofActive(PhotorealQuality.HIGH, false))
        assertFalse(dofActive(PhotorealQuality.MEDIUM, true))
        assertFalse(dofActive(PhotorealQuality.LOW, true))
    }

    @Test
    fun `toggle off leaves the tier effects untouched`() {
        // The toggle only gates DOF at application time: the HIGH tier
        // still advertises DOF (and SSR/bloom/TAA), so turning DOF off
        // changes nothing else about the view.
        val s = settingsForQuality(PhotorealQuality.HIGH)
        assertTrue(s.dofEnabled)
        assertTrue(s.taaEnabled)
        assertTrue(s.ssrEnabled)
        assertTrue(s.bloomEnabled)
        assertTrue(s.refractionEnabled)
        assertFalse(dofActive(PhotorealQuality.HIGH, false))
    }

    // -- Focus distance ---------------------------------------------------------

    @Test
    fun `focus distance follows the orbit camera target`() {
        val camera = orbitCamera(1.0f)
        // Distance = max(4200, 3600) * 1.38 / 1.0 = 5796 mm.
        assertEquals(5.796f, focusDistanceMeters(camera.eyeM, camera.targetM), 0.01f)
    }

    @Test
    fun `focus distance follows zoom, not a fixed point`() {
        val far = focusDistanceMeters(orbitCamera(1.0f).eyeM, orbitCamera(1.0f).targetM)
        val near = focusDistanceMeters(orbitCamera(2.0f).eyeM, orbitCamera(2.0f).targetM)
        assertEquals(5.796f, far, 0.01f)
        assertEquals(2.898f, near, 0.01f)
    }

    @Test
    fun `walk camera focuses 4 m ahead`() {
        val camera = walkCamera()
        assertEquals(4.0f, focusDistanceMeters(camera.eyeM, camera.targetM), 0.01f)
    }

    @Test
    fun `focus distance clamps degenerate cameras`() {
        // Eye == target: focus must stay positive and above the
        // 0.05 m near plane, never zero.
        assertEquals(
            0.1f,
            focusDistanceMeters(floatArrayOf(1f, 1f, 1f), floatArrayOf(1f, 1f, 1f)),
            0.0001f,
        )
        // Non-finite vectors fall back to the default focus.
        assertEquals(
            4.0f,
            focusDistanceMeters(floatArrayOf(Float.NaN, 0f, 0f), floatArrayOf(0f, 0f, 0f)),
            0.0001f,
        )
    }

    // -- Exposure ---------------------------------------------------------------

    @Test
    fun `exposure is Filament defaults at day on every tier`() {
        for (quality in PhotorealQuality.entries) {
            val e = exposureFor(100_000f, quality)
            assertEquals(EXPOSURE_APERTURE, e.aperture, 0.0001f)
            assertEquals(16f, e.aperture, 0.0001f)
            assertEquals(0.008f, e.shutterSpeed, 0.0001f)
            assertEquals(EXPOSURE_SENSITIVITY_DAY, e.sensitivity, 0.0001f)
            assertEquals(100f, e.sensitivity, 0.0001f)
        }
    }

    @Test
    fun `exposure lifts ISO at night on MEDIUM and HIGH only`() {
        assertEquals(EXPOSURE_SENSITIVITY_NIGHT, exposureFor(0f, PhotorealQuality.MEDIUM).sensitivity, 0.0001f)
        assertEquals(160f, exposureFor(0f, PhotorealQuality.HIGH).sensitivity, 0.0001f)
        // LOW keeps the Phase B look untouched, even at night.
        assertEquals(100f, exposureFor(0f, PhotorealQuality.LOW).sensitivity, 0.0001f)
    }

    @Test
    fun `exposure threshold - 1000 lux is day, 999 is night`() {
        assertEquals(100f, exposureFor(1000f, PhotorealQuality.HIGH).sensitivity, 0.0001f)
        assertEquals(160f, exposureFor(999f, PhotorealQuality.HIGH).sensitivity, 0.0001f)
    }

    // -- Vignette -----------------------------------------------------------------

    @Test
    fun `vignette shape - MEDIUM defaults, HIGH stronger frame`() {
        val medium = settingsForQuality(PhotorealQuality.MEDIUM)
        assertTrue(medium.vignetteEnabled)
        assertEquals(0.5f, medium.vignetteMidPoint, 0.0001f)
        assertEquals(0.5f, medium.vignetteRoundness, 0.0001f)
        assertEquals(0.5f, medium.vignetteFeather, 0.0001f)
        val high = settingsForQuality(PhotorealQuality.HIGH)
        assertTrue(high.vignetteEnabled)
        assertEquals(0.45f, high.vignetteMidPoint, 0.0001f)
        assertEquals(0.5f, high.vignetteRoundness, 0.0001f)
        assertEquals(0.45f, high.vignetteFeather, 0.0001f)
        assertFalse(settingsForQuality(PhotorealQuality.LOW).vignetteEnabled)
    }

    // -- Cinematic preset ---------------------------------------------------------

    @Test
    fun `HIGH has the full cinematic set on`() {
        // What the "سينمائي" preset buys in one tap: HIGH tier with
        // DOF on — SSR + bloom + MSAA + TAA + DOF + refraction.
        val s = settingsForQuality(PhotorealQuality.HIGH)
        assertTrue(dofActive(PhotorealQuality.HIGH, true))
        assertTrue(s.dofEnabled)
        assertTrue(s.taaEnabled)
        assertTrue(s.ssrEnabled)
        assertTrue(s.bloomEnabled)
        assertTrue(s.refractionEnabled)
        assertEquals(4, s.sampleCount)
        assertEquals(0.45f, s.bloomStrength, 0.0001f)
    }
}

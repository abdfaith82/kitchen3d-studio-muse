package com.example

import com.example.core.camera.CameraFraming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.0 viewport fix — the 3D view opened with the kitchen small (~46% of
 * the screen width) in the bottom corner, and pinch could not bring it
 * back (phone-verified 2026-12-01). The saved camera was zoom ~0.5 with
 * the pan at the clamp (panY ≈ +2350 mm on a 4800 mm room); these tests
 * pin the framing math and the sanitize that now guards every restore.
 * The numbers below were cross-checked against an independent Python
 * replica of the exact Viewport3D projector.
 */
class CameraFramingTest {

    private val roomW = 4800f
    private val roomD = 4000f
    private val roomH = 2800f

    private fun widthFrac(
        yaw: Float, pitch: Float, zoom: Float, panX: Float, panY: Float,
        canvasW: Float = 1080f, canvasH: Float = 1920f
    ): Float {
        val b = CameraFraming.visibleRoomBounds(
            roomW, roomD, roomH, yaw, pitch, zoom, panX, panY, canvasW, canvasH
        ) ?: return 0f
        return (b.maxX - b.minX) / minOf(canvasW, canvasH)
    }

    @Test
    fun defaultCameraFramesRoom() {
        // The default framing (yaw 35, pitch 30, zoom 1.0) spans ~92% of
        // the viewport's smaller dimension and sits near the centre, in
        // portrait and in landscape.
        assertTrue(
            CameraFraming.isFramingUsable(roomW, roomD, roomH, 35f, 30f, 1.0f, 0f, 0f, 1080f, 1920f)
        )
        assertTrue(
            CameraFraming.isFramingUsable(roomW, roomD, roomH, 35f, 30f, 1.0f, 0f, 0f, 1920f, 1080f)
        )
        assertEquals(0.92f, widthFrac(35f, 30f, 1.0f, 0f, 0f), 0.05f)
        val b = CameraFraming.visibleRoomBounds(
            roomW, roomD, roomH, 35f, 30f, 1.0f, 0f, 0f, 1080f, 1920f
        )!!
        val cy = ((b.minY + b.maxY) * 0.5f) / 1920f
        assertEquals(0.63f, cy, 0.05f)
    }

    @Test
    fun screenshotStateIsSanitizedToDefault() {
        // The exact reported state: zoom ~0.5, pan pushed to the clamp.
        // On the phone it rendered the room at ~46% width in the bottom
        // corner; sanitize must fall back to the default framing.
        val shot = CameraFraming.sanitizeCamera(35f, 25f, 0.5f, 600f, 2350f, roomW, roomD, roomH)
        assertEquals(35f, shot.yawDeg, 0.001f)
        assertEquals(30f, shot.pitchDeg, 0.001f)
        assertEquals(1.0f, shot.zoom, 0.001f)
        assertEquals(0f, shot.panX, 0.001f)
        assertEquals(0f, shot.panY, 0.001f)
        // The other degenerate shapes from the same family.
        val steep = CameraFraming.sanitizeCamera(35f, 80f, 0.35f, 0f, 2400f, roomW, roomD, roomH)
        assertEquals(1.0f, steep.zoom, 0.001f)
        assertEquals(0f, steep.panY, 0.001f)
        val far = CameraFraming.sanitizeCamera(35f, 30f, 0.5f, 500f, 7500f, roomW, roomD, roomH)
        assertEquals(1.0f, far.zoom, 0.001f)
        assertEquals(0f, far.panY, 0.001f)
        // And the framing check itself must reject the screenshot state.
        assertFalse(
            CameraFraming.isFramingUsable(roomW, roomD, roomH, 35f, 25f, 0.5f, 600f, 2350f, 1080f, 1920f)
        )
    }

    @Test
    fun zoomEnlargesFraming() {
        // A pinch-out must actually enlarge the room on screen: the
        // visible width fraction grows monotonically with zoom.
        val w05 = widthFrac(35f, 30f, 0.5f, 0f, 0f)
        val w10 = widthFrac(35f, 30f, 1.0f, 0f, 0f)
        val w15 = widthFrac(35f, 30f, 1.5f, 0f, 0f)
        assertEquals(0.46f, w05, 0.05f)
        assertEquals(0.92f, w10, 0.05f)
        assertTrue("zoom 1.0 must frame wider than zoom 0.5", w10 > w05)
        assertTrue("zoom 1.5 must frame wider than zoom 1.0", w15 > w10)
    }

    @Test
    fun goodSavedCamerasAreKept() {
        // A top-down view, an isometric view and a moderate zoom-out are
        // legitimate saved cameras: sanitize keeps them, only clamping.
        val top = CameraFraming.sanitizeCamera(0f, 89.5f, 1.0f, 0f, 0f, roomW, roomD, roomH)
        assertEquals(89.5f, top.pitchDeg, 0.001f)
        assertEquals(1.0f, top.zoom, 0.001f)
        val iso = CameraFraming.sanitizeCamera(45f, 35.264f, 1.1f, 0f, 0f, roomW, roomD, roomH)
        assertEquals(45f, iso.yawDeg, 0.001f)
        assertEquals(1.1f, iso.zoom, 0.001f)
        val wide = CameraFraming.sanitizeCamera(35f, 30f, 0.7f, 0f, 0f, roomW, roomD, roomH)
        assertEquals(0.7f, wide.zoom, 0.001f)
        // A deliberate close-up is kept too (the room fills the view).
        val close = CameraFraming.sanitizeCamera(35f, 30f, 2.0f, 0f, 0f, roomW, roomD, roomH)
        assertEquals(2.0f, close.zoom, 0.001f)
    }

    @Test
    fun clampCameraBoundsEveryField() {
        val c = CameraFraming.clampCamera(370f, 100f, 0.1f, 7500f, -9000f, roomW, roomD)
        assertEquals(10f, c.yawDeg, 0.001f)
        assertEquals(89.8f, c.pitchDeg, 0.001f)
        assertEquals(0.35f, c.zoom, 0.001f)
        // maxPan = max(4800, 4000) * 0.5 = 2400.
        assertEquals(2400f, c.panX, 0.001f)
        assertEquals(-2400f, c.panY, 0.001f)
        assertEquals(2400f, CameraFraming.maxPanMm(roomW, roomD), 0.001f)
    }

    @Test
    fun nonFiniteInputReturnsDefaults() {
        val nan = CameraFraming.sanitizeCamera(Float.NaN, 30f, 1.0f, 0f, 0f, roomW, roomD, roomH)
        assertEquals(35f, nan.yawDeg, 0.001f)
        assertEquals(1.0f, nan.zoom, 0.001f)
        val inf = CameraFraming.sanitizeCamera(35f, 30f, Float.POSITIVE_INFINITY, 0f, 0f, roomW, roomD, roomH)
        assertEquals(1.0f, inf.zoom, 0.001f)
    }
}

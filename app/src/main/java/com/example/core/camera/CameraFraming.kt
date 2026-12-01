package com.example.core.camera

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Viewport framing math + saved-camera sanitization.
 *
 * ROOT CAUSE (phone-verified 2026-12-01, v2.0): the 3D view opened with the
 * kitchen small (~46% of the screen width) in the bottom corner, and pinch
 * could not bring it back. The Canvas projector itself is correct — the
 * camera it was fed was degenerate: zoom ~0.5 with the pan pushed to the
 * clamp (panY ≈ +2350 mm on a 4800 mm room; reproduced numerically from
 * the exact Viewport3D math against the screenshot). That state was saved
 * to Room by an earlier session — a few vigorous two-finger pans reach the
 * ±2400 mm clamp (1 mm/px × 1.6 plus fling momentum) — and restored
 * wholesale at startup with no validation. Worse, the restore collector
 * re-applied the stored camera on EVERY Room emission, so a pinch-zoom was
 * fought by a stale re-emission of the pre-pinch value until the persist
 * write landed, which is why the user perceived the pinch as dead.
 *
 * This file is the pure, unit-tested core of the fix. It mirrors the
 * Viewport3D Canvas projector exactly (same roomCenter, distance, eye,
 * forward/right/up basis, fovScale and near-plane clamp), so the framing
 * verdicts here match what the phone actually renders. It has no Android
 * or Compose dependency, so [CameraFramingTest] runs it on the JVM.
 */
object CameraFraming {

    /** The default framing: yaw 35°, pitch 30°, zoom 1.0, no pan. */
    const val DEFAULT_YAW_DEG = 35f
    const val DEFAULT_PITCH_DEG = 30f
    const val DEFAULT_ZOOM = 1.0f

    /** Same zoom/pitch bounds as the live camera controls. */
    const val MIN_ZOOM = 0.35f
    const val MAX_ZOOM = 4.0f
    const val MIN_PITCH_DEG = 5f
    const val MAX_PITCH_DEG = 89.8f

    /**
     * A usable framing shows the room spanning at least this fraction of
     * the viewport's smaller dimension. The default framing is ~0.92; the
     * reported broken state was ~0.46.
     */
    const val MIN_VISIBLE_WIDTH_FRACTION = 0.55f

    /** How far the visible room centre may sit from the viewport centre. */
    const val MAX_CENTER_OFFSET_X_FRACTION = 0.30f
    const val MAX_CENTER_OFFSET_Y_FRACTION = 0.35f

    /** Reference canvases for the framing check (portrait + landscape). */
    const val REFERENCE_PORTRAIT_W = 1080f
    const val REFERENCE_PORTRAIT_H = 1920f
    const val REFERENCE_LANDSCAPE_W = 1920f
    const val REFERENCE_LANDSCAPE_H = 1080f

    /** One camera pose, in the same fields the ViewModel stores. */
    data class CameraPoseValues(
        val yawDeg: Float,
        val pitchDeg: Float,
        val zoom: Float,
        val panX: Float,
        val panY: Float
    )

    /** The room's projection intersected with the viewport, if any is visible. */
    data class VisibleRoomBounds(
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    )

    /** The default framing as a pose value. */
    val DEFAULT_POSE = CameraPoseValues(
        yawDeg = DEFAULT_YAW_DEG,
        pitchDeg = DEFAULT_PITCH_DEG,
        zoom = DEFAULT_ZOOM,
        panX = 0f,
        panY = 0f
    )

    /** The pan clamp used by the live two-finger pan: half the room's largest side. */
    fun maxPanMm(roomWidthMm: Float, roomDepthMm: Float): Float =
        max(roomWidthMm, roomDepthMm) * 0.5f

    /**
     * Hard-clamps a pose into the live controls' range. A non-finite input
     * (a corrupt stored row) falls back to the default pose outright —
     * [Float.coerceIn] would silently pass NaN through.
     */
    fun clampCamera(
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
        roomWidthMm: Float,
        roomDepthMm: Float
    ): CameraPoseValues {
        if (!yawDeg.isFinite() || !pitchDeg.isFinite() || !zoom.isFinite() ||
            !panX.isFinite() || !panY.isFinite()
        ) {
            return DEFAULT_POSE
        }
        val maxPan = maxPanMm(roomWidthMm, roomDepthMm)
        return CameraPoseValues(
            yawDeg = (((yawDeg % 360f) + 360f) % 360f),
            pitchDeg = pitchDeg.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG),
            zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM),
            panX = panX.coerceIn(-maxPan, maxPan),
            panY = panY.coerceIn(-maxPan, maxPan)
        )
    }

    /**
     * Projects the room's floor corners (plus the floor centre) through the
     * exact Viewport3D math and returns the part of that projection that
     * falls inside the viewport, or null when nothing of the room is
     * visible (fully off-screen, or every corner behind the camera).
     * The bounds are intersected with the viewport so a deliberate
     * close-up (corners far outside the frame) still measures as "the room
     * fills the view" instead of an absurd out-of-frame rectangle.
     */
    fun visibleRoomBounds(
        roomWidthMm: Float,
        roomDepthMm: Float,
        roomHeightMm: Float,
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
        canvasW: Float,
        canvasH: Float
    ): VisibleRoomBounds? {
        if (!yawDeg.isFinite() || !pitchDeg.isFinite() || !zoom.isFinite() ||
            !panX.isFinite() || !panY.isFinite() || zoom <= 0f ||
            canvasW <= 1f || canvasH <= 1f
        ) {
            return null
        }
        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        // Viewport3D: roomCenter = (w*0.5, h*0.34, d*0.5).
        val rcx = roomWidthMm * 0.5f
        val rcy = roomHeightMm * 0.34f
        val rcz = roomDepthMm * 0.5f
        val distance = (max(roomWidthMm, roomDepthMm) * 1.38f) / zoom
        val tx = rcx + panX
        val ty = rcy + panY * 0.6f
        val tz = rcz
        val ex = tx + distance * cos(pitchRad) * sin(yawRad)
        val ey = max(ty + distance * sin(pitchRad), 180f)
        val ez = tz + distance * cos(pitchRad) * cos(yawRad)
        // forward = normalize(target - eye)
        var fx = tx - ex
        var fy = ty - ey
        var fz = tz - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz)
        if (fl <= 0.001f) {
            fx = 0f; fy = 0f; fz = -1f
        } else {
            fx /= fl; fy /= fl; fz /= fl
        }
        // right = normalize(forward × worldUp), up = right × forward.
        var rx = -fz
        var ry = 0f
        var rz = fx
        val rl = sqrt(rx * rx + ry * ry + rz * rz)
        if (rl <= 0.001f) {
            rx = 1f; ry = 0f; rz = 0f
        } else {
            rx /= rl; ry /= rl; rz /= rl
        }
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx
        // Viewport3D: fovScale = min(canvasW, canvasH) * 1.05.
        val fovScale = min(canvasW, canvasH) * 1.05f

        fun project(px: Float, py: Float, pz: Float): Pair<Float, Float>? {
            val dx = px - ex
            val dy = py - ey
            val dz = pz - ez
            val camZ = dx * fx + dy * fy + dz * fz
            // Near-plane clamp, mirroring project3DTo2D exactly.
            if (camZ <= -400f) return null
            val safeZ = if (camZ <= 25f) 25f else camZ
            val camX = dx * rx + dy * ry + dz * rz
            val camY = dx * ux + dy * uy + dz * uz
            return Pair(
                canvasW * 0.5f + (camX / safeZ) * fovScale,
                canvasH * 0.5f - (camY / safeZ) * fovScale
            )
        }

        val points = listOfNotNull(
            project(0f, 0f, 0f),
            project(roomWidthMm, 0f, 0f),
            project(roomWidthMm, 0f, roomDepthMm),
            project(0f, 0f, roomDepthMm),
            project(roomWidthMm * 0.5f, 0f, roomDepthMm * 0.5f)
        )
        if (points.isEmpty()) return null
        val rawMinX = points.minOf { it.first }
        val rawMaxX = points.maxOf { it.first }
        val rawMinY = points.minOf { it.second }
        val rawMaxY = points.maxOf { it.second }
        val minX = max(rawMinX, 0f)
        val maxX = min(rawMaxX, canvasW)
        val minY = max(rawMinY, 0f)
        val maxY = min(rawMaxY, canvasH)
        if (minX > maxX || minY > maxY) return null
        return VisibleRoomBounds(minX, maxX, minY, maxY)
    }

    /**
     * True when the room is framed usably on the given canvas: it spans a
     * sane width and its visible centre is near the viewport centre. The
     * width is measured against the smaller canvas dimension so the verdict
     * does not depend on the phone's aspect ratio.
     */
    fun isFramingUsable(
        roomWidthMm: Float,
        roomDepthMm: Float,
        roomHeightMm: Float,
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
        canvasW: Float,
        canvasH: Float
    ): Boolean {
        val b = visibleRoomBounds(
            roomWidthMm, roomDepthMm, roomHeightMm,
            yawDeg, pitchDeg, zoom, panX, panY, canvasW, canvasH
        ) ?: return false
        val widthFrac = (b.maxX - b.minX) / min(canvasW, canvasH)
        if (widthFrac < MIN_VISIBLE_WIDTH_FRACTION) return false
        val cx = ((b.minX + b.maxX) * 0.5f) / canvasW
        if (abs(cx - 0.5f) > MAX_CENTER_OFFSET_X_FRACTION) return false
        val cy = ((b.minY + b.maxY) * 0.5f) / canvasH
        if (abs(cy - 0.5f) > MAX_CENTER_OFFSET_Y_FRACTION) return false
        return true
    }

    /**
     * Sanitizes a restored camera: hard-clamps every field, then checks
     * the framing on a portrait and a landscape reference canvas. A pose
     * that frames the room unusably small or off-centre on BOTH (the
     * reported state: zoom ~0.5 + pan at the clamp) falls back to the
     * default framing instead of stranding the user. A good saved camera
     * — including a deliberate close-up or a top-down view — is kept
     * untouched. Pass [checkFraming] = false for walk mode, where the
     * orbit framing is meaningless.
     */
    fun sanitizeCamera(
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
        roomWidthMm: Float,
        roomDepthMm: Float,
        roomHeightMm: Float,
        checkFraming: Boolean = true
    ): CameraPoseValues {
        val clamped = clampCamera(yawDeg, pitchDeg, zoom, panX, panY, roomWidthMm, roomDepthMm)
        if (!checkFraming) return clamped
        val usable = isFramingUsable(
            roomWidthMm, roomDepthMm, roomHeightMm,
            clamped.yawDeg, clamped.pitchDeg, clamped.zoom, clamped.panX, clamped.panY,
            REFERENCE_PORTRAIT_W, REFERENCE_PORTRAIT_H
        ) || isFramingUsable(
            roomWidthMm, roomDepthMm, roomHeightMm,
            clamped.yawDeg, clamped.pitchDeg, clamped.zoom, clamped.panX, clamped.panY,
            REFERENCE_LANDSCAPE_W, REFERENCE_LANDSCAPE_H
        )
        return if (usable) clamped else DEFAULT_POSE
    }
}

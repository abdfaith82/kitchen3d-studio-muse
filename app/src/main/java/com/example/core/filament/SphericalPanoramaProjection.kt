package com.example.core.filament

import com.example.core.math.Vector3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Phase B Slice 6 — true spherical panorama viewing.
 *
 * The old PanoramaViewerDialog was a flat scrolling strip (two drawImage
 * copies side by side, pitch as a vertical offset, poles cropped by
 * cover-fit): looking up showed a stretched slice of the ceiling row
 * instead of the ceiling, and looking down never showed the floor
 * properly. This object re-projects the equirectangular image onto a
 * sphere per pixel: for every output pixel it builds the view ray from
 * the yaw / pitch / field-of-view, converts that ray back to
 * equirectangular (u, v) — the exact inverse of
 * [PanoramaEngine.equirectDirection] — and bilinearly samples the
 * source. Poles are handled by the math itself (a ray straight up is
 * v = 0, straight down is v = 1), the horizontal seam wraps, and pinch
 * zoom is just a narrower field of view.
 *
 * Pure math over IntArray pixels, no Android dependency — unit-tested in
 * Slice6PanoramaCameraTest. The dialog runs [projectView] on a
 * background thread and displays the resulting bitmap.
 */
object SphericalPanoramaProjection {

    /** Default vertical field of view: a natural wide look-around. */
    const val DEFAULT_FOV_DEGREES = 75f

    /** Pinch-zoom limits (vertical FOV): 30° is a long-lens look, 110° is ultra-wide. */
    const val MIN_FOV_DEGREES = 30f

    /** Pinch-zoom limits (vertical FOV): 30° is a long-lens look, 110° is ultra-wide. */
    const val MAX_FOV_DEGREES = 110f

    /** Look-up / look-down limit: straight up (+90°) and straight down (−90°) are allowed. */
    const val MAX_PITCH_DEGREES = 90f

    /**
     * View basis for a look direction given by [yawDeg] (0° = +Z, clockwise
     * seen from above) and [pitchDeg] (+90° = straight up). At the poles
     * (|pitch| = 90°) the forward vector is parallel to world-up and the
     * usual cross product vanishes, so the right vector falls back to the
     * yaw-only right — the same value the cross product tends to — which
     * keeps looking straight up/down defined and continuous.
     */
    fun viewBasis(yawDeg: Float, pitchDeg: Float): Triple<Vector3, Vector3, Vector3> {
        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val forward = Vector3(
            cos(pitchRad) * sin(yawRad),
            sin(pitchRad),
            cos(pitchRad) * cos(yawRad)
        ).normalized()
        val rightRaw = forward.cross(Vector3.UNIT_Y)
        val right = if (rightRaw.lengthSquared() > 0.0001f) rightRaw.normalized()
        else Vector3(-cos(yawRad), 0f, sin(yawRad))
        val up = right.cross(forward).normalized()
        return Triple(forward, right, up)
    }

    /**
     * Ray direction for output pixel ([x], [y]) in an [outWidth] x
     * [outHeight] view with the given yaw / pitch / vertical field of
     * view. [basis] is the [viewBasis] for the same yaw/pitch (pass it in
     * so [projectView] computes it once per frame, not once per pixel).
     */
    fun viewDirection(
        x: Int,
        y: Int,
        outWidth: Int,
        outHeight: Int,
        basis: Triple<Vector3, Vector3, Vector3>,
        fovDeg: Float
    ): Vector3 {
        val (forward, right, up) = basis
        val tanHalf = tan(Math.toRadians(fovDeg.toDouble() * 0.5)).toFloat()
        val aspect = outWidth.toFloat() / outHeight.toFloat()
        val nx = ((2f * x + 1f) / outWidth - 1f) * tanHalf * aspect
        val ny = (1f - (2f * y + 1f) / outHeight) * tanHalf
        return (forward + right * nx + up * ny).normalized()
    }

    /** Ray direction for output pixel ([x], [y]) — convenience overload that builds the basis. */
    fun viewDirection(
        x: Int,
        y: Int,
        outWidth: Int,
        outHeight: Int,
        yawDeg: Float,
        pitchDeg: Float,
        fovDeg: Float
    ): Vector3 = viewDirection(x, y, outWidth, outHeight, viewBasis(yawDeg, pitchDeg), fovDeg)

    /**
     * Inverse of [PanoramaEngine.equirectDirection]: a world direction →
     * equirectangular (u, v) in [0, 1]. u wraps at the seam (azimuth
     * 0°/360°), v = 0 is the north pole (straight up) and v = 1 the south
     * pole (straight down).
     */
    fun equirectUv(direction: Vector3): Pair<Float, Float> {
        val d = direction.normalized()
        val azimuth = atan2(d.x, d.z)
        val u = ((azimuth / (2f * PI).toFloat()) % 1f + 1f) % 1f
        val polar = acos(d.y.coerceIn(-1f, 1f))
        val v = (polar / PI).toFloat()
        return u to v
    }

    /**
     * Bilinear sample of an ARGB [pixels] image ([width] x [height]) at
     * normalized (u, v). Samples wrap horizontally, so a pixel straddling
     * the u = 0/1 seam blends the image's left and right edges (no seam
     * jump while dragging 360°); vertically the poles clamp to the first
     * / last row.
     */
    fun sampleBilinear(pixels: IntArray, width: Int, height: Int, u: Float, v: Float): Int {
        val fx = u.coerceIn(0f, 1f) * width - 0.5f
        val fy = v.coerceIn(0f, 1f) * height - 0.5f
        val x0 = floor(fx).toInt()
        val tx = (fx - x0).coerceIn(0f, 1f)
        val y0 = floor(fy).toInt().coerceIn(0, height - 1)
        val ty = (fy - y0).coerceIn(0f, 1f)
        val xa = ((x0 % width) + width) % width
        val xb = ((x0 + 1) % width + width) % width
        val ya = y0
        val yb = (y0 + 1).coerceAtMost(height - 1)
        val c00 = pixels[ya * width + xa]
        val c10 = pixels[ya * width + xb]
        val c01 = pixels[yb * width + xa]
        val c11 = pixels[yb * width + xb]
        fun lerpChannel(a: Int, b: Int, t: Float): Int =
            (a + (b - a) * t).toInt().coerceIn(0, 255)
        fun blend(cA: Int, cB: Int, t: Float): Int {
            val r = lerpChannel((cA shr 16) and 0xFF, (cB shr 16) and 0xFF, t)
            val g = lerpChannel((cA shr 8) and 0xFF, (cB shr 8) and 0xFF, t)
            val b = lerpChannel(cA and 0xFF, cB and 0xFF, t)
            val a = lerpChannel((cA shr 24) and 0xFF, (cB shr 24) and 0xFF, t)
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        val top = blend(c00, c10, tx)
        val bottom = blend(c01, c11, tx)
        return blend(top, bottom, ty)
    }

    /**
     * Re-projects an equirectangular image ([pixels], [width] x [height])
     * into a perspective view ([outWidth] x [outHeight]) looking along
     * [yawDeg] / [pitchDeg] with vertical field of view [fovDeg].
     * Returns fresh ARGB pixels in row-major order.
     */
    fun projectView(
        pixels: IntArray,
        width: Int,
        height: Int,
        outWidth: Int,
        outHeight: Int,
        yawDeg: Float,
        pitchDeg: Float,
        fovDeg: Float
    ): IntArray {
        val out = IntArray(outWidth * outHeight)
        val basis = viewBasis(yawDeg, pitchDeg)
        for (y in 0 until outHeight) {
            for (x in 0 until outWidth) {
                val dir = viewDirection(x, y, outWidth, outHeight, basis, fovDeg)
                val (u, v) = equirectUv(dir)
                out[y * outWidth + x] = sampleBilinear(pixels, width, height, u, v)
            }
        }
        return out
    }
}

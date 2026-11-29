package com.example

import com.example.core.filament.DepthOfFieldConfig
import com.example.core.filament.PanoramaEngine
import com.example.core.filament.SphericalPanoramaProjection
import com.example.core.math.NearPlaneClipper
import com.example.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Phase B Slice 6 — panorama + camera.
 *
 * 1. Spherical viewer math: the view-ray / equirect round-trip, pole
 *    handling, zoom, and the seamless horizontal wrap.
 * 2. Sutherland–Hodgman near-plane clipping: a quad straddling the
 *    plane clips to the correct polygon, a fully-behind quad is dropped,
 *    a fully-in-front quad is unchanged.
 * 3. DoF honesty guard: the export blur radius is a single radius
 *    driven by aperture + blur strength (the "bokeh" name is gone).
 */
class Slice6PanoramaCameraTest {

    // -- Spherical projection ---------------------------------------------------

    private fun assertVec(expected: Vector3, actual: Vector3, delta: Float = 0.01f) {
        assertEquals(expected.x, actual.x, delta)
        assertEquals(expected.y, actual.y, delta)
        assertEquals(expected.z, actual.z, delta)
    }

    @Test
    fun `equirect uv is the exact inverse of equirect direction`() {
        for (u in listOf(0f, 0.125f, 0.25f, 0.5f, 0.75f, 0.999f)) {
            for (v in listOf(0.25f, 0.5f, 0.75f)) {
                val dir = PanoramaEngine.equirectDirection(u, v)
                val (u2, v2) = SphericalPanoramaProjection.equirectUv(dir)
                assertEquals("u round-trip for u=$u v=$v", u, u2, 0.01f)
                assertEquals("v round-trip for u=$u v=$v", v, v2, 0.01f)
            }
        }
    }

    @Test
    fun `equirect uv maps the poles to v 0 and v 1 regardless of u`() {
        val (uUp, vUp) = SphericalPanoramaProjection.equirectUv(Vector3(0f, 1f, 0f))
        assertEquals(0f, vUp, 0.001f)
        assertTrue(uUp in 0f..1f)
        val (uDown, vDown) = SphericalPanoramaProjection.equirectUv(Vector3(0f, -1f, 0f))
        assertEquals(1f, vDown, 0.001f)
        assertTrue(uDown in 0f..1f)
    }

    @Test
    fun `view direction centre is the look direction`() {
        // 100x100, fov 75: the centre pixel looks along +Z at yaw 0 / pitch 0.
        val centre = SphericalPanoramaProjection.viewDirection(50, 50, 100, 100, 0f, 0f, 75f)
        assertTrue("centre z ${centre.z}", centre.z > 0.99f)
        assertTrue("centre x ${centre.x}", abs(centre.x) < 0.05f)
        assertTrue("centre y ${centre.y}", abs(centre.y) < 0.05f)
        // Yaw 90 turns the centre to +X; yaw 180 to -Z.
        assertVec(
            Vector3(1f, 0f, 0f),
            SphericalPanoramaProjection.viewDirection(50, 50, 100, 100, 90f, 0f, 75f)
        )
        assertVec(
            Vector3(0f, 0f, -1f),
            SphericalPanoramaProjection.viewDirection(50, 50, 100, 100, 180f, 0f, 75f)
        )
    }

    @Test
    fun `view direction pitch plus 90 looks straight up, minus 90 straight down`() {
        assertVec(
            Vector3(0f, 1f, 0f),
            SphericalPanoramaProjection.viewDirection(50, 50, 100, 100, 0f, 90f, 75f)
        )
        assertVec(
            Vector3(0f, -1f, 0f),
            SphericalPanoramaProjection.viewDirection(50, 50, 100, 100, 0f, -90f, 75f)
        )
    }

    @Test
    fun `view basis stays finite and orthonormal at the poles`() {
        for (pitch in listOf(90f, -90f)) {
            val (forward, right, up) = SphericalPanoramaProjection.viewBasis(35f, pitch)
            for (v in listOf(forward, right, up)) {
                assertTrue("finite $v", v.x.isFinite() && v.y.isFinite() && v.z.isFinite())
                assertEquals("unit $v", 1f, v.length(), 0.01f)
            }
            assertEquals("right . forward", 0f, right.dot(forward), 0.01f)
            assertEquals("up . forward", 0f, up.dot(forward), 0.01f)
            assertEquals("right . up", 0f, right.dot(up), 0.01f)
        }
    }

    @Test
    fun `zoom narrows the corner rays`() {
        // Corner pixel (0, 0) at fov 30 is much closer to the look
        // direction than the same corner at fov 110.
        val forward = Vector3(0f, 0f, 1f)
        val narrow = SphericalPanoramaProjection.viewDirection(0, 0, 100, 100, 0f, 0f, 30f)
        val wide = SphericalPanoramaProjection.viewDirection(0, 0, 100, 100, 0f, 0f, 110f)
        val dotNarrow = narrow.dot(forward)
        val dotWide = wide.dot(forward)
        assertTrue("narrow corner dot $dotNarrow", dotNarrow > 0.9f)
        assertTrue("wide corner is wider ($dotWide < $dotNarrow)", dotWide < dotNarrow)
    }

    @Test
    fun `corner ray at fov 90 is 45 degrees off axis per component`() {
        // Square view, fov 90: the corner ray is (+1, +1, +1) normalized.
        // Screen-left is world +X here: right = forward x up = -X when
        // looking down +Z, so the left edge (nx < 0) maps to +X.
        val corner = SphericalPanoramaProjection.viewDirection(0, 0, 100, 100, 0f, 0f, 90f)
        val expected = 1f / sqrt(3f)
        assertEquals(expected, corner.dot(Vector3(0f, 0f, 1f)), 0.02f)
        assertEquals(expected, corner.x, 0.02f)
        assertEquals(expected, corner.y, 0.02f)
    }

    @Test
    fun `project view looks up at the pole row and down at the floor row`() {
        // 16x8 synthetic equirect: white pole row, black floor row,
        // red left half / blue right half in between.
        val w = 16
        val h = 8
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                px[y * w + x] = when {
                    y == 0 -> 0xFFFFFFFF.toInt()
                    y == h - 1 -> 0xFF000000.toInt()
                    x < w / 2 -> 0xFFFF0000.toInt()
                    else -> 0xFF0000FF.toInt()
                }
            }
        }
        fun centrePixel(yaw: Float, pitch: Float): Int {
            val out = SphericalPanoramaProjection.projectView(px, w, h, 8, 8, yaw, pitch, 60f)
            return out[4 * 8 + 4]
        }
        // Yaw 90 -> u = 0.25 -> red half; yaw 270 -> u = 0.75 -> blue half.
        val east = centrePixel(90f, 0f)
        assertTrue("east is red: ${east.toUInt().toString(16)}", ((east shr 16) and 0xFF) > 200)
        assertTrue("east has no blue", ((east) and 0xFF) < 50)
        val west = centrePixel(270f, 0f)
        assertTrue("west is blue: ${west.toUInt().toString(16)}", (west and 0xFF) > 200)
        assertTrue("west has no red", ((west shr 16) and 0xFF) < 50)
        // Pitch +90 -> the white pole row; pitch -90 -> the black floor row.
        val up = centrePixel(0f, 90f)
        assertTrue("up is white: ${up.toUInt().toString(16)}", ((up shr 16) and 0xFF) > 200)
        assertTrue("up is white (g)", ((up shr 8) and 0xFF) > 200)
        assertTrue("up is white (b)", (up and 0xFF) > 200)
        val down = centrePixel(0f, -90f)
        assertTrue("down is black: ${down.toUInt().toString(16)}", ((down shr 16) and 0xFF) < 20)
        assertTrue("down is black (g)", ((down shr 8) and 0xFF) < 20)
        assertTrue("down is black (b)", (down and 0xFF) < 20)
    }

    @Test
    fun `project view wraps the seam with no jump`() {
        // Same synthetic image: yaw 0 looks at u = 0, the seam between
        // the blue last column and the red first column — the centre
        // pixel must be a blend of the two, not a hard edge.
        val w = 16
        val h = 8
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                px[y * w + x] = if (x < w / 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt()
            }
        }
        val out = SphericalPanoramaProjection.projectView(px, w, h, 8, 8, 0f, 0f, 60f)
        val centre = out[4 * 8 + 4]
        val r = (centre shr 16) and 0xFF
        val b = centre and 0xFF
        assertTrue("seam blends red ($r)", r in 70..190)
        assertTrue("seam blends blue ($b)", b in 70..190)
    }

    // -- Near-plane clipping ------------------------------------------------------

    private fun assertVecApprox(expected: Vector3, actual: Vector3, delta: Float = 0.001f) {
        assertEquals(expected.x, actual.x, delta)
        assertEquals(expected.y, actual.y, delta)
        assertEquals(expected.z, actual.z, delta)
    }

    private fun assertContainsVertex(polygon: List<Vector3>, v: Vector3) {
        assertTrue(
            "polygon $polygon should contain $v",
            polygon.any { abs(it.x - v.x) < 0.01f && abs(it.y - v.y) < 0.01f && abs(it.z - v.z) < 0.01f }
        )
    }

    @Test
    fun `quad straddling the near plane clips to the correct polygon`() {
        // Front edge at z = 100, back edge at z = -100, near plane 25:
        // the back edge is cut at z = 25, so the quad becomes a quad
        // with its back edge on the plane.
        val quad = listOf(
            Vector3(-100f, 0f, 100f),
            Vector3(100f, 0f, 100f),
            Vector3(100f, 0f, -100f),
            Vector3(-100f, 0f, -100f)
        )
        val clipped = NearPlaneClipper.clipPolygon(quad, 25f)
        assertEquals(4, clipped.size)
        assertTrue("all vertices on/inside the plane", clipped.all { it.z >= 25f - 0.001f })
        assertContainsVertex(clipped, Vector3(-100f, 0f, 100f))
        assertContainsVertex(clipped, Vector3(100f, 0f, 100f))
        assertContainsVertex(clipped, Vector3(100f, 0f, 25f))
        assertContainsVertex(clipped, Vector3(-100f, 0f, 25f))
    }

    @Test
    fun `quad fully behind the near plane is dropped`() {
        val quad = listOf(
            Vector3(-100f, 0f, -50f),
            Vector3(100f, 0f, -50f),
            Vector3(100f, 0f, -200f),
            Vector3(-100f, 0f, -200f)
        )
        assertTrue(NearPlaneClipper.clipPolygon(quad, 25f).isEmpty())
    }

    @Test
    fun `quad fully in front of the near plane is unchanged`() {
        val quad = listOf(
            Vector3(-100f, 0f, 100f),
            Vector3(100f, 0f, 100f),
            Vector3(100f, 0f, 200f),
            Vector3(-100f, 0f, 200f)
        )
        val clipped = NearPlaneClipper.clipPolygon(quad, 25f)
        assertEquals(4, clipped.size)
        for (i in quad.indices) assertVecApprox(quad[i], clipped[i])
    }

    @Test
    fun `triangle with one vertex in front clips to a triangle`() {
        val tri = listOf(
            Vector3(0f, 0f, 100f),
            Vector3(100f, 0f, -50f),
            Vector3(-100f, 0f, -50f)
        )
        val clipped = NearPlaneClipper.clipPolygon(tri, 25f)
        assertEquals(3, clipped.size)
        assertTrue("all vertices on/inside the plane", clipped.all { it.z >= 25f - 0.001f })
        assertContainsVertex(clipped, Vector3(0f, 0f, 100f))
        assertContainsVertex(clipped, Vector3(50f, 0f, 25f))
        assertContainsVertex(clipped, Vector3(-50f, 0f, 25f))
    }

    @Test
    fun `vertex exactly on the near plane counts as inside`() {
        val quad = listOf(
            Vector3(-100f, 0f, 25f),
            Vector3(100f, 0f, 25f),
            Vector3(100f, 0f, 200f),
            Vector3(-100f, 0f, 200f)
        )
        assertEquals(4, NearPlaneClipper.clipPolygon(quad, 25f).size)
        assertTrue(NearPlaneClipper.clipPolygon(emptyList(), 25f).isEmpty())
    }

    // -- DoF honesty guard ---------------------------------------------------------

    @Test
    fun `export blur radius is a single radius from aperture and blur strength`() {
        // Values pinned by the v1.13 tests; the Slice 6 rename
        // (bokehStrength -> blurStrength) must not change the math.
        assertEquals(12f, DepthOfFieldConfig(apertureFStop = 1.4f).exportBlurRadiusPx(3840), 0.01f)
        assertEquals(9.45f, DepthOfFieldConfig(apertureFStop = 2.8f).exportBlurRadiusPx(3840), 0.05f)
        assertEquals(0f, DepthOfFieldConfig(apertureFStop = 8f).exportBlurRadiusPx(3840), 0.001f)
        // Blur strength 0 means no blur at any aperture.
        assertEquals(
            0f,
            DepthOfFieldConfig(apertureFStop = 1.4f, blurStrength = 0f).exportBlurRadiusPx(3840),
            0.001f
        )
    }
}

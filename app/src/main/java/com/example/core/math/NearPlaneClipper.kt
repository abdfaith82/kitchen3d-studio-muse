package com.example.core.math

/**
 * Phase B Slice 6 — Sutherland–Hodgman polygon clipping against the
 * camera near plane, in camera space (x = right, y = up, z = depth along
 * the view forward).
 *
 * The old Canvas projector dropped a whole face when any of its vertices
 * projected null (behind the camera): walk up close to a cabinet, or
 * orbit-zoom inside the room, and the cabinet face, the floor or the wall
 * you were standing next to vanished entirely. Clipping keeps the
 * visible part instead: vertices with z >= [nearMm] survive, and every
 * edge crossing the plane is cut exactly at z = [nearMm].
 *
 * Pure math, no Android dependency — unit-tested in
 * Slice6PanoramaCameraTest.
 */
object NearPlaneClipper {

    /**
     * Clips [polygon] (camera-space vertices, in order) to the half-space
     * z >= [nearMm]. Returns the clipped polygon: empty when the whole
     * polygon is behind the near plane, the input unchanged when it is
     * fully in front, and a (possibly longer) polygon otherwise — new
     * vertices sit exactly on the plane.
     */
    fun clipPolygon(polygon: List<Vector3>, nearMm: Float): List<Vector3> {
        if (polygon.isEmpty()) return emptyList()
        val input = polygon
        val output = ArrayList<Vector3>(input.size + 1)
        for (i in input.indices) {
            val current = input[i]
            val previous = input[(i + input.size - 1) % input.size]
            val currentInside = current.z >= nearMm
            val previousInside = previous.z >= nearMm
            if (currentInside) {
                if (!previousInside) {
                    output.add(intersectNearPlane(previous, current, nearMm))
                }
                output.add(current)
            } else if (previousInside) {
                output.add(intersectNearPlane(previous, current, nearMm))
            }
        }
        return output
    }

    /**
     * Phase B Slice 7 — clips a single segment [a] → [b] (camera space)
     * to the half-space z >= [nearMm]. Returns the clipped endpoints, or
     * null when the whole segment is behind the near plane. The input is
     * returned unchanged when it is fully in front.
     */
    fun clipSegment(a: Vector3, b: Vector3, nearMm: Float): Pair<Vector3, Vector3>? {
        val aInside = a.z >= nearMm
        val bInside = b.z >= nearMm
        if (aInside && bInside) return a to b
        if (!aInside && !bInside) return null
        val cut = intersectNearPlane(a, b, nearMm)
        return if (aInside) a to cut else cut to b
    }

    /** The point where the segment [a] → [b] crosses the plane z = [nearMm]. */
    private fun intersectNearPlane(a: Vector3, b: Vector3, nearMm: Float): Vector3 {
        // a and b are on opposite sides of the plane here, so b.z != a.z.
        val t = (nearMm - a.z) / (b.z - a.z)
        return a + (b - a) * t.coerceIn(0f, 1f)
    }
}

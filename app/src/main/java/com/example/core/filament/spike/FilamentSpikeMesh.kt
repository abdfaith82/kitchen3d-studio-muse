package com.example.core.filament.spike

/**
 * Phase B Slice 1 — pure-Kotlin mesh data for the spike scene. No Filament
 * classes here on purpose, so unit tests can check the geometry without
 * native code.
 *
 * Layout per vertex (7 floats, stride 28 bytes): position xyz + tangent
 * xyzw. Tangents carry the face normal implicitly (normal = cross of the
 * tangent frame); every face uses w = +1. The box base sits at y = 0 and
 * the top at y = 0.9, so no model transform is needed.
 */
object FilamentSpikeMesh {

    const val BOX_VERTEX_COUNT: Int = 24
    const val BOX_INDEX_COUNT: Int = 36
    const val GROUND_VERTEX_COUNT: Int = 4
    const val GROUND_INDEX_COUNT: Int = 6

    /** Floats per vertex: 3 position + 4 tangent. */
    const val FLOATS_PER_VERTEX: Int = 7

    // Box half extents: 0.6 wide (x) × 0.9 high (y) × 0.6 deep (z).
    private const val HX: Float = 0.3f
    private const val HY: Float = 0.9f
    private const val HZ: Float = 0.3f

    /**
     * 24 vertices, 4 per face, CCW when viewed from outside the face.
     * Face order: +Z front, -Z back, +X right, -X left, +Y top, -Y bottom.
     */
    fun boxVertices(): FloatArray = floatArrayOf(
        // +Z front, tangent (1, 0, 0, +1)
        -HX, 0f, HZ, 1f, 0f, 0f, 1f,
        HX, 0f, HZ, 1f, 0f, 0f, 1f,
        HX, HY, HZ, 1f, 0f, 0f, 1f,
        -HX, HY, HZ, 1f, 0f, 0f, 1f,
        // -Z back, tangent (-1, 0, 0, +1)
        HX, 0f, -HZ, -1f, 0f, 0f, 1f,
        -HX, 0f, -HZ, -1f, 0f, 0f, 1f,
        -HX, HY, -HZ, -1f, 0f, 0f, 1f,
        HX, HY, -HZ, -1f, 0f, 0f, 1f,
        // +X right, tangent (0, 1, 0, +1)
        HX, 0f, HZ, 0f, 1f, 0f, 1f,
        HX, 0f, -HZ, 0f, 1f, 0f, 1f,
        HX, HY, -HZ, 0f, 1f, 0f, 1f,
        HX, HY, HZ, 0f, 1f, 0f, 1f,
        // -X left, tangent (0, 1, 0, +1)
        -HX, 0f, -HZ, 0f, 1f, 0f, 1f,
        -HX, 0f, HZ, 0f, 1f, 0f, 1f,
        -HX, HY, HZ, 0f, 1f, 0f, 1f,
        -HX, HY, -HZ, 0f, 1f, 0f, 1f,
        // +Y top, tangent (1, 0, 0, +1)
        -HX, HY, HZ, 1f, 0f, 0f, 1f,
        HX, HY, HZ, 1f, 0f, 0f, 1f,
        HX, HY, -HZ, 1f, 0f, 0f, 1f,
        -HX, HY, -HZ, 1f, 0f, 0f, 1f,
        // -Y bottom, tangent (1, 0, 0, +1)
        -HX, 0f, -HZ, 1f, 0f, 0f, 1f,
        HX, 0f, -HZ, 1f, 0f, 0f, 1f,
        HX, 0f, HZ, 1f, 0f, 0f, 1f,
        -HX, 0f, HZ, 1f, 0f, 0f, 1f,
    )

    /** Two triangles per face: (0, 1, 2) + (0, 2, 3), offset by 4. */
    fun boxIndices(): ShortArray {
        val indices = ShortArray(BOX_INDEX_COUNT)
        for (face in 0 until 6) {
            val base = (face * 4).toShort()
            val o = face * 6
            indices[o] = base
            indices[o + 1] = (base + 1).toShort()
            indices[o + 2] = (base + 2).toShort()
            indices[o + 3] = base
            indices[o + 4] = (base + 2).toShort()
            indices[o + 5] = (base + 3).toShort()
        }
        return indices
    }

    /** Ground plane, 4×4 m at y = 0, normal +Y, tangent (1, 0, 0, +1). */
    fun groundVertices(): FloatArray = floatArrayOf(
        -2f, 0f, 2f, 1f, 0f, 0f, 1f,
        2f, 0f, 2f, 1f, 0f, 0f, 1f,
        2f, 0f, -2f, 1f, 0f, 0f, 1f,
        -2f, 0f, -2f, 1f, 0f, 0f, 1f,
    )

    fun groundIndices(): ShortArray = shortArrayOf(0, 1, 2, 0, 2, 3)
}

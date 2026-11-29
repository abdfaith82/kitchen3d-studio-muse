package com.example.core.filament.live

/**
 * Phase B Slice 3 — one shared unit-box mesh for the whole live scene.
 *
 * Every cabinet, wall segment, floor slab and countertop is the SAME
 * 1×1×1 box centred on the origin, placed with a transform (translation
 * × rotation-Y × scale). One VertexBuffer/IndexBuffer pair is shared by
 * all entities, so a 60-part kitchen costs one geometry upload.
 *
 * Layout per vertex (9 floats, stride 36 bytes): position xyz + tangent
 * xyzw + uv — the same layout as the Slice 1 spike, plus the UVs Slice 4
 * added for the procedural textures. Face order and CCW winding match
 * the spike box; the live material uses `cullingMode : none` anyway, so
 * winding can never hide a face. Each face's four vertices are
 * bottom-left, bottom-right, top-right, top-left, so their UVs are
 * (0,0), (1,0), (1,1), (0,1) in the same order.
 */
object FilamentLiveMesh {

    const val UNIT_BOX_VERTEX_COUNT: Int = 24
    const val UNIT_BOX_INDEX_COUNT: Int = 36

    /** Floats per vertex: 3 position + 4 tangent + 2 uv. */
    const val FLOATS_PER_VERTEX: Int = 9

    /** Vertex stride in bytes (9 floats × 4). */
    const val STRIDE_BYTES: Int = 36

    /** Byte offset of the UV attribute inside one vertex (7 floats × 4). */
    const val UV_OFFSET_BYTES: Int = 28

    private const val H: Float = 0.5f

    /**
     * 24 vertices, 4 per face, CCW when viewed from outside the face.
     * Face order: +Z front, -Z back, +X right, -X left, +Y top, -Y bottom.
     */
    fun unitBoxVertices(): FloatArray = floatArrayOf(
        // +Z front, tangent (1, 0, 0, +1)
        -H, -H, H, 1f, 0f, 0f, 1f, 0f, 0f,
        H, -H, H, 1f, 0f, 0f, 1f, 1f, 0f,
        H, H, H, 1f, 0f, 0f, 1f, 1f, 1f,
        -H, H, H, 1f, 0f, 0f, 1f, 0f, 1f,
        // -Z back, tangent (-1, 0, 0, +1)
        H, -H, -H, -1f, 0f, 0f, 1f, 0f, 0f,
        -H, -H, -H, -1f, 0f, 0f, 1f, 1f, 0f,
        -H, H, -H, -1f, 0f, 0f, 1f, 1f, 1f,
        H, H, -H, -1f, 0f, 0f, 1f, 0f, 1f,
        // +X right, tangent (0, 1, 0, +1)
        H, -H, H, 0f, 1f, 0f, 1f, 0f, 0f,
        H, -H, -H, 0f, 1f, 0f, 1f, 1f, 0f,
        H, H, -H, 0f, 1f, 0f, 1f, 1f, 1f,
        H, H, H, 0f, 1f, 0f, 1f, 0f, 1f,
        // -X left, tangent (0, 1, 0, +1)
        -H, -H, -H, 0f, 1f, 0f, 1f, 0f, 0f,
        -H, -H, H, 0f, 1f, 0f, 1f, 1f, 0f,
        -H, H, H, 0f, 1f, 0f, 1f, 1f, 1f,
        -H, H, -H, 0f, 1f, 0f, 1f, 0f, 1f,
        // +Y top, tangent (1, 0, 0, +1)
        -H, H, H, 1f, 0f, 0f, 1f, 0f, 0f,
        H, H, H, 1f, 0f, 0f, 1f, 1f, 0f,
        H, H, -H, 1f, 0f, 0f, 1f, 1f, 1f,
        -H, H, -H, 1f, 0f, 0f, 1f, 0f, 1f,
        // -Y bottom, tangent (1, 0, 0, +1)
        -H, -H, -H, 1f, 0f, 0f, 1f, 0f, 0f,
        H, -H, -H, 1f, 0f, 0f, 1f, 1f, 0f,
        H, -H, H, 1f, 0f, 0f, 1f, 1f, 1f,
        -H, -H, H, 1f, 0f, 0f, 1f, 0f, 1f,
    )

    /** Two triangles per face: (0, 1, 2) + (0, 2, 3), offset by 4. */
    fun unitBoxIndices(): ShortArray {
        val indices = ShortArray(UNIT_BOX_INDEX_COUNT)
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
}

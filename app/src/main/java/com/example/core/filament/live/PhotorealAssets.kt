package com.example.core.filament.live

import com.example.core.filament.ProceduralTextureKind

/**
 * Phase F Slice 1 — real PBR texture sets (Poly Haven, CC0) bundled in
 * `app/src/main/assets/filament/`.
 *
 * Pure Kotlin mapping (no Filament classes, no Android classes) so unit
 * tests can pin it without native code. The renderer loads the files
 * with BitmapFactory and uploads them itself (see
 * [FilamentKitchenRenderer]).
 *
 * Kind → set: WOOD→kitchen_wood, MARBLE→marble_01,
 * BRUSHED_METAL→metal_plate, STONE_SPECKLE→floor_tiles_06 (slate/concrete
 * floors read as grey tiles). GRANITE and PLAIN keep the procedural
 * textures — a dark granite countertop must not turn into white marble.
 *
 * Normal maps are the OpenGL convention (`nor_gl`), which is what
 * Filament expects. Roughness maps are grayscale JPEGs (the shader reads
 * the `.g` channel, as it already did for the procedural roughness map).
 */
data class RealTextureSet(
    /** sRGB albedo, 512 px JPEG. */
    val albedoAsset: String,
    /** Tangent-space normal map, 512 px PNG (lossless — JPEG artefacts read as shading noise). */
    val normalAsset: String,
    /** Linear grayscale roughness, 512 px JPEG. */
    val roughnessAsset: String,
)

object PhotorealAssets {

    /** HDRI for the runtime IBL prefilter (1k, kept full-size — IBL needs dynamic range, not pixels). */
    const val HDRI_ASSET: String = "filament/studio_small_09_1k.hdr"

    private const val DIR: String = "filament"

    private val SETS: Map<ProceduralTextureKind, RealTextureSet> = mapOf(
        ProceduralTextureKind.WOOD to RealTextureSet(
            albedoAsset = "$DIR/kitchen_wood_diff.jpg",
            normalAsset = "$DIR/kitchen_wood_nor_gl.png",
            roughnessAsset = "$DIR/kitchen_wood_rough.jpg",
        ),
        ProceduralTextureKind.MARBLE to RealTextureSet(
            albedoAsset = "$DIR/marble_01_diff.jpg",
            normalAsset = "$DIR/marble_01_nor_gl.png",
            roughnessAsset = "$DIR/marble_01_rough.jpg",
        ),
        ProceduralTextureKind.BRUSHED_METAL to RealTextureSet(
            albedoAsset = "$DIR/metal_plate_diff.jpg",
            normalAsset = "$DIR/metal_plate_nor_gl.png",
            roughnessAsset = "$DIR/metal_plate_rough.jpg",
        ),
        ProceduralTextureKind.STONE_SPECKLE to RealTextureSet(
            albedoAsset = "$DIR/floor_tiles_06_diff.jpg",
            normalAsset = "$DIR/floor_tiles_06_nor_gl.png",
            roughnessAsset = "$DIR/floor_tiles_06_rough.jpg",
        ),
    )

    /** Null means "no real set for this kind — keep the procedural textures". */
    fun realTextureSetFor(kind: ProceduralTextureKind): RealTextureSet? = SETS[kind]
}

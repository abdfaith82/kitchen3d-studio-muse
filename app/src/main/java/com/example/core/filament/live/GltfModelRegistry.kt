package com.example.core.filament.live

import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import kotlin.math.cos
import kotlin.math.sin

/**
 * Phase F Slice 2 — detailed glTF models replacing boxes in the Filament
 * live view.
 *
 * Pure Kotlin (no Filament classes, no Android classes) so unit tests
 * can pin every mapping and every piece of fit math without native code.
 * The renderer ([FilamentKitchenRenderer] + [GltfModelLoader]) owns the
 * native side: it loads these assets with gltfio and instances them.
 *
 * Models are CC BY 4.0 from vinish.dev (see
 * `app/src/main/assets/filament/ATTRIBUTION.md`): one GLB per model,
 * real size in metres, +Y up, facing +Z, standing on the ground at the
 * origin. The AABB sizes/centres below were measured from the bundled
 * GLBs (see `~/workspace/filament-verify/glb_aabb.py`); the renderer's
 * runtime AABB (from `FilamentAsset.getBoundingBox()`) is authoritative
 * for the fit — these constants only feed the mapper (stool heights) and
 * the tests.
 */
enum class GltfModelId(
    /** Path under `app/src/main/assets/`. */
    val assetPath: String,
    val displayName: String,
    /** Measured AABB size in mm (W, H, D). */
    val aabbSizeMm: FloatArray,
    /** Measured AABB centre in mm (local model space). */
    val aabbCenterMm: FloatArray,
) {
    KITCHEN_ISLAND(
        "filament/models/kitchen-island.glb",
        "Kitchen Island",
        floatArrayOf(1900f, 920f, 977f),
        floatArrayOf(0f, 460f, -141f),
    ),
    BREAKFAST_BAR(
        "filament/models/breakfast-bar.glb",
        "Breakfast Bar",
        floatArrayOf(1400f, 1020f, 420f),
        floatArrayOf(0f, 510f, 0f),
    ),
    STOOL_SWIVEL(
        "filament/models/swivel-bar-stool.glb",
        "Swivel Bar Stool",
        floatArrayOf(440f, 934f, 455f),
        floatArrayOf(0f, 467f, -8f),
    ),
    STOOL_UPHOLSTERED(
        "filament/models/upholstered-counter-stool.glb",
        "Upholstered Counter Stool",
        floatArrayOf(468f, 1021f, 463f),
        floatArrayOf(0f, 510f, 2f),
    ),
}

/** One stool prop placement, in millimetres (mapper space). */
data class StoolPlacement(
    val modelId: GltfModelId,
    /** Centre of the stool's AABB in mm (room corner origin, Y up). */
    val centerMm: Vector3,
    /** The stool faces the island: same rotation as the island element. */
    val rotationYDeg: Float,
)

/** What the renderer does with each [LiveModel] once it knows which assets actually loaded. */
data class ResolvedPlacements(
    /** Models whose asset loaded: instance them. */
    val toInstance: List<LiveModel>,
    /** Models whose asset failed: render these box parts instead — never a hole, never a crash. */
    val fallbackParts: List<LivePart>,
)

object GltfModelRegistry {

    /** Element types whose whole box is replaced by a glTF model (MEDIUM tier and up). */
    fun modelForElementType(type: KitchenElementType): GltfModelId? = when (type) {
        KitchenElementType.ISLAND_COUNTER -> GltfModelId.KITCHEN_ISLAND
        KitchenElementType.BREAKFAST_BAR -> GltfModelId.BREAKFAST_BAR
        else -> null
    }

    /** Which stool model dresses an island / breakfast bar (counter stools for islands, bar stools for bars). */
    fun stoolModelFor(type: KitchenElementType): GltfModelId? = when (type) {
        KitchenElementType.ISLAND_COUNTER -> GltfModelId.STOOL_UPHOLSTERED
        KitchenElementType.BREAKFAST_BAR -> GltfModelId.STOOL_SWIVEL
        else -> null
    }

    /** LOW stays the Phase B look: plain boxes only — no GLB load, no extra parts. */
    fun modelsEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

    /** Detailed doors / fridge / hood / pendant parts (pure box assemblies, no GLB). */
    fun detailedPartsEnabled(quality: PhotorealQuality): Boolean = quality != PhotorealQuality.LOW

    /** The faucet is HIGH-only: one more reason for the top tier, and MEDIUM stays lean. */
    fun faucetEnabled(quality: PhotorealQuality): Boolean = quality == PhotorealQuality.HIGH

    /**
     * Stools per island / breakfast bar. MEDIUM gets two; HIGH adds a
     * third on wide (≥ 2000 mm) islands. LOW gets none.
     */
    fun stoolCount(widthMm: Float, quality: PhotorealQuality): Int = when (quality) {
        PhotorealQuality.LOW -> 0
        PhotorealQuality.MEDIUM -> 2
        PhotorealQuality.HIGH -> if (widthMm >= 2000f) 3 else 2
    }

    /**
     * Stool placements for one island / breakfast-bar element, in
     * millimetres. Stools stand on the floor along the seating overhang
     * side (local −Z: the side the island model overhangs, opposite the
     * doors), spaced 700 mm apart, facing the island (+Z local, i.e.
     * the element's rotation). The centre Y is the model's AABB half
     * height — the loader's fit centres the AABB there.
     */
    fun stoolPlacements(element: KitchenElement, quality: PhotorealQuality): List<StoolPlacement> {
        val modelId = stoolModelFor(element.type) ?: return emptyList()
        val count = stoolCount(element.dimensions.x, quality)
        if (count <= 0) return emptyList()
        val theta = Math.toRadians(element.rotationY.toDouble()).toFloat()
        val cosT = cos(theta)
        val sinT = sin(theta)
        // Local +X maps to (cos θ, 0, −sin θ); local +Z (front) maps to (sin θ, 0, cos θ)
        // — the same convention as FilamentLiveSceneMapper.composeTransform.
        val zLocal = -(element.dimensions.z * 0.5f + 300f)
        val yMm = modelId.aabbSizeMm[1] * 0.5f
        return (0 until count).map { i ->
            val xLocal = (i - (count - 1) / 2f) * 700f
            val worldX = element.position.x + xLocal * cosT + zLocal * sinT
            val worldZ = element.position.z + xLocal * -sinT + zLocal * cosT
            StoolPlacement(modelId, Vector3(worldX, yMm, worldZ), element.rotationY)
        }
    }

    /**
     * Pure placement resolution: a model whose asset loaded is instanced;
     * a model whose asset failed (missing / corrupt / out of memory)
     * renders its fallback box parts instead. The renderer feeds
     * [loadedIds] from what [GltfModelLoader] actually loaded — a
     * missing file can never leave a hole in the scene.
     */
    fun resolvePlacements(models: List<LiveModel>, loadedIds: Set<GltfModelId>): ResolvedPlacements {
        val toInstance = ArrayList<LiveModel>()
        val fallbackParts = ArrayList<LivePart>()
        for (model in models) {
            if (model.modelId in loadedIds) {
                toInstance.add(model)
            } else {
                fallbackParts.addAll(model.fallbackParts)
            }
        }
        return ResolvedPlacements(toInstance, fallbackParts)
    }

    // -- Fit math (pure, column-major 4x4 like composeTransform) -------------

    /**
     * Root transform that fits a loaded asset onto an element:
     * `T(elementCentre) · Ry(rotationY) · S(fitSize / aabbSize) · T(−aabbCentre)`.
     * The `T(−aabbCentre)` term matters: the island model's AABB centre
     * is 141 mm off its origin on Z (seating overhang), so without it
     * the island would sit shifted towards its doors.
     *
     * With `aabbCentre = 0` and a unit `aabbSize` (1, 1, 1) this is exactly
     * [FilamentLiveSceneMapper.composeTransform] (pinned by test): the fit
     * scale is then `fitSize / 1 = fitSize`, the same scale composeTransform
     * bakes in. (A centred AABB with `aabbSize == fitSize` is NOT the same
     * — there the fit scale is 1, not `fitSize`.)
     */
    fun fitTransform(
        centerM: FloatArray,
        fitSizeM: FloatArray,
        rotationYDeg: Float,
        aabbCenterM: FloatArray,
        aabbSizeM: FloatArray,
    ): FloatArray {
        val scale = FloatArray(3) { i ->
            val a = aabbSizeM[i]
            if (a > 1e-6f) fitSizeM[i] / a else 1f
        }
        val rad = Math.toRadians(rotationYDeg.toDouble()).toFloat()
        val c = cos(rad)
        val s = sin(rad)
        // T(center) · Ry · S
        val m = FloatArray(16)
        m[0] = c * scale[0]
        m[1] = 0f
        m[2] = -s * scale[0]
        m[3] = 0f
        m[4] = 0f
        m[5] = scale[1]
        m[6] = 0f
        m[7] = 0f
        m[8] = s * scale[2]
        m[9] = 0f
        m[10] = c * scale[2]
        m[11] = 0f
        m[12] = centerM[0]
        m[13] = centerM[1]
        m[14] = centerM[2]
        m[15] = 1f
        // · T(−aabbCentre): the translation column becomes
        // centre + (Ry · S) · (−aabbCentre).
        val nc = floatArrayOf(-aabbCenterM[0], -aabbCenterM[1], -aabbCenterM[2])
        val ox = m[0] * nc[0] + m[4] * nc[1] + m[8] * nc[2]
        val oy = m[1] * nc[0] + m[5] * nc[1] + m[9] * nc[2]
        val oz = m[2] * nc[0] + m[6] * nc[1] + m[10] * nc[2]
        m[12] = centerM[0] + ox
        m[13] = centerM[1] + oy
        m[14] = centerM[2] + oz
        return m
    }

    /** Applies a column-major 4×4 matrix to a point (test helper + fit checks). */
    fun applyMatrix(matrix: FloatArray, point: FloatArray): FloatArray = floatArrayOf(
        matrix[0] * point[0] + matrix[4] * point[1] + matrix[8] * point[2] + matrix[12],
        matrix[1] * point[0] + matrix[5] * point[1] + matrix[9] * point[2] + matrix[13],
        matrix[2] * point[0] + matrix[6] * point[1] + matrix[10] * point[2] + matrix[14],
    )
}

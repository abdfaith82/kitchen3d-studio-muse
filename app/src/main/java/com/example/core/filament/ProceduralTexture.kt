package com.example.core.filament

import com.example.core.math.Vector3
import com.example.domain.model.FinishCategory
import com.example.domain.model.MaterialFinish
import kotlin.math.abs
import kotlin.math.pow

/**
 * Phase B Slice 4 — deterministic procedural textures (pure Kotlin, no
 * Android APIs, so unit tests can check them on the JVM).
 *
 * Audit findings 8/10: [MaterialFinish] carried only colour/roughness/
 * metallic, and the exporter's wood/marble "veins" were periodic `sin()`
 * functions that repeated identically every ~1 m. Both are fixed here:
 *
 *  - Value noise + fBm (fractal Brownian motion) over a hashed integer
 *    lattice. The hash has no period inside the int range, so a pattern
 *    sampled 1 m apart is a different pattern — never a repeat. Every
 *    function takes a fixed seed, so renders are reproducible.
 *  - One [ProceduralTextureKind] per finish, used both by the CPU
 *    exporter ([OffscreenRenderer4K.evaluateProceduralSurfaceAlbedo])
 *    and by the Filament live view, which uploads the same noise as
 *    base-colour + roughness textures ([generateBaseColorTexture] /
 *    [generateRoughnessTexture]).
 *
 * Coordinates are millimetres in the exporter (hit points) and a 1 m
 * tile in texture space (u/v * 1000 mm), so grain scale is the same in
 * both paths: roughly one texture tile per metre of surface.
 */
enum class ProceduralTextureKind {
    WOOD,
    MARBLE,
    GRANITE,
    BRUSHED_METAL,
    STONE_SPECKLE,
    PLAIN,
}

object ProceduralTexture {

    /** Pixels per side of a generated live-view texture (128 keeps first-open fast). */
    const val TEXTURE_SIZE_PX: Int = 128

    /** One texture tile covers this many millimetres of surface. */
    const val TILE_MM: Float = 1000f

    const val SEED_WOOD: Int = 101
    const val SEED_MARBLE: Int = 202
    const val SEED_FLOOR_MARBLE: Int = 212
    const val SEED_GRANITE: Int = 303
    const val SEED_BRUSHED: Int = 404
    const val SEED_STONE: Int = 505
    const val SEED_FOLIAGE: Int = 606
    const val SEED_PLAIN: Int = 707

    // -- Noise core -----------------------------------------------------------

    /**
     * Realism fix (a) — deterministic per-element texture seed.
     *
     * The Phase C royal render showed every oak door with the same
     * vertical stripe tiling: one 500 mm texture tile per part, the
     * same seed everywhere. A seed derived from the element id (FNV-1a,
     * stable across runs and platforms — never [String.hashCode], whose
     * algorithm is an implementation detail) offsets the Perlin
     * sampling per element, so adjacent cabinets read as different
     * boards. Never random per frame: the same id always gives the
     * same seed. 0 is reserved for "legacy / no offset" and never
     * returned.
     */
    fun seedForId(id: String): Int {
        var h = 0x811c9dc5.toInt()
        for (ch in id) {
            h = h xor ch.code
            h *= 0x01000193.toInt()
        }
        val seed = h and 0x7FFFFFFF
        return if (seed == 0) 1 else seed
    }

    /**
     * Deterministic 0..1 hash of an integer lattice point. Integer
     * arithmetic wraps, but the output never repeats on any scale a
     * kitchen can reach (no period below 2^31 lattice steps).
     */
    fun hash2(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h shr 13)) * 1274126177
        h = h xor (h shr 16)
        return ((h and 0x7FFFFFFF) % 10000) / 10000f
    }

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    /** Classic value noise: bilinear interpolation of hashed corners. */
    fun valueNoise2(x: Float, y: Float, seed: Int): Float {
        val ix = kotlin.math.floor(x).toInt()
        val iy = kotlin.math.floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val sx = smooth(fx)
        val sy = smooth(fy)
        val a = hash2(ix, iy, seed)
        val b = hash2(ix + 1, iy, seed)
        val c = hash2(ix, iy + 1, seed)
        val d = hash2(ix + 1, iy + 1, seed)
        val ab = a + (b - a) * sx
        val cd = c + (d - c) * sx
        return ab + (cd - ab) * sy
    }

    /** fBm: 4 octaves of value noise, normalised to roughly 0..1. */
    fun fbm2(x: Float, y: Float, octaves: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (o in 0 until octaves) {
            sum += valueNoise2(x * freq, y * freq, seed + o * 31) * amp
            norm += amp
            amp *= 0.5f
            freq *= 2.03f
        }
        return (sum / norm).coerceIn(0f, 1f)
    }

    // -- Per-material samplers (all take a hit point in millimetres) ----------

    /**
     * Wood grain multiplier, ~0.72..1.12 like the old `sin()` ring, but
     * domain-warped fBm: the warp breaks the ring period, and the grain
     * runs along X with a slow warp across the board. [relief] is the
     * material's `bumpDepth` (0..1): deeper relief = stronger grain.
     * A floor of 0.45 keeps grain visible on materials that declare no
     * relief at all.
     */
    fun woodGrainFactor(p: Vector3, relief: Float, seed: Int = SEED_WOOD): Float {
        val warp = fbm2(p.x * 0.0016f, p.z * 0.0016f, 3, seed)
        val streak = fbm2(p.x * 0.0022f + warp * 3.0f, p.y * 0.030f + p.z * 0.0022f, 4, seed + 7)
        val amp = 0.05f + 0.09f * relief.coerceIn(0f, 1f)
        val micro = fbm2(p.x * 0.05f, p.y * 0.05f, 2, seed + 13)
        return (0.90f + (streak - 0.5f) * 2f * amp + (micro - 0.5f) * 0.05f).coerceIn(0.72f, 1.12f)
    }

    /**
     * Marble veins as (primary, secondary, fine) masks in 0..1. Ridged
     * fBm (`1 - |2n - 1|`) gives thin, branching veins instead of the
     * old evenly spaced `sin()` stripes; the domain warp bends them so
     * no two metres look alike. The high powers keep the veins thin:
     * at power 12 half the surface would read as vein (measured on a
     * 4 m × 4 m grid); 32/40/48 keeps coverage near 20%/16%/14%.
     */
    fun marbleVeins(p: Vector3, seed: Int = SEED_MARBLE): Triple<Float, Float, Float> {
        val warp = fbm2(p.x * 0.0012f, p.z * 0.0012f, 3, seed)
        val w2 = fbm2(p.x * 0.0021f + warp * 2f, p.z * 0.0021f + p.y * 0.001f, 3, seed + 5)
        val primary = (1f - abs(2f * w2 - 1f)).pow(32f)
        val w3 = fbm2(p.x * 0.0035f, p.z * 0.0035f + warp, 3, seed + 11)
        val secondary = (1f - abs(2f * w3 - 1f)).pow(40f)
        val w4 = fbm2(p.x * 0.009f, p.z * 0.009f, 2, seed + 17)
        val fine = (1f - abs(2f * w4 - 1f)).pow(48f)
        return Triple(primary, secondary, fine)
    }

    /**
     * Black Galaxy granite flecks: thresholded fBm, 0 on most of the
     * surface, rising to 1 at sparse mineral specks.
     */
    fun graniteFleck(p: Vector3, seed: Int = SEED_GRANITE): Float {
        val n = fbm2(p.x * 0.045f, p.z * 0.045f, 3, seed)
        return ((n - 0.68f) / 0.32f).coerceIn(0f, 1f)
    }

    /**
     * Brushed-metal streak, roughly -0.04..+0.04 like the old `sin()`
     * brush, but fBm: fine lines along Y whose strength grows with the
     * material's `anisotropy` (0 = plain steel, 0.85 = brushed 304).
     */
    fun brushedStreak(p: Vector3, anisotropy: Float, seed: Int = SEED_BRUSHED): Float {
        val n = fbm2(p.x * 0.004f, p.y * 0.11f, 3, seed)
        return (n - 0.5f) * 2f * 0.04f * (1f + anisotropy.coerceIn(0f, 1f))
    }

    /** Fine speckle for slate / microcement / terrazzo, roughly -0.05..+0.05. */
    fun stoneSpeckle(p: Vector3, seed: Int = SEED_STONE): Float {
        return (fbm2(p.x * 0.03f, p.z * 0.03f, 3, seed) - 0.5f) * 0.10f
    }

    /** Low-amplitude foliage variation for the staging-plant boxes. */
    fun foliageVariation(p: Vector3, seed: Int = SEED_FOLIAGE): Float {
        return (fbm2(p.x * 0.02f, p.y * 0.02f, 3, seed) - 0.5f) * 0.16f
    }

    // -- Finish → kind ----------------------------------------------------------

    fun textureKindForFinish(finish: MaterialFinish): ProceduralTextureKind {
        val id = finish.id.lowercase()
        return when {
            id.contains("granite") -> ProceduralTextureKind.GRANITE
            id.contains("oak") || id.contains("walnut") || id.contains("ash") ||
                id.contains("elm") || id.contains("wood") || id.contains("parquet") ||
                id.contains("herringbone") -> ProceduralTextureKind.WOOD
            id.contains("carrara") || id.contains("calacatta") || id.contains("marble") ||
                id.contains("terrazzo") || id.contains("travertine") ||
                id.contains("emperador") -> ProceduralTextureKind.MARBLE
            id.contains("stainless") || id.contains("brass") -> ProceduralTextureKind.BRUSHED_METAL
            id.contains("slate") || id.contains("concrete") -> ProceduralTextureKind.STONE_SPECKLE
            finish.category == FinishCategory.WOOD -> ProceduralTextureKind.WOOD
            finish.category == FinishCategory.STONE -> ProceduralTextureKind.MARBLE
            finish.category == FinishCategory.METAL -> ProceduralTextureKind.BRUSHED_METAL
            else -> ProceduralTextureKind.PLAIN
        }
    }

    // -- Live-view texture generation -------------------------------------------
    //
    // The base-colour texture is a MODULATION map (mostly ~1.0): the
    // Filament material multiplies it by the finish's linear base colour,
    // so the catalogue colour stays exact and the noise only adds grain /
    // veins / flecks. The roughness texture is an absolute grey map
    // (roughness × variation), read through the material's `.g` channel.

    /**
     * RGBA modulation texture for [finish], one tile per metre. The same
     * noise functions as the exporter, sampled at (u * 1000 mm,
     * v * 1000 mm), so the live view and the 4K export agree on grain.
     *
     * Realism fix (a): [seed] is a per-element offset (see
     * [seedForId], carried on the part as `textureSeed`); 0 is the
     * legacy shared texture, byte-identical to the unseeded call.
     * Only WOOD and MARBLE honour the offset — the two kinds whose
     * tiling repeats visibly door to door; other kinds ignore it so a
     * renderer that keys textures by seed does not multiply textures
     * for finishes that never repeat.
     */
    fun generateBaseColorTexture(finish: MaterialFinish, size: Int = TEXTURE_SIZE_PX, seed: Int = 0): ByteArray =
        generateBaseColorTexture(textureKindForFinish(finish), finish, size, seed)

    /** Same as [generateBaseColorTexture] but with an explicit [kind] (the renderer already knows it). */
    fun generateBaseColorTexture(kind: ProceduralTextureKind, finish: MaterialFinish, size: Int = TEXTURE_SIZE_PX, seed: Int = 0): ByteArray {
        val bytes = ByteArray(size * size * 4)
        var i = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p = Vector3(
                    (x.toFloat() / size) * TILE_MM,
                    (y.toFloat() / size) * TILE_MM,
                    0f,
                )
                val (r, g, b) = modulationFor(kind, finish, p, seed)
                bytes[i++] = (r.coerceIn(0f, 1f) * 255f).toInt().toByte()
                bytes[i++] = (g.coerceIn(0f, 1f) * 255f).toInt().toByte()
                bytes[i++] = (b.coerceIn(0f, 1f) * 255f).toInt().toByte()
                bytes[i++] = 255.toByte()
            }
        }
        return bytes
    }

    /** Grey roughness texture for [finish] (same layout as [generateBaseColorTexture]). */
    fun generateRoughnessTexture(finish: MaterialFinish, size: Int = TEXTURE_SIZE_PX, seed: Int = 0): ByteArray =
        generateRoughnessTexture(textureKindForFinish(finish), finish, size, seed)

    /** Same as [generateRoughnessTexture] but with an explicit [kind]. */
    fun generateRoughnessTexture(kind: ProceduralTextureKind, finish: MaterialFinish, size: Int = TEXTURE_SIZE_PX, seed: Int = 0): ByteArray {
        val bytes = ByteArray(size * size * 4)
        var i = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p = Vector3(
                    (x.toFloat() / size) * TILE_MM,
                    (y.toFloat() / size) * TILE_MM,
                    0f,
                )
                val v = roughnessFor(kind, finish, p, seed).coerceIn(0.04f, 1f)
                val byte = (v * 255f).toInt().toByte()
                bytes[i++] = byte
                bytes[i++] = byte
                bytes[i++] = byte
                bytes[i++] = 255.toByte()
            }
        }
        return bytes
    }

    /** Base-colour modulation (r, g, b), each ~1.0, for one texel. */
    internal fun modulationFor(kind: ProceduralTextureKind, finish: MaterialFinish, p: Vector3, seed: Int = 0): Triple<Float, Float, Float> {
        return when (kind) {
            ProceduralTextureKind.WOOD -> {
                val f = woodGrainFactor(p, finish.bumpDepth, SEED_WOOD + seed)
                Triple(f, f, f)
            }
            ProceduralTextureKind.MARBLE -> {
                val (primary, secondary, fine) = marbleVeins(p, SEED_MARBLE + seed)
                // Gold veins (primary + fine), grey veins (secondary) —
                // the same tints the exporter blends into the albedo.
                val r = 1f - primary * 0.30f * 0.24f - secondary * 0.22f * 0.55f - fine * 0.14f * 0.24f
                val g = 1f - primary * 0.30f * 0.40f - secondary * 0.22f * 0.52f - fine * 0.14f * 0.40f
                val b = 1f - primary * 0.30f * 0.66f - secondary * 0.22f * 0.48f - fine * 0.14f * 0.66f
                Triple(r, g, b)
            }
            ProceduralTextureKind.GRANITE -> {
                val fleck = graniteFleck(p)
                val f = 1f + fleck * 0.35f
                Triple(f, f * 0.92f, f * 0.80f)
            }
            ProceduralTextureKind.BRUSHED_METAL -> {
                val s = brushedStreak(p, finish.anisotropy)
                val f = 1f + s
                Triple(f, f, f)
            }
            ProceduralTextureKind.STONE_SPECKLE -> {
                val s = stoneSpeckle(p)
                val f = 1f + s
                Triple(f, f, f)
            }
            ProceduralTextureKind.PLAIN -> {
                val s = (fbm2(p.x * 0.008f, p.y * 0.008f, 2, SEED_PLAIN) - 0.5f) * 0.04f
                val f = 1f + s
                Triple(f, f, f)
            }
        }
    }

    /** Absolute roughness (0..1) for one texel. */
    internal fun roughnessFor(kind: ProceduralTextureKind, finish: MaterialFinish, p: Vector3, seed: Int = 0): Float {
        val base = finish.roughness.coerceIn(0.04f, 1f)
        // Relief deepens the roughness contrast: a carved oak door reads
        // rougher in its grooves than on its ridges; a polished marble
        // slab barely varies at all.
        val relief = 0.30f + 0.70f * finish.bumpDepth.coerceIn(0f, 1f)
        return when (kind) {
            ProceduralTextureKind.WOOD -> base * (1f + (woodGrainFactor(p, finish.bumpDepth, SEED_WOOD + seed) - 0.90f) * relief)
            ProceduralTextureKind.MARBLE -> {
                val (primary, _, _) = marbleVeins(p, SEED_MARBLE + seed)
                base * (1f - primary * 0.15f)
            }
            ProceduralTextureKind.GRANITE -> base * (1f + graniteFleck(p) * 0.20f)
            ProceduralTextureKind.BRUSHED_METAL -> base * (1f + brushedStreak(p, finish.anisotropy) * 2f)
            ProceduralTextureKind.STONE_SPECKLE -> base * (1f + stoneSpeckle(p))
            ProceduralTextureKind.PLAIN -> base * (1f + (fbm2(p.x * 0.008f, p.y * 0.008f, 2, SEED_PLAIN) - 0.5f) * 0.04f)
        }
    }
}

package com.example

import com.example.core.filament.PbrMaterial
import com.example.core.filament.ProceduralTexture
import com.example.core.filament.ProceduralTextureKind
import com.example.core.filament.live.FilamentLiveMaterial
import com.example.core.filament.live.FilamentLiveMesh
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.geometry.AutomaticFillerEngine
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Phase B Slice 4 — textures + materials.
 *
 * Audit findings 8/10: the exporter's wood/marble patterns were periodic
 * `sin()` functions repeating every ~1 m, and `PbrMaterial.anisotropy` /
 * `bumpDepth` were stored but never read. These tests pin the fixes
 * without a GPU: noise non-periodicity (sampled 1 m apart), the
 * relief/anisotropy reads, the texture cache inputs, the explicit glass
 * property (rename-proof), and the live material/mesh wiring. The real
 * visual proof is the phone pass — these only guard what can be checked
 * on the JVM.
 */
class Slice4TexturesTest {

    // -- Noise: deterministic -----------------------------------------------

    @Test
    fun `noise is deterministic for the same input and seed`() {
        val p = Vector3(1234f, 300f, 567f)
        assertEquals(
            ProceduralTexture.woodGrainFactor(p, 0.55f),
            ProceduralTexture.woodGrainFactor(p, 0.55f),
            0.0001f,
        )
        assertEquals(
            ProceduralTexture.marbleVeins(p).first,
            ProceduralTexture.marbleVeins(p).first,
            0.0001f,
        )
        assertEquals(
            ProceduralTexture.valueNoise2(3.7f, 8.2f, 101),
            ProceduralTexture.valueNoise2(3.7f, 8.2f, 101),
            0.0001f,
        )
        // A different seed is a different pattern.
        assertNotEquals(
            ProceduralTexture.valueNoise2(3.7f, 8.2f, 101),
            ProceduralTexture.valueNoise2(3.7f, 8.2f, 202),
            0.001f,
        )
    }

    // -- Noise: NOT periodic every 1 m ---------------------------------------

    @Test
    fun `wood grain sampled 1 m apart differs`() {
        // 161 points along a 4 m line; compare each with the point 1 m on.
        val seq = (0..4000 step 25).map { x ->
            ProceduralTexture.woodGrainFactor(Vector3(x.toFloat(), 300f, 100f), 0.55f)
        }
        val diffs = (0 until seq.size - 40).map { abs(seq[it] - seq[it + 40]) }
        assertTrue("mean |diff| at 1 m lag = ${diffs.average()}", diffs.average() > 0.02)
        assertTrue("max |diff| at 1 m lag = ${diffs.max()}", diffs.max() > 0.05)
    }

    @Test
    fun `marble veins sampled 1 m apart differ`() {
        val seq = (0..4000 step 25).map { x ->
            ProceduralTexture.marbleVeins(Vector3(x.toFloat(), 300f, 100f)).first
        }
        val diffs = (0 until seq.size - 40).map { abs(seq[it] - seq[it + 40]) }
        assertTrue("mean |diff| at 1 m lag = ${diffs.average()}", diffs.average() > 0.05)
        val strong = diffs.count { it > 0.05 }.toDouble() / diffs.size
        assertTrue("fraction of strong diffs = $strong", strong > 0.2)
        // Veins exist but do not cover the whole surface (thin veins).
        val coverage = seq.count { it > 0.05 }.toDouble() / seq.size
        assertTrue("vein coverage = $coverage", coverage > 0.02 && coverage < 0.6)
    }

    @Test
    fun `granite flecks are sparse, not a repeating grid`() {
        var flecked = 0
        var total = 0
        for (y in 0..2000 step 50) {
            for (x in 0..2000 step 50) {
                if (ProceduralTexture.graniteFleck(Vector3(x.toFloat(), 0f, y.toFloat())) > 0f) flecked++
                total++
            }
        }
        val coverage = flecked.toDouble() / total
        assertTrue("granite fleck coverage = $coverage", coverage > 0.01 && coverage < 0.4)
    }

    // -- bumpDepth / anisotropy are actually read -----------------------------

    @Test
    fun `bumpDepth scales the wood grain relief`() {
        // Same points, relief 0 vs 1: the relief-1 pattern varies more.
        fun std(relief: Float): Double {
            val vals = ArrayList<Float>()
            for (y in 0..2000 step 100) {
                for (x in 0..2000 step 50) {
                    vals.add(ProceduralTexture.woodGrainFactor(Vector3(x.toFloat(), y.toFloat(), 100f), relief))
                }
            }
            val mean = vals.average()
            return kotlin.math.sqrt(vals.sumOf { (it - mean) * (it - mean) } / vals.size)
        }
        val flat = std(0f)
        val carved = std(1f)
        assertTrue("grain std relief=0 is $flat, relief=1 is $carved", carved > 1.8 * flat)
    }

    @Test
    fun `anisotropy scales the brushed steel streak`() {
        val line = (0..4000 step 25).map { x -> Vector3(x.toFloat(), 300f, 100f) }
        val plain = line.map { ProceduralTexture.brushedStreak(it, 0f) }
        val brushed = line.map { ProceduralTexture.brushedStreak(it, 0.85f) }
        val meanDiff = plain.zip(brushed).sumOf { abs(it.first - it.second).toDouble() } / plain.size
        assertTrue("mean |streak diff| aniso 0 vs 0.85 = $meanDiff", meanDiff > 0.005)
        assertTrue(
            "brushed max amplitude ${brushed.maxOf { abs(it) }} vs plain ${plain.maxOf { abs(it) }}",
            brushed.maxOf { abs(it) } > plain.maxOf { abs(it) },
        )
    }

    @Test
    fun `pbr presets that declare relief and anisotropy keep them`() {
        assertEquals(0.85f, PbrMaterial.CARVED_NATURAL_OAK.bumpDepth, 0.001f)
        assertEquals(0.85f, PbrMaterial.BRUSHED_STAINLESS_STEEL.anisotropy, 0.001f)
        assertEquals(0.40f, PbrMaterial.DARK_WALNUT_SATIN.bumpDepth, 0.001f)
    }

    // -- Finish -> texture kind ----------------------------------------------

    @Test
    fun `finish maps to the right procedural texture kind`() {
        assertEquals(ProceduralTextureKind.WOOD, ProceduralTexture.textureKindForFinish(MaterialFinish.NATURAL_OAK))
        assertEquals(ProceduralTextureKind.WOOD, ProceduralTexture.textureKindForFinish(MaterialFinish.PARQUET_OAK_FLOOR))
        assertEquals(ProceduralTextureKind.MARBLE, ProceduralTexture.textureKindForFinish(MaterialFinish.CARRARA_MARBLE))
        assertEquals(ProceduralTextureKind.MARBLE, ProceduralTexture.textureKindForFinish(MaterialFinish.CALACATTA_GOLD))
        assertEquals(ProceduralTextureKind.GRANITE, ProceduralTexture.textureKindForFinish(MaterialFinish.BLACK_GRANITE))
        assertEquals(ProceduralTextureKind.BRUSHED_METAL, ProceduralTexture.textureKindForFinish(MaterialFinish.STAINLESS_STEEL))
        assertEquals(ProceduralTextureKind.BRUSHED_METAL, ProceduralTexture.textureKindForFinish(MaterialFinish.BRUSHED_BRASS))
        assertEquals(ProceduralTextureKind.STONE_SPECKLE, ProceduralTexture.textureKindForFinish(MaterialFinish.GREY_SLATE_FLOOR))
        assertEquals(ProceduralTextureKind.PLAIN, ProceduralTexture.textureKindForFinish(MaterialFinish.WHITE_HIGH_GLOSS))
    }

    // -- Generated textures ----------------------------------------------------

    @Test
    fun `generated textures are deterministic and finish-specific`() {
        val oak = MaterialFinish.NATURAL_OAK
        val first = ProceduralTexture.generateBaseColorTexture(oak)
        val second = ProceduralTexture.generateBaseColorTexture(oak)
        assertEquals(128 * 128 * 4, first.size)
        assertTrue("same finish must generate identical bytes", first.contentEquals(second))
        val walnut = ProceduralTexture.generateBaseColorTexture(MaterialFinish.WALNUT_DARK)
        assertFalse("different finishes must differ", first.contentEquals(walnut))
        val plain = ProceduralTexture.generateBaseColorTexture(MaterialFinish.WHITE_HIGH_GLOSS)
        assertFalse("wood must differ from plain", first.contentEquals(plain))
        // Alpha is always opaque.
        for (i in 3 until first.size step 4) assertEquals(255.toByte(), first[i])
    }

    @Test
    fun `roughness texture tracks the finish roughness`() {
        val steel = MaterialFinish.STAINLESS_STEEL // roughness 0.22
        val bytes = ProceduralTexture.generateRoughnessTexture(steel)
        assertEquals(128 * 128 * 4, bytes.size)
        var sum = 0L
        for (i in 0 until bytes.size step 4) sum += (bytes[i].toInt() and 0xFF)
        val mean = sum.toDouble() / (bytes.size / 4) / 255.0
        assertTrue("mean roughness $mean should be near 0.22", abs(mean - 0.22) < 0.08)
        // R, G, B channels agree (grey map).
        for (i in 0 until bytes.size step 4) {
            assertEquals(bytes[i], bytes[i + 1])
            assertEquals(bytes[i], bytes[i + 2])
        }
    }

    // -- Glass: explicit type property, rename-proof ----------------------------

    @Test
    fun `glass front types are exactly the old name check set`() {
        val glass = listOf(
            KitchenElementType.WALL_HORIZONTAL_BI_FOLD_100,
            KitchenElementType.WALL_GLASS_DOOR,
            KitchenElementType.WALL_GLASS_BLACK_FRAME,
            KitchenElementType.WALL_CORNER_DIAGONAL_65,
            KitchenElementType.BRIDGE_GLASS_LED_90,
            KitchenElementType.TALL_GLASS_VITRINE_LED,
            KitchenElementType.TALL_DOUBLE_VITRINE_LED,
            KitchenElementType.TALL_NICHE_DISPLAY_COLUMN,
            KitchenElementType.PENINSULA_LIT_NICHES,
            KitchenElementType.BUILTIN_OVEN,
        )
        for (type in glass) assertTrue("$type must be glass-front", type.isGlassFront)
        for (type in KitchenElementType.entries) {
            if (type !in glass) assertFalse("$type must NOT be glass-front", type.isGlassFront)
        }
    }

    @Test
    fun `renaming never changes glassness in the live mapper`() {
        // A vitrine renamed to something plain stays glass (glossy door).
        val vitrine = KitchenElement(
            id = "v1",
            name = "خزانة عادية",
            type = KitchenElementType.WALL_GLASS_DOOR,
            position = Vector3(1000f, 1450f, 300f),
            dimensions = Vector3(800f, 720f, 350f),
            material = MaterialFinish.NATURAL_OAK,
        )
        val glassDoor = FilamentLiveSceneMapper.mapElement(vitrine).first { it.label.endsWith(":door") }
        assertEquals(0.05f, glassDoor.roughness, 0.001f)
        assertEquals(ProceduralTextureKind.PLAIN, glassDoor.textureKind)
        // A plain cabinet renamed to contain "زجاج" does NOT become glass.
        val plain = KitchenElement(
            id = "p1",
            name = "خزانة زجاج فاخرة",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
        )
        val woodDoor = FilamentLiveSceneMapper.mapElement(plain).first { it.label.endsWith(":door") }
        assertEquals(0.55f, woodDoor.roughness, 0.001f)
        assertEquals(ProceduralTextureKind.WOOD, woodDoor.textureKind)
    }

    // -- Drawer / filler: explicit type properties -------------------------------

    @Test
    fun `drawer units are the three adraj types only`() {
        assertTrue(KitchenElementType.BASE_3_DRAWERS.isDrawerUnit)
        assertTrue(KitchenElementType.BASE_3_DRAWERS_90.isDrawerUnit)
        assertTrue(KitchenElementType.BASE_4_DRAWERS.isDrawerUnit)
        assertFalse(KitchenElementType.BASE_SINGLE_DOOR.isDrawerUnit)
        // Preserved old semantics: "درجين" never matched "أدراج".
        assertFalse(KitchenElementType.BASE_2_DEEP_DRAWERS.isDrawerUnit)
    }

    @Test
    fun `filler detection is by type, not by name`() {
        val filler = KitchenElement(
            id = "f1",
            name = "قطعة عادية",
            type = KitchenElementType.BASE_FILLER_STRIP,
            position = Vector3(100f, 0f, 300f),
        )
        assertTrue(AutomaticFillerEngine.isFillerElement(filler))
        val renamedPlain = KitchenElement(
            id = "c1",
            name = "فيلر خشبي",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(100f, 0f, 300f),
        )
        assertFalse(AutomaticFillerEngine.isFillerElement(renamedPlain))
        val generated = KitchenElement(
            id = "filler_9",
            name = "قطعة عادية",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(100f, 0f, 300f),
        )
        assertTrue(AutomaticFillerEngine.isFillerElement(generated))
    }

    // -- Live material / mesh wiring ---------------------------------------------

    @Test
    fun `live material samples textures and honours anisotropy`() {
        val source = FilamentLiveMaterial.SOURCE
        assertTrue(source.contains("baseColorMap"))
        assertTrue(source.contains("roughnessMap"))
        assertTrue(source.contains("getUV0()"))
        assertTrue(source.contains("material.anisotropy = materialParams.anisotropy"))
        assertTrue(source.contains("texture(materialParams.baseColorMap"))
        assertTrue(source.contains("material.roughness = clamp("))
        assertTrue(source.contains("shadingModel : lit"))
    }

    @Test
    fun `unit box mesh carries UVs in zero to one`() {
        assertEquals(9, FilamentLiveMesh.FLOATS_PER_VERTEX)
        assertEquals(36, FilamentLiveMesh.STRIDE_BYTES)
        assertEquals(28, FilamentLiveMesh.UV_OFFSET_BYTES)
        val verts = FilamentLiveMesh.unitBoxVertices()
        assertEquals(24 * 9, verts.size)
        for (v in 0 until 24) {
            val u = verts[v * 9 + 7]
            val w = verts[v * 9 + 8]
            assertTrue("u=$u", u == 0f || u == 1f)
            assertTrue("v=$w", w == 0f || w == 1f)
        }
    }

    @Test
    fun `material parameters pass through to live parts`() {
        val steel = KitchenElement(
            id = "fridge",
            name = "Fridge",
            type = KitchenElementType.REFRIGERATOR_FROST,
            position = Vector3(500f, 0f, 300f),
            dimensions = Vector3(700f, 2000f, 650f),
            material = MaterialFinish.STAINLESS_STEEL,
        )
        val carcass = FilamentLiveSceneMapper.mapElement(steel).first { it.label.endsWith(":carcass") }
        assertEquals(ProceduralTextureKind.BRUSHED_METAL, carcass.textureKind)
        assertEquals(0.60f, carcass.anisotropy, 0.001f)
        assertEquals(0.10f, carcass.bumpDepth, 0.001f)
        val oak = KitchenElement(
            id = "base60",
            name = "Base 60",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.BLACK_GRANITE,
        )
        val parts = FilamentLiveSceneMapper.mapElement(oak)
        val oakCarcass = parts.first { it.label.endsWith(":carcass") }
        assertEquals(ProceduralTextureKind.WOOD, oakCarcass.textureKind)
        assertEquals(0.55f, oakCarcass.bumpDepth, 0.001f)
        val top = parts.first { it.label.endsWith(":countertop") }
        assertEquals(ProceduralTextureKind.GRANITE, top.textureKind)
    }
}

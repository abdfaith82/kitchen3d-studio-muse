package com.example

import com.example.core.filament.ProceduralTextureKind
import com.example.core.filament.live.FilamentLiveMaterial
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.PhotorealAssets
import com.example.core.filament.live.PhotorealQuality
import com.example.core.filament.live.settingsForQuality
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase F Slice 1 — photoreal foundation: LED-strip mapping, the
 * kind→real-asset mapping, the quality→view-settings mapping, and the
 * material source carrying the normal/emissive samplers.
 *
 * Positions are in millimetres in the domain model and in metres in
 * [FilamentLiveSceneMapper.LivePart] (centerM / sizeM).
 */
class PhotorealSlice1Test {

    // --- PhotorealQuality ---

    @Test
    fun `quality cycles LOW MEDIUM HIGH LOW`() {
        assertEquals(PhotorealQuality.MEDIUM, PhotorealQuality.LOW.next())
        assertEquals(PhotorealQuality.HIGH, PhotorealQuality.MEDIUM.next())
        assertEquals(PhotorealQuality.LOW, PhotorealQuality.HIGH.next())
    }

    @Test
    fun `quality labels are Arabic`() {
        assertEquals("منخفضة", PhotorealQuality.LOW.labelAr)
        assertEquals("متوسطة", PhotorealQuality.MEDIUM.labelAr)
        assertEquals("عالية", PhotorealQuality.HIGH.labelAr)
    }

    @Test
    fun `fromName falls back to MEDIUM for unknown names`() {
        assertEquals(PhotorealQuality.MEDIUM, PhotorealQuality.fromName("BOGUS"))
        assertEquals(PhotorealQuality.MEDIUM, PhotorealQuality.fromName(null))
        assertEquals(PhotorealQuality.HIGH, PhotorealQuality.fromName("HIGH"))
    }

    // --- settingsForQuality ---

    @Test
    fun `LOW disables SSAO bloom and vignette`() {
        val s = settingsForQuality(PhotorealQuality.LOW)
        assertEquals(1, s.sampleCount)
        assertFalse(s.ssaoEnabled)
        assertFalse(s.bloomEnabled)
        assertFalse(s.vignetteEnabled)
    }

    @Test
    fun `MEDIUM enables SSAO and bloom without MSAA`() {
        val s = settingsForQuality(PhotorealQuality.MEDIUM)
        assertEquals(1, s.sampleCount)
        assertTrue(s.ssaoEnabled)
        assertTrue(s.bloomEnabled)
        assertTrue(s.vignetteEnabled)
    }

    @Test
    fun `HIGH enables 4x MSAA`() {
        val s = settingsForQuality(PhotorealQuality.HIGH)
        assertEquals(4, s.sampleCount)
        assertTrue(s.ssaoEnabled)
        assertTrue(s.bloomEnabled)
    }

    // --- PhotorealAssets ---

    @Test
    fun `wood marble metal and stone map to real sets`() {
        assertNotNull(PhotorealAssets.realTextureSetFor(ProceduralTextureKind.WOOD))
        assertNotNull(PhotorealAssets.realTextureSetFor(ProceduralTextureKind.MARBLE))
        assertNotNull(PhotorealAssets.realTextureSetFor(ProceduralTextureKind.BRUSHED_METAL))
        assertNotNull(PhotorealAssets.realTextureSetFor(ProceduralTextureKind.STONE_SPECKLE))
        assertEquals(
            "filament/kitchen_wood_diff.jpg",
            PhotorealAssets.realTextureSetFor(ProceduralTextureKind.WOOD)!!.albedoAsset,
        )
    }

    @Test
    fun `granite and plain have no real set and stay procedural`() {
        assertNull(PhotorealAssets.realTextureSetFor(ProceduralTextureKind.GRANITE))
        assertNull(PhotorealAssets.realTextureSetFor(ProceduralTextureKind.PLAIN))
    }

    @Test
    fun `HDRI asset path is under filament`() {
        assertTrue(PhotorealAssets.HDRI_ASSET.startsWith("filament/"))
        assertTrue(PhotorealAssets.HDRI_ASSET.endsWith(".hdr"))
    }

    // --- LED strips ---

    private fun ledStripsFor(element: KitchenElement) =
        FilamentLiveSceneMapper
            .buildSceneParts(RoomStructure(), listOf(element), 42f, 55f)
            .parts.filter { it.label.endsWith(":ledstrip") }

    @Test
    fun `wall cabinet gets one LED strip under its bottom`() {
        val wall = KitchenElement(
            id = "wall1",
            name = "Wall 60",
            type = KitchenElementType.WALL_SINGLE_DOOR,
            position = Vector3(1000f, 1450f, 300f),
            dimensions = Vector3(600f, 720f, 350f),
            material = MaterialFinish.NATURAL_OAK,
        )
        val strips = ledStripsFor(wall)
        assertEquals(1, strips.size)
        val strip = strips[0]
        // Warm HDR emissive (2.5, 2.0, 1.4) on a black base colour.
        assertEquals(2.5f, strip.emissive[0], 0.001f)
        assertEquals(2.0f, strip.emissive[1], 0.001f)
        assertEquals(1.4f, strip.emissive[2], 0.001f)
        // Centre: x = cabinet centre, y = 4 mm below the bottom face,
        // z = 8 mm recessed from the front face (metres).
        assertEquals(1.0f, strip.centerM[0], 0.001f)
        assertEquals(1.446f, strip.centerM[1], 0.001f)
        assertEquals(0.467f, strip.centerM[2], 0.001f)
        // 8 mm tall, 12 mm deep, width minus 40 mm margins (metres).
        assertEquals(0.56f, strip.sizeM[0], 0.001f)
        assertEquals(0.008f, strip.sizeM[1], 0.001f)
        assertEquals(0.012f, strip.sizeM[2], 0.001f)
    }

    @Test
    fun `base cabinet gets no LED strip`() {
        val base = KitchenElement(
            id = "base1",
            name = "Base 60",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.BLACK_GRANITE,
        )
        assertEquals(0, ledStripsFor(base).size)
    }

    @Test
    fun `island gets an LED strip under its countertop overhang`() {
        val island = KitchenElement(
            id = "island1",
            name = "Island",
            type = KitchenElementType.ISLAND_COUNTER,
            position = Vector3(2100f, 0f, 1800f),
            dimensions = Vector3(1600f, 860f, 900f),
            material = MaterialFinish.CARRARA_MARBLE,
        )
        val strips = ledStripsFor(island)
        assertEquals(1, strips.size)
        val strip = strips[0]
        assertEquals(2.5f, strip.emissive[0], 0.001f)
        // y = 4 mm below the countertop top; z = front + 20 mm overhang - 8 mm recess.
        assertEquals(0.856f, strip.centerM[1], 0.001f)
        assertEquals(2.262f, strip.centerM[2], 0.001f)
    }

    @Test
    fun `LED strip emissive is warm HDR`() {
        val e = FilamentLiveSceneMapper.LED_STRIP_EMISSIVE
        assertTrue(e[0] > 2f)
        assertTrue(e[0] > e[1] && e[1] > e[2])
    }

    // --- material source ---

    @Test
    fun `material source declares normalMap emissive and useRealAlbedo`() {
        val source = FilamentLiveMaterial.SOURCE
        assertTrue(source.contains("normalMap"))
        assertTrue(source.contains("emissive"))
        assertTrue(source.contains("useRealAlbedo"))
        assertTrue(source.contains("material.normal"))
    }
}

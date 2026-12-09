package com.example

import com.example.core.filament.live.FilamentLiveGlassMaterial
import com.example.core.filament.live.FilamentLiveMaterial
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.PhotorealQuality
import com.example.core.filament.live.SSR_BIAS
import com.example.core.filament.live.SSR_MAX_DISTANCE
import com.example.core.filament.live.SSR_STRIDE
import com.example.core.filament.live.SSR_THICKNESS
import com.example.core.filament.live.glassEnabled
import com.example.core.filament.live.glossEnabled
import com.example.core.filament.live.settingsForQuality
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase F Slice 3 — reflections + glass, JVM-side checks.
 *
 * These run without native code: they pin the tier → SSR/refraction
 * mapping, the glass/gloss gating, the glass .mat source (transparent
 * blending + screen-space refraction + transmission trio), the lit
 * material's clear-coat parameters, and the mapper output (a glass
 * front becomes a real glass panel that casts no shadow on
 * MEDIUM/HIGH and stays the glossy Phase B panel on LOW; floor and
 * countertop get a clear-coat on MEDIUM/HIGH and none on LOW; a
 * scene with no glass has no glass parts). The real proof (SSR
 * actually reflecting, glass actually refracting, visual quality) is
 * the phone pass — these tests only guard the parts that can be
 * checked without a GPU.
 */
class PhotorealSlice3Test {

    private fun element(
        id: String,
        type: KitchenElementType,
        position: Vector3 = Vector3(2000f, 0f, 2000f),
        dimensions: Vector3 = Vector3(600f, 850f, 600f),
        material: MaterialFinish = MaterialFinish.NATURAL_OAK,
        countertopMaterial: MaterialFinish? = null,
        rotationY: Float = 0f,
    ) = KitchenElement(
        id = id,
        name = id,
        type = type,
        position = position,
        dimensions = dimensions,
        material = material,
        countertopMaterial = countertopMaterial,
        rotationY = rotationY,
    )

    private fun vitrine(
        id: String = "vit1",
    ) = element(
        id = id,
        type = KitchenElementType.WALL_GLASS_DOOR,
        position = Vector3(2000f, 1400f, 2000f),
        dimensions = Vector3(800f, 720f, 350f),
    )

    // -- SSR / refraction mapping -------------------------------------------------

    @Test
    fun `LOW disables SSR and refraction`() {
        val s = settingsForQuality(PhotorealQuality.LOW)
        assertFalse(s.ssrEnabled)
        assertFalse(s.refractionEnabled)
    }

    @Test
    fun `MEDIUM enables refraction without SSR`() {
        // Glass needs refraction on MEDIUM; SSR stays off — it is the
        // most expensive single effect and HIGH-only.
        val s = settingsForQuality(PhotorealQuality.MEDIUM)
        assertFalse(s.ssrEnabled)
        assertTrue(s.refractionEnabled)
    }

    @Test
    fun `HIGH enables SSR and refraction with Filament default values`() {
        val s = settingsForQuality(PhotorealQuality.HIGH)
        assertTrue(s.ssrEnabled)
        assertTrue(s.refractionEnabled)
        assertEquals(SSR_THICKNESS, s.ssrThickness, 0.0001f)
        assertEquals(SSR_BIAS, s.ssrBias, 0.0001f)
        assertEquals(SSR_MAX_DISTANCE, s.ssrMaxDistance, 0.0001f)
        assertEquals(SSR_STRIDE, s.ssrStride, 0.0001f)
        assertEquals(0.1f, s.ssrThickness, 0.0001f)
        assertEquals(0.001f, s.ssrBias, 0.0001f)
        assertEquals(3.0f, s.ssrMaxDistance, 0.0001f)
        assertEquals(2.0f, s.ssrStride, 0.0001f)
    }

    @Test
    fun `glass and gloss gating - LOW off, MEDIUM and HIGH on`() {
        assertFalse(glassEnabled(PhotorealQuality.LOW))
        assertTrue(glassEnabled(PhotorealQuality.MEDIUM))
        assertTrue(glassEnabled(PhotorealQuality.HIGH))
        assertFalse(glossEnabled(PhotorealQuality.LOW))
        assertTrue(glossEnabled(PhotorealQuality.MEDIUM))
        assertTrue(glossEnabled(PhotorealQuality.HIGH))
    }

    // -- Material sources ---------------------------------------------------------

    @Test
    fun `glass material is a transparent transmissive lit material`() {
        val src = FilamentLiveGlassMaterial.SOURCE
        assertTrue(src.contains("shadingModel : lit"))
        assertTrue(src.contains("blending : transparent"))
        assertTrue(src.contains("refractionMode : screenSpace"))
        assertTrue(src.contains("refractionType : solid"))
        assertTrue(src.contains("material.transmission"))
        assertTrue(src.contains("material.thickness"))
        assertTrue(src.contains("material.ior"))
        // No texture samplers: a glass panel has no albedo map.
        assertFalse(src.contains("baseColorMap"))
        assertFalse(src.contains("sampler2d"))
    }

    @Test
    fun `glass material constants are sane`() {
        assertEquals(0.95f, FilamentLiveGlassMaterial.TRANSMISSION, 0.0001f)
        assertEquals(0.018f, FilamentLiveGlassMaterial.THICKNESS_M, 0.0001f)
        assertEquals(1.5f, FilamentLiveGlassMaterial.IOR, 0.0001f)
        assertEquals(0.05f, FilamentLiveGlassMaterial.ROUGHNESS, 0.0001f)
    }

    @Test
    fun `lit material carries clear-coat parameters`() {
        val src = FilamentLiveMaterial.SOURCE
        assertTrue(src.contains("name : clearCoat"))
        assertTrue(src.contains("name : clearCoatRoughness"))
        assertTrue(src.contains("material.clearCoat = materialParams.clearCoat"))
        assertTrue(src.contains("material.clearCoatRoughness = materialParams.clearCoatRoughness"))
        assertEquals(0.1f, FilamentLiveMaterial.CLEAR_COAT_ROUGHNESS, 0.0001f)
    }

    // -- Mapper: glass fronts -----------------------------------------------------

    @Test
    fun `glass-front cabinet on MEDIUM renders a real glass panel that casts no shadow`() {
        val parts = FilamentLiveSceneMapper.mapElement(vitrine(), PhotorealQuality.MEDIUM)
        val door = parts.single { it.label == "vit1:door" }
        assertTrue(door.isGlass)
        assertFalse(door.castShadows)
        assertTrue(door.receiveShadows)
    }

    @Test
    fun `glass-front cabinet on LOW stays the glossy Phase B panel`() {
        val parts = FilamentLiveSceneMapper.mapElement(vitrine(), PhotorealQuality.LOW)
        val door = parts.single { it.label == "vit1:door" }
        assertFalse(door.isGlass)
        assertTrue(door.castShadows)
    }

    @Test
    fun `a plain cabinet never produces glass parts`() {
        val parts = FilamentLiveSceneMapper.mapElement(
            element("cab1", KitchenElementType.BASE_SINGLE_DOOR),
            PhotorealQuality.HIGH,
        )
        assertTrue(parts.none { it.isGlass })
    }

    // -- Mapper: clear-coat -------------------------------------------------------

    @Test
    fun `floor and countertop get clear-coat on MEDIUM and none on LOW`() {
        val cabinet = element(
            "cab1",
            KitchenElementType.BASE_SINGLE_DOOR,
            countertopMaterial = MaterialFinish.CARRARA_MARBLE,
        )
        val medium = FilamentLiveSceneMapper.buildSceneParts(
            RoomStructure(), listOf(cabinet), 42f, 55f, quality = PhotorealQuality.MEDIUM,
        )
        val floor = medium.parts.single { it.label == "floor" }
        assertEquals(
            FilamentLiveSceneMapper.FLOOR_CLEAR_COAT, floor.clearCoat, 0.0001f,
        )
        val top = medium.parts.single { it.label == "cab1:countertop" }
        assertEquals(
            FilamentLiveSceneMapper.COUNTERTOP_CLEAR_COAT, top.clearCoat, 0.0001f,
        )
        val low = FilamentLiveSceneMapper.buildSceneParts(
            RoomStructure(), listOf(cabinet), 42f, 55f, quality = PhotorealQuality.LOW,
        )
        assertEquals(0f, low.parts.single { it.label == "floor" }.clearCoat, 0.0001f)
        assertEquals(0f, low.parts.single { it.label == "cab1:countertop" }.clearCoat, 0.0001f)
    }

    @Test
    fun `scene with no glass elements has no glass parts and builds fine`() {
        val scene = FilamentLiveSceneMapper.buildSceneParts(
            RoomStructure(),
            listOf(element("cab1", KitchenElementType.BASE_SINGLE_DOOR)),
            42f, 55f, quality = PhotorealQuality.HIGH,
        )
        // Realism fix (b): the room's north window now carries its own
        // real glass pane at HIGH — that is the only glass allowed
        // here; no glass-front *element* is in this scene.
        assertTrue(scene.parts.none { it.isGlass && !it.label.contains(":window-glass-") })
        assertTrue(scene.parts.any { it.label.contains(":window-glass-") && it.isGlass })
        assertTrue(scene.parts.isNotEmpty())
    }
}

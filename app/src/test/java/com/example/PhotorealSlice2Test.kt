package com.example

import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.GltfModelId
import com.example.core.filament.live.GltfModelRegistry
import com.example.core.filament.live.LiveModel
import com.example.core.filament.live.PhotorealQuality
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase F Slice 2 — detailed glTF models replacing boxes, JVM-side checks.
 *
 * These run without native code: they pin the registry (which element
 * gets which model, quality gating, stool counts and placements), the
 * fit math (a model's AABB lands exactly on the element's bounds —
 * including the island's 141 mm off-centre AABB and a 90° rotation),
 * the mapper output (LiveModel placements, fallback parts, shaker
 * doors, fridge / hood / chandelier / faucet detail, LOW staying the
 * plain-box look) and the fallback decision (an unloaded model renders
 * its box parts, never a hole). The real proof (gltfio loading the
 * bundled GLBs, instances rendering, visual quality) is the phone pass
 * — these tests only guard the parts that can be checked without a GPU.
 */
class PhotorealSlice2Test {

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

    private fun island(
        id: String = "island1",
        dimensions: Vector3 = Vector3(1600f, 860f, 900f),
        rotationY: Float = 0f,
    ) = element(
        id = id,
        type = KitchenElementType.ISLAND_COUNTER,
        dimensions = dimensions,
        countertopMaterial = MaterialFinish.CARRARA_MARBLE,
        rotationY = rotationY,
    )

    // -- Registry mapping -------------------------------------------------------

    @Test
    fun `island and breakfast bar map to their models, cabinets and fridges do not`() {
        assertEquals(
            GltfModelId.KITCHEN_ISLAND,
            GltfModelRegistry.modelForElementType(KitchenElementType.ISLAND_COUNTER),
        )
        assertEquals(
            GltfModelId.BREAKFAST_BAR,
            GltfModelRegistry.modelForElementType(KitchenElementType.BREAKFAST_BAR),
        )
        assertNull(GltfModelRegistry.modelForElementType(KitchenElementType.BASE_SINGLE_DOOR))
        assertNull(GltfModelRegistry.modelForElementType(KitchenElementType.REFRIGERATOR_FROST))
        assertNull(GltfModelRegistry.modelForElementType(KitchenElementType.CEILING_CHANDELIER_MODERN))
    }

    @Test
    fun `quality gating - LOW is boxes only, MEDIUM adds models, faucet is HIGH only`() {
        assertFalse(GltfModelRegistry.modelsEnabled(PhotorealQuality.LOW))
        assertTrue(GltfModelRegistry.modelsEnabled(PhotorealQuality.MEDIUM))
        assertTrue(GltfModelRegistry.modelsEnabled(PhotorealQuality.HIGH))
        assertFalse(GltfModelRegistry.detailedPartsEnabled(PhotorealQuality.LOW))
        assertTrue(GltfModelRegistry.detailedPartsEnabled(PhotorealQuality.MEDIUM))
        assertFalse(GltfModelRegistry.faucetEnabled(PhotorealQuality.LOW))
        assertFalse(GltfModelRegistry.faucetEnabled(PhotorealQuality.MEDIUM))
        assertTrue(GltfModelRegistry.faucetEnabled(PhotorealQuality.HIGH))
    }

    @Test
    fun `stool counts - LOW none, MEDIUM two, HIGH three on wide islands`() {
        assertEquals(0, GltfModelRegistry.stoolCount(1600f, PhotorealQuality.LOW))
        assertEquals(2, GltfModelRegistry.stoolCount(1600f, PhotorealQuality.MEDIUM))
        assertEquals(2, GltfModelRegistry.stoolCount(1600f, PhotorealQuality.HIGH))
        assertEquals(3, GltfModelRegistry.stoolCount(2200f, PhotorealQuality.HIGH))
        assertEquals(2, GltfModelRegistry.stoolCount(1999f, PhotorealQuality.HIGH))
    }

    // -- Fit math -----------------------------------------------------------------

    @Test
    fun `fitTransform with a unit AABB is exactly composeTransform`() {
        // A unit AABB (1, 1, 1) centred on the origin is a unit box: the
        // fit scale is fitSize / 1 = size, so fitTransform must reduce
        // exactly to composeTransform. (The old premise — aabbSize ==
        // fitSize — was wrong: there the fit scale is 1, not size.)
        val center = floatArrayOf(2f, 0.43f, 2f)
        val size = floatArrayOf(1.6f, 0.86f, 0.9f)
        val fit = GltfModelRegistry.fitTransform(
            center, size, 35f,
            floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f),
        )
        val plain = FilamentLiveSceneMapper.composeTransform(center, size, 35f)
        for (i in fit.indices) assertEquals(plain[i], fit[i], 0.0001f)
    }

    @Test
    fun `fitTransform maps the off-centre island AABB onto the element bounds`() {
        // The island model's AABB centre is 141 mm off its origin on Z
        // (seating overhang) — without the T(-aabbCentre) term the
        // island would sit shifted towards its doors.
        val islandModel = GltfModelId.KITCHEN_ISLAND
        val aabbSizeM = floatArrayOf(
            islandModel.aabbSizeMm[0] / 1000f,
            islandModel.aabbSizeMm[1] / 1000f,
            islandModel.aabbSizeMm[2] / 1000f,
        )
        val aabbCenterM = floatArrayOf(
            islandModel.aabbCenterMm[0] / 1000f,
            islandModel.aabbCenterMm[1] / 1000f,
            islandModel.aabbCenterMm[2] / 1000f,
        )
        val centerM = floatArrayOf(2f, 0.43f, 2f)
        val fitSizeM = floatArrayOf(1.6f, 0.86f, 0.9f)
        val m = GltfModelRegistry.fitTransform(centerM, fitSizeM, 0f, aabbCenterM, aabbSizeM)
        // The AABB centre lands exactly on the element centre.
        val mappedCentre = GltfModelRegistry.applyMatrix(m, aabbCenterM)
        assertEquals(2f, mappedCentre[0], 0.001f)
        assertEquals(0.43f, mappedCentre[1], 0.001f)
        assertEquals(2f, mappedCentre[2], 0.001f)
        // The AABB corners land on the element bounds.
        val min = floatArrayOf(
            aabbCenterM[0] - aabbSizeM[0] * 0.5f,
            aabbCenterM[1] - aabbSizeM[1] * 0.5f,
            aabbCenterM[2] - aabbSizeM[2] * 0.5f,
        )
        val max = floatArrayOf(
            aabbCenterM[0] + aabbSizeM[0] * 0.5f,
            aabbCenterM[1] + aabbSizeM[1] * 0.5f,
            aabbCenterM[2] + aabbSizeM[2] * 0.5f,
        )
        val mappedMin = GltfModelRegistry.applyMatrix(m, min)
        val mappedMax = GltfModelRegistry.applyMatrix(m, max)
        assertEquals(1.2f, mappedMin[0], 0.001f)
        assertEquals(0f, mappedMin[1], 0.001f)
        assertEquals(1.55f, mappedMin[2], 0.001f)
        assertEquals(2.8f, mappedMax[0], 0.001f)
        assertEquals(0.86f, mappedMax[1], 0.001f)
        assertEquals(2.45f, mappedMax[2], 0.001f)
    }

    @Test
    fun `fitTransform keeps the AABB centre on the element centre at 90 degrees`() {
        val islandModel = GltfModelId.KITCHEN_ISLAND
        val aabbSizeM = floatArrayOf(1.9f, 0.92f, 0.977f)
        val aabbCenterM = floatArrayOf(0f, 0.46f, -0.141f)
        val centerM = floatArrayOf(2f, 0.43f, 2f)
        val m = GltfModelRegistry.fitTransform(
            centerM, floatArrayOf(1.6f, 0.86f, 0.9f), 90f, aabbCenterM, aabbSizeM,
        )
        val mappedCentre = GltfModelRegistry.applyMatrix(m, aabbCenterM)
        assertEquals(2f, mappedCentre[0], 0.001f)
        assertEquals(0.43f, mappedCentre[1], 0.001f)
        assertEquals(2f, mappedCentre[2], 0.001f)
        // AABB min corner, rotated 90 degrees: (1.55, 0, 2.8).
        val min = floatArrayOf(-0.95f, 0f, -0.6295f)
        val mappedMin = GltfModelRegistry.applyMatrix(m, min)
        assertEquals(1.55f, mappedMin[0], 0.002f)
        assertEquals(0f, mappedMin[1], 0.002f)
        assertEquals(2.8f, mappedMin[2], 0.002f)
    }

    // -- Stool placements -----------------------------------------------------------

    @Test
    fun `stools stand on the overhang side facing the island`() {
        val placements = GltfModelRegistry.stoolPlacements(island(), PhotorealQuality.MEDIUM)
        assertEquals(2, placements.size)
        assertEquals(GltfModelId.STOOL_UPHOLSTERED, placements[0].modelId)
        for (placement in placements) {
            // Island front face is at z = 2450 (local +Z); the overhang
            // side is behind it — stools at z = 1250, 300 mm out.
            assertEquals(1250f, placement.centerMm.z, 0.001f)
            // Standing on the floor: centre Y is the AABB half height.
            assertEquals(510.5f, placement.centerMm.y, 0.001f)
            assertEquals(0f, placement.rotationYDeg, 0.001f)
        }
        assertEquals(1650f, placements[0].centerMm.x, 0.001f)
        assertEquals(2350f, placements[1].centerMm.x, 0.001f)
    }

    @Test
    fun `stools follow the island when it is rotated 90 degrees`() {
        val placements = GltfModelRegistry.stoolPlacements(
            island(rotationY = 90f), PhotorealQuality.MEDIUM,
        )
        assertEquals(2, placements.size)
        for (placement in placements) {
            // Rotated, the front faces +X: stools sit at x = 1250,
            // still 300 mm out from the overhang side.
            assertEquals(1250f, placement.centerMm.x, 0.001f)
            assertEquals(90f, placement.rotationYDeg, 0.001f)
        }
        // Rotated 90 degrees the stools spread along Z instead of X:
        // stool 0 (xLocal -350) lands at z = 2350, stool 1 at 1650.
        assertEquals(2350f, placements[0].centerMm.z, 0.001f)
        assertEquals(1650f, placements[1].centerMm.z, 0.001f)
    }

    @Test
    fun `no stools on LOW and none for a plain cabinet`() {
        assertTrue(GltfModelRegistry.stoolPlacements(island(), PhotorealQuality.LOW).isEmpty())
        assertTrue(
            GltfModelRegistry.stoolPlacements(
                element("cab", KitchenElementType.BASE_SINGLE_DOOR), PhotorealQuality.HIGH,
            ).isEmpty()
        )
    }

    // -- Mapper: models --------------------------------------------------------------

    @Test
    fun `island emits one LiveModel with box fallback on MEDIUM and none on LOW`() {
        val models = FilamentLiveSceneMapper.mapModelsForElement(island(), PhotorealQuality.MEDIUM)
        assertEquals(1, models.size)
        val model = models[0]
        assertEquals(GltfModelId.KITCHEN_ISLAND, model.modelId)
        assertEquals("island1:model", model.label)
        assertEquals(0f, model.rotationYDeg, 0.001f)
        // Centre is the element centre; fit size is the element size.
        assertEquals(2f, model.centerM[0], 0.001f)
        assertEquals(0.43f, model.centerM[1], 0.001f)
        assertEquals(2f, model.centerM[2], 0.001f)
        val fitSize = requireNotNull(model.fitSizeM)
        assertEquals(1.6f, fitSize[0], 0.001f)
        assertEquals(0.86f, fitSize[1], 0.001f)
        assertEquals(0.9f, fitSize[2], 0.001f)
        // Fallback is the carcass + the marble countertop slab.
        assertEquals(2, model.fallbackParts.size)
        assertTrue(model.fallbackParts.any { it.label.endsWith(":carcass") })
        assertTrue(model.fallbackParts.any { it.label.endsWith(":countertop") })
        assertTrue(
            FilamentLiveSceneMapper.mapModelsForElement(island(), PhotorealQuality.LOW).isEmpty()
        )
    }

    @Test
    fun `buildSceneParts MEDIUM - island model plus two stools, no box carcass`() {
        val scene = FilamentLiveSceneMapper.buildSceneParts(
            room = RoomStructure(),
            elements = listOf(island()),
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            quality = PhotorealQuality.MEDIUM,
        )
        assertEquals(3, scene.models.size)
        assertEquals(GltfModelId.KITCHEN_ISLAND, scene.models[0].modelId)
        assertEquals(GltfModelId.STOOL_UPHOLSTERED, scene.models[1].modelId)
        assertEquals(GltfModelId.STOOL_UPHOLSTERED, scene.models[2].modelId)
        // The model replaces the boxes: no island carcass or countertop
        // in the parts. (The under-counter LED strip stays — the model
        // has its own marble top, and the strip is the glow under it.)
        assertTrue(scene.parts.none { it.label == "island1:carcass" })
        assertTrue(scene.parts.none { it.label == "island1:countertop" })
        assertTrue(scene.parts.any { it.label == "island1:ledstrip" })
    }

    @Test
    fun `buildSceneParts LOW - no models at all, island stays boxes`() {
        val scene = FilamentLiveSceneMapper.buildSceneParts(
            room = RoomStructure(),
            elements = listOf(island()),
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            quality = PhotorealQuality.LOW,
        )
        assertTrue(scene.models.isEmpty())
        assertTrue(scene.parts.any { it.label == "island1:carcass" })
        assertTrue(scene.parts.any { it.label == "island1:countertop" })
    }

    @Test
    fun `mapElement island on MEDIUM returns no parts - the model is the element`() {
        assertTrue(
            FilamentLiveSceneMapper.mapElement(island(), PhotorealQuality.MEDIUM).isEmpty()
        )
        // ...and on LOW the boxes are back (the Phase B look, untouched).
        val low = FilamentLiveSceneMapper.mapElement(island(), PhotorealQuality.LOW)
        assertTrue(low.any { it.label.endsWith(":carcass") })
    }

    // -- Mapper: detailed box assemblies ----------------------------------------------

    @Test
    fun `shaker door - five pieces on MEDIUM, one flat panel on LOW`() {
        val cabinet = element("cab1", KitchenElementType.BASE_SINGLE_DOOR)
        val medium = FilamentLiveSceneMapper.mapElement(cabinet, PhotorealQuality.MEDIUM)
        for (label in listOf("door-stile-l", "door-stile-r", "door-rail-t", "door-rail-b", "door-panel")) {
            assertTrue(medium.any { it.label == "cab1:$label" })
        }
        assertFalse(medium.any { it.label == "cab1:door" })
        assertTrue(medium.any { it.label == "cab1:handle" })
        val low = FilamentLiveSceneMapper.mapElement(cabinet, PhotorealQuality.LOW)
        assertTrue(low.any { it.label == "cab1:door" })
        assertFalse(low.any { it.label == "cab1:door-stile-l" })
    }

    @Test
    fun `drawer unit keeps the single flat front on MEDIUM`() {
        val drawers = element("drw", KitchenElementType.BASE_3_DRAWERS)
        val parts = FilamentLiveSceneMapper.mapElement(drawers, PhotorealQuality.MEDIUM)
        assertTrue(parts.any { it.label == "drw:door" })
        assertFalse(parts.any { it.label.startsWith("drw:door-stile") })
    }

    @Test
    fun `glass front keeps the single glossy panel on MEDIUM`() {
        val vitrine = element("vit", KitchenElementType.TALL_GLASS_VITRINE_LED)
        val parts = FilamentLiveSceneMapper.mapElement(vitrine, PhotorealQuality.MEDIUM)
        assertTrue(parts.any { it.label == "vit:door" })
        assertFalse(parts.any { it.label.startsWith("vit:door-stile") })
    }

    @Test
    fun `fridge - FROST two doors plus two handles, FRENCH four plus four`() {
        val frost = element(
            "fr1", KitchenElementType.REFRIGERATOR_FROST,
            dimensions = Vector3(750f, 1850f, 700f),
        )
        val frostParts = FilamentLiveSceneMapper.mapElement(frost, PhotorealQuality.MEDIUM)
        assertEquals(2, frostParts.count { it.label.contains(":fridge-door-") })
        assertEquals(2, frostParts.count { it.label.contains(":fridge-handle-") })
        val french = element(
            "fr2", KitchenElementType.REFRIGERATOR_FRENCH_DOOR,
            dimensions = Vector3(900f, 1880f, 720f),
        )
        val frenchParts = FilamentLiveSceneMapper.mapElement(french, PhotorealQuality.MEDIUM)
        assertEquals(4, frenchParts.count { it.label.contains(":fridge-door-") })
        assertEquals(4, frenchParts.count { it.label.contains(":fridge-handle-") })
        // LOW: no fridge detail at all.
        val low = FilamentLiveSceneMapper.mapElement(frost, PhotorealQuality.LOW)
        assertFalse(low.any { it.label.contains(":fridge-") })
    }

    @Test
    fun `range hood - canopy plus chimney plus emissive strip on MEDIUM`() {
        val hood = element(
            "hood", KitchenElementType.RANGE_HOOD_BOX,
            position = Vector3(2000f, 1620f, 2000f),
            dimensions = Vector3(900f, 420f, 500f),
        )
        val parts = FilamentLiveSceneMapper.mapElement(hood, PhotorealQuality.MEDIUM)
        assertTrue(parts.any { it.label == "hood:hood-canopy" })
        assertTrue(parts.any { it.label == "hood:hood-chimney" })
        assertTrue(parts.any { it.label == "hood:hood-light" })
        val chimney = parts.first { it.label == "hood:hood-chimney" }
        // Chimney rises from the body top (2040) to the ceiling (2700).
        assertEquals(2370f, chimney.centerM[1] * 1000f, 1f)
        assertEquals(660f, chimney.sizeM[1] * 1000f, 1f)
    }

    @Test
    fun `chandelier - mount rod bar three shades three bulbs on MEDIUM`() {
        val chandelier = element(
            "chand", KitchenElementType.CEILING_CHANDELIER_MODERN,
            position = Vector3(2000f, 2100f, 2000f),
            dimensions = Vector3(600f, 550f, 600f),
        )
        val parts = FilamentLiveSceneMapper.mapElement(chandelier, PhotorealQuality.MEDIUM)
        assertEquals(9, parts.count { it.label.contains(":chandelier-") })
        assertTrue(parts.any { it.label == "chand:chandelier-mount" })
        assertTrue(parts.any { it.label == "chand:chandelier-rod" })
        assertTrue(parts.any { it.label == "chand:chandelier-bar" })
        assertEquals(3, parts.count { it.label.contains(":chandelier-shade-") })
        assertEquals(3, parts.count { it.label.contains(":chandelier-bulb-") })
    }

    @Test
    fun `chandelier - no carcass and nine detail parts on LOW MEDIUM and HIGH`() {
        // Live-view chandelier fix (2026-12-06): the generic carcass
        // (the 600x550x600 brass box = the gold box Abd sees in-app)
        // is skipped for chandeliers, and the real parts render at
        // every tier — at LOW they used to be MEDIUM/HIGH-only, so
        // the chandelier was just the box there.
        val chandelier = element(
            "chand", KitchenElementType.CEILING_CHANDELIER_MODERN,
            position = Vector3(2000f, 2100f, 2000f),
            dimensions = Vector3(600f, 550f, 600f),
        )
        for (quality in listOf(PhotorealQuality.LOW, PhotorealQuality.MEDIUM, PhotorealQuality.HIGH)) {
            val parts = FilamentLiveSceneMapper.mapElement(
                chandelier, quality, chandelierDetailsAtLow = true,
            )
            assertTrue("carcass present on $quality", parts.none { it.label == "chand:carcass" })
            assertEquals("detail part count on $quality", 9, parts.count { it.label.contains(":chandelier-") })
            assertEquals("total part count on $quality", 9, parts.size)
            assertTrue(parts.any { it.label == "chand:chandelier-mount" })
            assertTrue(parts.any { it.label == "chand:chandelier-rod" })
            assertTrue(parts.any { it.label == "chand:chandelier-bar" })
            assertEquals(3, parts.count { it.label.contains(":chandelier-shade-") })
            assertEquals(3, parts.count { it.label.contains(":chandelier-bulb-") })
        }
        // Exporter path (flag false): at LOW the carcass is skipped
        // but the detail parts stay out — the export adds them via
        // fineDetailParts at HIGH, so the v1.4 export is unchanged.
        val lowExportParts = FilamentLiveSceneMapper.mapElement(chandelier, PhotorealQuality.LOW)
        assertTrue(lowExportParts.none { it.label == "chand:carcass" })
        assertEquals(0, lowExportParts.count { it.label.contains(":chandelier-") })
        assertEquals(0, lowExportParts.size)
    }

    @Test
    fun `linear LED panel gets an emissive bottom on MEDIUM`() {
        val panel = element(
            "led", KitchenElementType.CEILING_LINEAR_LED_PANEL,
            position = Vector3(2000f, 2650f, 2000f),
            dimensions = Vector3(1800f, 45f, 900f),
        )
        val parts = FilamentLiveSceneMapper.mapElement(panel, PhotorealQuality.MEDIUM)
        assertTrue(parts.any { it.label == "led:panel-light" })
        assertTrue(FilamentLiveSceneMapper.mapElement(panel, PhotorealQuality.LOW)
            .none { it.label == "led:panel-light" })
    }

    @Test
    fun `faucet - four box parts on HIGH only`() {
        val sink = element(
            "sink", KitchenElementType.BASE_SINK_UNIT,
            dimensions = Vector3(800f, 850f, 600f),
            countertopMaterial = MaterialFinish.CARRARA_MARBLE,
        )
        val high = FilamentLiveSceneMapper.mapElement(sink, PhotorealQuality.HIGH)
        for (label in listOf("faucet-base", "faucet-riser", "faucet-spout", "faucet-tip")) {
            assertTrue(high.any { it.label == "sink:$label" })
        }
        val medium = FilamentLiveSceneMapper.mapElement(sink, PhotorealQuality.MEDIUM)
        assertFalse(medium.any { it.label.contains(":faucet-") })
    }

    // -- Fallback decision -----------------------------------------------------------

    @Test
    fun `resolvePlacements - loaded models instance, unloaded models fall back to boxes`() {
        val models = FilamentLiveSceneMapper.mapModelsForElement(island(), PhotorealQuality.MEDIUM)
        val loaded = GltfModelRegistry.resolvePlacements(models, setOf(GltfModelId.KITCHEN_ISLAND))
        assertEquals(1, loaded.toInstance.size)
        assertTrue(loaded.fallbackParts.isEmpty())
        val failed = GltfModelRegistry.resolvePlacements(models, emptySet())
        assertTrue(failed.toInstance.isEmpty())
        assertEquals(2, failed.fallbackParts.size)
        assertTrue(failed.fallbackParts.any { it.label.endsWith(":carcass") })
    }

    @Test
    fun `resolvePlacements - a stool with no asset simply disappears`() {
        val stools = FilamentLiveSceneMapper.mapStoolModels(island(), PhotorealQuality.MEDIUM)
        assertEquals(2, stools.size)
        val resolved = GltfModelRegistry.resolvePlacements(stools, emptySet())
        assertTrue(resolved.toInstance.isEmpty())
        // No box fallback for props: a missing stool is invisible, not a hole.
        assertTrue(resolved.fallbackParts.isEmpty())
        val loaded = GltfModelRegistry.resolvePlacements(
            stools, setOf(GltfModelId.STOOL_UPHOLSTERED),
        )
        assertEquals(2, loaded.toInstance.size)
        assertTrue(loaded.fallbackParts.isEmpty())
    }

    @Test
    fun `registry AABB constants match the bundled GLBs`() {
        // Measured from the bundled files (glb_aabb.py): these pin the
        // registry so a swapped asset file is caught by the tests.
        val islandModel = GltfModelId.KITCHEN_ISLAND
        assertEquals(1900f, islandModel.aabbSizeMm[0], 0.5f)
        assertEquals(920f, islandModel.aabbSizeMm[1], 0.5f)
        assertEquals(977f, islandModel.aabbSizeMm[2], 0.5f)
        assertEquals(-141f, islandModel.aabbCenterMm[2], 0.5f)
        val stool = GltfModelId.STOOL_UPHOLSTERED
        assertEquals(1021f, stool.aabbSizeMm[1], 0.5f)
        assertEquals(468f, stool.aabbSizeMm[0], 0.5f)
    }

    @Test
    fun `LiveModel stool keeps its natural size - fitSizeM is null`() {
        val stools = FilamentLiveSceneMapper.mapStoolModels(island(), PhotorealQuality.MEDIUM)
        assertEquals(2, stools.size)
        for (stool in stools) {
            assertNull(stool.fitSizeM)
            assertTrue(stool.fallbackParts.isEmpty())
        }
        val model: LiveModel = stools[0]
        assertEquals(GltfModelId.STOOL_UPHOLSTERED, model.modelId)
    }
}

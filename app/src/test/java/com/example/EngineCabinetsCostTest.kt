package com.example

import com.example.core.command.CommandHistory
import com.example.core.command.TransformCommand
import com.example.core.geometry.CollisionDetector
import com.example.core.geometry.SmartSnapper
import com.example.core.geometry.WallGeometryCutter
import com.example.core.math.Vector3
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Phase E step 5 — split out of ExampleUnitTest.kt (audit F-02):
 * the old KitchenStudioEngineTest class held 33 tests for ~20
 * unrelated subsystems in one 1,240-line file. This file holds
 * the 7 tests for cabinets, nesting, ergonomics and cost, moved verbatim — no test was edited or
 * deleted in the move.
 */
class EngineCabinetsCostTest {

    @Test
    fun testParametricCabinet_CarcassDecomposition() {
        val cabinet = com.example.core.cam.ParametricCabinet(
            id = "cab_1",
            name = "خزانة اختبار 60 سم",
            widthMm = 600f,
            heightMm = 850f,
            depthMm = 600f,
            panelThicknessMm = 18f,
            numberOfShelves = 1,
            numberOfDrawers = 0
        )

        // Internal width must be: 600 - (18 * 2) = 564 mm
        assertEquals(564f, cabinet.internalWidthMm, 0.001f)
        // Internal height: 850 - 100(plinth) - 36(top/bottom) = 714 mm
        assertEquals(714f, cabinet.internalHeightMm, 0.001f)

        val cutParts = cabinet.generateCarcassCutParts()
        // Must contain side gables, bottom deck, top stretchers, back panel, shelf, door, toe kick
        assertTrue(cutParts.size >= 6)

        val sideGable = cutParts.find { it.partName.contains("جنب خزانة") }
        assertNotNull(sideGable)
        assertEquals(750f, sideGable!!.lengthMm, 0.001f) // 850 - 100mm plinth
        assertEquals(600f, sideGable.widthMm, 0.001f) // depth
        assertEquals(2, sideGable.quantity)

        val shelf = cutParts.find { it.partName.contains("رف داخلي") }
        assertNotNull(shelf)
        // Shelf width = 564 - 2mm clearance = 562 mm
        assertEquals(562f, shelf!!.widthMm, 0.001f)
    }


    @Test
    fun testNestingEngine_2DGuillotinePacking() {
        // 4 cabinet side panels: 750mm x 600mm each
        val parts = listOf(
            com.example.core.cam.CutPart(
                partName = "جنب خزانة",
                widthMm = 600f,
                lengthMm = 750f,
                thicknessMm = 18f,
                quantity = 4,
                material = com.example.core.cam.PanelMaterial.MDF_18MM
            )
        )

        val packedSheets = com.example.core.cam.NestingEngine.packPanels(
            parts = parts,
            sheetWidthMm = 2440f,
            sheetLengthMm = 1220f,
            bladeKerfMm = 3.2f,
            sheetTrimMm = 10f
        )

        // All 4 panels (each 750x600) easily fit on one 2440x1220mm sheet:
        // (4 panels in a row: 4 * 600 = 2400 <= 2420, height 750 <= 1200)
        assertEquals(1, packedSheets.size)
        val sheet = packedSheets[0]
        assertEquals(4, sheet.placements.size)

        // Area math verification:
        val expectedUsedArea = 4f * (600f * 750f) // 1,800,000 sq mm
        assertEquals(expectedUsedArea, sheet.usedAreaSqMm, 0.001f)
        val rawArea = 2440f * 1220f // 2,976,800 sq mm
        val expectedUtilization = (expectedUsedArea / rawArea) * 100f
        assertEquals(expectedUtilization, sheet.utilizationPercentage, 0.1f)
        val expectedWaste = 100f - expectedUtilization
        assertEquals(expectedWaste, sheet.wastePercentage, 0.1f)
    }


    @Test
    fun testNestingEngine_1DAluminumBarOptimizer() {
        val cuts = listOf(
            com.example.core.cam.AluminumProfileCut("غولا 1", 1200f, quantity = 3), // 3600 mm
            com.example.core.cam.AluminumProfileCut("غولا 2", 900f, quantity = 2)   // 1800 mm
            // Total = 5400 mm + kerf (4 * 5 = 20) = 5420 mm <= 6000 mm bar!
        )

        val packedBars = com.example.core.cam.NestingEngine.packAluminumProfiles(
            cuts = cuts,
            barLengthMm = 6000f,
            kerfMm = 4.0f
        )

        // Fits on a single 6-meter bar
        assertEquals(1, packedBars.size)
        val bar = packedBars[0]
        assertEquals(5, bar.cuts.size)
        assertTrue(bar.usedLengthMm <= 6000f)
        assertTrue(bar.remainingWasteMm > 0f)
    }


    @Test
    fun testCabinetAssetLibrary_ModernClassicAndGlassDoorProceduralMeshes() {
        val allPresets = com.example.core.filament.CabinetAssetLibrary.getPresetCatalog()
        assertTrue("Expected at least 18 comprehensive presets", allPresets.size >= 18)

        val modernPresets = com.example.core.filament.CabinetAssetLibrary.getPresetsByArchetype(
            com.example.core.filament.CabinetStyleArchetype.MODERN_SLAB
        )
        val classicPresets = com.example.core.filament.CabinetAssetLibrary.getPresetsByArchetype(
            com.example.core.filament.CabinetStyleArchetype.CLASSIC_SHAKER
        )
        val glassPresets = com.example.core.filament.CabinetAssetLibrary.getPresetsByArchetype(
            com.example.core.filament.CabinetStyleArchetype.GLASS_VITRINE
        )

        assertTrue(modernPresets.isNotEmpty())
        assertTrue(classicPresets.isNotEmpty())
        assertTrue(glassPresets.isNotEmpty())

        // 1. Verify Modern Slab + Gola mesh generation
        val modernMesh = com.example.core.filament.CabinetAssetLibrary.generateFromPreset(modernPresets.first())
        assertTrue(modernMesh.subMeshCount >= 8)
        assertEquals(modernMesh.subMeshCount * 24, modernMesh.totalVertexCount)
        assertEquals(modernMesh.subMeshCount * 12, modernMesh.totalTriangleCount)
        assertTrue(modernMesh.subMeshes.any { it.role == com.example.core.filament.CabinetMeshPartRole.COUNTERTOP_SLAB })

        // 2. Verify Classic Shaker / Raised Panel stile & rail decomposition
        val classicMesh = com.example.core.filament.CabinetAssetLibrary.generateFromPreset(classicPresets.first())
        assertTrue(classicMesh.subMeshes.any { it.role == com.example.core.filament.CabinetMeshPartRole.CLASSIC_STILE_RAIL })
        assertTrue(classicMesh.subMeshes.any { it.role == com.example.core.filament.CabinetMeshPartRole.DOOR_SLAB })

        // 3. Verify Glass-Door Vitrine with aluminum frame, translucent glass pane, and warm 3000K LED strips
        val glassMesh = com.example.core.filament.CabinetAssetLibrary.generateFromPreset(glassPresets.first())
        assertTrue(glassMesh.subMeshes.any { it.role == com.example.core.filament.CabinetMeshPartRole.GLASS_FRAME_MULLION })
        assertTrue(glassMesh.subMeshes.any { it.role == com.example.core.filament.CabinetMeshPartRole.GLASS_PANE_TRANSLUCENT })
        assertTrue(glassMesh.subMeshes.any { it.role == com.example.core.filament.CabinetMeshPartRole.LED_LIGHT_STRIP })

        // 4. Verify combined buffer merge and world-space transformation
        val combined = glassMesh.mergeToCombinedFilamentMesh()
        assertEquals(glassMesh.totalVertexCount, combined.vertices.size)
        assertEquals(glassMesh.totalTriangleCount * 3, combined.indices.size)

        val worldMeshes = glassMesh.transformToWorldSpace(Vector3(1200f, 1450f, 300f), rotationYDegrees = 90f)
        assertEquals(glassMesh.subMeshCount, worldMeshes.size)
    }


    @Test
    fun testErgonomicValidationEngine_SinkTooFarFromStove() {
        val room = RoomStructure(widthMm = 5000f, depthMm = 4000f, heightMm = 2800f)

        val sink = KitchenElement(
            id = "sink_1",
            name = "حوض مطبخ 90 سم",
            type = KitchenElementType.BASE_SINK_UNIT,
            position = Vector3(600f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f),
            rotationY = 0f
        )

        // Stove placed 3600 mm away from sink (> 2700 mm ergonomic limit)
        val distantStove = KitchenElement(
            id = "stove_1",
            name = "وحدة فرن وموقد",
            type = KitchenElementType.BASE_UNDER_OVEN,
            position = Vector3(4200f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f),
            rotationY = 0f
        )

        val badReport = com.example.core.geometry.ErgonomicValidationEngine.validate(
            room = room,
            elements = listOf(sink, distantStove)
        )

        val sinkFarIssue = badReport.issues.find {
            it.code == com.example.core.geometry.ErgonomicRuleCode.SINK_TOO_FAR_FROM_STOVE
        }
        assertNotNull("Expected SINK_TOO_FAR_FROM_STOVE issue when distance > 2700mm", sinkFarIssue)
        assertTrue(sinkFarIssue!!.titleEn.contains("Sink too far from stove", ignoreCase = true))
        assertEquals(3600f, sinkFarIssue.measuredValueMm, 1.0f)

        // Move stove to ergonomic distance (1600 mm center-to-center)
        val optimalStove = distantStove.copy(position = Vector3(2200f, 0f, 300f))
        val goodReport = com.example.core.geometry.ErgonomicValidationEngine.validate(
            room = room,
            elements = listOf(sink, optimalStove)
        )
        assertFalse(
            goodReport.issues.any {
                it.code == com.example.core.geometry.ErgonomicRuleCode.SINK_TOO_FAR_FROM_STOVE
            }
        )
        assertTrue(goodReport.workTriangle?.isSinkStoveOptimal == true)
    }


    @Test
    fun testErgonomicValidationEngine_InsufficientClearanceForCabinetDoors() {
        val room = RoomStructure(widthMm = 4000f, depthMm = 3500f, heightMm = 2800f)

        // Base cabinet on North wall facing +Z (front face at z = 600 mm)
        val baseCabinet = KitchenElement(
            id = "cab_north",
            name = "خزانة سفلية 80 سم",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1500f, 0f, 300f),
            dimensions = Vector3(800f, 850f, 600f),
            rotationY = 0f
        )

        // Island placed too close in front of the cabinet doors:
        // Island center z = 1450, depth = 900 -> near face at z = 1000 mm.
        // Available clearance = 1000 - 600 = 400 mm (< 650 mm critical door swing & < 850 mm walkway)
        val tightIsland = KitchenElement(
            id = "island_tight",
            name = "جزيرة وسطية",
            type = KitchenElementType.ISLAND_COUNTER,
            position = Vector3(1500f, 0f, 1450f),
            dimensions = Vector3(1400f, 850f, 900f),
            rotationY = 180f
        )

        val report = com.example.core.geometry.ErgonomicValidationEngine.validate(
            room = room,
            elements = listOf(baseCabinet, tightIsland)
        )

        val clearanceIssue = report.issues.find {
            it.code == com.example.core.geometry.ErgonomicRuleCode.INSUFFICIENT_DOOR_CLEARANCE &&
                    "cab_north" in it.affectedElementIds
        }
        assertNotNull("Expected INSUFFICIENT_DOOR_CLEARANCE issue", clearanceIssue)
        assertTrue(
            clearanceIssue!!.titleEn.contains("Insufficient clearance for cabinet doors", ignoreCase = true)
        )
        assertEquals(400f, clearanceIssue.measuredValueMm, 1.0f)

        // Move island back so near face is at z = 1650 mm (clearance = 1050 mm >= 850 mm)
        val spaciousIsland = tightIsland.copy(position = Vector3(1500f, 0f, 2100f))
        val fixedReport = com.example.core.geometry.ErgonomicValidationEngine.validate(
            room = room,
            elements = listOf(baseCabinet, spaciousIsland)
        )
        assertFalse(
            fixedReport.issues.any {
                it.code == com.example.core.geometry.ErgonomicRuleCode.INSUFFICIENT_DOOR_CLEARANCE &&
                        "cab_north" in it.affectedElementIds
            }
        )
    }


    @Test
    fun testKitchenCostCalculator_AutomaticCostDistributionAndUnitPricing() {
        val room = RoomStructure(widthMm = 4200f, depthMm = 3600f, heightMm = 2800f)
        val drawerUnit = KitchenElement(
            id = "cab_drawers_90",
            name = "وحدة 3 أدراج 90 سم",
            type = KitchenElementType.BASE_3_DRAWERS_90,
            position = Vector3(1200f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.CARRARA_MARBLE
        )
        val cornerUnit = KitchenElement(
            id = "cab_corner_90",
            name = "زاوية سفلية 90 سم",
            type = KitchenElementType.BASE_CORNER_L,
            position = Vector3(450f, 0f, 450f),
            dimensions = Vector3(900f, 850f, 900f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.BLACK_GRANITE
        )
        val project = com.example.domain.repository.KitchenProject(
            id = "proj_cost_test",
            name = "مطبخ اختبار التكلفة",
            room = room,
            elements = listOf(drawerUnit, cornerUnit)
        )

        val distribution = com.example.data.remote.KitchenCostCalculator.calculateProjectCostDistribution(
            project = project,
            accessoriesCostUsd = 240.0
        )

        assertTrue("Materials total must be positive", distribution.materialsTotalUsd > 300.0)
        assertTrue("Labor cost must be positive", distribution.laborCostUsd > 100.0)
        assertTrue("Accessories cost must be >= 240", distribution.accessoriesCostUsd >= 240.0)
        assertEquals(
            distribution.materialsTotalUsd + distribution.laborCostUsd + distribution.accessoriesCostUsd,
            distribution.totalCostUsd,
            1.0
        )
        assertEquals(2, distribution.unitCostsByElementId.size)
    }

}

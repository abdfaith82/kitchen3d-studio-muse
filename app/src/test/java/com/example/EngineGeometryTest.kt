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
 * the 10 tests for geometry, commands and layout, moved verbatim — no test was edited or
 * deleted in the move.
 */
class EngineGeometryTest {

    @Test
    fun testTransformCommand_UndoRedo() {
        val history = CommandHistory()
        var currentPos = Vector3(100f, 0f, 100f)
        val initialPos = currentPos
        val targetPos = Vector3(500f, 0f, 300f)

        val cmd = TransformCommand(
            elementId = "elem_1",
            oldPosition = initialPos,
            newPosition = targetPos,
            oldRotationY = 0f,
            newRotationY = 90f,
            oldDimensions = Vector3(600f, 850f, 600f),
            newDimensions = Vector3(600f, 850f, 600f),
            applyTransform = { _, pos, _, _ -> currentPos = pos }
        )

        history.execute(cmd)
        assertEquals(targetPos, currentPos)
        assertTrue(history.state.value.canUndo)

        // Undo
        history.undo()
        assertEquals(initialPos, currentPos)
        assertTrue(history.state.value.canRedo)

        // Redo
        history.redo()
        assertEquals(targetPos, currentPos)
    }


    @Test
    fun testWallDynamicOpenings_Decomposition() {
        val wall = Wall(
            id = "wall_north",
            side = WallSide.NORTH,
            lengthMm = 4000f,
            heightMm = 2700f,
            thicknessMm = 150f,
            openings = listOf(
                WallOpening(
                    id = "win_1",
                    type = OpeningType.WINDOW,
                    offsetMm = 1000f,
                    widthMm = 1200f,
                    heightMm = 1100f,
                    sillHeightMm = 900f
                )
            )
        )

        val blocks = WallGeometryCutter.decomposeWall(wall)
        // Expected blocks:
        // 1. Solid left wall (offset 0 to 1000, height 2700)
        // 2. Below sill block (offset 1000 to 2200, height 900)
        // 3. Above lintel block (offset 1000 to 2200, bottom 2000, top 2700)
        // 4. Solid right wall (offset 2200 to 4000, height 2700)
        assertEquals(4, blocks.size)

        val leftBlock = blocks[0]
        assertEquals(0f, leftBlock.startOffsetMm, 0.001f)
        assertEquals(1000f, leftBlock.lengthMm, 0.001f)
        assertEquals(2700f, leftBlock.heightMm, 0.001f)

        val rightBlock = blocks[3]
        assertEquals(2200f, rightBlock.startOffsetMm, 0.001f)
        assertEquals(1800f, rightBlock.lengthMm, 0.001f)
    }


    @Test
    fun testSmartSnapping_WallMagneticPull() {
        val room = RoomStructure(widthMm = 4000f, depthMm = 3000f, heightMm = 2600f)
        // Cabinet near North wall (depth = 600, center.z = halfDepth = 300 when flush)
        // If center.z is 340 (distance to wall = 40mm <= 80mm threshold), it should snap flush to z = 300!
        val nearNorthCabinet = KitchenElement(
            id = "cab_1",
            name = "خزانة",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 340f),
            dimensions = Vector3(600f, 850f, 600f)
        )

        val snapResult = SmartSnapper.snap(
            target = nearNorthCabinet,
            existingElements = emptyList(),
            room = room,
            snapThresholdMm = 80f
        )

        assertTrue(snapResult.isSnappedToWall)
        assertEquals(300f, snapResult.position.z, 1.0f) // 1mm precision flush alignment!
    }


    @Test
    fun testCollisionDetector_SAT_Overlap() {
        val room = RoomStructure(widthMm = 4000f, depthMm = 3000f, heightMm = 2600f)
        val elem1 = KitchenElement(
            id = "cab_1",
            name = "خزانة 1",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f)
        )
        // elem2 overlaps elem1 directly
        val elem2 = KitchenElement(
            id = "cab_2",
            name = "خزانة 2",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1100f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f)
        )

        val collision = CollisionDetector.checkCollision(elem2, listOf(elem1), room)
        assertTrue(collision.hasCollision)
        assertTrue(collision.collidingElementIds.contains("cab_1"))
    }


    @Test
    fun testKitchenGroup_CompoundAABB() {
        val elem1 = KitchenElement(
            id = "cab_1",
            name = "خزانة 1",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f)
        )
        val elem2 = KitchenElement(
            id = "cab_2",
            name = "خزانة 2",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1600f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f)
        )

        val group = KitchenGroup(
            id = "group_1",
            name = "مجموعة",
            elementIds = listOf("cab_1", "cab_2")
        )

        val compoundBox = group.calculateCompoundAABB(listOf(elem1, elem2))
        // Extents: width should be (1600+300) - (1000-300) = 1900 - 700 = 1200mm
        assertEquals(1200f, compoundBox.extents.x, 0.001f)
    }


    @Test
    fun testFloorPlan2DCommandPattern_PlaceFurnitureAndModifyLayoutUndoRedo() {
        val history = CommandHistory()
        var currentRoom = RoomStructure(widthMm = 4000f, depthMm = 3000f, heightMm = 2800f)
        val elements = mutableListOf<KitchenElement>()
        var selectedIds = emptySet<String>()

        // 1. Place furniture on 2D floor plan at (1200, 300) mm
        val sinkCabinet = KitchenElement(
            id = "cab_sink_2d",
            name = "خزانة حوض 90 سم",
            type = KitchenElementType.BASE_SINK_UNIT,
            position = Vector3(1200f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val placeCmd = com.example.core.command.PlaceFurniture2DCommand(
            element = sinkCabinet,
            previousSelectedIds = selectedIds,
            onPlace = { elem ->
                elements.add(elem)
                selectedIds = setOf(elem.id)
            },
            onRevertPlacement = { id, prevSel ->
                elements.removeAll { it.id == id }
                selectedIds = prevSel
            }
        )
        history.execute(placeCmd)
        assertEquals(1, elements.size)
        assertEquals(setOf("cab_sink_2d"), selectedIds)
        assertEquals(1, history.state.value.undoCount)

        // 2. Drag / transform furniture on 2D floor plan to (1850, 300) mm
        val dragCmd = TransformCommand(
            elementId = "cab_sink_2d",
            oldPosition = Vector3(1200f, 0f, 300f),
            newPosition = Vector3(1850f, 0f, 300f),
            oldRotationY = 0f,
            newRotationY = 90f,
            oldDimensions = sinkCabinet.dimensions,
            newDimensions = sinkCabinet.dimensions,
            applyTransform = { id, pos, rot, dims ->
                val idx = elements.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    elements[idx] = elements[idx].copy(position = pos, rotationY = rot, dimensions = dims)
                }
            },
            elementName = sinkCabinet.name
        )
        history.execute(dragCmd)
        assertEquals(1850f, elements.first().position.x, 0.001f)
        assertEquals(90f, elements.first().rotationY, 0.001f)

        // 3. Modify 2D Room Layout dimensions and shape (4000x3000 -> 4500x3500 L-Shape)
        val newRoom = currentRoom
            .updateDimensions(4500f, 3500f, 2800f)
            .applyLayoutShape(RoomLayoutShape.L_SHAPE)
        val layoutCmd = com.example.core.command.ModifyRoomLayoutCommand(
            oldRoom = currentRoom,
            newRoom = newRoom,
            onApplyRoom = { updated -> currentRoom = updated }
        )
        history.execute(layoutCmd)
        assertEquals(4500f, currentRoom.widthMm, 0.001f)
        assertEquals(RoomLayoutShape.L_SHAPE, currentRoom.layoutShape)
        assertEquals(3, history.state.value.undoCount)

        // 4. Multi-step Undo: revert 2 steps (layout modification + 2D drag) in one call
        val undoneSteps = history.undoSteps(2)
        assertEquals(2, undoneSteps)
        assertEquals(4000f, currentRoom.widthMm, 0.001f)
        assertEquals(1200f, elements.first().position.x, 0.001f)
        assertEquals(0f, elements.first().rotationY, 0.001f)
        assertEquals(1, history.state.value.undoCount)
        assertEquals(2, history.state.value.redoCount)

        // 5. Undo final step (furniture placement)
        assertTrue(history.undo())
        assertTrue(elements.isEmpty())
        assertTrue(selectedIds.isEmpty())
        assertFalse(history.state.value.canUndo)
        assertEquals(3, history.state.value.redoCount)

        // 6. Multi-step Redo all 3 steps back
        val redoneSteps = history.redoSteps(3)
        assertEquals(3, redoneSteps)
        assertEquals(1, elements.size)
        assertEquals(1850f, elements.first().position.x, 0.001f)
        assertEquals(4500f, currentRoom.widthMm, 0.001f)
        assertEquals(RoomLayoutShape.L_SHAPE, currentRoom.layoutShape)
    }

    // AUTOMATIC CABINET FILLER & SPACER ENGINE (1MM SNAPPING GEOMETRY) TESTS


    @Test
    fun testAutomaticFillerEngine_SymmetricBothEnds_1mmPrecision() {
        val room = RoomStructure(widthMm = 3743f, depthMm = 3000f, heightMm = 2800f)
        // Place 4 base cabinets along NORTH wall: 900 + 800 + 900 + 900 = 3500mm total
        // Remaining gap on 3743mm wall = 243mm -> Symmetric fillers: 121mm on left, 122mm on right (sum = 243mm!)
        val c1 = KitchenElement(
            id = "cab_1",
            name = "خزانة 1",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(500f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val c2 = KitchenElement(
            id = "cab_2",
            name = "خزانة 2",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1400f, 0f, 300f),
            dimensions = Vector3(800f, 850f, 600f)
        )
        val c3 = KitchenElement(
            id = "cab_3",
            name = "خزانة 3",
            type = KitchenElementType.BASE_SINK_UNIT,
            position = Vector3(2300f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val c4 = KitchenElement(
            id = "cab_4",
            name = "خزانة 4",
            type = KitchenElementType.BASE_3_DRAWERS_90,
            position = Vector3(3200f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )

        val config = com.example.core.geometry.AutomaticFillerEngine.FillerRequestConfig(
            wallSide = WallSide.NORTH,
            userWallLengthMm = 3743f,
            targetTier = com.example.core.geometry.AutomaticFillerEngine.FillerTargetTier.BASE_ROW,
            strategy = com.example.core.geometry.AutomaticFillerEngine.FillerDistributionStrategy.SYMMETRIC_BOTH_ENDS,
            minFillerWidthMm = 10f,
            maxSingleFillerWidthMm = 250f,
            splitWideGapsIntoModularStrips = true
        )

        val result = com.example.core.geometry.AutomaticFillerEngine.computeFillerLayout(
            elements = listOf(c1, c2, c3, c4),
            room = room,
            config = config
        )

        val baseAnalysis = result.tierAnalyses.first()
        assertEquals(3743f, baseAnalysis.userWallLengthMm, 0.001f)
        assertEquals(3500f, baseAnalysis.totalCabinetsWidthMm, 0.001f)
        assertEquals(243f, baseAnalysis.remainingGapMm, 0.001f)
        assertEquals(243f, result.totalGapFilledMm, 0.001f)
        assertEquals(2, result.addedFillers.size)

        // Verify 1mm snapping of both generated filler strips
        val leftFiller = result.addedFillers.first()
        val rightFiller = result.addedFillers.last()
        assertEquals(243f, leftFiller.dimensions.x + rightFiller.dimensions.x, 0.001f)
        assertTrue(leftFiller.dimensions.x == 121f || leftFiller.dimensions.x == 122f)
        assertTrue(rightFiller.dimensions.x == 121f || rightFiller.dimensions.x == 122f)
    }


    @Test
    fun testAutomaticFillerEngine_EvenSpacersBetweenCabinets_1mmPrecision() {
        val room = RoomStructure(widthMm = 3000f, depthMm = 3000f, heightMm = 2800f)
        // 3 base cabinets of 900mm each = 2700mm on a user-defined 2855mm wall -> 155mm gap
        // With 3 cabinets, there are 4 spacer slots (left wall, between 1-2, between 2-3, right wall)
        // 155mm / 4 = 38.75mm -> integer 1mm distribution summing to 155mm
        val c1 = KitchenElement(
            id = "cab_a",
            name = "خزانة A",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(450f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val c2 = KitchenElement(
            id = "cab_b",
            name = "خزانة B",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1350f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val c3 = KitchenElement(
            id = "cab_c",
            name = "خزانة C",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(2250f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )

        val config = com.example.core.geometry.AutomaticFillerEngine.FillerRequestConfig(
            wallSide = WallSide.NORTH,
            userWallLengthMm = 2855f,
            targetTier = com.example.core.geometry.AutomaticFillerEngine.FillerTargetTier.BASE_ROW,
            strategy = com.example.core.geometry.AutomaticFillerEngine.FillerDistributionStrategy.EVEN_SPACERS_BETWEEN_CABINETS,
            minFillerWidthMm = 10f,
            maxSingleFillerWidthMm = 200f
        )

        val result = com.example.core.geometry.AutomaticFillerEngine.computeFillerLayout(
            elements = listOf(c1, c2, c3),
            room = room,
            config = config
        )

        val baseAnalysis = result.tierAnalyses.first()
        assertEquals(2855f, baseAnalysis.userWallLengthMm, 0.001f)
        assertEquals(2700f, baseAnalysis.totalCabinetsWidthMm, 0.001f)
        assertEquals(155f, result.totalGapFilledMm, 0.001f)
        assertEquals(4, result.addedFillers.size)
        val sumWidths = result.addedFillers.sumOf { it.dimensions.x.toDouble() }.toFloat()
        assertEquals(155f, sumWidths, 0.001f)
    }


    @Test
    fun testUnitSystemSmartAccessoriesAndDoorClearanceValidation() {
        // 1. Test MeasurementUnitSystem (Metric vs Imperial)
        val metricFormatted = com.example.core.units.MeasurementUnitSystem.formatLength(
            900f,
            com.example.core.units.MeasurementUnitSystem.METRIC
        )
        val imperialFormatted = com.example.core.units.MeasurementUnitSystem.formatLength(
            900f,
            com.example.core.units.MeasurementUnitSystem.IMPERIAL
        )
        assertTrue(metricFormatted.contains("90") || metricFormatted.contains("900"))
        assertTrue(imperialFormatted.contains("\"") || imperialFormatted.contains("'"))

        val areaMetric = com.example.core.units.MeasurementUnitSystem.formatArea(
            2.5f,
            com.example.core.units.MeasurementUnitSystem.METRIC
        )
        val areaImperial = com.example.core.units.MeasurementUnitSystem.formatArea(
            2.5f,
            com.example.core.units.MeasurementUnitSystem.IMPERIAL
        )
        assertTrue(areaMetric.contains("م²"))
        assertTrue(areaImperial.contains("sq.ft"))

        // 2. Test SmartAccessoryMatcher auto-matching & BOM cost calculation
        val cornerCabinet = KitchenElement(
            id = "cab_corner_1",
            name = "خزانة زاوية سفلي",
            type = KitchenElementType.BASE_CORNER_L,
            dimensions = Vector3(900f, 850f, 900f),
            position = Vector3(450f, 0f, 450f)
        )
        val drawerCabinet = KitchenElement(
            id = "cab_drawer_1",
            name = "وحدة أدراج 80 سم",
            type = KitchenElementType.BASE_3_DRAWERS,
            dimensions = Vector3(800f, 850f, 600f),
            position = Vector3(1300f, 0f, 300f)
        )
        val sinkCabinet = KitchenElement(
            id = "cab_sink_1",
            name = "وحدة حوض 90 سم",
            type = KitchenElementType.BASE_SINK_UNIT,
            dimensions = Vector3(900f, 850f, 600f),
            position = Vector3(2150f, 0f, 300f)
        )

        val matchedAccessories = com.example.domain.model.SmartAccessoryMatcher.matchAccessoriesForElements(
            elements = listOf(cornerCabinet, drawerCabinet, sinkCabinet)
        )
        assertTrue("Should auto-match corner and drawer/sink accessories", matchedAccessories.isNotEmpty())
        val totalAccCost = com.example.domain.model.SmartAccessoryMatcher.calculateTotalAccessoriesCostUsd(matchedAccessories)
        assertTrue("Total accessories cost should be > 0", totalAccCost > 0.0)

        // 3. Test Real-Time Engineering Door-Opening Clearance Validation
        // Place an opposing cabinet only 450mm in front of drawerCabinet (front at z=600, opposing front at z=1050)
        val opposingBlockingCabinet = KitchenElement(
            id = "cab_opposing_close",
            name = "وحدة مقابلة قريبة جداً",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            dimensions = Vector3(800f, 850f, 600f),
            position = Vector3(1300f, 0f, 1350f), // halfD=300 => minZ=1050; gap to drawerCabinet (maxZ=600) is 450mm < 750mm!
            rotationY = 180f
        )
        val room = RoomStructure(widthMm = 4000f, heightMm = 2800f, depthMm = 3000f)
        val report = com.example.core.geometry.ErgonomicValidationEngine.validate(
            room = room,
            elements = listOf(drawerCabinet, opposingBlockingCabinet)
        )
        assertTrue(
            "Should detect tight door-opening clearance zone (< 650mm)",
            report.doorClearanceZones.any { it.availableClearanceMm < 650f }
        )
    }


    @Test
    fun testCornerCatalogHarmonyPresetsAndFull360CabinetEnclosure() {
        // 1. Verify expanded upper & lower corner cabinets and multi-purpose catalog units
        val cornerTypes = KitchenElementType.entries.filter { it.isCornerUnit }
        assertTrue("Should have at least 10 upper and lower corner cabinet types", cornerTypes.size >= 10)
        assertTrue(cornerTypes.contains(KitchenElementType.BASE_CORNER_DIAGONAL_90))
        assertTrue(cornerTypes.contains(KitchenElementType.BASE_CORNER_CAROUSEL_95))
        assertTrue(cornerTypes.contains(KitchenElementType.WALL_CORNER_DIAGONAL_65))
        assertTrue(cornerTypes.contains(KitchenElementType.BRIDGE_CORNER_L_90))

        // 2. Verify Wall & Floor 3D Harmony Presets and Palettes
        assertTrue("Should have wall palette finishes", MaterialFinish.WALL_PALETTE.size >= 6)
        assertTrue("Should have floor palette finishes", MaterialFinish.FLOOR_PALETTE.size >= 6)
        assertTrue("Should have curated wall/floor harmony presets", MaterialFinish.HARMONY_PRESETS.size >= 6)

        // 3. Verify 360-degree full enclosure (full back panel + full side panels + photo URIs)
        val customPhotoCabinet = KitchenElement(
            id = "cab_photo_360",
            name = "خزانة مصممة من صور 360°",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            sidePanelMaterial = MaterialFinish.WALNUT_DARK,
            hasBackPanel = true,
            hasFullSidePanels = true,
            frontPhotoUri = "content://media/external/images/front_1",
            sidePhotoUri = "content://media/external/images/side_1",
            customDivisionsCount = 3
        )
        assertTrue(customPhotoCabinet.hasBackPanel)
        assertTrue(customPhotoCabinet.hasFullSidePanels)
        assertEquals(MaterialFinish.WALNUT_DARK, customPhotoCabinet.sidePanelMaterial)
        assertEquals(3, customPhotoCabinet.customDivisionsCount)
    }

}

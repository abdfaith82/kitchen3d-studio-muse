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
 * the 6 tests for parsers, importers and autosave, moved verbatim — no test was edited or
 * deleted in the move.
 */
class EngineImportExportTest {

    @Test
    fun testObjParser_TriangulationAndScaling() {
        // Mock simple 3D triangle in meters
        val objContent = """
            # Test Wavefront OBJ
            v 0.0 0.0 0.0
            v 0.6 0.0 0.0
            v 0.6 0.85 0.0
            v 0.0 0.85 0.0
            vn 0.0 0.0 1.0
            f 1//1 2//1 3//1 4//1
        """.trimIndent()

        val stream = objContent.byteInputStream()
        val mesh = com.example.core.importer.ObjParser.parse(stream, "TestCabinet", autoScaleToMillimeters = true)

        // Quad 1-2-3-4 triangulated into 2 triangles -> 6 indices
        assertEquals(6, mesh.indices.size)
        assertEquals(2, mesh.triangleCount)
        // Auto-scaled from meters to mm: 0.6m -> 600mm, 0.85m -> 850mm
        assertEquals(600f, mesh.aabb.extents.x, 1.0f)
        assertEquals(850f, mesh.aabb.extents.y, 1.0f)
    }


    @Test
    fun testDxfParser_LinesAndBounds() {
        val dxfContent = """
            0
            SECTION
            2
            ENTITIES
            0
            LINE
            8
            WALLS
            10
            0.0
            20
            0.0
            30
            0.0
            11
            4000.0
            21
            0.0
            31
            0.0
            0
            ENDSEC
            0
            EOF
        """.trimIndent()

        val stream = dxfContent.byteInputStream()
        val drawing = com.example.core.importer.DxfParser.parse(stream, "Floorplan.dxf", autoScaleToMillimeters = false)

        assertEquals(1, drawing.lines.size)
        assertEquals("WALLS", drawing.lines[0].layer)
        assertEquals(4000f, drawing.bounds.extents.x, 0.001f)
    }


    @Test
    fun testSketchTo3D_OrthogonalSnap() {
        // Draw slightly slanted line from (100, 100) to (495, 105) (nearly horizontal ~0.7°)
        val start = androidx.compose.ui.geometry.Offset(100f, 100f)
        val rawEnd = androidx.compose.ui.geometry.Offset(495f, 105f)

        val snappedEnd = com.example.core.sketch.SketchTo3DEngine.snapToOrthogonal(start, rawEnd)
        // Snapped to exact horizontal (Y = 100)
        assertEquals(100f, snappedEnd.y, 0.001f)
        assertTrue(snappedEnd.x > 490f)
    }


    @Test
    fun testModelImporter_NormalizesMeterAndCmModelsForSmoothMovement() {
        // Create a raw mesh authored in meters (0.8m x 0.85m x 0.6m) without prior scaling
        val objInMeters = """
            v 0.0 0.0 0.0
            v 0.8 0.0 0.0
            v 0.8 0.85 0.6
            v 0.0 0.85 0.6
            f 1 2 3 4
        """.trimIndent()

        val rawMesh = com.example.core.importer.ObjParser.parse(
            inputStream = objInMeters.byteInputStream(),
            modelName = "ImportedMeterCabinet",
            autoScaleToMillimeters = false
        )
        assertEquals(0.8f, rawMesh.aabb.extents.x, 0.01f)

        val element = com.example.core.importer.ModelImporter.createKitchenElementFromMesh(
            mesh = rawMesh,
            initialPosition = Vector3(1500f, 0f, 300f)
        )

        // Must be normalized to millimeters (800mm x 850mm x 600mm) so it never gets stuck or oversized
        assertEquals(800f, element.dimensions.x, 1.0f)
        assertEquals(850f, element.dimensions.y, 1.0f)
        assertEquals(600f, element.dimensions.z, 1.0f)
    }


    @Test
    fun testCameraObjectScanner_ImportViaCameraTo3DAndJson() {
        val scanAnalysis = com.example.core.importer.CameraObjectScanner.analyzeCapturedBitmap(
            bitmap = null,
            presetCategory = com.example.core.importer.CameraObjectScanner.CameraImportPresetCategory.WALL_CABINET,
            customNameHint = "خزانة علوية ممسوحة بالكاميرا"
        )

        assertEquals("خزانة علوية ممسوحة بالكاميرا", scanAnalysis.element.name)
        assertEquals(KitchenElementType.WALL_GLASS_BLACK_FRAME, scanAnalysis.element.type)
        assertEquals(720f, scanAnalysis.element.dimensions.y, 0.001f)
        assertEquals(350f, scanAnalysis.element.dimensions.z, 0.001f)
        assertEquals(8, scanAnalysis.generatedMesh.vertexCount)
        assertEquals(12, scanAnalysis.generatedMesh.triangleCount)

        // Verify conversion of the camera-scanned 3D mesh into a movable KitchenElement
        val convertedFromMesh = com.example.core.importer.ModelImporter.createKitchenElementFromMesh(
            mesh = scanAnalysis.generatedMesh,
            initialPosition = scanAnalysis.element.position
        )
        assertEquals(scanAnalysis.element.dimensions.x, convertedFromMesh.dimensions.x, 1.0f)
        assertEquals(720f, convertedFromMesh.dimensions.y, 1.0f)
        assertEquals(350f, convertedFromMesh.dimensions.z, 1.0f)
    }


    @Test
    fun testPeriodicRoomAutoSaveChecksumAndCameraScanEngine() {
        val room = RoomStructure(widthMm = 4200f, depthMm = 3600f, heightMm = 2700f)
        val elem1 = KitchenElement(
            id = "cab_1",
            name = "خزانة سفلية 1",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val project1 = com.example.domain.repository.KitchenProject(
            id = "proj_autosave_test",
            name = "مشروع حفظ تلقائي",
            room = room,
            elements = listOf(elem1)
        )
        val crcInitial = com.example.data.local.autosave.ProjectAutoSaveManager.computeStateChecksum(project1)

        // Moving cabinet by 50mm changes the deterministic CRC32 checksum so periodic auto-save detects dirty state
        val projectMoved = project1.copy(
            elements = listOf(elem1.copy(position = Vector3(1050f, 0f, 300f)))
        )
        val crcMoved = com.example.data.local.autosave.ProjectAutoSaveManager.computeStateChecksum(projectMoved)
        assertNotEquals("CRC32 checksum must change when element moves", crcInitial, crcMoved)

        // Verify AutoSaveUiState defaults include live countdown
        val uiState = com.example.data.local.autosave.AutoSaveUiState()
        assertTrue(uiState.isEnabled)
        assertEquals(15, uiState.intervalSeconds)
        assertEquals(15, uiState.secondsUntilNextSave)
    }

}

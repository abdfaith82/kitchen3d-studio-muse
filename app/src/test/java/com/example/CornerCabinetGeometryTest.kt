package com.example

import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.PhotorealQuality
import com.example.core.geometry.CornerCabinetGeometry
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Corner-cabinet L-shape (2026-12-02, Abd: "خزانة الزاوية يجب ان تكون
 * كورنر"): an L-Corner unit must render as two wings at 90 degrees,
 * not one plain box. These tests pin the geometry, the wing split and
 * the Filament / glTF parts that both renderers consume.
 */
class CornerCabinetGeometryTest {

    private fun cornerElement(
        type: KitchenElementType = KitchenElementType.BASE_CORNER_L,
        position: Vector3 = Vector3(450f, 0f, 450f),
        rotationY: Float = 0f,
        dimensions: Vector3 = Vector3(900f, 850f, 900f)
    ) = KitchenElement(
        id = "base_corner_1",
        name = "خزانة ركنية زاوية",
        type = type,
        position = position,
        rotationY = rotationY,
        dimensions = dimensions,
        material = MaterialFinish.NATURAL_OAK,
    )

    @Test
    fun `only the three L-Corner types get the L shape`() {
        assertTrue(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_CORNER_L))
        assertTrue(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.WALL_CORNER_L))
        assertTrue(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BRIDGE_CORNER_L_90))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_CORNER_DIAGONAL_90))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_MAGIC_CORNER))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_CORNER_BLIND_100))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_CORNER_CAROUSEL_95))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_CORNER_SINK_105))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.WALL_CORNER_DIAGONAL_65))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.WALL_CORNER_BLIND_80))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.WALL_CORNER_OPEN_SHELVES))
        assertFalse(CornerCabinetGeometry.isLShapeCorner(KitchenElementType.BASE_SINGLE_DOOR))
    }

    @Test
    fun `wing depth is the standard cabinet depth of the category`() {
        assertEquals(600f, CornerCabinetGeometry.wingDepthMm(KitchenElementType.BASE_CORNER_L), 0.001f)
        assertEquals(350f, CornerCabinetGeometry.wingDepthMm(KitchenElementType.WALL_CORNER_L), 0.001f)
        assertEquals(350f, CornerCabinetGeometry.wingDepthMm(KitchenElementType.BRIDGE_CORNER_L_90), 0.001f)
    }

    @Test
    fun `base corner splits into two wings that tile the L without overlap`() {
        val wings = CornerCabinetGeometry.wingBoxes(cornerElement())
        assertNotNull(wings)
        requireNotNull(wings)
        assertEquals(2, wings.size)
        // Wing A: full-width strip along the back (900 x 600).
        assertEquals(Vector3(900f, 850f, 600f), wings[0].size)
        // Wing B: leg along the side, starting where wing A ends (600 x 300).
        assertEquals(Vector3(600f, 850f, 300f), wings[1].size)
        val centreA = CornerCabinetGeometry.wingWorldCenterMm(cornerElement(), wings[0])
        val centreB = CornerCabinetGeometry.wingWorldCenterMm(cornerElement(), wings[1])
        assertEquals(Vector3(450f, 425f, 300f), centreA)
        assertEquals(Vector3(300f, 425f, 750f), centreB)
        // The wings meet edge to edge: A's front edge is B's back edge.
        assertEquals(centreA.z + wings[0].size.z / 2f, centreB.z - wings[1].size.z / 2f, 0.001f)
        // The L footprint is smaller than the bounding box: the inner
        // corner (300 x 300 mm) is empty, not cabinet.
        val area = CornerCabinetGeometry.footprintAreaMm2(900f, 900f, 600f)
        assertEquals(720000f, area, 0.001f)
        assertTrue(area < 900f * 900f)
    }

    @Test
    fun `wall corner L uses the 350 mm wing depth`() {
        val wallCorner = cornerElement(
            type = KitchenElementType.WALL_CORNER_L,
            position = Vector3(325f, 1450f, 325f),
            dimensions = Vector3(650f, 720f, 650f)
        )
        val wings = CornerCabinetGeometry.wingBoxes(wallCorner)
        assertNotNull(wings)
        requireNotNull(wings)
        assertEquals(Vector3(650f, 720f, 350f), wings[0].size)
        assertEquals(Vector3(350f, 720f, 300f), wings[1].size)
        assertTrue(CornerCabinetGeometry.footprintAreaMm2(650f, 650f, 350f) < 650f * 650f)
    }

    @Test
    fun `wing centres rotate with the element`() {
        val rotated = cornerElement(rotationY = 90f)
        val wings = CornerCabinetGeometry.wingBoxes(rotated)
        assertNotNull(wings)
        requireNotNull(wings)
        val centreA = CornerCabinetGeometry.wingWorldCenterMm(rotated, wings[0])
        val centreB = CornerCabinetGeometry.wingWorldCenterMm(rotated, wings[1])
        assertEquals(300f, centreA.x, 0.01f)
        assertEquals(425f, centreA.y, 0.01f)
        assertEquals(450f, centreA.z, 0.01f)
        assertEquals(750f, centreB.x, 0.01f)
        assertEquals(425f, centreB.y, 0.01f)
        assertEquals(600f, centreB.z, 0.01f)
    }

    @Test
    fun `wingBoxes returns null for non-L types and degenerate footprints`() {
        val plain = cornerElement(type = KitchenElementType.BASE_SINGLE_DOOR, dimensions = Vector3(600f, 850f, 600f))
        assertNull(CornerCabinetGeometry.wingBoxes(plain))
        val diagonal = cornerElement(type = KitchenElementType.BASE_CORNER_DIAGONAL_90)
        assertNull(CornerCabinetGeometry.wingBoxes(diagonal))
        // 500 mm sides cannot hold two 600 mm wings: falls back to a box.
        val tiny = cornerElement(dimensions = Vector3(500f, 850f, 500f))
        assertNull(CornerCabinetGeometry.wingBoxes(tiny))
    }

    @Test
    fun `wing elements are degenerate so the Canvas split never recurses`() {
        val wings = CornerCabinetGeometry.wingElements(cornerElement())
        assertNotNull(wings)
        requireNotNull(wings)
        assertEquals(2, wings.size)
        assertEquals("base_corner_1:wing-a", wings[0].id)
        assertEquals("base_corner_1:wing-b", wings[1].id)
        assertEquals(Vector3(450f, 0f, 300f), wings[0].position)
        assertEquals(Vector3(300f, 0f, 750f), wings[1].position)
        assertEquals(Vector3(900f, 850f, 600f), wings[0].dimensions)
        assertEquals(Vector3(600f, 850f, 300f), wings[1].dimensions)
        assertNull(CornerCabinetGeometry.wingBoxes(wings[0]))
        assertNull(CornerCabinetGeometry.wingBoxes(wings[1]))
        assertNull(CornerCabinetGeometry.wingElements(wings[0]))
    }

    @Test
    fun `mapper splits an L corner into two carcasses tops doors and handles`() {
        val parts = FilamentLiveSceneMapper.mapElement(cornerElement(), PhotorealQuality.LOW)
        assertEquals(8, parts.size)
        val labels = parts.map { it.label }
        assertTrue(labels.contains("base_corner_1:carcass-a"))
        assertTrue(labels.contains("base_corner_1:carcass-b"))
        assertTrue(labels.contains("base_corner_1:countertop-a"))
        assertTrue(labels.contains("base_corner_1:countertop-b"))
        assertTrue(labels.contains("base_corner_1:door-a"))
        assertTrue(labels.contains("base_corner_1:door-b"))
        assertTrue(labels.contains("base_corner_1:handle-a"))
        assertTrue(labels.contains("base_corner_1:handle-b"))
        assertFalse(labels.any { it.endsWith(":carcass") || it.endsWith(":door") || it.endsWith(":handle") })
        val carcassA = parts.first { it.label.endsWith(":carcass-a") }
        assertEquals(0.45f, carcassA.centerM[0], 0.001f)
        assertEquals(0.425f, carcassA.centerM[1], 0.001f)
        assertEquals(0.30f, carcassA.centerM[2], 0.001f)
        assertEquals(0.9f, carcassA.sizeM[0], 0.001f)
        assertEquals(0.6f, carcassA.sizeM[2], 0.001f)
        val carcassB = parts.first { it.label.endsWith(":carcass-b") }
        assertEquals(0.30f, carcassB.centerM[0], 0.001f)
        assertEquals(0.75f, carcassB.centerM[2], 0.001f)
        assertEquals(0.6f, carcassB.sizeM[0], 0.001f)
        assertEquals(0.3f, carcassB.sizeM[2], 0.001f)
        val topA = parts.first { it.label.endsWith(":countertop-a") }
        assertEquals(0.869f, topA.centerM[1], 0.001f)
        assertEquals(0.94f, topA.sizeM[0], 0.001f)
        assertEquals(0.64f, topA.sizeM[2], 0.001f)
        // Door A sits proud of wing A's front face; door B proud of
        // wing B's east face (rotated 90 degrees).
        val doorA = parts.first { it.label.endsWith(":door-a") }
        assertEquals(0.27f, doorA.sizeM[0], 0.001f)
        assertEquals(0.018f, doorA.sizeM[2], 0.001f)
        assertEquals(0.609f, doorA.centerM[2], 0.001f)
        assertTrue(doorA.centerM[2] > carcassA.centerM[2])
        val doorB = parts.first { it.label.endsWith(":door-b") }
        assertEquals(0.018f, doorB.sizeM[0], 0.001f)
        assertEquals(0.27f, doorB.sizeM[2], 0.001f)
        assertEquals(90f, doorB.rotationYDeg, 0.001f)
        assertEquals(0.609f, doorB.centerM[0], 0.001f)
        assertTrue(doorB.centerM[0] > carcassB.centerM[0])
    }

    @Test
    fun `diagonal corner keeps its single box`() {
        val diagonal = cornerElement(type = KitchenElementType.BASE_CORNER_DIAGONAL_90)
        val parts = FilamentLiveSceneMapper.mapElement(diagonal, PhotorealQuality.LOW)
        assertEquals(4, parts.size)
        assertTrue(parts.any { it.label.endsWith(":carcass") })
        assertTrue(parts.any { it.label.endsWith(":door") })
    }
}

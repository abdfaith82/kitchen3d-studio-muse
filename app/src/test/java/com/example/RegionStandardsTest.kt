package com.example

import com.example.core.geometry.ErgonomicRuleCode
import com.example.core.geometry.ErgonomicValidationEngine
import com.example.core.geometry.ValidationSeverity
import com.example.core.i18n.KitchenRegion
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase D Slice 4 — region standards that actually work.
 *
 * The region data (KitchenRegion.kt) differs on the walkway minimum:
 * MENA / Europe / Brazil 1200 mm, North America 1067 mm, East Asia
 * 1100 mm — and on the countertop height: 900 / 900 / 900 / 914 / 850 mm.
 * These tests prove the validation engine reads the ACTIVE region's
 * walkway threshold (not the legacy 850 mm constant) and that new
 * projects carry the active region's countertop height.
 *
 * Geometry used below: a base cabinet against the north wall (front face
 * at z = 600 mm) and an island facing it, so the free clearance between
 * them is exactly (island near face − 600) mm. At 1100 mm clearance the
 * kitchen PASSES in North America (1067 mm) and East Asia (1100 mm,
 * boundary) but WARNS in MENA/Europe/Brazil (1200 mm).
 */
class RegionStandardsTest {

    private val room = RoomStructure(widthMm = 4000f, depthMm = 3500f, heightMm = 2800f)

    private fun cabinet(id: String, x: Float, z: Float) = KitchenElement(
        id = id,
        name = id,
        type = KitchenElementType.BASE_DOUBLE_DOOR,
        position = Vector3(x, 0f, z),
        dimensions = Vector3(800f, 850f, 600f),
        rotationY = 0f
    )

    /** Island facing the north wall (rotation 180); [nearFaceZ] is the face towards the cabinet. */
    private fun islandFacingNorth(id: String, nearFaceZ: Float) = KitchenElement(
        id = id,
        name = id,
        type = KitchenElementType.ISLAND_COUNTER,
        position = Vector3(1500f, 0f, nearFaceZ + 450f),
        dimensions = Vector3(1400f, 850f, 900f),
        rotationY = 180f
    )

    private fun clearanceIssues(region: KitchenRegion?, clearanceMm: Float) =
        ErgonomicValidationEngine.validate(
            room,
            listOf(cabinet("cab_north", 1500f, 300f), islandFacingNorth("island", 600f + clearanceMm)),
            region
        ).issues.filter { it.code == ErgonomicRuleCode.INSUFFICIENT_DOOR_CLEARANCE }

    @Test
    fun walkway1100PassesInNorthAmericaButWarnsInMena() {
        // 1100 mm >= 1067 mm (North America) -> no walkway issue.
        val naIssues = clearanceIssues(KitchenRegion.NORTH_AMERICA, 1100f)
        assertEquals(0, naIssues.size)

        // 1100 mm < 1200 mm (MENA) -> WARNING for the cabinet, measured 1100, standard 1200.
        val menaIssues = clearanceIssues(KitchenRegion.MENA_GULF, 1100f)
        assertTrue(menaIssues.any { "cab_north" in it.affectedElementIds })
        val cabIssue = menaIssues.first { "cab_north" in it.affectedElementIds }
        assertEquals(ValidationSeverity.WARNING, cabIssue.severity)
        assertEquals(1100f, cabIssue.measuredValueMm, 0.001f)
        assertTrue(cabIssue.standardRangeLabel.contains("1200"))
    }

    @Test
    fun walkway1100PassesInEastAsiaAtTheBoundary() {
        // 1100 mm is exactly the East Asia minimum -> not below it, no issue.
        assertEquals(0, clearanceIssues(KitchenRegion.EAST_ASIA, 1100f).size)
        // 1080 mm < 1100 mm -> warns in East Asia, still passes in North America (1067).
        assertTrue(clearanceIssues(KitchenRegion.EAST_ASIA, 1080f).isNotEmpty())
        assertEquals(0, clearanceIssues(KitchenRegion.NORTH_AMERICA, 1080f).size)
    }

    @Test
    fun doorClearanceZonesCarryTheRegionWalkwayThreshold() {
        val mena = ErgonomicValidationEngine.validate(
            room,
            listOf(cabinet("cab_north", 1500f, 300f), islandFacingNorth("island", 1700f)),
            KitchenRegion.MENA_GULF
        )
        val menaZone = mena.doorClearanceZones.first { it.elementId == "cab_north" }
        assertEquals(1200f, menaZone.recommendedWalkwayMm, 0.001f)
        assertEquals(1100f, menaZone.availableClearanceMm, 0.001f)
        assertTrue(menaZone.isInsufficient)

        val na = ErgonomicValidationEngine.validate(
            room,
            listOf(cabinet("cab_north", 1500f, 300f), islandFacingNorth("island", 1700f)),
            KitchenRegion.NORTH_AMERICA
        )
        val naZone = na.doorClearanceZones.first { it.elementId == "cab_north" }
        assertEquals(1067f, naZone.recommendedWalkwayMm, 0.001f)
        assertTrue(!naZone.isInsufficient)
    }

    @Test
    fun legacyNoRegionValidationKeepsThe850MmWalkway() {
        // No region passed -> the pre-Slice-4 behaviour: 900 mm clears the
        // legacy 850 mm walkway (DoorSwingArcTest relies on this), while the
        // same layout warns under MENA (1200 mm).
        assertEquals(0, clearanceIssues(null, 900f).size)
        assertTrue(clearanceIssues(KitchenRegion.MENA_GULF, 900f).isNotEmpty())
        // ... and under the legacy threshold a 400 mm gap is still an ERROR
        // (below the 650 mm physical door swing), region or not.
        val legacy = clearanceIssues(null, 400f)
        assertTrue(legacy.any { it.severity == ValidationSeverity.ERROR })
    }

    @Test
    fun menaEuropeBrazilShareIdenticalRegionNumbers() {
        // Honest data note: three of the five regions carry the SAME
        // standards in the app data (900 / 600 / 350 / 1200), so a region
        // change between them cannot flip any validation outcome.
        val regions = listOf(
            KitchenRegion.MENA_GULF, KitchenRegion.EUROPE, KitchenRegion.BRAZIL_LATAM
        )
        for (region in regions) {
            assertEquals(900f, region.countertopHeightMm, 0.001f)
            assertEquals(600f, region.baseCabinetDepthMm, 0.001f)
            assertEquals(350f, region.upperCabinetDepthMm, 0.001f)
            assertEquals(1200f, region.minWalkwayMm, 0.001f)
        }
        assertEquals(914f, KitchenRegion.NORTH_AMERICA.countertopHeightMm, 0.001f)
        assertEquals(850f, KitchenRegion.EAST_ASIA.countertopHeightMm, 0.001f)
    }

    @Test
    fun newProjectRoomCarriesTheRegionCountertopHeight() {
        assertEquals(900f, KitchenRegion.MENA_GULF.newProjectRoom().countertopHeightMm, 0.001f)
        assertEquals(914f, KitchenRegion.NORTH_AMERICA.newProjectRoom().countertopHeightMm, 0.001f)
        assertEquals(850f, KitchenRegion.EAST_ASIA.newProjectRoom().countertopHeightMm, 0.001f)
        // The default room (no region) is the MENA 900 mm standard.
        assertEquals(900f, RoomStructure().countertopHeightMm, 0.001f)
    }

    @Test
    fun applyToRoomKeepsRoomDimensionsAndStampsRegionCountertop() {
        val room = RoomStructure(widthMm = 5000f, depthMm = 4000f, heightMm = 2800f)
        val naRoom = KitchenRegion.NORTH_AMERICA.applyToRoom(room)
        assertEquals(5000f, naRoom.widthMm, 0.001f)
        assertEquals(4000f, naRoom.depthMm, 0.001f)
        assertEquals(914f, naRoom.countertopHeightMm, 0.001f)

        val asiaRoom = KitchenRegion.EAST_ASIA.applyToRoom(room)
        assertEquals(850f, asiaRoom.countertopHeightMm, 0.001f)
        // The source room is untouched (copy semantics).
        assertEquals(900f, room.countertopHeightMm, 0.001f)
    }
}

package com.example

import com.example.presentation.viewmodel.AccessoriesHubTab
import com.example.presentation.viewmodel.ActiveDialog
import com.example.presentation.viewmodel.AiMediaHubTab
import com.example.presentation.viewmodel.CabinetHubTab
import com.example.presentation.viewmodel.DialogMergeMap
import com.example.presentation.viewmodel.GlobalHubTab
import com.example.presentation.viewmodel.ImportHubTab
import com.example.presentation.viewmodel.MaterialsHubTab
import com.example.presentation.viewmodel.ProjectsHubTab
import com.example.presentation.viewmodel.RenderHubTab
import com.example.presentation.viewmodel.SmartHubTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase C Slice 4 — dialog consolidation (audit F18) regression tests.
 *
 * The merge must be total and lossless: every pre-Slice-4 dialog id maps to
 * exactly one merged dialog + tab, and the live dialog count is 17
 * (31 -> 17: 22 merged into 9 hubs, Templates removed as a dead entry,
 * 8 standalone dialogs untouched).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DialogConsolidationTest {

    @Test
    fun `every legacy dialog maps to exactly one merged dialog and tab`() {
        val names = DialogMergeMap.legacyMappings.map { it.first }
        assertEquals(22, names.size)
        assertEquals("duplicate legacy ids", 22, names.toSet().size)
        val expected = setOf(
            "AluminumMelamineCalculator", "AluminumBarNesting", "NestingOptimizer",
            "CutList", "BillOfMaterialsDialog",
            "RenderStudio", "CinematicPro",
            "GlobalStudio", "GlobalOptions",
            "ProjectsManager", "AutoSaveSettings",
            "ParametricCabinet", "PhotoCabinetDesigner",
            "SmartLayout", "SmartTiling", "WaterElectric",
            "ModelImporterDialog", "PerspectiveOverlay",
            "SmartAccessories", "CabinetFillerTool",
            "GeminiAiDesigner", "KitchenMedia"
        )
        assertEquals(expected, names.toSet())
    }

    @Test
    fun `merged dialog count is 17`() {
        assertEquals(17, DialogMergeMap.allDialogs.size)
        assertEquals("duplicate live dialogs", 17, DialogMergeMap.allDialogs.toSet().size)
    }

    @Test
    fun `every mapping target hub is a live dialog`() {
        val liveHubs = DialogMergeMap.allDialogs.map { it::class }.toSet()
        for ((legacy, target) in DialogMergeMap.legacyMappings) {
            assertTrue("$legacy -> $target is not a live dialog", target::class in liveHubs)
        }
    }

    @Test
    fun `tab enums cover every mapped tab`() {
        assertEquals(5, MaterialsHubTab.entries.size)
        assertEquals(2, RenderHubTab.entries.size)
        assertEquals(2, GlobalHubTab.entries.size)
        assertEquals(2, ProjectsHubTab.entries.size)
        assertEquals(2, CabinetHubTab.entries.size)
        assertEquals(3, SmartHubTab.entries.size)
        assertEquals(2, ImportHubTab.entries.size)
        assertEquals(2, AccessoriesHubTab.entries.size)
        assertEquals(2, AiMediaHubTab.entries.size)
        val mappedTabs = DialogMergeMap.legacyMappings.map { it.second }.toSet()
        for (tab in MaterialsHubTab.entries) {
            assertTrue(mappedTabs.contains(ActiveDialog.MaterialsHub(tab)))
        }
        for (tab in SmartHubTab.entries) {
            assertTrue(mappedTabs.contains(ActiveDialog.SmartHub(tab)))
        }
    }

    @Test
    fun `spot check merge mappings`() {
        assertEquals(
            ActiveDialog.MaterialsHub(MaterialsHubTab.CUT_LIST),
            DialogMergeMap.resolveLegacy("CutList")
        )
        assertEquals(
            ActiveDialog.MaterialsHub(MaterialsHubTab.BILL_OF_MATERIALS),
            DialogMergeMap.resolveLegacy("BillOfMaterialsDialog")
        )
        assertEquals(
            ActiveDialog.RenderHub(RenderHubTab.CINEMATIC_PRO),
            DialogMergeMap.resolveLegacy("CinematicPro")
        )
        assertEquals(
            ActiveDialog.GlobalHub(GlobalHubTab.OPTIONS),
            DialogMergeMap.resolveLegacy("GlobalOptions")
        )
        assertEquals(
            ActiveDialog.SmartHub(SmartHubTab.WATER_ELECTRIC),
            DialogMergeMap.resolveLegacy("WaterElectric")
        )
        assertEquals(
            ActiveDialog.ImportHub(ImportHubTab.PERSPECTIVE),
            DialogMergeMap.resolveLegacy("PerspectiveOverlay")
        )
        assertEquals(
            ActiveDialog.AiMediaHub(AiMediaHubTab.MEDIA),
            DialogMergeMap.resolveLegacy("KitchenMedia")
        )
    }

    @Test
    fun `unknown and dead legacy ids resolve to null`() {
        assertNull(DialogMergeMap.resolveLegacy("NoSuchDialog"))
        // Templates was a dead ActiveDialog entry: nothing ever opened it
        // (the templates AlertDialog opens directly from the bottom bar).
        assertNull(DialogMergeMap.resolveLegacy("Templates"))
    }
}

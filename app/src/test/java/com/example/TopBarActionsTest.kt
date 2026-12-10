package com.example

import com.example.presentation.ui.TopBarActionIds
import com.example.presentation.ui.TopBarActionInput
import com.example.presentation.ui.buildTopBarActions
import com.example.presentation.viewmodel.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase C Slice 1 — top bar redesign (audit F1).
 *
 * Guards the hard invariant: no feature may become unreachable.
 *
 * Old bar: 29 IconButtons + live-cost badge + guest chip + unit pill +
 * 3 view-mode segments = 35 invokable targets. The guest chip and the
 * upgrade button were two entry points to the same "upgrade to account"
 * action, so the old bar held 34 DISTINCT actions.
 *
 * New bar: 4 core controls (Undo, Redo, Clean Canvas, live cost badge) +
 * 33 overflow-menu items = 37 (the old 34 + the v2.0 camera-reset action
 * + the Phase B cloud-render glTF export + the v2.3 Gemini quick preview).
 * These tests fail the build if any action is dropped, duplicated, or
 * moved out of the core/menu split.
 */
class TopBarActionsTest {

    private fun input(
        canUndo: Boolean = true,
        canRedo: Boolean = false,
        isCleanCanvasMode: Boolean = false,
        isSidebarOpen: Boolean = false,
        isMetric: Boolean = true,
        viewMode: ViewMode = ViewMode.PERSPECTIVE_3D,
        isGuestMode: Boolean = false,
        hasSignOut: Boolean = true,
        hasUpgrade: Boolean = false
    ) = TopBarActionInput(
        canUndo = canUndo,
        canRedo = canRedo,
        isCleanCanvasMode = isCleanCanvasMode,
        isSidebarOpen = isSidebarOpen,
        isMetric = isMetric,
        viewMode = viewMode,
        isGuestMode = isGuestMode,
        hasSignOut = hasSignOut,
        hasUpgrade = hasUpgrade
    )

    @Test
    fun totalActionCountEqualsOldCount() {
        val actions = buildTopBarActions(input())
        assertEquals(TopBarActionIds.TOTAL_ACTION_COUNT, actions.size)
        assertEquals(37, actions.size)
    }

    @Test
    fun geminiQuickPreviewActionPresentInMenu() {
        // v2.3 — the quick preview must stay reachable from the top bar.
        val actions = buildTopBarActions(input())
        val preview = actions.first { it.id == TopBarActionIds.GEMINI_QUICK_PREVIEW }
        assertFalse("Gemini quick preview is a menu item, not a core button", preview.isCore)
        assertEquals("معاينة سريعة بجيميناي", preview.labelText)
        assertTrue(preview.testTag.isNotBlank())
    }

    @Test
    fun everyOldActionIdPresentExactlyOnce() {
        val actions = buildTopBarActions(input())
        val ids = actions.map { it.id }
        assertEquals(
            "every old action id must be present",
            TopBarActionIds.ALL_IDS.toSet(),
            ids.toSet()
        )
        assertEquals("no action id may appear twice", ids.size, ids.toSet().size)
    }

    @Test
    fun coreButtonsAreSubsetOfListAndAtMostFour() {
        val actions = buildTopBarActions(input())
        val core = actions.filter { it.isCore }
        assertEquals("at most 4 core buttons in the top bar", 4, core.size)
        assertEquals(TopBarActionIds.CORE_IDS.toSet(), core.map { it.id }.toSet())
        assertTrue(
            "core buttons must be a subset of the full list",
            actions.map { it.id }.containsAll(core.map { it.id })
        )
    }

    @Test
    fun overflowMenuHoldsEveryNonCoreAction() {
        val actions = buildTopBarActions(input())
        val coreCount = actions.count { it.isCore }
        val menuCount = actions.count { !it.isCore }
        assertEquals(33, menuCount)
        assertEquals("old count == core + menu", actions.size, coreCount + menuCount)
        assertEquals(TopBarActionIds.TOTAL_ACTION_COUNT, coreCount + menuCount)
    }

    @Test
    fun conditionalActionsVisibility() {
        // Upgrade is only offered in guest mode with an upgrade handler.
        val guest = buildTopBarActions(input(isGuestMode = true, hasUpgrade = true))
        assertTrue(guest.first { it.id == TopBarActionIds.UPGRADE_TO_ACCOUNT }.visible)
        val guestNoHandler = buildTopBarActions(input(isGuestMode = true, hasUpgrade = false))
        assertFalse(guestNoHandler.first { it.id == TopBarActionIds.UPGRADE_TO_ACCOUNT }.visible)
        val signedIn = buildTopBarActions(input(isGuestMode = false, hasUpgrade = true))
        assertFalse(signedIn.first { it.id == TopBarActionIds.UPGRADE_TO_ACCOUNT }.visible)
        // Sign-out only when a handler exists.
        assertTrue(buildTopBarActions(input(hasSignOut = true)).first { it.id == TopBarActionIds.SIGN_OUT }.visible)
        assertFalse(buildTopBarActions(input(hasSignOut = false)).first { it.id == TopBarActionIds.SIGN_OUT }.visible)
    }

    @Test
    fun undoRedoEnabledStateFollowsInput() {
        val canBoth = buildTopBarActions(input(canUndo = true, canRedo = true))
        assertTrue(canBoth.first { it.id == TopBarActionIds.UNDO }.enabled)
        assertTrue(canBoth.first { it.id == TopBarActionIds.REDO }.enabled)
        val canNeither = buildTopBarActions(input(canUndo = false, canRedo = false))
        assertFalse(canNeither.first { it.id == TopBarActionIds.UNDO }.enabled)
        assertFalse(canNeither.first { it.id == TopBarActionIds.REDO }.enabled)
    }

    @Test
    fun viewModeSelectionIsMarkedExactlyOnce() {
        for (mode in ViewMode.entries) {
            val actions = buildTopBarActions(input(viewMode = mode))
            val selected = actions.filter { it.selected }
            assertEquals("exactly one view-mode item selected for $mode", 1, selected.size)
            val expectedId = when (mode) {
                ViewMode.PERSPECTIVE_3D -> TopBarActionIds.VIEW_MODE_3D
                ViewMode.FLOORPLAN_2D -> TopBarActionIds.VIEW_MODE_2D
                ViewMode.SPLIT_VIEW -> TopBarActionIds.VIEW_MODE_SPLIT
            }
            assertEquals(expectedId, selected.single().id)
        }
    }

    @Test
    fun everyDescriptorDispatchesItsOwnId() {
        val dispatched = mutableListOf<String>()
        val actions = buildTopBarActions(input(), onAction = { dispatched += it })
        actions.forEach { it.onClick() }
        assertEquals(actions.map { it.id }, dispatched)
    }

    @Test
    fun everyDescriptorHasExactlyOneLabel() {
        val actions = buildTopBarActions(input())
        for (descriptor in actions) {
            assertTrue(
                "descriptor '${descriptor.id}' needs exactly one of labelRes / labelText",
                (descriptor.labelRes == null) != (descriptor.labelText == null)
            )
        }
    }

    @Test
    fun everyDescriptorKeepsItsTestTag() {
        // The screen renders core buttons and menu items by testTag; a blank
        // tag would silently drop an action from UI tests.
        val actions = buildTopBarActions(input())
        for (descriptor in actions) {
            assertTrue("descriptor '${descriptor.id}' must keep a testTag", descriptor.testTag.isNotBlank())
        }
    }
}

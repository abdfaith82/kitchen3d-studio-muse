package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.core.math.Vector3
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.presentation.viewmodel.AccessoriesHubTab
import com.example.presentation.viewmodel.ActiveDialog
import com.example.presentation.viewmodel.AiMediaHubTab
import com.example.presentation.viewmodel.CabinetHubTab
import com.example.presentation.viewmodel.GlobalHubTab
import com.example.presentation.viewmodel.ImportHubTab
import com.example.presentation.viewmodel.KitchenEditorViewModel
import com.example.presentation.viewmodel.MaterialsHubTab
import com.example.presentation.viewmodel.ProjectsHubTab
import com.example.presentation.viewmodel.RenderHubTab
import com.example.presentation.viewmodel.SmartHubTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Phase E step 5 sub-slice 1 — ViewModel-level tests (audit F-07).
 *
 * Before this file the ViewModel was only exercised by two toolbar-toggle
 * tests in ExampleRobolectricTest plus the facade tests in
 * ViewModelSplitTest; undo()/redo(), dialog transitions and template
 * application were never driven through the ViewModel itself — only the
 * underlying CommandHistory unit was tested. These tests drive the real
 * ViewModel the way the UI does (same construction as
 * ViewModelSplitTest: real ViewModel, repository with dao = null, real
 * DataStore-backed SettingsRepository) and assert on uiState.
 *
 * loadTemplate() runs in viewModelScope, so template tests pump the main
 * looper ([idleMainLooper]) before asserting; everything else is
 * synchronous state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KitchenEditorViewModelTest {

    private val repository = KitchenProjectRepositoryImpl(dao = null)

    private fun newViewModel(settle: Boolean = true): KitchenEditorViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = KitchenEditorViewModel(
            application = app,
            repository = repository
        )
        // Let the initial repository echo (overlap sanitization) land
        // before the test captures its baseline, so whole-project
        // equality assertions compare against the settled state.
        if (settle) idleMainLooper()
        return viewModel
    }

    /** Runs viewModelScope work posted to the main looper (e.g. loadTemplate). */
    private fun idleMainLooper() {
        val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(20) {
            shadowLooper.idle()
            Thread.sleep(10)
        }
        shadowLooper.idle()
    }

    private fun newCabinet(id: String) = KitchenElement(
        id = id,
        name = id,
        type = KitchenElementType.BASE_SINGLE_DOOR,
        position = Vector3(2100f, 0f, 1800f)
    )

    // ---- undo() / redo() through the ViewModel ----

    @Test
    fun `add element then undo removes it and redo re-adds it`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project.elements

        viewModel.addCustomImportedElement(newCabinet("vm_undo_cab"))
        assertTrue(viewModel.uiState.value.project.elements.any { it.id == "vm_undo_cab" })
        idleMainLooper()
        assertTrue(viewModel.uiState.value.undoRedoState.canUndo)

        viewModel.undo()
        assertEquals(before, viewModel.uiState.value.project.elements)
        idleMainLooper()
        assertTrue(viewModel.uiState.value.undoRedoState.canRedo)

        viewModel.redo()
        assertTrue(viewModel.uiState.value.project.elements.any { it.id == "vm_undo_cab" })
    }

    @Test
    fun `undo with empty history is a no-op and redo without undo is a no-op`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project
        idleMainLooper()
        assertFalse(viewModel.uiState.value.undoRedoState.canUndo)
        assertFalse(viewModel.uiState.value.undoRedoState.canRedo)

        viewModel.undo()
        assertEquals(before, viewModel.uiState.value.project)

        viewModel.redo()
        assertEquals(before, viewModel.uiState.value.project)
    }

    @Test
    fun `material change undoes and redoes through the ViewModel`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project.room.floorMaterial
        val next = MaterialFinish.ALL_FINISHES.first { it != before }

        viewModel.changeFloorMaterial(next)
        assertEquals(next, viewModel.uiState.value.project.room.floorMaterial)

        viewModel.undo()
        assertEquals(before, viewModel.uiState.value.project.room.floorMaterial)

        viewModel.redo()
        assertEquals(next, viewModel.uiState.value.project.room.floorMaterial)
    }

    @Test
    fun `undoSteps and redoSteps walk two material changes at once`() {
        val viewModel = newViewModel()
        val startFloor = viewModel.uiState.value.project.room.floorMaterial
        val startWall = viewModel.uiState.value.project.room.wallFinish
        val nextFloor = MaterialFinish.ALL_FINISHES.first { it != startFloor }
        val nextWall = MaterialFinish.ALL_FINISHES.first { it != startWall }

        viewModel.changeFloorMaterial(nextFloor)
        viewModel.changeWallFinish(nextWall)
        assertEquals(nextFloor, viewModel.uiState.value.project.room.floorMaterial)
        assertEquals(nextWall, viewModel.uiState.value.project.room.wallFinish)

        viewModel.undoSteps(2)
        assertEquals(startFloor, viewModel.uiState.value.project.room.floorMaterial)
        assertEquals(startWall, viewModel.uiState.value.project.room.wallFinish)

        viewModel.redoSteps(2)
        assertEquals(nextFloor, viewModel.uiState.value.project.room.floorMaterial)
        assertEquals(nextWall, viewModel.uiState.value.project.room.wallFinish)
    }

    @Test
    fun `new change after undo clears the redo stack`() {
        val viewModel = newViewModel()
        val startFloor = viewModel.uiState.value.project.room.floorMaterial
        val first = MaterialFinish.ALL_FINISHES.first { it != startFloor }
        val second = MaterialFinish.ALL_FINISHES.first { it != startFloor && it != first }

        viewModel.changeFloorMaterial(first)
        viewModel.undo()
        assertEquals(startFloor, viewModel.uiState.value.project.room.floorMaterial)

        viewModel.changeFloorMaterial(second)
        assertEquals(second, viewModel.uiState.value.project.room.floorMaterial)
        idleMainLooper()
        assertFalse(viewModel.uiState.value.undoRedoState.canRedo)

        viewModel.redo()
        assertEquals(second, viewModel.uiState.value.project.room.floorMaterial)
    }

    @Test
    fun `initial repository echo does not clobber a newer local edit`() {
        // Regression test for the stale-echo bug fixed in Phase E step 5:
        // the ViewModel collects repository.getProject() and the initial
        // emission is overlap-sanitized on Dispatchers.Default, so it can
        // land AFTER a local edit made right after launch. Adopting it
        // wholesale reverted the edit (the floor snapped back to the
        // template's finish). The collector must now drop a same-id
        // emission whose room differs from the live state.
        val viewModel = newViewModel(settle = false)
        val startFloor = viewModel.uiState.value.project.room.floorMaterial
        val next = MaterialFinish.ALL_FINISHES.first { it != startFloor }

        viewModel.changeFloorMaterial(next)
        // Pump the main looper so the initial echo lands now.
        idleMainLooper()
        idleMainLooper()

        assertEquals(next, viewModel.uiState.value.project.room.floorMaterial)
    }

    // ---- dialog state transitions ----

    @Test
    fun `openDialog sets the dialog and openDialog null closes it`() {
        val viewModel = newViewModel()
        assertNull(viewModel.uiState.value.activeDialog)

        viewModel.openDialog(ActiveDialog.Catalog)
        assertEquals(ActiveDialog.Catalog, viewModel.uiState.value.activeDialog)

        viewModel.openDialog(null)
        assertNull(viewModel.uiState.value.activeDialog)
    }

    @Test
    fun `every standalone dialog opens and closes`() {
        val viewModel = newViewModel()
        val dialogs = listOf(
            ActiveDialog.Catalog,
            ActiveDialog.RoomSettings,
            ActiveDialog.Materials,
            ActiveDialog.Layers,
            ActiveDialog.SketchCanvas,
            ActiveDialog.ExportStudio,
            ActiveDialog.ErgonomicInspector,
            ActiveDialog.GrowthTour
        )
        for (dialog in dialogs) {
            viewModel.openDialog(dialog)
            assertEquals(dialog, viewModel.uiState.value.activeDialog)
            viewModel.openDialog(null)
            assertNull(viewModel.uiState.value.activeDialog)
        }
    }

    @Test
    fun `every hub opens on its requested non-default tab`() {
        val viewModel = newViewModel()
        val hubs = listOf(
            ActiveDialog.MaterialsHub(MaterialsHubTab.CUT_LIST),
            ActiveDialog.RenderHub(RenderHubTab.CINEMATIC_PRO),
            ActiveDialog.GlobalHub(GlobalHubTab.OPTIONS),
            ActiveDialog.ProjectsHub(ProjectsHubTab.AUTO_SAVE),
            ActiveDialog.CabinetHub(CabinetHubTab.PHOTO),
            ActiveDialog.SmartHub(SmartHubTab.WATER_ELECTRIC),
            ActiveDialog.ImportHub(ImportHubTab.PERSPECTIVE),
            ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER),
            ActiveDialog.AiMediaHub(AiMediaHubTab.MEDIA)
        )
        for (hub in hubs) {
            viewModel.openDialog(hub)
            assertEquals(hub, viewModel.uiState.value.activeDialog)
        }
    }

    @Test
    fun `opening a second dialog replaces the first`() {
        val viewModel = newViewModel()
        viewModel.openDialog(ActiveDialog.Catalog)
        viewModel.openDialog(ActiveDialog.ExportStudio)
        assertEquals(ActiveDialog.ExportStudio, viewModel.uiState.value.activeDialog)
    }

    @Test
    fun `dialog stays open across an unrelated state change`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project.room.floorMaterial
        val next = MaterialFinish.ALL_FINISHES.first { it != before }

        viewModel.openDialog(ActiveDialog.ExportStudio)
        viewModel.changeFloorMaterial(next)
        assertEquals(ActiveDialog.ExportStudio, viewModel.uiState.value.activeDialog)
        assertEquals(next, viewModel.uiState.value.project.room.floorMaterial)
    }

    // ---- template application ----

    private fun pickForeignTemplate(viewModel: KitchenEditorViewModel) =
        repository.getSampleTemplates().first {
            it.id != viewModel.uiState.value.project.id &&
                it.room != viewModel.uiState.value.project.room
        }

    @Test
    fun `loadTemplate replaces the project with the template`() {
        val viewModel = newViewModel()
        val template = pickForeignTemplate(viewModel)
        val oldProject = viewModel.uiState.value.project

        viewModel.loadTemplate(template.id)
        idleMainLooper()

        val state = viewModel.uiState.value
        assertEquals(template.id, state.project.id)
        assertEquals(template.name, state.project.name)
        assertEquals(template.room, state.project.room)
        assertEquals(template.elements.size, state.project.elements.size)
        assertEquals(
            template.elements.map { it.id }.toSet(),
            state.project.elements.map { it.id }.toSet()
        )
        assertNotEquals(oldProject.id, state.project.id)
        assertTrue(state.selectedElementIds.isEmpty())
    }

    @Test
    fun `loadTemplate with an unknown id leaves the project untouched`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project

        viewModel.loadTemplate("no_such_template")
        idleMainLooper()

        assertEquals(before, viewModel.uiState.value.project)
    }

    @Test
    fun `undo after loadTemplate restores the old room and elements`() {
        val viewModel = newViewModel()
        val template = pickForeignTemplate(viewModel)
        val oldProject = viewModel.uiState.value.project

        viewModel.loadTemplate(template.id)
        idleMainLooper()
        assertEquals(template.id, viewModel.uiState.value.project.id)

        // Two undoable commands: room replacement + element replacement.
        viewModel.undo()
        viewModel.undo()
        val restored = viewModel.uiState.value.project
        assertEquals(oldProject.room, restored.room)
        assertEquals(oldProject.elements, restored.elements)
    }

    @Test
    fun `redo after undoing a template re-applies the template`() {
        val viewModel = newViewModel()
        val template = pickForeignTemplate(viewModel)
        val oldProject = viewModel.uiState.value.project

        viewModel.loadTemplate(template.id)
        idleMainLooper()
        viewModel.undo()
        viewModel.undo()
        assertEquals(oldProject.room, viewModel.uiState.value.project.room)

        viewModel.redo()
        viewModel.redo()
        val reapplied = viewModel.uiState.value.project
        assertEquals(template.id, reapplied.id)
        assertEquals(template.room, reapplied.room)
    }

    @Test
    fun `loadTemplate closes any open dialog`() {
        val viewModel = newViewModel()
        val template = pickForeignTemplate(viewModel)

        viewModel.openDialog(ActiveDialog.Catalog)
        assertEquals(ActiveDialog.Catalog, viewModel.uiState.value.activeDialog)

        viewModel.loadTemplate(template.id)
        idleMainLooper()

        assertNull(viewModel.uiState.value.activeDialog)
        assertEquals(template.id, viewModel.uiState.value.project.id)
    }
}

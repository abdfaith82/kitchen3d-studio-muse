package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.core.camera.CameraMode
import com.example.core.i18n.AppLanguage
import com.example.core.units.MeasurementUnitSystem
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.domain.model.MaterialFinish
import com.example.domain.model.ReferenceKitchenPreset
import com.example.presentation.viewmodel.KitchenEditorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Slice 8 (v2.0 Phase A) — ViewModel split regression tests.
 *
 * The ViewModel keeps its exact public API as a facade over
 * ProjectStateHolder + Materials/Camera/GlobalSettings controllers. These
 * tests drive the facade the way the UI does and assert the state that
 * each controller owns, so a broken delegation fails here instead of on
 * the phone. Same construction pattern as ExampleRobolectricTest
 * (real ViewModel, repository with dao = null, no looper pumping: all
 * assertions are synchronous state reads).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ViewModelSplitTest {

    private fun newViewModel(): KitchenEditorViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return KitchenEditorViewModel(
            application = app,
            repository = KitchenProjectRepositoryImpl(dao = null)
        )
    }

    @Test
    fun `materials controller changes floor finish through the facade and undo reverts it`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project.room.floorMaterial
        val next = MaterialFinish.ALL_FINISHES.first { it != before }

        viewModel.changeFloorMaterial(next)
        assertEquals(next, viewModel.uiState.value.project.room.floorMaterial)

        viewModel.undo()
        assertEquals(before, viewModel.uiState.value.project.room.floorMaterial)
    }

    @Test
    fun `materials controller changes wall finish through the facade`() {
        val viewModel = newViewModel()
        val before = viewModel.uiState.value.project.room.wallFinish
        val next = MaterialFinish.ALL_FINISHES.first { it != before }

        viewModel.changeWallFinish(next)
        assertEquals(next, viewModel.uiState.value.project.room.wallFinish)
        assertNotEquals(before, viewModel.uiState.value.project.room.wallFinish)
    }

    @Test
    fun `camera controller orbits zooms and switches mode through the facade`() {
        val viewModel = newViewModel()
        assertEquals(35f, viewModel.uiState.value.cameraYaw)

        viewModel.updateCameraOrbit(10f, 0f)
        assertEquals(45f, viewModel.uiState.value.cameraYaw)

        viewModel.updateCameraZoom(2f)
        assertEquals(2f, viewModel.uiState.value.cameraZoom)

        viewModel.setCameraMode(CameraMode.TOP_DOWN)
        assertEquals(CameraMode.TOP_DOWN, viewModel.uiState.value.cameraMode)
    }

    @Test
    fun `settings controller updates language and units through the facade`() {
        val viewModel = newViewModel()

        viewModel.setAppLanguage(AppLanguage.FRENCH)
        assertEquals(AppLanguage.FRENCH, viewModel.uiState.value.appLanguage)

        viewModel.toggleUnitSystem()
        assertEquals(MeasurementUnitSystem.IMPERIAL, viewModel.uiState.value.unitSystem)
    }

    @Test
    fun `applyReferencePreset still orchestrates room finishes and camera through the facade`() {
        val viewModel = newViewModel()
        val preset = ReferenceKitchenPreset.COMPACT_L_300

        viewModel.applyReferencePreset(preset)

        val state = viewModel.uiState.value
        assertEquals(3000f, state.project.room.widthMm)
        assertEquals(preset.wallFinish, state.project.room.wallFinish)
        assertEquals(preset.floorMaterial, state.project.room.floorMaterial)
        assertEquals(preset.name, state.appliedReferencePresetId)
    }
}

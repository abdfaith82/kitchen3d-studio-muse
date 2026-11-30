package com.example

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import com.example.core.sketch.DrawnStroke
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.presentation.viewmodel.KitchenEditorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase C Slice 2 — sketch close protection, ViewModel side.
 *
 * A plain close must NOT clear the sketch: the dialog mirrors its strokes
 * into the ViewModel and a dismiss without an explicit clear leaves them
 * there, so reopening the dialog restores the drawing. Only the explicit
 * apply path calls [KitchenEditorViewModel.clearSketchState] (the sketch
 * was converted into the scene). Same construction pattern as
 * ViewModelSplitTest (real ViewModel, repository with dao = null).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SketchStateRetentionTest {

    private fun newViewModel(): KitchenEditorViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return KitchenEditorViewModel(
            application = app,
            repository = KitchenProjectRepositoryImpl(dao = null)
        )
    }

    private fun stroke() = DrawnStroke(
        points = listOf(Offset(0f, 0f), Offset(120f, 0f), Offset(120f, 90f))
    )

    @Test
    fun `strokes survive a plain dismiss without clear`() {
        val viewModel = newViewModel()
        val strokes = listOf(stroke(), stroke())
        viewModel.updateSketchState(strokes, null, null)

        // Plain close: no clearSketchState() call — the dismiss path.
        assertEquals(strokes, viewModel.sketchStrokes.value)
        assertEquals(2, viewModel.sketchStrokes.value.size)
    }

    @Test
    fun `strokes survive a second mirror update after a dismiss`() {
        val viewModel = newViewModel()
        val strokes = listOf(stroke())
        viewModel.updateSketchState(strokes, null, null)
        viewModel.updateSketchState(strokes, null, null)

        assertEquals(strokes, viewModel.sketchStrokes.value)
    }

    @Test
    fun `clearSketchState empties strokes only on the explicit apply path`() {
        val viewModel = newViewModel()
        viewModel.updateSketchState(listOf(stroke()), null, null)
        assertTrue(viewModel.sketchStrokes.value.isNotEmpty())

        viewModel.clearSketchState()

        assertTrue(viewModel.sketchStrokes.value.isEmpty())
        assertEquals(null, viewModel.sketchCalibrationMarker.value)
        assertEquals(null, viewModel.sketchBackgroundBitmap.value)
    }
}

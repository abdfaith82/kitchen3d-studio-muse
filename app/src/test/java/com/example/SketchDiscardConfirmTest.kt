package com.example

import androidx.compose.ui.geometry.Offset
import com.example.core.sketch.DrawnStroke
import com.example.presentation.ui.sketchNeedsDiscardConfirm
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase C Slice 2 — sketch close protection: the "تجاهل الرسم؟" confirm
 * must only appear when there is actually something to lose (unapplied
 * strokes present). Pure decision function, no Android framework needed.
 */
class SketchDiscardConfirmTest {

    private fun stroke() = DrawnStroke(
        points = listOf(Offset(0f, 0f), Offset(120f, 0f), Offset(120f, 90f))
    )

    @Test
    fun `empty sketch needs no discard confirm`() {
        assertFalse(sketchNeedsDiscardConfirm(emptyList()))
    }

    @Test
    fun `one stroke needs a discard confirm`() {
        assertTrue(sketchNeedsDiscardConfirm(listOf(stroke())))
    }

    @Test
    fun `several strokes need a discard confirm`() {
        assertTrue(sketchNeedsDiscardConfirm(listOf(stroke(), stroke(), stroke())))
    }

    @Test
    fun `a single dot stroke still counts as something to lose`() {
        val dot = DrawnStroke(points = listOf(Offset(50f, 50f)))
        assertTrue(sketchNeedsDiscardConfirm(listOf(dot)))
    }
}

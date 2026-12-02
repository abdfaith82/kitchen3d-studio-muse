package com.example.presentation.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Systemic overlap fix (2026-12-02) — the 2D floating HUD (snap row +
 * undo bar) sits on top of the canvas, but the plan was fitted dead-centre
 * in the whole canvas, so its top wall and dimension labels were drawn
 * under the HUD (Abd's screenshot: the labels cut off behind the snap
 * row). The fit now reserves the HUD height at the top ([topInsetPx])
 * and centres the plan in the remaining area; these tests pin that the
 * plan's top edge always stays below the inset and the plan stays inside
 * the canvas.
 */
class Viewport2DFitTest {

    private val roomW = 4400f
    private val roomD = 3800f
    private val margin = 60f

    @Test
    fun `fit without inset centres the plan like before`() {
        val fit = computeFloorplan2DFit(1080f, 1920f, 0f, 1f, Offset.Zero, roomW, roomD)
        // Width binds: scale = (1080 - 120) / 4400.
        assertEquals(960f / 4400f, fit.baseScale, 0.001f)
        // Centred vertically: originY = 1920/2 - 3800*scale/2.
        assertEquals(1920f / 2f - roomD * fit.baseScale / 2f, fit.originY, 0.5f)
        assertEquals(1080f / 2f - roomW * fit.baseScale / 2f, fit.originX, 0.5f)
    }

    @Test
    fun `fit with a HUD inset keeps the plan top below the HUD`() {
        val inset = 500f
        val fit = computeFloorplan2DFit(1080f, 1920f, inset, 1f, Offset.Zero, roomW, roomD)
        // Top edge of the plan sits at least a margin below the inset.
        assertTrue(fit.originY >= inset + margin - 0.01f)
        // Bottom edge of the plan stays inside the canvas minus the margin.
        assertTrue(fit.originY + roomD * fit.baseScale <= 1920f - margin + 0.01f)
        // Width still binds, so the scale is unchanged — the plan only moves down.
        assertEquals(960f / 4400f, fit.baseScale, 0.001f)
    }

    @Test
    fun `fit with a HUD inset shrinks the plan when depth binds`() {
        // Narrow room: depth binds the scale, so the inset must shrink it.
        val noInset = computeFloorplan2DFit(1080f, 1920f, 0f, 1f, Offset.Zero, 2000f, 3800f)
        val withInset = computeFloorplan2DFit(1080f, 1920f, 500f, 1f, Offset.Zero, 2000f, 3800f)
        assertTrue(withInset.baseScale < noInset.baseScale)
        assertTrue(withInset.originY >= 500f + margin - 0.01f)
        assertTrue(withInset.originY + 3800f * withInset.baseScale <= 1920f - margin + 0.01f)
    }

    @Test
    fun `fit honours pan and zoom on top of the inset`() {
        val fit = computeFloorplan2DFit(1080f, 1920f, 300f, 2f, Offset(40f, -25f), roomW, roomD)
        val base = computeFloorplan2DFit(1080f, 1920f, 300f, 1f, Offset.Zero, roomW, roomD)
        assertEquals(base.baseScale * 2f, fit.baseScale, 0.001f)
        assertEquals(1080f / 2f - roomW * fit.baseScale / 2f + 40f, fit.originX, 0.01f)
        assertEquals((1920f + 300f) / 2f - roomD * fit.baseScale / 2f - 25f, fit.originY, 0.01f)
    }
}

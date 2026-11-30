package com.example

import androidx.compose.ui.unit.LayoutDirection
import com.example.presentation.ui.sidebarSlideOffsetSign
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.0 Phase C Slice 5 — RTL slide-direction helper (audit F15).
 *
 * The collapsible sidebar is anchored at Alignment.CenterStart: right in RTL
 * (Arabic), left in LTR. slideInHorizontally/slideOutHorizontally take a
 * pixel offset, so the sign must follow the layout direction — positive in
 * RTL (enter from the right), negative in LTR (enter from the left). The old
 * code always used -it, so in Arabic the panel slid in from the wrong side.
 */
class RtlLayoutHelpersTest {

    @Test
    fun `rtl sidebar slides in from the right (positive offset)`() {
        assertEquals(1, sidebarSlideOffsetSign(LayoutDirection.Rtl))
    }

    @Test
    fun `ltr sidebar slides in from the left (negative offset)`() {
        assertEquals(-1, sidebarSlideOffsetSign(LayoutDirection.Ltr))
    }

    @Test
    fun `offset signs are exact opposites so enter and exit mirror each other`() {
        val rtl = sidebarSlideOffsetSign(LayoutDirection.Rtl)
        val ltr = sidebarSlideOffsetSign(LayoutDirection.Ltr)
        assertEquals(0, rtl + ltr)
    }
}

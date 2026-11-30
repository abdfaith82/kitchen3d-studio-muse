package com.example.presentation.ui

import androidx.compose.ui.unit.LayoutDirection

/**
 * v2.0 Phase C Slice 5 — RTL slide-direction helper (audit F15).
 *
 * The collapsible sidebar is anchored at [Alignment.CenterStart], which is the
 * RIGHT side in an RTL (Arabic) layout and the LEFT side in LTR. A slide-in
 * must therefore start off-screen on the panel's own side: a positive offset
 * in RTL (enter from the right) and a negative offset in LTR (enter from the
 * left). The old code always used `-it`, so in Arabic the panel crossed the
 * whole canvas from the left.
 *
 * Returns +1 for [LayoutDirection.Rtl] and -1 for [LayoutDirection.Ltr];
 * multiply by the full width (`it` in `slideInHorizontally` /
 * `slideOutHorizontally`) to get the pixel offset.
 */
internal fun sidebarSlideOffsetSign(layoutDirection: LayoutDirection): Int =
    if (layoutDirection == LayoutDirection.Rtl) 1 else -1

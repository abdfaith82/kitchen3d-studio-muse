package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Phase D Slice 1 — ONE cap for every floating panel (audit F8/F9).
 *
 * Fixed 340/390dp panels were wider than a 360dp phone, and the old tall
 * height caps (720/680/660dp, now gone after the Phase C consolidation)
 * assumed tall screens. Every floating panel now takes 92% of the
 * available width, capped at its own max, and no panel may exceed
 * [FloatingPanelMaxHeight]. Panels that already cap lower (e.g. the 2D
 * history panel at 260dp) keep their lower cap.
 */
internal val FloatingPanelMaxWidth = 420.dp
internal val FloatingPanelMaxHeight = 520.dp

internal fun Modifier.responsivePanelWidth(maxWidth: Dp = FloatingPanelMaxWidth): Modifier =
    fillMaxWidth(0.92f).widthIn(max = maxWidth)

/**
 * Phase C Slice 3 — ONE shared dialog shell (audit F17).
 *
 * Before this, all 31 dialogs copy-pasted the same header: a full-size
 * Surface (BackgroundDeep, 22dp corners, 8dp padding) + a Row with a
 * 20dp accent icon, a 15sp bold title and a close button. Any header fix
 * had to be repeated 31 times — which is exactly why fixed headers stayed
 * broken in other dialogs. This scaffold is the single header: icon +
 * title + close ("إغلاق"), consistent surface shape/color/padding.
 *
 * The [content] lambda is a [ColumnScope] receiver, so callers keep their
 * `LazyColumn(Modifier.weight(1f)...)` exactly as before.
 *
 * PILOT (Slice 3): WaterElectricDialog + CutListDialog only. Full rollout
 * happens in Slice 4 (dialog consolidation): every dialog uses this shell.
 *
 * Two behaviours vary per dialog and are therefore parameters, not
 * hard-coded — changing them would be a behaviour change, not a header fix:
 * - [dismissOnClickOutside]: most dialogs pass `false` (their old
 *   `DialogProperties` did); the two pilot dialogs used the default `true`.
 * - [imePadding]: dialogs with text fields had `imePadding()` on their
 *   Surface so the keyboard never covers an input (Slice 2).
 */
@Composable
fun DialogScaffold(
    title: String,
    icon: ImageVector,
    onDismiss: () -> Unit,
    testTag: String,
    dismissOnClickOutside: Boolean = true,
    imePadding: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = dismissOnClickOutside
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
                .then(if (imePadding) Modifier.imePadding() else Modifier)
                .testTag(testTag),
            shape = RoundedCornerShape(22.dp),
            color = AppColors.BackgroundDeep
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Decorative: the title text right next to it says the same thing.
                        Icon(icon, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(title, color = AppColors.TextPrimary, style = AppTypography.DialogTitle)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = AppColors.TextPrimary)
                    }
                }

                content()
            }
        }
    }
}

/**
 * Phase C Slice 4 — keep-alive tab host for merged hub dialogs.
 *
 * A hub shows one tab at a time, but the other tabs stay composed instead
 * of leaving the composition. That keeps each tab's `remember` /
 * `rememberSaveable` state (calculator inputs, nesting settings, video
 * generation polling) alive across tab switches — disposing a tab would
 * reset its inputs and drop an in-flight video job reference.
 *
 * The hidden tabs are NEVER measured or laid out (not even at 0 size):
 * the old `Modifier.size(0.dp)` keep-alive did not hide them — Compose
 * does not clip children to a 0-size parent, so Text, ScrollableTabRow
 * and Lazy layouts measured at 0dp still drew at full intrinsic size on
 * top of the active tab (Render hub overlap bug, 2026-12-02: the
 * Render Studio tab painted over the Cinematic Pro tab). Skipping
 * measurement entirely keeps the tab composed (state alive) while it
 * draws nothing, has no semantics node and cannot take input.
 *
 * Exception: [ImportHubDialog] does NOT use this — its Perspective tab runs
 * a live CameraX preview, and keeping it composed while the Importer tab
 * is shown would keep the camera bound in the background. That hub composes
 * only the selected tab instead.
 */
@Composable
internal fun HubTabContent(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (visible) Modifier
                else Modifier.layout { _, _ -> layout(0, 0) {} }
            )
    ) {
        content()
    }
}

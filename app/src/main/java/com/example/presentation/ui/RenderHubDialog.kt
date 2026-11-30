package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.example.presentation.viewmodel.KitchenEditorUiState
import com.example.presentation.viewmodel.CameraState
import com.example.presentation.viewmodel.KitchenEditorViewModel
import com.example.presentation.viewmodel.RenderHubTab

/**
 * Phase C Slice 4 — Render hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [RenderHubTab.RENDER_STUDIO]: RenderStudio (5 render tabs: 4K cinematic,
 *   lighting, camera, PBR materials, ArchViz JSON)
 * - [RenderHubTab.CINEMATIC_PRO]: CinematicPro (its own 3 tabs: cinematic
 *   render, global styles, pro camera)
 *
 * The render studio's in-progress cancel button still works inside its tab;
 * dismissing the hub cancels any running render via the dialog scope.
 */
@Composable
fun RenderHubDialog(
    initialTab: RenderHubTab,
    state: KitchenEditorUiState,
    cameraState: CameraState,
    viewModel: KitchenEditorViewModel,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("استوديو الرندر", "سينمائي احترافي")

    DialogScaffold(
        title = "استوديو الرندر",
        icon = Icons.Default.Movie,
        onDismiss = onDismiss,
        testTag = "render_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = false
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("render_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == RenderHubTab.RENDER_STUDIO.ordinal) {
                RenderStudioDialogContent(
                    state = state,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == RenderHubTab.CINEMATIC_PRO.ordinal) {
                CinematicProDialogContent(
                    cameraState = cameraState,
                    gizmoMode = state.gizmoMode,
                    viewModel = viewModel,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

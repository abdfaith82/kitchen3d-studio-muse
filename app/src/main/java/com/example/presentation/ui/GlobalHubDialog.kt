package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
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
import com.example.presentation.viewmodel.GlobalHubTab
import com.example.presentation.viewmodel.KitchenEditorUiState
import com.example.presentation.viewmodel.CameraState
import com.example.presentation.viewmodel.KitchenEditorViewModel

/**
 * Phase C Slice 4 — Global hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [GlobalHubTab.STUDIO]: GlobalStudio (languages & regions, reference
 *   presets, realism settings — its own 3 sub-tabs stay inside)
 * - [GlobalHubTab.OPTIONS]: GlobalOptions (view mode, units, snapping,
 *   walkthrough, auto-rotate, realistic view, shortcuts)
 *
 * The options tab's "open Global Studio" shortcut now switches to the
 * studio tab instead of opening a second dialog.
 */
@Composable
fun GlobalHubDialog(
    initialTab: GlobalHubTab,
    state: KitchenEditorUiState,
    cameraState: CameraState,
    viewModel: KitchenEditorViewModel,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("الاستوديو", "الخيارات")

    DialogScaffold(
        title = "الاستوديو العالمي",
        icon = Icons.Default.Language,
        onDismiss = onDismiss,
        testTag = "global_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = false
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("global_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == GlobalHubTab.STUDIO.ordinal) {
                GlobalStudioDialogContent(
                    state = state,
                    viewModel = viewModel,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == GlobalHubTab.OPTIONS.ordinal) {
                GlobalOptionsDialogContent(
                    viewMode = state.viewMode,
                    unitSystem = state.unitSystem,
                    showLiveDimensions = state.showLiveDimensions,
                    isSmartSnappingEnabled = state.isSmartSnappingEnabled,
                    cameraState = cameraState,
                    onDismiss = onDismiss,
                    onSetViewMode = { viewModel.setViewMode(it) },
                    onToggleLiveDimensions = { viewModel.toggleLiveDimensions() },
                    onToggleSmartSnapping = { viewModel.toggleSmartSnapping() },
                    onSetUnitSystem = { viewModel.setUnitSystem(it) },
                    onSetCameraMode = { viewModel.setCameraMode(it) },
                    onToggleAutoRotate = { viewModel.toggleCameraAutoRotate() },
                    onRealisticView = { viewModel.applyRealisticViewPreset() },
                    onOpenDialog = { dialog -> viewModel.openDialog(dialog) }
                )
            }
        }
    }
}

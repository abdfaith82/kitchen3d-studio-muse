package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderSpecial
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
import com.example.data.local.autosave.AutoSaveUiState
import com.example.data.local.entity.AutoSaveSnapshotEntity
import com.example.presentation.viewmodel.KitchenEditorViewModel
import com.example.presentation.viewmodel.ProjectsHubTab

/**
 * Phase C Slice 4 — Projects hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [ProjectsHubTab.PROJECTS]: ProjectsManager (open/save/duplicate/delete)
 * - [ProjectsHubTab.AUTO_SAVE]: AutoSaveStatus (interval, checkpoints, restore)
 */
@Composable
fun ProjectsHubDialog(
    initialTab: ProjectsHubTab,
    viewModel: KitchenEditorViewModel,
    autoSaveState: AutoSaveUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectIntervalSeconds: (Int) -> Unit,
    onSaveCheckpointNow: () -> Unit,
    onRestoreSnapshot: (AutoSaveSnapshotEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("المشاريع", "الحفظ التلقائي")

    DialogScaffold(
        title = "المشاريع والحفظ",
        icon = Icons.Default.FolderSpecial,
        onDismiss = onDismiss,
        testTag = "projects_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("projects_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == ProjectsHubTab.PROJECTS.ordinal) {
                ProjectsManagerDialogContent(
                    viewModel = viewModel,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == ProjectsHubTab.AUTO_SAVE.ordinal) {
                AutoSaveStatusDialogContent(
                    autoSaveState = autoSaveState,
                    onToggleEnabled = onToggleEnabled,
                    onSelectIntervalSeconds = onSelectIntervalSeconds,
                    onSaveCheckpointNow = onSaveCheckpointNow,
                    onRestoreSnapshot = onRestoreSnapshot,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

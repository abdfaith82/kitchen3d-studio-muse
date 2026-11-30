package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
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
import com.example.core.geometry.AutomaticFillerEngine.FillerRequestConfig
import com.example.domain.model.KitchenElement
import com.example.domain.model.WallSide
import com.example.presentation.viewmodel.AccessoriesHubTab
import com.example.presentation.viewmodel.KitchenEditorUiState

/**
 * Phase C Slice 4 — Accessories & filler hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [AccessoriesHubTab.ACCESSORIES]: SmartAccessories (interior accessories,
 *   auto-linked to the BOM — its BOM button opens the Materials hub)
 * - [AccessoriesHubTab.FILLER]: CabinetFillerTool (automatic wall fillers)
 */
@Composable
fun AccessoriesHubDialog(
    initialTab: AccessoriesHubTab,
    state: KitchenEditorUiState,
    elements: List<KitchenElement>,
    enabledAccessoryIds: Set<String>,
    onToggleAccessory: (String) -> Unit,
    onEnableAllCompatible: () -> Unit,
    onOpenBomDialog: () -> Unit,
    onApplyFillerConfig: (FillerRequestConfig) -> Unit,
    onRemoveWallFillers: (WallSide) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("الإكسسوارات", "أداة الفيلر")

    DialogScaffold(
        title = "الإكسسوارات والفيلر",
        icon = Icons.Default.Build,
        onDismiss = onDismiss,
        testTag = "accessories_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("accessories_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == AccessoriesHubTab.ACCESSORIES.ordinal) {
                SmartAccessoriesDialogContent(
                    elements = elements,
                    region = state.kitchenRegion,
                    enabledAccessoryIds = enabledAccessoryIds,
                    onToggleAccessory = onToggleAccessory,
                    onEnableAllCompatible = onEnableAllCompatible,
                    onOpenBomDialog = onOpenBomDialog,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == AccessoriesHubTab.FILLER.ordinal) {
                CabinetFillerToolDialogContent(
                    room = state.project.room,
                    selectedWallSide = state.selectedWallSide,
                    elements = state.project.elements,
                    onApplyFillerConfig = onApplyFillerConfig,
                    onRemoveWallFillers = onRemoveWallFillers,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

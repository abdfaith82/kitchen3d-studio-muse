package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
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
import com.example.core.geometry.MepEngine
import com.example.core.geometry.SmartLayoutEngine.SmartLayoutConfig
import com.example.domain.model.KitchenElement
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import com.example.presentation.viewmodel.SmartHubTab

/**
 * Phase C Slice 4 — Smart tools hub (audit F18).
 *
 * Merges 3 dialogs into one tabbed dialog (all features kept as tabs):
 * - [SmartHubTab.LAYOUT]: SmartLayout (generates a full kitchen + confirm flow)
 * - [SmartHubTab.TILING]: SmartTiling (floor / backsplash tile calculator)
 * - [SmartHubTab.WATER_ELECTRIC]: WaterElectric (auto sockets + pipe plan)
 *
 * All three are automatic generators from the same room, so they share one
 * home; the smart-layout confirm dialog still opens from the layout tab.
 */
@Composable
fun SmartHubDialog(
    initialTab: SmartHubTab,
    room: RoomStructure,
    elements: List<KitchenElement>,
    onApplySmartLayout: (SmartLayoutConfig, List<KitchenElement>) -> Unit,
    onApplyFloorMaterial: (MaterialFinish) -> Unit,
    onApplyPoints: (List<MepEngine.SuggestedPoint>) -> Unit,
    onRemovePoint: (wallId: String, utilityId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("التخطيط الذكي", "التبليط الذكي", "الماء والكهرباء")

    DialogScaffold(
        title = "الأدوات الذكية",
        icon = Icons.Default.AutoAwesome,
        onDismiss = onDismiss,
        testTag = "smart_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("smart_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == SmartHubTab.LAYOUT.ordinal) {
                SmartLayoutDialogContent(
                    room = room,
                    onApply = onApplySmartLayout,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == SmartHubTab.TILING.ordinal) {
                SmartTilingDialogContent(
                    room = room,
                    elements = elements,
                    onApplyFloorMaterial = onApplyFloorMaterial,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == SmartHubTab.WATER_ELECTRIC.ordinal) {
                WaterElectricDialogContent(
                    room = room,
                    elements = elements,
                    onApplyPoints = onApplyPoints,
                    onRemovePoint = onRemovePoint,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

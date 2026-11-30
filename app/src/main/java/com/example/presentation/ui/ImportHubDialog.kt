package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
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
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.presentation.viewmodel.ImportHubTab
import com.example.presentation.viewmodel.KitchenEditorUiState

/**
 * Phase C Slice 4 — Import & AR camera hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [ImportHubTab.IMPORTER]: ModelImporter (camera / file / gallery import)
 * - [ImportHubTab.PERSPECTIVE]: PerspectiveOverlay (live AR camera design)
 *
 * Unlike the other hubs this one does NOT keep both tabs composed: the
 * Perspective tab runs a live CameraX preview, and keeping it composed
 * while the Importer tab is shown would keep the camera bound in the
 * background (and the Importer tab has its own camera). Only the selected
 * tab is composed here, so switching tabs resets that tab's inputs — the
 * camera-safe trade-off, documented in [HubTabContent].
 */
@Composable
fun ImportHubDialog(
    initialTab: ImportHubTab,
    state: KitchenEditorUiState,
    onMoveElement: (String, Vector3) -> Unit,
    onDragEndCommit: (String, Vector3) -> Unit = { _, _ -> },
    onSelectElement: (String?) -> Unit,
    onAddElement: (KitchenElementType) -> Unit,
    onLoadTemplate: (String) -> Unit,
    onRotateSelected: (Float) -> Unit,
    onResizeSelected: (String, Float, Float, Float) -> Unit,
    onDeleteSelected: () -> Unit,
    onCycleSelectedMaterial: () -> Unit,
    onApplyArMaterialSwap: (elementId: String, cabinetFinish: MaterialFinish?, countertopFinish: MaterialFinish?) -> Unit,
    onImportOrUpdateJson: (String) -> Int,
    onAddModelToScene: (KitchenElement) -> Unit,
    onImportJsonToScene: (String) -> Int,
    onAddCustomCameraMaterial: (MaterialFinish) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("الاستيراد", "الكاميرا الفورية")

    DialogScaffold(
        title = "الاستيراد والكاميرا",
        icon = Icons.Default.PhotoCamera,
        onDismiss = onDismiss,
        testTag = "import_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("import_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        // Conditional composition on purpose (see KDoc): only the selected
        // tab is composed, so the CameraX preview unbinds on tab switch.
        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                ImportHubTab.IMPORTER.ordinal -> ModelImporterDialogContent(
                    onAddModelToScene = onAddModelToScene,
                    onImportJsonToScene = onImportJsonToScene,
                    onAddCustomCameraMaterial = onAddCustomCameraMaterial,
                    onOpenArCameraStudio = { tab = ImportHubTab.PERSPECTIVE.ordinal },
                    onDismiss = onDismiss
                )
                else -> PerspectiveOverlayDialogContent(
                    state = state,
                    onMoveElement = onMoveElement,
                    onDragEndCommit = onDragEndCommit,
                    onSelectElement = onSelectElement,
                    onAddElement = onAddElement,
                    onLoadTemplate = onLoadTemplate,
                    onRotateSelected = onRotateSelected,
                    onResizeSelected = onResizeSelected,
                    onDeleteSelected = onDeleteSelected,
                    onCycleSelectedMaterial = onCycleSelectedMaterial,
                    onApplyArMaterialSwap = onApplyArMaterialSwap,
                    onImportOrUpdateJson = onImportOrUpdateJson,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

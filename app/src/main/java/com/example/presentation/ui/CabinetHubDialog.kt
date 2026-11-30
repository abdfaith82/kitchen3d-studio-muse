package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ViewInAr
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
import com.example.core.cam.ParametricCabinet
import com.example.core.math.Vector3
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.presentation.viewmodel.CabinetHubTab

/**
 * Phase C Slice 4 — Cabinet design hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [CabinetHubTab.PARAMETRIC]: ParametricCabinet (procedural cabinet library)
 * - [CabinetHubTab.PHOTO]: PhotoCabinetDesigner (cabinet from front/side photos)
 */
@Composable
fun CabinetHubDialog(
    initialTab: CabinetHubTab,
    initialElement: KitchenElement?,
    unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.METRIC,
    onApplyCabinet: (ParametricCabinet) -> Unit,
    onCreateCustomCabinet: (
        customName: String,
        baseType: KitchenElementType,
        dimensionsMm: Vector3,
        frontMaterial: MaterialFinish,
        sideMaterial: MaterialFinish,
        countertopMaterial: MaterialFinish?,
        hasBackPanel: Boolean,
        hasFullSidePanels: Boolean,
        boardThicknessMm: Float,
        divisionsCount: Int,
        frontPhotoUri: String?,
        sidePhotoUri: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("خزائن إجرائية", "تصميم من الصور")

    DialogScaffold(
        title = "تصميم الخزائن",
        icon = Icons.Default.ViewInAr,
        onDismiss = onDismiss,
        testTag = "cabinet_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("cabinet_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == CabinetHubTab.PARAMETRIC.ordinal) {
                ParametricCabinetDialogContent(
                    initialElement = initialElement,
                    unitSystem = unitSystem,
                    onApplyCabinet = onApplyCabinet,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == CabinetHubTab.PHOTO.ordinal) {
                PhotoCabinetDesignerDialogContent(
                    onCreateCustomCabinet = onCreateCustomCabinet,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

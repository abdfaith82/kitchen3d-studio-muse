package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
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
import com.example.core.cam.CabinetryAluminumCutInput
import com.example.core.cam.CustomMaterialOverridePreset
import com.example.core.cam.ParametricCabinet
import com.example.core.cam.StandardMaterialDimensionsConfig
import com.example.core.cam.StandardMelamineSheetSize
import com.example.core.i18n.KitchenRegion
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.KitchenElement
import com.example.domain.repository.BillOfMaterials
import com.example.presentation.viewmodel.MaterialsHubTab

/**
 * Phase C Slice 4 — Materials & Cutting hub (audit F18).
 *
 * Merges 5 dialogs into one tabbed dialog (all features kept as tabs):
 * - [MaterialsHubTab.CALCULATOR]: AluminumMelamineCalculator (boards + bars)
 * - [MaterialsHubTab.BAR_NESTING]: AluminumBarNesting (1D bar nesting)
 * - [MaterialsHubTab.NESTING_OPTIMIZER]: NestingOptimizer (2D sheet nesting)
 * - [MaterialsHubTab.CUT_LIST]: CutList (per-cabinet cut list + CSV)
 * - [MaterialsHubTab.BILL_OF_MATERIALS]: BillOfMaterials (BOM + cost charts)
 *
 * The calculator's "open nesting" buttons switch tabs inside the hub
 * instead of opening another dialog; the nesting optimizer's CNC/DXF
 * export still opens the Export Studio via [onExportCncDxf].
 */
@Composable
fun MaterialsHubDialog(
    initialTab: MaterialsHubTab,
    selectedElement: KitchenElement?,
    sceneCabinets: List<ParametricCabinet>,
    initialMaterialDimensionsConfig: StandardMaterialDimensionsConfig,
    initialSavedSheetSizes: List<StandardMelamineSheetSize>,
    onUpdateMaterialDimensionsConfig: (StandardMaterialDimensionsConfig) -> Unit,
    onSaveCustomSheetSize: (StandardMelamineSheetSize) -> Unit,
    onCreateOrUpdateCabinetIn3D: (ParametricCabinet) -> Unit,
    savedPresets: List<CustomMaterialOverridePreset>,
    activePreset: CustomMaterialOverridePreset,
    onApplyManualOverride: (CustomMaterialOverridePreset) -> Unit,
    onSaveCustomPreset: (CustomMaterialOverridePreset) -> Unit,
    onToggleBackingAll: (Boolean, String, Float) -> Unit,
    initialPrimaryBarLengthMm: Float,
    initialAvailableBarLengthsMm: List<Float>,
    initialCustomCuts: List<CabinetryAluminumCutInput>,
    onUpdateCustomCuts: (List<CabinetryAluminumCutInput>) -> Unit,
    onUpdatePrimaryBarLengthMm: (Float) -> Unit,
    bom: BillOfMaterials?,
    unitSystem: MeasurementUnitSystem,
    region: KitchenRegion = KitchenRegion.MENA_GULF,
    onToggleUnitSystem: () -> Unit,
    onExportCncDxf: () -> Unit,
    onDismiss: () -> Unit
) {
    // rememberSaveable(initialTab): rotation keeps the tab; opening the hub
    // from another entry point re-selects the requested tab.
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("الحاسبة", "تعشيق القضبان", "تعشيق الألواح", "قائمة القطع", "جدول الكميات")

    DialogScaffold(
        title = "المواد والتقطيع",
        icon = Icons.Default.ContentCut,
        onDismiss = onDismiss,
        testTag = "materials_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("materials_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == MaterialsHubTab.CALCULATOR.ordinal) {
                AluminumMelamineCalculatorDialogContent(
                    selectedElement = selectedElement,
                    sceneCabinets = sceneCabinets,
                    initialMaterialDimensionsConfig = initialMaterialDimensionsConfig,
                    initialSavedSheetSizes = initialSavedSheetSizes,
                    onUpdateMaterialDimensionsConfig = onUpdateMaterialDimensionsConfig,
                    onSaveCustomSheetSize = onSaveCustomSheetSize,
                    onCreateOrUpdateCabinetIn3D = onCreateOrUpdateCabinetIn3D,
                    onOpenFullNestingOptimizer = { tab = MaterialsHubTab.NESTING_OPTIMIZER.ordinal },
                    onOpenAluminumBarNesting = { tab = MaterialsHubTab.BAR_NESTING.ordinal },
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == MaterialsHubTab.BAR_NESTING.ordinal) {
                AluminumBarNestingDialogContent(
                    sceneCabinets = sceneCabinets,
                    initialPrimaryBarLengthMm = initialPrimaryBarLengthMm,
                    initialAvailableBarLengthsMm = initialAvailableBarLengthsMm,
                    initialCustomCuts = initialCustomCuts,
                    onUpdateCustomCuts = onUpdateCustomCuts,
                    onUpdatePrimaryBarLengthMm = onUpdatePrimaryBarLengthMm,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == MaterialsHubTab.NESTING_OPTIMIZER.ordinal) {
                NestingOptimizerDialogContent(
                    cabinets = sceneCabinets,
                    region = region,
                    savedPresets = savedPresets,
                    activePreset = activePreset,
                    onApplyManualOverride = onApplyManualOverride,
                    onSaveCustomPreset = onSaveCustomPreset,
                    onToggleBackingAll = onToggleBackingAll,
                    onOpenAluminumBarNesting = { tab = MaterialsHubTab.BAR_NESTING.ordinal },
                    onExportCncDxf = onExportCncDxf,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == MaterialsHubTab.CUT_LIST.ordinal) {
                CutListDialogContent(
                    cabinets = sceneCabinets,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == MaterialsHubTab.BILL_OF_MATERIALS.ordinal) {
                BillOfMaterialsDialogContent(
                    bom = bom,
                    unitSystem = unitSystem,
                    region = region,
                    onToggleUnitSystem = onToggleUnitSystem,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

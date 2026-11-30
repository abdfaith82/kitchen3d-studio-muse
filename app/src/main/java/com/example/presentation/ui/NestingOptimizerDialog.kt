package com.example.presentation.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.cam.*
import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import kotlin.math.min

/**
 * Section 4: Technical Material Calculation, Cut-List & Manual Override Screen
 * (شاشة حساب الخامات والتفصيل الفني والتقطيع اليدوي)
 * - Aluminum Profiles Calculation (Horizontal & Vertical bars per cabinet, total linear meters, 6m bars with waste %)
 * - Melamine Boards & Cut Parts (Sides, Bottoms & Shelves with manual board deduction, Top Stretchers / سخات الميلامين)
 * - Interactive Cabinet Backing System (نعم يوجد ظهر / لا يوجد ظهر + تفريغ مجسم الـ 3D وتصفير الحساب فوراً)
 * - Dynamic Manual Override UI with Save as Custom Preset (حفظ التشكيلة كقالب مخصص)
 */
@Composable
internal fun NestingOptimizerDialogContent(
    cabinets: List<ParametricCabinet>,
    region: KitchenRegion = KitchenRegion.MENA_GULF,
    savedPresets: List<CustomMaterialOverridePreset> = CustomMaterialOverridePreset.DEFAULT_PRESETS,
    activePreset: CustomMaterialOverridePreset = CustomMaterialOverridePreset.DEFAULT_PRESETS.first(),
    onApplyManualOverride: (CustomMaterialOverridePreset) -> Unit = {},
    onSaveCustomPreset: (CustomMaterialOverridePreset) -> Unit = {},
    onToggleBackingAll: (Boolean, String, Float) -> Unit = { _, _, _ -> },
    onOpenAluminumBarNesting: () -> Unit = {},
    onExportCncDxf: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // Dynamic Manual Override UI state
    var presetNameText by rememberSaveable(activePreset.name) { mutableStateOf(activePreset.name) }
    var melamineThickText by rememberSaveable(activePreset.melamineThicknessMm) {
        mutableStateOf(String.format(java.util.Locale.US, "%.1f", activePreset.melamineThicknessMm))
    }
    var manualWidthDeductionText by rememberSaveable(activePreset.manualBoardWidthDeductionMm) {
        mutableStateOf(
            if (activePreset.manualBoardWidthDeductionMm > 0f)
                String.format(java.util.Locale.US, "%.1f", activePreset.manualBoardWidthDeductionMm)
            else ""
        )
    }
    var stretcherWidthText by rememberSaveable(activePreset.topStretcherWidthMm) {
        mutableStateOf(activePreset.topStretcherWidthMm.toInt().toString())
    }
    var aluProfileWidthText by rememberSaveable(activePreset.aluminumProfileWidthMm) {
        mutableStateOf(activePreset.aluminumProfileWidthMm.toInt().toString())
    }
    var aluProfileThickText by rememberSaveable(activePreset.aluminumProfileThicknessMm) {
        mutableStateOf(String.format(java.util.Locale.US, "%.1f", activePreset.aluminumProfileThicknessMm))
    }
    var aluWastePctText by rememberSaveable(activePreset.aluminumWastePercentage) {
        mutableStateOf(activePreset.aluminumWastePercentage.toInt().toString())
    }
    var hasBackPanel by rememberSaveable(activePreset.hasBackPanel) { mutableStateOf(activePreset.hasBackPanel) }
    var backMaterialTypeText by rememberSaveable(activePreset.backPanelMaterialType) { mutableStateOf(activePreset.backPanelMaterialType) }
    var backGrooveInsetText by rememberSaveable(activePreset.backGrooveInsetMm) {
        mutableStateOf(activePreset.backGrooveInsetMm.toInt().toString())
    }

    val liveOverridePreset = remember(
        presetNameText, melamineThickText, manualWidthDeductionText, stretcherWidthText,
        aluProfileWidthText, aluProfileThickText, aluWastePctText, hasBackPanel, backMaterialTypeText, backGrooveInsetText
    ) {
        val boardThick = (melamineThickText.toFloatOrNull() ?: 18f).coerceIn(8f, 36f)
        val manualDed = (manualWidthDeductionText.toFloatOrNull() ?: -1f)
        val stretchW = (stretcherWidthText.toFloatOrNull() ?: 100f).coerceIn(50f, 250f)
        val aluW = (aluProfileWidthText.toFloatOrNull() ?: 45f).coerceIn(15f, 120f)
        val aluT = (aluProfileThickText.toFloatOrNull() ?: 2f).coerceIn(0.8f, 6f)
        val aluWaste = (aluWastePctText.toFloatOrNull() ?: 8f).coerceIn(0f, 35f)
        val groove = if (hasBackPanel) (backGrooveInsetText.toFloatOrNull() ?: 10f).coerceIn(0f, 30f) else 0f

        CustomMaterialOverridePreset(
            id = "preset_${presetNameText.hashCode()}",
            nameAr = presetNameText.ifBlank { context.getString(R.string.nestopt_default_preset) },
            melamineThicknessMm = boardThick,
            backPanelThicknessMm = if (hasBackPanel) 6f else 0f,
            hasBackPanel = hasBackPanel,
            backPanelMaterialName = backMaterialTypeText,
            backGrooveInsetMm = groove,
            topStretcherWidthMm = stretchW,
            aluminumProfileSectionSizeMm = aluW,
            aluminumProfileThicknessMm = aluT,
            customWidthDeductionMm = if (manualDed > 0f) manualDed else (boardThick * 2f),
            aluminumWastePercentage = aluWaste
        )
    }

    val overriddenCabinets = remember(cabinets, liveOverridePreset) {
        cabinets.map { cab ->
            cab.copy(
                panelThicknessMm = liveOverridePreset.melamineThicknessMm,
                backPanelThicknessMm = liveOverridePreset.backPanelThicknessMm,
                hasBackPanel = liveOverridePreset.hasBackPanel,
                backPanelMaterialName = liveOverridePreset.backPanelMaterialName,
                backGrooveInsetMm = liveOverridePreset.backGrooveInsetMm,
                topStretcherWidthMm = liveOverridePreset.topStretcherWidthMm,
                aluminumProfileSectionSizeMm = liveOverridePreset.aluminumProfileSectionSizeMm,
                aluminumProfileThicknessMm = liveOverridePreset.aluminumProfileThicknessMm,
                manualWidthDeductionMm = liveOverridePreset.customWidthDeductionMm,
                aluminumWastePercentage = liveOverridePreset.aluminumWastePercentage
            )
        }
    }

    val report = remember(overriddenCabinets) {
        NestingEngine.calculateCompleteReport(cabinets = overriddenCabinets)
    }

    val allCutParts = remember(overriddenCabinets) {
        overriddenCabinets.flatMap { it.generateCarcassCutParts() }
    }

    var selectedSheetIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: التفصيل الفني والميلامين والظهر, 1: حساب بروفايلات الألمنيوم, 2: تعشيق الألواح 2D, 3: التكلفة والإكسسوارات

    // Aluminum 1D Bar Nesting interactive parameters in Tab 1
    var aluBarLengthInputText by rememberSaveable { mutableStateOf("6000") }
    var aluSawKerfInputText by rememberSaveable { mutableStateOf("4.0") }
    var aluNestingStrategy by rememberSaveable(stateSaver = enumStateSaver(AluminumNestingStrategy.entries)) { mutableStateOf(AluminumNestingStrategy.BEST_FIT_DECREASING) }

    val aluNestingResult = remember(overriddenCabinets, aluBarLengthInputText, aluSawKerfInputText, aluNestingStrategy) {
        val barLenMm = (aluBarLengthInputText.toFloatOrNull() ?: 6000f).coerceIn(500f, 12000f)
        val kerfMm = (aluSawKerfInputText.toFloatOrNull() ?: 4.0f).coerceIn(0f, 20f)
        val cutInputs = AluminumBarNestingOptimizer.extractCabinetryCutInputs(overriddenCabinets)
        AluminumBarNestingOptimizer.optimizeCutList(
            cutInputs = cutInputs,
            config = AluminumNestingConfig(
                primaryBarLengthMm = barLenMm,
                availableStandardBarLengthsMm = listOf(barLenMm, 6000f, 5800f, 6500f, 4500f).distinct(),
                sawKerfMm = kerfMm,
                strategy = aluNestingStrategy
            )
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text(
                        text = stringResource(R.string.nestopt_header_desc),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
            Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onExportCncDxf,
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(36.dp).testTag("btn_nesting_export_cnc_dxf")
                        ) {
                            Icon(Icons.Default.Architecture, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.nestopt_export_dxf), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(8.dp))

                // Global KPI Cards
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.Surface, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    KpiCard(
                        title = stringResource(R.string.nestopt_kpi_alu_title),
                        value = stringResource(R.string.nestopt_kpi_alu_fmt, report.aluminumSummary.totalMetersWithWaste, report.aluminumSummary.requiredStandardBarsCount),
                        color = AppColors.Accent
                    )
                    KpiCard(
                        title = stringResource(R.string.nestopt_kpi_sheets_title),
                        value = stringResource(R.string.nestopt_kpi_sheets_fmt, report.totalRawSheetsCount),
                        color = AppColors.Success
                    )
                    KpiCard(
                        title = stringResource(R.string.nestopt_kpi_back_title),
                        value = if (hasBackPanel) stringResource(R.string.nestopt_back_on_fmt, backMaterialTypeText) else stringResource(R.string.nestopt_back_off),
                        color = if (hasBackPanel) AppColors.SuccessLight else AppColors.Warning
                    )
                    KpiCard(
                        title = stringResource(R.string.nestopt_kpi_waste_title),
                        value = "%.1f%%".format(report.overallWoodWastePct),
                        color = if (report.overallWoodWastePct > 20f) AppColors.Error else AppColors.Warning
                    )
                    KpiCard(
                        title = stringResource(R.string.nestopt_kpi_cost_title),
                        value = RegionCurrency.formatCost(report.estimatedTotalCost, region),
                        color = AppColors.SuccessLight
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Navigation Tabs
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = AppColors.Surface,
                    contentColor = Color.White
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.testTag("nesting_tab_manual_override"),
                        text = { Text(stringResource(R.string.nestopt_tab_manual), fontSize = 11.sp) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.testTag("nesting_tab_aluminum"),
                        text = { Text(stringResource(R.string.nestopt_tab_alu_fmt, report.totalAluminumBarsCount), fontSize = 11.sp) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        modifier = Modifier.testTag("nesting_tab_sheets"),
                        text = { Text(stringResource(R.string.nestopt_tab_sheets_fmt, report.packedWoodSheets.size), fontSize = 11.sp) }
                    )
                    Tab(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        modifier = Modifier.testTag("nesting_tab_bom"),
                        text = { Text(stringResource(R.string.nestopt_tab_bom), fontSize = 11.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                when (selectedTab) {
                    0 -> {
                        // Tab 0: Manual Override UI + Cabinet Backing System + Melamine Cut Breakdown (Sides, Bottoms/Shelves, Top Stretchers)
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // 1. Saved Custom Presets Bar
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            stringResource(R.string.nestopt_saved_presets),
                                            color = AppColors.Accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(savedPresets, key = { it.id }) { p ->
                                                FilterChip(
                                                    selected = presetNameText == p.name,
                                                    onClick = {
                                                        presetNameText = p.name
                                                        melamineThickText = p.melamineThicknessMm.toString()
                                                        manualWidthDeductionText = if (p.manualBoardWidthDeductionMm > 0f) p.manualBoardWidthDeductionMm.toString() else ""
                                                        stretcherWidthText = p.topStretcherWidthMm.toInt().toString()
                                                        aluProfileWidthText = p.aluminumProfileWidthMm.toInt().toString()
                                                        aluProfileThickText = p.aluminumProfileThicknessMm.toString()
                                                        aluWastePctText = p.aluminumWastePercentage.toInt().toString()
                                                        hasBackPanel = p.hasBackPanel
                                                        backMaterialTypeText = p.backPanelMaterialType
                                                        backGrooveInsetText = p.backGrooveInsetMm.toInt().toString()
                                                        onApplyManualOverride(p)
                                                    },
                                                    label = { Text(if (p.nameRes != 0) context.getString(p.nameRes) else p.name, fontSize = 11.sp) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = AppColors.AccentDark,
                                                        selectedLabelColor = Color.White
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Interactive Cabinet Backing System (نظام التحكم بالظهر)
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (hasBackPanel) AppColors.Success else AppColors.Warning
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    stringResource(R.string.nestopt_backing_system_fmt, if (hasBackPanel) stringResource(R.string.nestopt_back_yes) else stringResource(R.string.nestopt_back_no)),
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    if (hasBackPanel)
                                                        stringResource(R.string.nestopt_back_active_fmt, liveOverridePreset.backGrooveInsetMm.toInt())
                                                    else
                                                        stringResource(R.string.nestopt_back_cancelled),
                                                    color = if (hasBackPanel) AppColors.SuccessLight else AppColors.WarningLight,
                                                    fontSize = 11.sp
                                                )
                                            }
                                            Switch(
                                                checked = hasBackPanel,
                                                onCheckedChange = { enabled ->
                                                    hasBackPanel = enabled
                                                    val groove = if (enabled) (backGrooveInsetText.toFloatOrNull() ?: 10f) else 0f
                                                    onToggleBackingAll(enabled, backMaterialTypeText, groove)
                                                },
                                                modifier = Modifier.testTag("nesting_backing_switch")
                                            )
                                        }

                                        if (hasBackPanel) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedTextField(
                                                    value = backMaterialTypeText,
                                                    onValueChange = { backMaterialTypeText = it },
                                                    label = { Text(stringResource(R.string.nestopt_back_material_label), fontSize = 10.sp) },
                                                    singleLine = true,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                OutlinedTextField(
                                                    value = backGrooveInsetText,
                                                    onValueChange = { backGrooveInsetText = it },
                                                    label = { Text(stringResource(R.string.nestopt_groove_label), fontSize = 10.sp) },
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    singleLine = true,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Dynamic Manual Override UI (لوحة التحكم الديناميكية بالخامات والخصومات)
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.AccentDark),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            stringResource(R.string.nestopt_override_title),
                                            color = AppColors.Accent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = melamineThickText,
                                                onValueChange = { melamineThickText = it },
                                                label = { Text(stringResource(R.string.nestopt_melamine_thick_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("manual_melamine_thick_input")
                                            )
                                            OutlinedTextField(
                                                value = manualWidthDeductionText,
                                                onValueChange = { manualWidthDeductionText = it },
                                                label = { Text(stringResource(R.string.nestopt_deduction_label_fmt, (liveOverridePreset.melamineThicknessMm * 2).toInt()), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("manual_width_deduction_input")
                                            )
                                            OutlinedTextField(
                                                value = stretcherWidthText,
                                                onValueChange = { stretcherWidthText = it },
                                                label = { Text(stringResource(R.string.nestopt_stretcher_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("manual_stretcher_width_input")
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = aluProfileWidthText,
                                                onValueChange = { aluProfileWidthText = it },
                                                label = { Text(stringResource(R.string.nestopt_alu_profile_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = aluProfileThickText,
                                                onValueChange = { aluProfileThickText = it },
                                                label = { Text(stringResource(R.string.nestopt_alu_wall_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = aluWastePctText,
                                                onValueChange = { aluWastePctText = it },
                                                label = { Text(stringResource(R.string.nestopt_alu_waste_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = presetNameText,
                                                onValueChange = { presetNameText = it },
                                                label = { Text(stringResource(R.string.nestopt_preset_name_label), fontSize = 10.sp) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1.2f).testTag("custom_preset_name_input")
                                            )
                                            Button(
                                                onClick = { onApplyManualOverride(liveOverridePreset) },
                                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(stringResource(R.string.nestopt_apply_scene), fontSize = 11.sp)
                                            }
                                            Button(
                                                onClick = { onSaveCustomPreset(liveOverridePreset) },
                                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                                modifier = Modifier.weight(1f).testTag("save_custom_preset_btn")
                                            ) {
                                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(stringResource(R.string.nestopt_save_preset), fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }

                            // 4. Melamine Cut Parts Breakdown by Category (جوانب الميلامين، أرضيات الميلامين، سخات الميلامين، الظهر)
                            val groupedCategories = listOf(
                                CutPartCategory.MELAMINE_SIDE,
                                CutPartCategory.MELAMINE_BOTTOM_AND_SHELF,
                                CutPartCategory.MELAMINE_TOP_STRETCHER,
                                CutPartCategory.CABINET_BACK_PANEL
                            )

                            items(groupedCategories, key = { it }) { cat ->
                                val partsInCat = allCutParts.filter { it.category == cat }
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = cat.arabicTitle,
                                                color = AppColors.Accent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            )
                                            Text(
                                                text = stringResource(R.string.nestopt_total_parts_fmt, partsInCat.sumOf { it.quantity }),
                                                color = AppColors.SuccessLight,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        if (partsInCat.isEmpty()) {
                                            Text(
                                                text = if (cat == CutPartCategory.CABINET_BACK_PANEL && !hasBackPanel)
                                                    stringResource(R.string.nestopt_back_zeroed)
                                                else stringResource(R.string.nestopt_no_parts),
                                                color = AppColors.Warning,
                                                fontSize = 11.sp
                                            )
                                        } else {
                                            partsInCat.take(12).forEach { part ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 2.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = "• ${part.cabinetName} — ${part.partName}",
                                                        color = Color.White,
                                                        fontSize = 11.sp
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.nestopt_part_dims_fmt, part.quantity, part.lengthMm.toInt(), part.widthMm.toInt(), part.lengthMm / 10f, part.widthMm / 10f),
                                                        color = AppColors.TextSecondary,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // Tab 1: Aluminum Profiles Engineering Summary + Interactive 1D Bar Nesting Cut List
                        val aluSummary = report.aluminumSummary
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Accent),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                stringResource(R.string.nestopt_alu_setup_title),
                                                color = AppColors.Accent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            )
                                            Button(
                                                onClick = onOpenAluminumBarNesting,
                                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.testTag("open_dedicated_alu_nesting_from_tab")
                                            ) {
                                                Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(stringResource(R.string.nestopt_open_nesting), fontSize = 10.sp)
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = aluBarLengthInputText,
                                                onValueChange = { aluBarLengthInputText = it },
                                                label = { Text(stringResource(R.string.nestopt_bar_length_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("tab_alu_bar_length_input")
                                            )
                                            OutlinedTextField(
                                                value = aluSawKerfInputText,
                                                onValueChange = { aluSawKerfInputText = it },
                                                label = { Text(stringResource(R.string.nestopt_kerf_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(0.8f).testTag("tab_alu_kerf_input")
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                listOf("6000", "5800", "6500", "4500").forEach { presetLen ->
                                                    FilterChip(
                                                        selected = aluBarLengthInputText == presetLen,
                                                        onClick = { aluBarLengthInputText = presetLen },
                                                        label = { Text(stringResource(R.string.nestopt_preset_len_fmt, presetLen), fontSize = 10.sp) }
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(6.dp))

                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(AluminumNestingStrategy.values(), key = { it }) { strat ->
                                                FilterChip(
                                                    selected = aluNestingStrategy == strat,
                                                    onClick = { aluNestingStrategy = strat },
                                                    label = { Text(strat.titleAr, fontSize = 10.sp) }
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))
                                        HorizontalDivider(color = AppColors.SurfaceVariant)
                                        Spacer(modifier = Modifier.height(6.dp))

                                        CostRow(
                                            stringResource(R.string.nestopt_h_bars_title),
                                            stringResource(R.string.nestopt_meters_fmt, aluSummary.totalHorizontalMeters)
                                        )
                                        CostRow(
                                            stringResource(R.string.nestopt_v_bars_title),
                                            stringResource(R.string.nestopt_meters_fmt, aluSummary.totalVerticalMeters)
                                        )
                                        CostRow(
                                            stringResource(R.string.nestopt_net_pieces_fmt, aluNestingResult.totalIndividualCutPiecesCount),
                                            stringResource(R.string.nestopt_net_meters_fmt, aluNestingResult.totalNetCutMeters, aluNestingResult.totalNetCutLengthMm.toInt())
                                        )
                                        CostRow(
                                            stringResource(R.string.nestopt_util_waste_title),
                                            stringResource(R.string.nestopt_util_waste_fmt, aluNestingResult.overallUtilizationPercentage, aluNestingResult.overallWastePercentage, aluNestingResult.totalRemnantOffcutMm.toInt())
                                        )
                                        CostRow(
                                            stringResource(R.string.nestopt_bars_needed_title),
                                            stringResource(R.string.nestopt_bars_needed_fmt, aluNestingResult.totalBarsCount, aluNestingResult.totalStockMeters),
                                            isTotal = true
                                        )
                                    }
                                }
                            }

                            items(aluNestingResult.bars, key = { "tab1_bar_${it.barIndex}" }) { bar ->
                                OptimizedAluminumBarCard(
                                    bar = bar,
                                    useCentimeters = false
                                )
                            }
                        }
                    }

                    2 -> {
                        // Tab 2: 2D Wood Sheets Nesting Diagram Viewer
                        if (report.packedWoodSheets.isEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.nestopt_no_cut_parts), color = Color.Gray)
                            }
                        } else {
                            val activeSheet = report.packedWoodSheets.getOrElse(selectedSheetIndex) { report.packedWoodSheets.first() }

                            Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    itemsIndexed(report.packedWoodSheets, key = { _, sheet -> sheet.sheetIndex }) { idx, sheet ->
                                        FilterChip(
                                            selected = selectedSheetIndex == idx,
                                            onClick = { selectedSheetIndex = idx },
                                            label = {
                                                Text(
                                                    stringResource(R.string.nestopt_sheet_chip_fmt, sheet.sheetIndex, sheet.material.thicknessMm.toInt(), sheet.utilizationPercentage),
                                                    fontSize = 11.sp
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AppColors.AccentDark,
                                                selectedLabelColor = Color.White
                                            )
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .background(AppColors.BackgroundDeepest, RoundedCornerShape(12.dp))
                                        .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(12.dp))
                                        .padding(12.dp)
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val canvasW = size.width
                                        val canvasH = size.height

                                        val rawW = activeSheet.rawWidthMm
                                        val rawL = activeSheet.rawLengthMm

                                        val scale = min((canvasW - 40f) / rawW, (canvasH - 40f) / rawL)
                                        val originX = (canvasW - (rawW * scale)) * 0.5f
                                        val originY = (canvasH - (rawL * scale)) * 0.5f

                                        drawRect(
                                            color = AppColors.Surface,
                                            topLeft = Offset(originX, originY),
                                            size = Size(rawW * scale, rawL * scale)
                                        )
                                        drawRect(
                                            color = AppColors.Disabled,
                                            topLeft = Offset(originX, originY),
                                            size = Size(rawW * scale, rawL * scale),
                                            style = Stroke(2f)
                                        )

                                        val paint = android.graphics.Paint().apply {
                                            color = android.graphics.Color.WHITE
                                            textSize = 22f
                                            textAlign = android.graphics.Paint.Align.CENTER
                                            isAntiAlias = true
                                        }

                                        activeSheet.placements.forEachIndexed { i, p ->
                                            val px = originX + (p.x * scale)
                                            val py = originY + (p.y * scale)
                                            val pw = p.widthMm * scale
                                            val pl = p.lengthMm * scale

                                            val partColor = if (i % 2 == 0) AppColors.AccentDark.copy(alpha = 0.85f) else AppColors.AccentDeep.copy(alpha = 0.85f)
                                            drawRect(
                                                color = partColor,
                                                topLeft = Offset(px, py),
                                                size = Size(pw, pl)
                                            )
                                            drawRect(
                                                color = AppColors.Warning,
                                                topLeft = Offset(px, py),
                                                size = Size(pw, pl),
                                                style = Stroke(1.5f)
                                            )

                                            if (pw > 50f && pl > 30f) {
                                                drawContext.canvas.nativeCanvas.drawText(
                                                    "${p.widthMm.toInt()}×${p.lengthMm.toInt()}",
                                                    px + (pw * 0.5f),
                                                    py + (pl * 0.5f) + 6f,
                                                    paint
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = stringResource(R.string.nestopt_sheet_size_fmt, activeSheet.rawWidthMm.toInt(), activeSheet.rawLengthMm.toInt(), activeSheet.usedAreaSqMm / 1_000_000f, activeSheet.wasteAreaSqM, activeSheet.wastePercentage),
                                    color = AppColors.Accent,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    3 -> {
                        // Tab 3: Cost & BOM Summary
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Text(stringResource(R.string.nestopt_cost_title), color = AppColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            item {
                                CostRow(stringResource(R.string.nestopt_cost_wood_fmt, report.totalMdf18Sheets, report.totalMdf8Sheets), RegionCurrency.formatCost(report.estimatedWoodCost, region))
                                CostRow(stringResource(R.string.nestopt_cost_alu_fmt, report.totalAluminumBarsCount), RegionCurrency.formatCost(report.estimatedAluminumCost, region))
                                CostRow(stringResource(R.string.nestopt_cost_edge_fmt, report.totalEdgeBandingMeters), RegionCurrency.formatCost(report.estimatedEdgeBandingCost, region))
                                CostRow(stringResource(R.string.nestopt_cost_hw_fmt, report.hardwareList.values.sum()), RegionCurrency.formatCost(report.estimatedHardwareCost, region))
                                HorizontalDivider(color = AppColors.SurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                                CostRow(stringResource(R.string.nestopt_cost_total), RegionCurrency.formatCost(report.estimatedTotalCost, region), isTotal = true)
                            }

                            item {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(stringResource(R.string.nestopt_hw_title), color = AppColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }

                            items(report.hardwareList.entries.toList(), key = { it.key }) { (item, qty) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(AppColors.Surface, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item, color = Color.White, fontSize = 12.sp)
                                    Text(stringResource(R.string.nestopt_qty_fmt, qty), color = AppColors.SuccessLight, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                    modifier = Modifier.align(Alignment.End).testTag("close_nesting_dialog_btn")
                ) {
                    Text(stringResource(R.string.nestopt_close))
                }
            }
        
    
}

@Composable
private fun KpiCard(title: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = AppColors.TextSecondary, fontSize = 10.sp)
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun CostRow(title: String, amount: String, isTotal: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = if (isTotal) AppColors.Warning else Color.White, fontSize = if (isTotal) 13.sp else 12.sp, fontWeight = if (isTotal) FontWeight.Bold else FontWeight.Normal)
        Text(amount, color = if (isTotal) AppColors.SuccessLight else AppColors.Accent, fontSize = if (isTotal) 14.sp else 12.sp, fontWeight = FontWeight.Bold)
    }
}

package com.example.presentation.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.geometry.CornerRadius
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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dedicated Module for 1D Aluminum Bar Stock Cutting & Nesting Optimization
 * (وحدة تحسين قص وتعشيق قضبان وبروفايلات الألمنيوم - 1D Nesting Algorithm).
 *
 * Allows users to:
 * 1. Input standard aluminum bar lengths (6000mm, 5800mm, 6500mm, 4500mm, or any custom length in mm/cm)
 *    and configure saw blade kerf, end trim, and Nesting Algorithm strategy (BFD, FFD, Multi-Stock).
 * 2. Automatically extract cabinetry aluminum profile cuts from the 3D kitchen project AND/OR add custom
 *    individual profile cuts.
 * 3. Inspect the optimal cut list per bar with proportional 2D Canvas bar diagrams, waste percentages,
 *    saw kerf losses, reusable offcuts, and individual cut piece coordinates.
 */
@Composable
internal fun AluminumBarNestingDialogContent(
    sceneCabinets: List<ParametricCabinet>,
    initialPrimaryBarLengthMm: Float = 6000f,
    initialAvailableBarLengthsMm: List<Float> = listOf(6000f, 5800f, 6500f, 4500f),
    initialCustomCuts: List<CabinetryAluminumCutInput> = emptyList(),
    onUpdateCustomCuts: (List<CabinetryAluminumCutInput>) -> Unit = {},
    onUpdatePrimaryBarLengthMm: (Float) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    // Unit toggle: false = mm (مم), true = cm (سم)
    var useCentimeters by rememberSaveable { mutableStateOf(false) }
    val unitFactor = if (useCentimeters) 10f else 1f
    val unitLabel = if (useCentimeters) stringResource(R.string.nest_unit_cm) else stringResource(R.string.nest_unit_mm)

    // Standard Aluminum Bar Length inputs
    var primaryBarLengthMm by rememberSaveable(initialPrimaryBarLengthMm) {
        mutableFloatStateOf(initialPrimaryBarLengthMm.coerceIn(500f, 12000f))
    }
    var customBarLengthInputText by rememberSaveable(primaryBarLengthMm, useCentimeters) {
        val displayVal = if (useCentimeters) (primaryBarLengthMm / 10f).roundToInt() else primaryBarLengthMm.roundToInt()
        mutableStateOf(displayVal.toString())
    }
    var availableBarLengthsMm by remember {
        mutableStateOf(
            (initialAvailableBarLengthsMm + initialPrimaryBarLengthMm)
                .map { it.coerceIn(500f, 12000f) }
                .distinct()
                .sortedDescending()
        )
    }

    // Saw Kerf & End Trim inputs
    var sawKerfText by rememberSaveable { mutableStateOf("4.0") }
    var endTrimText by rememberSaveable { mutableStateOf("10") }
    var selectedStrategy by rememberSaveable(stateSaver = enumStateSaver(AluminumNestingStrategy.entries)) { mutableStateOf(AluminumNestingStrategy.BEST_FIT_DECREASING) }
    var groupByProfileType by rememberSaveable { mutableStateOf(true) }
    var includeSceneCabinets by rememberSaveable { mutableStateOf(true) }

    // Custom user-added profile cuts
    var customCuts by remember { mutableStateOf(initialCustomCuts) }
    val defaultCutName = stringResource(R.string.nest_default_cut_name)
    val manualCabinetName = stringResource(R.string.nest_manual_cabinet)
    var newCutNameText by rememberSaveable { mutableStateOf(defaultCutName) }
    var newCutLengthText by rememberSaveable(useCentimeters) { mutableStateOf(if (useCentimeters) "85" else "850") }
    var newCutQuantityText by rememberSaveable { mutableStateOf("4") }
    var newCutTypeCode by rememberSaveable { mutableStateOf("ALU_POST_V") }
    var newCutOrientation by rememberSaveable(stateSaver = enumStateSaver(AluminumBarOrientation.entries)) { mutableStateOf(AluminumBarOrientation.VERTICAL) }

    // Active sub-tab: 0 = مخطط القص والقضبان والهدر, 1 = إدارة القطع المطلوبة وإضافة مقاسات, 2 = ملخص الفئات والتقرير
    var activeTab by rememberSaveable { mutableIntStateOf(0) }
    var copiedReportBanner by remember { mutableStateOf<String?>(null) }

    val sawKerfMm = (sawKerfText.toFloatOrNull() ?: 4.0f).coerceIn(0f, 20f)
    val endTrimMm = (endTrimText.toFloatOrNull() ?: 10.0f).coerceIn(0f, 100f)

    // Combine cabinetry profile cuts from 3D scene + user custom cuts
    val sceneCutInputs = remember(sceneCabinets, includeSceneCabinets) {
        if (includeSceneCabinets) {
            AluminumBarNestingOptimizer.extractCabinetryCutInputs(sceneCabinets, resolve = { res, args -> context.getString(res, *args) })
        } else {
            emptyList()
        }
    }

    val allCutInputs = remember(sceneCutInputs, customCuts) {
        sceneCutInputs + customCuts
    }

    val nestingConfig = remember(
        primaryBarLengthMm,
        availableBarLengthsMm,
        sawKerfMm,
        endTrimMm,
        selectedStrategy,
        groupByProfileType
    ) {
        AluminumNestingConfig(
            primaryBarLengthMm = primaryBarLengthMm,
            availableStandardBarLengthsMm = availableBarLengthsMm,
            sawKerfMm = sawKerfMm,
            endTrimMm = endTrimMm,
            strategy = selectedStrategy,
            groupByProfileType = groupByProfileType
        )
    }

    val nestingResult = remember(allCutInputs, nestingConfig) {
        AluminumBarNestingOptimizer.optimizeCutList(
            cutInputs = allCutInputs,
            config = nestingConfig,
            resolve = { res, args -> context.getString(res, *args) }
        )
    }

    Column(modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)) {
            Text(
                        text = stringResource(R.string.nest_intro),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
            Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !useCentimeters,
                            onClick = { useCentimeters = false },
                            label = { Text(stringResource(R.string.nest_unit_mm_chip), fontSize = 10.sp) },
                            modifier = Modifier.testTag("nesting_unit_mm_chip")
                        )
                        FilterChip(
                            selected = useCentimeters,
                            onClick = { useCentimeters = true },
                            label = { Text(stringResource(R.string.nest_unit_cm_chip), fontSize = 10.sp) },
                            modifier = Modifier.testTag("nesting_unit_cm_chip")
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))

                Spacer(modifier = Modifier.height(6.dp))

                // Global Optimization KPI Cards (Waste %, Efficiency %, Bars Needed, Cut Pieces Count)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.Surface, RoundedCornerShape(12.dp))
                        .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    NestingKpiMetric(
                        title = stringResource(R.string.nest_kpi_bars_title),
                        value = stringResource(R.string.nest_kpi_bars_value_fmt, nestingResult.totalBarsCount),
                        subValue = stringResource(R.string.nest_kpi_bars_sub_fmt, String.format(Locale.US, "%.2f", nestingResult.totalStockMeters)),
                        color = AppColors.Accent,
                        tag = "kpi_total_bars"
                    )
                    NestingKpiMetric(
                        title = stringResource(R.string.nest_kpi_pieces_title),
                        value = stringResource(R.string.nest_kpi_pieces_value_fmt, nestingResult.totalIndividualCutPiecesCount),
                        subValue = stringResource(R.string.nest_kpi_pieces_sub_fmt, String.format(Locale.US, "%.2f", nestingResult.totalNetCutMeters)),
                        color = AppColors.Success,
                        tag = "kpi_total_cut_pieces"
                    )
                    NestingKpiMetric(
                        title = stringResource(R.string.nest_kpi_yield_title),
                        value = stringResource(R.string.nest_pct_value_fmt, String.format(Locale.US, "%.1f", nestingResult.overallUtilizationPercentage)),
                        subValue = if (nestingResult.savedBarsCount > 0)
                            stringResource(R.string.nest_kpi_saved_fmt, nestingResult.savedBarsCount)
                        else stringResource(R.string.nest_kpi_perfect),
                        color = AppColors.SuccessLight,
                        tag = "kpi_utilization_pct"
                    )
                    NestingKpiMetric(
                        title = stringResource(R.string.nest_kpi_waste_title, "%"),
                        value = stringResource(R.string.nest_pct_value_fmt, String.format(Locale.US, "%.1f", nestingResult.overallWastePercentage)),
                        subValue = stringResource(R.string.nest_kpi_waste_sub_fmt, (nestingResult.totalRemnantOffcutMm / unitFactor).roundToInt(), unitLabel, ((nestingResult.totalKerfLossMm + nestingResult.totalEndTrimLossMm) / unitFactor).roundToInt()),
                        color = if (nestingResult.overallWastePercentage <= 12f) AppColors.WarningLight else AppColors.Error,
                        tag = "kpi_waste_pct"
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Standard Aluminum Bar Length Configuration Panel
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AppColors.AccentDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.nest_config_title),
                                color = AppColors.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.nest_group_by_profile), color = AppColors.TextSecondary, fontSize = 10.sp)
                                Spacer(modifier = Modifier.width(4.dp))
                                Switch(
                                    checked = groupByProfileType,
                                    onCheckedChange = { groupByProfileType = it },
                                    modifier = Modifier.height(24.dp).testTag("group_by_profile_switch")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Preset Standard Bar Lengths + Custom Bar Length Input
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LazyRow(
                                modifier = Modifier.weight(1.6f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(availableBarLengthsMm, key = { it }) { barLenMm ->
                                    val isSelected = if (selectedStrategy == AluminumNestingStrategy.MULTI_STOCK_OPTIMAL) {
                                        true
                                    } else {
                                        kotlin.math.abs(primaryBarLengthMm - barLenMm) < 1f
                                    }
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            primaryBarLengthMm = barLenMm
                                            customBarLengthInputText = if (useCentimeters) {
                                                (barLenMm / 10f).roundToInt().toString()
                                            } else {
                                                barLenMm.roundToInt().toString()
                                            }
                                            onUpdatePrimaryBarLengthMm(barLenMm)
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(R.string.nest_bar_len_fmt, barLenMm.roundToInt(), String.format(Locale.US, "%.1f", barLenMm / 1000f)),
                                                fontSize = 10.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AppColors.AccentDark,
                                            selectedLabelColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("preset_bar_len_${barLenMm.roundToInt()}")
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = customBarLengthInputText,
                                onValueChange = { txt ->
                                    customBarLengthInputText = txt
                                    val parsed = txt.toFloatOrNull()
                                    if (parsed != null) {
                                        val mm = (parsed * unitFactor).coerceIn(500f, 12000f)
                                        primaryBarLengthMm = mm
                                        onUpdatePrimaryBarLengthMm(mm)
                                    }
                                },
                                label = { Text(stringResource(R.string.nest_std_bar_len_fmt, unitLabel), fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(0.8f)
                                    .testTag("standard_bar_length_input")
                            )

                            Button(
                                onClick = {
                                    val parsed = customBarLengthInputText.toFloatOrNull()
                                    if (parsed != null) {
                                        val mm = (parsed * unitFactor).coerceIn(500f, 12000f)
                                        primaryBarLengthMm = mm
                                        if (availableBarLengthsMm.none { kotlin.math.abs(it - mm) < 1f }) {
                                            availableBarLengthsMm = (availableBarLengthsMm + mm).sortedDescending()
                                        }
                                        onUpdatePrimaryBarLengthMm(mm)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("add_standard_bar_length_btn")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(stringResource(R.string.nest_apply_length), fontSize = 10.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Strategy Selector + Saw Kerf + End Trim
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LazyRow(
                                modifier = Modifier.weight(1.8f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(AluminumNestingStrategy.values(), key = { it }) { strategy ->
                                    FilterChip(
                                        selected = selectedStrategy == strategy,
                                        onClick = { selectedStrategy = strategy },
                                        label = { Text(stringResource(strategy.titleRes), fontSize = 10.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AppColors.Success.copy(alpha = 0.28f),
                                            selectedLabelColor = AppColors.SuccessPale
                                        ),
                                        modifier = Modifier.testTag("strategy_chip_${strategy.name}")
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = sawKerfText,
                                onValueChange = { sawKerfText = it },
                                label = { Text(stringResource(R.string.nest_kerf_label), fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(0.55f)
                                    .testTag("saw_kerf_input")
                            )

                            OutlinedTextField(
                                value = endTrimText,
                                onValueChange = { endTrimText = it },
                                label = { Text(stringResource(R.string.nest_trim_label), fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(0.55f)
                                    .testTag("bar_end_trim_input")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Navigation Tabs
                TabRow(
                    selectedTabIndex = activeTab,
                    containerColor = AppColors.Surface,
                    contentColor = Color.White
                ) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        modifier = Modifier.testTag("alu_nesting_tab_bars"),
                        text = {
                            Text(
                                stringResource(R.string.nest_tab_bars_fmt, nestingResult.totalBarsCount, String.format(Locale.US, "%.1f", nestingResult.overallWastePercentage)),
                                fontSize = 11.sp
                            )
                        }
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        modifier = Modifier.testTag("alu_nesting_tab_inputs"),
                        text = {
                            Text(
                                stringResource(R.string.nest_tab_inputs_fmt, allCutInputs.sumOf { it.quantity }),
                                fontSize = 11.sp
                            )
                        }
                    )
                    Tab(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        modifier = Modifier.testTag("alu_nesting_tab_summary"),
                        text = {
                            Text(
                                stringResource(R.string.nest_tab_summary),
                                fontSize = 11.sp
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Main Content Area
                when (activeTab) {
                    0 -> {
                        // Tab 0: Visual 1D Bar Cut List with Waste Percentages & Individual Cut Pieces
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .testTag("optimized_bars_list"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (nestingResult.oversizedCutAdjustments.isNotEmpty()) {
                                item {
                                    Surface(
                                        color = AppColors.WarningDeepest,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, AppColors.Warning),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            nestingResult.oversizedCutAdjustments.forEach { note ->
                                                Text(note, color = AppColors.WarningPale, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }

                            if (nestingResult.bars.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(40.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = stringResource(R.string.nest_empty),
                                            color = AppColors.TextSecondary,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = nestingResult.bars,
                                    key = { _, bar -> "opt_bar_${bar.barIndex}_${bar.stockLengthMm.roundToInt()}" }
                                ) { _, bar ->
                                    OptimizedAluminumBarCard(
                                        bar = bar,
                                        useCentimeters = useCentimeters,
                                        minReusableOffcutMm = nestingConfig.minReusableOffcutMm
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        // Tab 1: Add Custom Cut Pieces & Manage Required Cabinetry Profile Cuts
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            // Custom Cut Piece Adder Card
                            Surface(
                                color = AppColors.Surface,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AppColors.Success),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.nest_add_cuts_title),
                                            color = AppColors.SuccessLight,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = stringResource(R.string.nest_include_scene_fmt, sceneCabinets.size),
                                                color = AppColors.TextSecondary,
                                                fontSize = 10.sp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Switch(
                                                checked = includeSceneCabinets,
                                                onCheckedChange = { includeSceneCabinets = it },
                                                modifier = Modifier
                                                    .height(24.dp)
                                                    .testTag("include_scene_cabinets_switch")
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = newCutNameText,
                                            onValueChange = { newCutNameText = it },
                                            label = { Text(stringResource(R.string.nest_cut_name_label), fontSize = 10.sp) },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1.4f)
                                                .testTag("custom_cut_name_input")
                                        )
                                        OutlinedTextField(
                                            value = newCutLengthText,
                                            onValueChange = { newCutLengthText = it },
                                            label = { Text(stringResource(R.string.nest_cut_len_fmt, unitLabel), fontSize = 10.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(0.9f)
                                                .testTag("custom_cut_length_input")
                                        )
                                        OutlinedTextField(
                                            value = newCutQuantityText,
                                            onValueChange = { newCutQuantityText = it },
                                            label = { Text(stringResource(R.string.nest_cut_qty), fontSize = 10.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(0.6f)
                                                .testTag("custom_cut_qty_input")
                                        )
                                        Button(
                                            onClick = {
                                                val rawLen = newCutLengthText.toFloatOrNull() ?: 0f
                                                val lenMm = (rawLen * unitFactor).coerceIn(20f, 11900f)
                                                val qty = (newCutQuantityText.toIntOrNull() ?: 1).coerceIn(1, 200)
                                                val added = CabinetryAluminumCutInput(
                                                    id = "custom_cut_${System.currentTimeMillis()}_${customCuts.size}",
                                                    profileName = newCutNameText.ifBlank { defaultCutName },
                                                    cabinetName = manualCabinetName,
                                                    lengthMm = lenMm,
                                                    quantity = qty,
                                                    profileTypeCode = newCutTypeCode,
                                                    orientation = newCutOrientation,
                                                    isCustomUserAdded = true
                                                )
                                                val updated = listOf(added) + customCuts
                                                customCuts = updated
                                                onUpdateCustomCuts(updated)
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                            modifier = Modifier.testTag("add_custom_cut_btn")
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.nest_add_to_list), fontSize = 11.sp)
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    // Profile Category Quick Selector for Custom Cuts
                                    val profileTypeOptions = listOf(
                                        "ALU_POST_V" to R.string.nest_profile_post_v,
                                        "ALU_CROSS_H" to R.string.nest_profile_cross_h,
                                        "GOLA_L" to R.string.nest_profile_gola_l,
                                        "GOLA_C" to R.string.nest_profile_gola_c,
                                        "GLASS_FRAME_V" to R.string.nest_profile_glass_v
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(profileTypeOptions, key = { it.first }) { (code, labelRes) ->
                                            FilterChip(
                                                selected = newCutTypeCode == code,
                                                onClick = {
                                                    newCutTypeCode = code
                                                    newCutOrientation = if (code.endsWith("_V")) {
                                                        AluminumBarOrientation.VERTICAL
                                                    } else {
                                                        AluminumBarOrientation.HORIZONTAL
                                                    }
                                                },
                                                label = { Text(stringResource(labelRes), fontSize = 10.sp) }
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // List of all required cuts (Custom + Scene Cabinets)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(allCutInputs, key = { it.id }) { item ->
                                    Surface(
                                        color = AppColors.Surface,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (item.isCustomUserAdded) AppColors.Success else AppColors.SurfaceVariant
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${item.cabinetName} — ${item.profileName}",
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "${stringResource(AluminumBarNestingOptimizer.profileCategoryTitleRes(item.profileTypeCode))} | ${stringResource(item.orientation.labelRes)}",
                                                    color = AppColors.TextSecondary,
                                                    fontSize = 10.sp
                                                )
                                            }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.nest_cut_item_fmt, item.quantity, item.lengthMm.roundToInt(), String.format(Locale.US, "%.1f", item.lengthMm / 10f)),
                                                    color = AppColors.Accent,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                if (item.isCustomUserAdded) {
                                                    IconButton(
                                                        onClick = {
                                                            val updated = customCuts.filterNot { it.id == item.id }
                                                            customCuts = updated
                                                            onUpdateCustomCuts(updated)
                                                        },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Delete,
                                                            contentDescription = stringResource(R.string.nest_delete_piece),
                                                            tint = AppColors.Error,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        // Tab 2: Category Breakdown, Waste Analytics & Workshop Report Preview
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Breakdown by Standard Bar Length Used
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, AppColors.Accent),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = stringResource(R.string.nest_waste_title),
                                            color = AppColors.Accent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        nestingResult.barCountsByLengthMm.forEach { (lenMm, count) ->
                                            SummaryMetricRow(
                                                label = stringResource(R.string.nest_bars_by_len_fmt, lenMm, String.format(Locale.US, "%.2f", lenMm / 1000f)),
                                                value = stringResource(R.string.nest_bars_count_fmt, count)
                                            )
                                        }
                                        SummaryMetricRow(
                                            label = stringResource(R.string.nest_total_stock_label),
                                            value = stringResource(R.string.nest_total_stock_fmt, nestingResult.totalStockLengthMm.roundToInt(), String.format(Locale.US, "%.2f", nestingResult.totalStockMeters))
                                        )
                                        SummaryMetricRow(
                                            label = stringResource(R.string.nest_total_net_label),
                                            value = stringResource(R.string.nest_total_stock_fmt, nestingResult.totalNetCutLengthMm.roundToInt(), String.format(Locale.US, "%.2f", nestingResult.totalNetCutMeters))
                                        )
                                        SummaryMetricRow(
                                            label = stringResource(R.string.nest_total_offcut_label),
                                            value = stringResource(R.string.nest_total_stock_fmt, nestingResult.totalRemnantOffcutMm.roundToInt(), String.format(Locale.US, "%.2f", nestingResult.totalRemnantOffcutMeters))
                                        )
                                        SummaryMetricRow(
                                            label = stringResource(R.string.nest_kerf_trim_label),
                                            value = stringResource(R.string.nest_mm_fmt, (nestingResult.totalKerfLossMm + nestingResult.totalEndTrimLossMm).roundToInt())
                                        )
                                        SummaryMetricRow(
                                            label = stringResource(R.string.nest_reusable_label_fmt, nestingConfig.minReusableOffcutMm.roundToInt()),
                                            value = stringResource(R.string.nest_reusable_fmt, nestingResult.reusableOffcutsCount, nestingResult.reusableOffcutsTotalMm.roundToInt())
                                        )
                                        SummaryMetricRow(
                                            label = stringResource(R.string.nest_waste_yield_label),
                                            value = stringResource(R.string.nest_waste_yield_fmt, String.format(Locale.US, "%.1f", nestingResult.overallWastePercentage), String.format(Locale.US, "%.1f", nestingResult.overallUtilizationPercentage)),
                                            highlight = true
                                        )
                                    }
                                }
                            }

                            // Breakdown by Profile Category
                            items(nestingResult.categorySummaries, key = { it.profileTypeCode }) { cat ->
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
                                                text = cat.categoryTitleAr,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                            Text(
                                                text = stringResource(R.string.nest_cat_summary_fmt, cat.barsCount, cat.cutPiecesCount),
                                                color = AppColors.Accent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = stringResource(R.string.nest_cat_net_fmt, String.format(Locale.US, "%.2f", cat.totalNetCutMeters), String.format(Locale.US, "%.2f", cat.totalStockMeters), String.format(Locale.US, "%.1f", cat.utilizationPercentage), String.format(Locale.US, "%.1f", cat.wastePercentage)),
                                            color = AppColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Copied feedback banner
                copiedReportBanner?.let { msg ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = AppColors.SuccessBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Bottom Bar Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val reportText = AluminumBarNestingOptimizer.generateWorkshopCutListReport(nestingResult, resolve = { res, args -> context.getString(res, *args) })
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Aluminum Nesting Cut List", reportText))
                            copiedReportBanner = context.getString(R.string.nest_copied_fmt, nestingResult.totalBarsCount, nestingResult.totalIndividualCutPiecesCount)
                        },
                        border = BorderStroke(1.dp, AppColors.Accent),
                        modifier = Modifier.testTag("copy_alu_cut_list_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.nest_copy_report), color = AppColors.Accent, fontSize = 11.sp)
                    }

                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                        modifier = Modifier.testTag("done_alu_nesting_btn")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.nest_done), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        
    
}

/**
 * Renders a single Optimized Aluminum Bar Card with:
 * - Header showing Bar Index, Stock Bar Length, Profile Category, Utilization %, and Waste % badge.
 * - Proportional 2D Canvas Diagram showing each cut piece, saw kerf ticks, and the waste/offcut tail.
 * - Complete list of individual cut pieces on this bar with exact start/end millimeter offsets.
 */
@Composable
fun OptimizedAluminumBarCard(
    bar: OptimizedAluminumBar,
    useCentimeters: Boolean = false,
    minReusableOffcutMm: Float = 250f
) {
    val unitFactor = if (useCentimeters) 10f else 1f
    val unitLabel = if (useCentimeters) stringResource(R.string.nest_unit_cm) else stringResource(R.string.nest_unit_mm)
    val isReusable = bar.isReusableOffcut(minReusableOffcutMm)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = AppColors.Surface,
        border = BorderStroke(1.dp, AppColors.SurfaceVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nested_bar_card_${bar.barIndex}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Top Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.nest_bar_title_fmt, bar.barIndex, bar.stockLengthMm.roundToInt(), String.format(Locale.US, "%.2f", bar.stockLengthMm / 1000f)),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = AppColors.AccentDark.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.nest_bar_pieces_fmt, bar.cutPieces.size),
                                color = AppColors.Accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = bar.profileCategoryLabel,
                        color = AppColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }

                // Utilization & Waste % Badges
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = AppColors.SuccessBg,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.nest_bar_yield_fmt, String.format(Locale.US, "%.1f", bar.utilizationPercentage)),
                            color = AppColors.SuccessPale,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = if (bar.wastePercentage <= 12f) AppColors.WarningDeep else AppColors.ErrorDeepest,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.nest_bar_waste_fmt, String.format(Locale.US, "%.1f", bar.wastePercentage)),
                            color = if (bar.wastePercentage <= 12f) AppColors.WarningPale else AppColors.ErrorSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Visual 1D Linear Bar Nesting Diagram (Canvas)
            AluminumBarVisualStrip(bar = bar)

            Spacer(modifier = Modifier.height(8.dp))

            // Individual Cut Pieces List
            Text(
                text = stringResource(R.string.nest_pieces_detail),
                color = AppColors.Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))

            bar.cutPieces.forEach { piece ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .background(AppColors.Background, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = cutPiecePaletteColor(piece.pieceNumberOnBar - 1),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "#${piece.pieceNumberOnBar}",
                                color = AppColors.Background,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "${piece.cabinetName} — ${piece.profileName}",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.nest_piece_pos_fmt, piece.startOffsetMm.roundToInt(), piece.endOffsetMm.roundToInt(), String.format(Locale.US, "%.1f", piece.kerfAfterMm)),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.nest_piece_len_fmt, piece.lengthMm.roundToInt(), String.format(Locale.US, "%.1f", piece.lengthCm)),
                        color = AppColors.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Footer Bar Metrics (Used vs Saw Kerf vs Offcut Remnant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.nest_bar_net_fmt, (bar.netCutLengthMm / unitFactor).roundToInt(), unitLabel, ((bar.totalKerfLossMm + bar.endTrimMm) / unitFactor).roundToInt()),
                    color = AppColors.TextSecondary,
                    fontSize = 10.sp
                )
                Text(
                    text = if (isReusable) {
                        stringResource(R.string.nest_offcut_ok_fmt, (bar.remnantOffcutMm / unitFactor).roundToInt(), unitLabel)
                    } else {
                        stringResource(R.string.nest_offcut_scrap_fmt, (bar.remnantOffcutMm / unitFactor).roundToInt(), unitLabel)
                    },
                    color = if (isReusable) AppColors.WarningLight else AppColors.ErrorLight,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * 2D Proportional Visual Strip for a single 1D Aluminum Bar showing:
 * - End trim margin
 * - Each placed cut piece with its #number and mm length label
 * - Saw kerf cut lines
 * - Tail offcut / waste region with hatch lines
 */
@Composable
fun AluminumBarVisualStrip(
    bar: OptimizedAluminumBar,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val textPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = 24f
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(AppColors.BackgroundDeepest, RoundedCornerShape(8.dp))
            .border(1.dp, AppColors.Disabled, RoundedCornerShape(8.dp))
            .padding(4.dp)
    ) {
        val totalBarMm = bar.stockLengthMm.coerceAtLeast(1f)
        val w = size.width
        val h = size.height

        // Draw background bar track
        drawRoundRect(
            color = AppColors.Surface,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(6f, 6f)
        )

        // Draw End Trim on left
        val trimWidthPx = ((bar.endTrimMm / totalBarMm) * w).coerceAtLeast(2f)
        drawRect(
            color = AppColors.Border,
            topLeft = Offset(0f, 0f),
            size = Size(trimWidthPx, h)
        )

        // Draw each individual cut piece proportionally
        bar.cutPieces.forEachIndexed { idx, piece ->
            val startX = ((piece.startOffsetMm / totalBarMm) * w).coerceIn(0f, w)
            val endX = ((piece.endOffsetMm / totalBarMm) * w).coerceIn(startX, w)
            val pieceWidthPx = (endX - startX).coerceAtLeast(2f)
            val pieceColor = cutPiecePaletteColor(idx)

            drawRect(
                color = pieceColor.copy(alpha = 0.85f),
                topLeft = Offset(startX, 0f),
                size = Size(pieceWidthPx, h)
            )
            drawRect(
                color = AppColors.Background,
                topLeft = Offset(startX, 0f),
                size = Size(pieceWidthPx, h),
                style = Stroke(width = 1.5f)
            )

            // Draw Kerf line after piece
            if (piece.kerfAfterMm > 0f) {
                val kerfPx = ((piece.kerfAfterMm / totalBarMm) * w).coerceAtLeast(2f)
                drawRect(
                    color = AppColors.Error,
                    topLeft = Offset(endX, 0f),
                    size = Size(kerfPx.coerceAtMost(w - endX), h)
                )
            }

            // Label inside piece if wide enough
            if (pieceWidthPx >= 46f) {
                val label = if (pieceWidthPx >= 90f) {
                    context.getString(R.string.nest_visual_piece_fmt, piece.pieceNumberOnBar, piece.lengthMm.roundToInt())
                } else {
                    "${piece.lengthMm.roundToInt()}"
                }
                drawContext.canvas.nativeCanvas.drawText(
                    label,
                    startX + pieceWidthPx * 0.5f,
                    (h * 0.5f) + 8f,
                    textPaint
                )
            }
        }

        // Draw Tail Waste / Offcut segment on right
        if (bar.remnantOffcutMm > 1f) {
            val wasteStartX = ((bar.usedLengthWithKerfAndTrimMm / totalBarMm) * w).coerceIn(0f, w)
            val wasteWidthPx = (w - wasteStartX).coerceAtLeast(0f)
            if (wasteWidthPx > 1f) {
                drawRect(
                    color = AppColors.ErrorDeepest.copy(alpha = 0.65f),
                    topLeft = Offset(wasteStartX, 0f),
                    size = Size(wasteWidthPx, h)
                )
                // Diagonal hatch lines for waste region
                var hx = wasteStartX
                while (hx < w) {
                    drawLine(
                        color = AppColors.ErrorLight.copy(alpha = 0.45f),
                        start = Offset(hx, h),
                        end = Offset((hx + 12f).coerceAtMost(w), 0f),
                        strokeWidth = 1.5f
                    )
                    hx += 12f
                }
                if (wasteWidthPx >= 55f) {
                    drawContext.canvas.nativeCanvas.drawText(
                        context.getString(R.string.nest_visual_offcut_fmt, bar.remnantOffcutMm.roundToInt()),
                        wasteStartX + wasteWidthPx * 0.5f,
                        (h * 0.5f) + 8f,
                        textPaint
                    )
                }
            }
        }
    }
}

private fun cutPiecePaletteColor(index: Int): Color {
    val palette = listOf(
        AppColors.AccentDark, // Sky Blue
        AppColors.Teal, // Teal
        AppColors.Blue, // Royal Blue
        AppColors.SuccessDark, // Emerald
        AppColors.Purple, // Violet
        AppColors.WarningDark, // Amber
        AppColors.AccentDark  // Cyan
    )
    return palette[index % palette.size]
}

@Composable
private fun NestingKpiMetric(
    title: String,
    value: String,
    subValue: String,
    color: Color,
    tag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(horizontal = 6.dp)
            .testTag(tag)
    ) {
        Text(text = title, color = AppColors.TextSecondary, fontSize = 10.sp)
        Text(text = value, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(text = subValue, color = AppColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun SummaryMetricRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = if (highlight) AppColors.WarningPale else AppColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            text = value,
            color = if (highlight) AppColors.SuccessLight else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.repository.BillOfMaterials
import kotlin.math.roundToInt

data class CostChartSegment(
    val labelRes: Int,
    val subLabelRes: Int,
    val subLabelArgs: List<Any> = emptyList(),
    val amountUsd: Float,
    val color: Color
)

@Composable
internal fun BillOfMaterialsDialogContent(
    bom: BillOfMaterials?,
    unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.METRIC,
    region: KitchenRegion = KitchenRegion.MENA_GULF,
    onToggleUnitSystem: () -> Unit = {},
    onOpenAccessoriesLibrary: () -> Unit = {},
    onDismiss: () -> Unit
) {
    if (bom == null) return

    var selectedChartMode by rememberSaveable { mutableStateOf(0) } // 0 = Donut + Bars, 1 = Detailed Bars

    // Compute Materials, Labor, and Accessories breakdown for the visual chart component
    val materialsCostUsd = (bom.cabinetsEstimatedCostUsd + bom.countertopEstimatedCostUsd).coerceAtLeast(1f)
    val accessoriesCostUsd = bom.accessoriesEstimatedCostUsd.coerceAtLeast(0f)
    val laborCostUsd = ((materialsCostUsd * 0.22f) + (bom.totalCabinetsCount * 45f)).coerceAtLeast(50f)
    val grandTotalWithLaborUsd = materialsCostUsd + accessoriesCostUsd + laborCostUsd

    val chartSegments = remember(materialsCostUsd, laborCostUsd, accessoriesCostUsd, region) {
        listOf(
            CostChartSegment(
                labelRes = R.string.bom_seg_materials,
                subLabelRes = R.string.bom_seg_materials_sub_fmt,
                subLabelArgs = listOf(
                    RegionCurrency.formatCost(bom.cabinetsEstimatedCostUsd, region),
                    RegionCurrency.formatCost(bom.countertopEstimatedCostUsd, region)
                ),
                amountUsd = materialsCostUsd,
                color = AppColors.Accent
            ),
            CostChartSegment(
                labelRes = R.string.bom_seg_labor,
                subLabelRes = R.string.bom_seg_labor_sub,
                amountUsd = laborCostUsd,
                color = AppColors.Success
            ),
            CostChartSegment(
                labelRes = R.string.bom_seg_accessories,
                subLabelRes = R.string.bom_seg_accessories_sub_fmt,
                subLabelArgs = listOf(bom.totalAccessoriesCount),
                amountUsd = accessoriesCostUsd.coerceAtLeast(45f),
                color = AppColors.Warning
            )
        )
    }

    Column(modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)) {
            Text(
                        text = stringResource(R.string.bom_project_fmt, bom.projectName, bom.generatedDate),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
            Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.AccentDark.copy(alpha = 0.2f),
                        border = BorderStroke(1.dp, AppColors.Accent),
                        modifier = Modifier
                            .testTag("bom_toggle_unit_system_button")
                            .clickable { onToggleUnitSystem() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = stringResource(R.string.bom_toggle_units),
                                tint = AppColors.Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = unitSystem.badgeLabelAr,
                                color = AppColors.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(8.dp))

                // Summary Metrics (Dynamic Metric vs Imperial)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.Surface, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    BOMMetric(label = stringResource(R.string.bom_metric_cabinets), value = stringResource(R.string.bom_metric_cabinets_fmt, bom.totalCabinetsCount))
                    BOMMetric(
                        label = if (unitSystem == MeasurementUnitSystem.METRIC) stringResource(R.string.bom_metric_linear_metric) else stringResource(R.string.bom_metric_linear_imp),
                        value = MeasurementUnitSystem.formatLinearLength(bom.totalLinearMeters, unitSystem)
                    )
                    BOMMetric(
                        label = if (unitSystem == MeasurementUnitSystem.METRIC) stringResource(R.string.bom_metric_area_metric) else stringResource(R.string.bom_metric_area_imp),
                        value = MeasurementUnitSystem.formatArea(bom.countertopAreaSquareMeters, unitSystem)
                    )
                    BOMMetric(
                        label = stringResource(R.string.bom_metric_accessories),
                        value = stringResource(R.string.bom_metric_accessories_fmt, bom.totalAccessoriesCount)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Interactive Visual Cost Distribution Chart Card (Materials, Labor, Accessories)
                    item {
                        ProjectCostDistributionChartCard(
                            segments = chartSegments,
                            grandTotalUsd = grandTotalWithLaborUsd,
                            region = region,
                            selectedMode = selectedChartMode,
                            onSelectMode = { selectedChartMode = it }
                        )
                    }

                    item {
                        Text(
                            text = stringResource(R.string.bom_items_title_fmt, bom.items.size),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = AppColors.Accent
                        )
                    }

                    itemsIndexed(bom.items, key = { index, item -> "${index}_${item.typeCode}_${item.name}_${item.dimensionsMm}" }) { _, item ->
                        val formattedDims = MeasurementUnitSystem.formatDimensions(
                            widthMm = item.widthMm,
                            heightMm = item.heightMm,
                            depthMm = item.depthMm,
                            unitSystem = unitSystem
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AppColors.Surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(R.string.bom_item_dims_fmt, formattedDims, item.finishName),
                                        fontSize = 10.sp,
                                        color = AppColors.TextSecondary
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = AppColors.AccentDark.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, AppColors.AccentDark)
                                ) {
                                    Text(
                                        text = stringResource(R.string.bom_qty_fmt, item.quantity),
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.Accent,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.bom_matched_title_fmt, bom.matchedAccessories.size),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = AppColors.WarningLight
                            )
                            TextButton(
                                onClick = onOpenAccessoriesLibrary,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Build,
                                    contentDescription = null,
                                    tint = AppColors.WarningLight,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.bom_customize_library), color = AppColors.WarningLight, fontSize = 11.sp)
                            }
                        }
                    }

                    if (bom.matchedAccessories.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.bom_no_accessories),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    } else {
                        itemsIndexed(bom.matchedAccessories, key = { index, matched -> "${index}_${matched.accessory}" }) { _, matched ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = AppColors.Surface,
                                border = BorderStroke(1.dp, AppColors.Warning.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${stringResource(matched.accessory.nameRes)} (${matched.accessory.code})",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = AppColors.WarningPale
                                        )
                                        Text(
                                            text = stringResource(R.string.bom_linked_fmt, matched.matchedCabinetNames.distinct().joinToString("، ")),
                                            fontSize = 10.sp,
                                            color = AppColors.TextSecondary
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = stringResource(R.string.bom_qty_fmt, matched.quantity),
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.WarningLight,
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            text = RegionCurrency.formatCost(matched.totalCostUsd, region),
                                            color = AppColors.SuccessLight,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onOpenAccessoriesLibrary,
                        border = BorderStroke(1.dp, AppColors.Warning),
                        modifier = Modifier.testTag("bom_open_accessories_button")
                    ) {
                        Text(stringResource(R.string.bom_library), color = AppColors.WarningLight, fontSize = 11.sp)
                    }

                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_bom_button")
                    ) {
                        Text(stringResource(R.string.bom_close), color = AppColors.Accent)
                    }
                }
            }
        
    
}

/**
 * Interactive Cost Distribution Chart Component (Donut Chart + Stacked Bar + Percentage Breakdown)
 * displaying Materials, Labor, and Accessories costs for the active kitchen project.
 */
@Composable
fun ProjectCostDistributionChartCard(
    segments: List<CostChartSegment>,
    grandTotalUsd: Float,
    region: KitchenRegion = KitchenRegion.MENA_GULF,
    selectedMode: Int,
    onSelectMode: (Int) -> Unit
) {
    val total = segments.sumOf { it.amountUsd.toDouble() }.toFloat().coerceAtLeast(1f)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF131D31),
        border = BorderStroke(1.dp, AppColors.BlueDeep),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cost_distribution_chart_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PieChart,
                        contentDescription = null,
                        tint = AppColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.bom_chart_title),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = stringResource(R.string.bom_chart_legend),
                            color = AppColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }

                // Switch between Donut Chart & Horizontal Bars
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = selectedMode == 0,
                        onClick = { onSelectMode(0) },
                        label = { Text(stringResource(R.string.bom_chart_donut), fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppColors.AccentDark,
                            selectedLabelColor = Color.White,
                            containerColor = AppColors.Surface,
                            labelColor = AppColors.TextSecondary
                        ),
                        // Phase D Slice 1 (audit F14) — 48dp touch target.
                        modifier = Modifier.height(48.dp)
                    )
                    FilterChip(
                        selected = selectedMode == 1,
                        onClick = { onSelectMode(1) },
                        label = { Text(stringResource(R.string.bom_chart_bars), fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppColors.AccentDark,
                            selectedLabelColor = Color.White,
                            containerColor = AppColors.Surface,
                            labelColor = AppColors.TextSecondary
                        ),
                        // Phase D Slice 1 (audit F14) — 48dp touch target.
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedMode == 0) {
                // Donut Chart + Legend side by side
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier.size(122.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(112.dp)) {
                            val strokeW = 22f
                            var startAngle = -90f
                            segments.forEach { seg ->
                                val sweep = (seg.amountUsd / total) * 360f
                                drawArc(
                                    color = seg.color,
                                    startAngle = startAngle + 1.5f,
                                    sweepAngle = (sweep - 3f).coerceAtLeast(2f),
                                    useCenter = false,
                                    topLeft = Offset(strokeW / 2f, strokeW / 2f),
                                    size = Size(size.width - strokeW, size.height - strokeW),
                                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                                )
                                startAngle += sweep
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.bom_total),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            Text(
                                text = RegionCurrency.formatCost(grandTotalUsd, region),
                                color = AppColors.SuccessLight,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                        }
                    }

                    // Legend & Percentage Breakdown
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        segments.forEach { seg ->
                            val pct = ((seg.amountUsd / total) * 100f).roundToInt()
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = AppColors.Surface,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(seg.color)
                                        )
                                        Column {
                                            Text(
                                                text = stringResource(seg.labelRes),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = stringResource(seg.subLabelRes, *seg.subLabelArgs.toTypedArray()),
                                                color = AppColors.TextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = RegionCurrency.formatCost(seg.amountUsd, region),
                                            color = seg.color,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            text = "$pct%",
                                            color = AppColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Detailed Horizontal Bar Chart View
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    segments.forEach { seg ->
                        val ratio = (seg.amountUsd / total).coerceIn(0.04f, 1f)
                        val pct = (ratio * 100f).roundToInt()
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.bom_seg_pct_fmt, stringResource(seg.labelRes), pct),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = RegionCurrency.formatCost(seg.amountUsd, region),
                                    color = seg.color,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(AppColors.Background)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(seg.color)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Stacked Proportional Bar at Bottom
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(AppColors.Background)
            ) {
                segments.forEach { seg ->
                    val weightVal = (seg.amountUsd / total).coerceAtLeast(0.05f)
                    Box(
                        modifier = Modifier
                            .weight(weightVal)
                            .fillMaxHeight()
                            .background(seg.color)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Phase D Slice 5 — honest reference-rate note: the amounts
            // above are USD costs converted at fixed reference rates.
            Text(
                text = RegionCurrency.referenceNote(region.defaultLanguage),
                color = AppColors.TextSecondary,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun BOMMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = AppColors.TextSecondary, fontSize = 10.sp)
        Text(text = value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

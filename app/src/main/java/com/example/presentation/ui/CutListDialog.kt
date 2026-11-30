package com.example.presentation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.cam.ParametricCabinet
import com.example.core.export.CsvExportHelper
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * v1.18 — simplified cut list (Chinese feature 10, 拆单, simplified).
 *
 * The CAM engine ([ParametricCabinet.generateCarcassCutParts]) and the
 * DXF/PDF exports already compute panels, edge banding and hardware — what
 * was missing was a readable per-cabinet list on the phone, plus a CSV the
 * workshop can open. This dialog is that list: every cabinet → its panels
 * with dimensions, edge banding and hardware, totals, and a CSV export.
 */
@Composable
internal fun CutListDialogContent(
    cabinets: List<ParametricCabinet>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var csvStatus by remember { mutableStateOf<String?>(null) }

    val partsByCabinet = remember(cabinets) {
        cabinets.associateWith { it.generateCarcassCutParts(resolve = { res, args -> context.getString(res, *args) }) }
    }
    val hardwareByCabinet = remember(cabinets) {
        cabinets.associateWith { it.calculateHardwareRequirements(resolve = { res, args -> context.getString(res, *args) }) }
    }
    val totalPanels = partsByCabinet.values.sumOf { parts -> parts.sumOf { it.quantity } }
    val totalAreaSqM = partsByCabinet.values.sumOf { parts -> parts.sumOf { it.areaSqM.toDouble() } }.toFloat()
    val totalEdgeM = partsByCabinet.values.sumOf { parts -> parts.sumOf { it.edgeBandingMeters.toDouble() } }.toFloat()
    // One 2440x1220 mm melamine sheet = 2.976 m².
    val estimatedSheets = ceil(totalAreaSqM / 2.976f).toInt().coerceAtLeast(if (totalPanels == 0) 0 else 1)

    fun buildCsv(): String {
        val rows = mutableListOf<List<String>>()
        rows.add(listOf(context.getString(R.string.cut_csv_cabinet), context.getString(R.string.cut_csv_part), context.getString(R.string.cut_csv_category), context.getString(R.string.cut_csv_width), context.getString(R.string.cut_csv_length), context.getString(R.string.cut_csv_thickness), context.getString(R.string.cut_csv_qty), context.getString(R.string.cut_csv_edge)))
        for ((cabinet, parts) in partsByCabinet) {
            for (part in parts) {
                rows.add(
                    listOf(
                        cabinet.name, part.partName, context.getString(part.category.titleRes),
                        "%.0f".format(part.widthMm), "%.0f".format(part.lengthMm),
                        "%.0f".format(part.thicknessMm), part.quantity.toString(),
                        "%.2f".format(part.edgeBandingMeters)
                    )
                )
            }
        }
        rows.add(emptyList())
        rows.add(listOf(context.getString(R.string.cut_csv_cabinet), context.getString(R.string.cut_csv_accessory), context.getString(R.string.cut_csv_qty)))
        for ((cabinet, hardware) in hardwareByCabinet) {
            for ((name, qty) in hardware) {
                rows.add(listOf(cabinet.name, name, qty.toString()))
            }
        }
        rows.add(emptyList())
        rows.add(listOf(context.getString(R.string.cut_total), context.getString(R.string.cut_csv_total_panels), totalPanels.toString()))
        rows.add(listOf(context.getString(R.string.cut_total), context.getString(R.string.cut_csv_total_area), "%.2f".format(totalAreaSqM)))
        rows.add(listOf(context.getString(R.string.cut_total), context.getString(R.string.cut_csv_edge), "%.2f".format(totalEdgeM)))
        rows.add(listOf(context.getString(R.string.cut_total), context.getString(R.string.cut_csv_total_sheets), estimatedSheets.toString()))
        return CsvExportHelper.buildCsv(rows)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(stringResource(R.string.cut_total), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(stringResource(R.string.cut_total_panels_fmt, cabinets.size, totalPanels), color = AppColors.TextSecondary, fontSize = 12.sp)
                        Text(stringResource(R.string.cut_total_area_fmt, "%.2f".format(totalAreaSqM), estimatedSheets), color = AppColors.TextSecondary, fontSize = 12.sp)
                        Text(stringResource(R.string.cut_total_edge_fmt, "%.1f".format(totalEdgeM)), color = AppColors.TextSecondary, fontSize = 12.sp)
                        Text(
                            stringResource(R.string.cut_note),
                            color = AppColors.TextSecondary, fontSize = 11.sp
                        )
                    }
                }
            }

            if (cabinets.isEmpty()) {
                item {
                    Text(stringResource(R.string.cut_empty), color = AppColors.TextSecondary, fontSize = 13.sp)
                }
            }

            items(cabinets, key = { it.id }) { cabinet ->
                val parts = partsByCabinet[cabinet].orEmpty()
                val hardware = hardwareByCabinet[cabinet].orEmpty()
                Card(colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            stringResource(R.string.cut_cabinet_dims_fmt, cabinet.name, cabinet.widthMm.toInt(), cabinet.heightMm.toInt(), cabinet.depthMm.toInt()),
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        for (part in parts) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    part.partName,
                                    color = AppColors.TextSecondary, fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    stringResource(R.string.cut_part_dims_fmt, part.widthMm.toInt(), part.lengthMm.toInt(), part.thicknessMm.toInt(), part.quantity, "%.1f".format(part.edgeBandingMeters)),
                                    color = AppColors.TextSecondary, fontSize = 12.sp
                                )
                            }
                        }
                        if (hardware.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            for ((name, qty) in hardware) {
                                Text("• $name ×$qty", color = AppColors.WarningLight, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                val fileName = "Kitchen3D_CutList_${System.currentTimeMillis()}.csv"
                                csvStatus = CsvExportHelper.saveCsvToDownloads(context, fileName, buildCsv())
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_cutlist_csv_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentLight)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.cut_save_csv), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val fileName = "Kitchen3D_CutList_${System.currentTimeMillis()}.csv"
                                CsvExportHelper.shareCsv(context, fileName, buildCsv())
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_cutlist_csv_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.cut_share_csv), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                csvStatus?.let {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(it, color = AppColors.SuccessLight, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

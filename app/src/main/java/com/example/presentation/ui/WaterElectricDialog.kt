package com.example.presentation.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.export.CsvExportHelper
import com.example.core.geometry.MepEngine
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomStructure
import kotlinx.coroutines.launch

/**
 * v1.18 — water & electric (Chinese feature 9, 水暖电, simplified).
 *
 * The manual point editor already lives in RoomSettingsDialog and the PDF
 * blueprint already has an MEP layer — this dialog adds what was missing:
 * automatic socket placement, pipe routing (supply + drain) with a schematic
 * plan, and a CSV list for the workshop. Points are applied through the
 * existing undoable [onApplyPoints] path.
 */
@Composable
internal fun WaterElectricDialogContent(
    room: RoomStructure,
    elements: List<KitchenElement>,
    onApplyPoints: (List<MepEngine.SuggestedPoint>) -> Unit,
    onRemovePoint: (wallId: String, utilityId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val suggestions = remember(room, elements) { MepEngine.suggestPoints(room, elements) }
    val pipePlan = remember(room, elements) { MepEngine.planPipes(room, elements) }
    var appliedCount by remember { mutableStateOf<Int?>(null) }
    var csvStatus by remember { mutableStateOf<String?>(null) }

    val existingPoints = room.walls.flatMap { wall ->
        wall.utilityPoints.map { wall to it }
    }

    val csvPointHeaders = listOf(
        stringResource(R.string.we_csv_type),
        stringResource(R.string.we_csv_wall),
        stringResource(R.string.we_csv_offset),
        stringResource(R.string.we_csv_height),
        stringResource(R.string.we_csv_label)
    )
    val csvPipeHeaders = listOf(
        stringResource(R.string.we_csv_pipe),
        stringResource(R.string.we_csv_points),
        stringResource(R.string.we_csv_path)
    )

    fun buildCsv(pointHeaders: List<String>, pipeHeaders: List<String>): String {
        val rows = mutableListOf<List<String>>()
        rows.add(pointHeaders)
        for ((wall, pt) in existingPoints) {
            rows.add(
                listOf(
                    pt.type.titleAr, wall.side.title,
                    "%.1f".format(pt.offsetCm), "%.1f".format(pt.elevationMm / 10f), pt.label
                )
            )
        }
        rows.add(emptyList())
        rows.add(pipeHeaders)
        for (run in pipePlan.runs) {
            rows.add(
                listOf(
                    run.labelAr, run.points.size.toString(),
                    run.points.joinToString(" → ") { "(%.0f, %.0f)".format(it.xMm, it.zMm) }
                )
            )
        }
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
            // 1. Automatic socket placement.
            item {
                Card(colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            stringResource(R.string.we_sockets_title),
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.we_sockets_desc),
                            color = AppColors.TextSecondary, fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (suggestions.isEmpty()) {
                            Text(stringResource(R.string.we_no_suggestions), color = AppColors.SuccessLight, fontSize = 12.sp)
                        } else {
                            for (s in suggestions) {
                                Text(
                                    stringResource(R.string.we_suggestion_fmt, s.labelAr, s.wallSide.title, (s.offsetMm / 10f).toInt(), s.reasonAr),
                                    color = AppColors.TextSecondary, fontSize = 12.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Button(
                            onClick = {
                                onApplyPoints(suggestions)
                                appliedCount = suggestions.size
                            },
                            enabled = suggestions.isNotEmpty() && appliedCount == null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("apply_auto_sockets_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentLight)
                        ) {
                            Text(
                                if (appliedCount != null) stringResource(R.string.we_applied_fmt, appliedCount ?: 0) else stringResource(R.string.we_apply_all_fmt, suggestions.size),
                                fontWeight = FontWeight.Bold, fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            // 2. Schematic plan with pipe routes.
            item {
                Card(colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            stringResource(R.string.we_pipes_title),
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        MepSchematicCanvas(
                            room = room,
                            elements = elements,
                            pipePlan = pipePlan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .testTag("mep_schematic_canvas")
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.we_legend),
                            color = AppColors.TextSecondary, fontSize = 11.sp
                        )
                        pipePlan.noteAr?.let {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(it, color = AppColors.WarningLight, fontSize = 12.sp)
                        }
                        if (pipePlan.runs.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            for (run in pipePlan.runs) {
                                Text(stringResource(R.string.we_run_fmt, run.labelAr, run.points.size), color = AppColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // 3. Current points with delete.
            item {
                Card(colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            stringResource(R.string.we_current_fmt, existingPoints.size),
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        if (existingPoints.isEmpty()) {
                            Text(stringResource(R.string.we_no_points), color = AppColors.TextSecondary, fontSize = 12.sp)
                        } else {
                            for ((wall, pt) in existingPoints) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        stringResource(R.string.we_point_fmt, pt.type.codeSymbol, wall.side.title, pt.offsetCm.toInt(), (pt.elevationMm / 10f).toInt()),
                                        color = AppColors.TextSecondary, fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onRemovePoint(wall.id, pt.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.we_delete), tint = AppColors.ErrorLight, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. CSV export.
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                val fileName = "Kitchen3D_MEP_${System.currentTimeMillis()}.csv"
                                csvStatus = CsvExportHelper.saveCsvToDownloads(context, fileName, buildCsv(csvPointHeaders, csvPipeHeaders))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_mep_csv_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentLight)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.we_save_csv), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val fileName = "Kitchen3D_MEP_${System.currentTimeMillis()}.csv"
                                CsvExportHelper.shareCsv(context, fileName, buildCsv(csvPointHeaders, csvPipeHeaders))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_mep_csv_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.we_share_csv), fontWeight = FontWeight.Bold, fontSize = 13.sp)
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

/** Mini 2D plan: room outline, fixtures, utility points, pipe polylines. */
@Composable
private fun MepSchematicCanvas(
    room: RoomStructure,
    elements: List<KitchenElement>,
    pipePlan: MepEngine.PipePlan,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val pad = 16f
        val scale = minOf(
            (size.width - pad * 2) / room.widthMm,
            (size.height - pad * 2) / room.depthMm
        ).coerceAtLeast(0.001f)
        val offX = (size.width - room.widthMm * scale) / 2f
        val offY = (size.height - room.depthMm * scale) / 2f
        fun pt(xMm: Float, zMm: Float) = Offset(offX + xMm * scale, offY + zMm * scale)

        // Room outline.
        drawRect(
            color = AppColors.SurfaceVariant,
            topLeft = pt(0f, 0f),
            size = androidx.compose.ui.geometry.Size(room.widthMm * scale, room.depthMm * scale),
            style = Stroke(width = 2f)
        )
        // Fixtures as small rects.
        for (el in elements) {
            val col = when (el.type) {
                KitchenElementType.BASE_SINK_UNIT -> AppColors.Accent
                KitchenElementType.DISHWASHER_INTEGRATED -> AppColors.CyanBright
                KitchenElementType.COOKTOP_INDUCTION -> AppColors.ErrorLight
                KitchenElementType.TALL_FRIDGE_HOUSING -> AppColors.TextSecondary
                else -> continue
            }
            val w = el.dimensions.x * scale
            val d = el.dimensions.z * scale
            drawRect(
                color = col,
                topLeft = pt(el.position.x - el.dimensions.x / 2f, el.position.z - el.dimensions.z / 2f),
                size = androidx.compose.ui.geometry.Size(w, d)
            )
        }
        // Pipe runs.
        for (run in pipePlan.runs) {
            val col = Color(run.kind.colorHex)
            val pts = run.points.map { pt(it.xMm, it.zMm) }
            for (i in 0 until pts.size - 1) {
                if (run.kind == MepEngine.PipeKind.SUPPLY_HOT) {
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(pts[i].x, pts[i].y)
                        lineTo(pts[i + 1].x, pts[i + 1].y)
                    }
                    drawPath(
                        path = path, color = col,
                        style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f))
                    )
                } else {
                    drawLine(col, pts[i], pts[i + 1], strokeWidth = 3f)
                }
            }
        }
        // Utility points as dots.
        for (wall in room.walls) {
            for (pt in wall.utilityPoints) {
                val p = MepEngine.wallPlanPoint(room, wall.side, pt.offsetFromWallStartMm, 0f)
                drawCircle(
                    color = Color(pt.type.colorHex),
                    radius = 6f,
                    center = pt(p.xMm, p.zMm)
                )
            }
        }
    }
}

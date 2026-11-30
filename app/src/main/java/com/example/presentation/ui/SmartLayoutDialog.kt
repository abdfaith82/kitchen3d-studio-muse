package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.geometry.SmartLayoutEngine
import com.example.core.geometry.SmartLayoutEngine.SmartLayoutConfig
import com.example.core.geometry.SmartLayoutEngine.SmartLayoutShape
import com.example.domain.model.KitchenElement
import com.example.domain.model.RoomStructure
import com.example.domain.model.WallSide

/**
 * Smart layout generator dialog — v1.16 (AI智能布局 / التخطيط الذكي).
 * Picks a shape (I / L / U), the main wall and the options, shows a live
 * preview (unit counts + work-triangle numbers + warnings), and hands the
 * generated elements up for the confirmation step — applying replaces the
 * whole kitchen and is undoable, like templates (v1.14).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SmartLayoutDialogContent(
    room: RoomStructure,
    onApply: (SmartLayoutConfig, List<KitchenElement>) -> Unit,
    onDismiss: () -> Unit
) {
    var shape by remember { mutableStateOf(SmartLayoutShape.L_SHAPE) }
    var mainWall by remember { mutableStateOf(WallSide.NORTH) }
    var includeDishwasher by rememberSaveable { mutableStateOf(true) }
    var includeTallPantry by rememberSaveable { mutableStateOf(false) }

    val config = remember(shape, mainWall, includeDishwasher, includeTallPantry) {
        SmartLayoutConfig(
            shape = shape,
            mainWall = mainWall,
            includeDishwasher = includeDishwasher,
            includeTallPantry = includeTallPantry
        )
    }
    val result = remember(room, config) { SmartLayoutEngine.generate(room, config) }

    val baseCount = result.elements.count { it.type.category == com.example.domain.model.ElementCategory.BASE_CABINET }
    val wallCount = result.elements.count { it.type.category == com.example.domain.model.ElementCategory.WALL_CABINET }
    val tallCount = result.elements.count { it.type.category == com.example.domain.model.ElementCategory.TALL_UNIT }
    val applianceCount = result.elements.count { it.type.category == com.example.domain.model.ElementCategory.APPLIANCE }

    Column(modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())) {
            Text(
                        text = stringResource(R.string.sl_intro),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(14.dp))

                // Shape picker
                Text(stringResource(R.string.sl_shape_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (s in SmartLayoutShape.entries) {
                        val selected = shape == s
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { shape = s }
                                .testTag("smart_layout_shape_${s.name.lowercase()}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) AppColors.PurpleLight else AppColors.Surface,
                            border = BorderStroke(1.dp, if (selected) AppColors.PurpleMist else AppColors.SurfaceVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(s.titleAr, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(s.titleEn, color = AppColors.TextSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Main wall picker
                Text(stringResource(R.string.sl_main_wall), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val walls = listOf(
                        WallSide.NORTH to stringResource(R.string.sl_wall_north),
                        WallSide.EAST to stringResource(R.string.sl_wall_east),
                        WallSide.SOUTH to stringResource(R.string.sl_wall_south),
                        WallSide.WEST to stringResource(R.string.sl_wall_west)
                    )
                    for ((w, label) in walls) {
                        val selected = mainWall == w
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { mainWall = w }
                                .testTag("smart_layout_wall_${w.name.lowercase()}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) AppColors.PurpleLight else AppColors.Surface,
                            border = BorderStroke(1.dp, if (selected) AppColors.PurpleMist else AppColors.SurfaceVariant)
                        ) {
                            Text(
                                label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 9.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Options
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.sl_dishwasher), color = Color.White, fontSize = 12.sp)
                    Switch(
                        checked = includeDishwasher,
                        onCheckedChange = { includeDishwasher = it },
                        modifier = Modifier.testTag("smart_layout_dishwasher_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.sl_pantry), color = Color.White, fontSize = 12.sp)
                    Switch(
                        checked = includeTallPantry,
                        onCheckedChange = { includeTallPantry = it },
                        modifier = Modifier.testTag("smart_layout_pantry_switch")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Live preview
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AppColors.Surface,
                    border = BorderStroke(1.dp, AppColors.SurfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.sl_preview_fmt, result.shapeUsed.titleAr), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(6.dp))
                        if (result.elements.isEmpty()) {
                            Text(
                                stringResource(R.string.sl_empty),
                                color = AppColors.ErrorPale,
                                fontSize = 12.sp
                            )
                        } else {
                            Text(
                                stringResource(R.string.sl_counts_fmt, result.elements.size, baseCount, wallCount, tallCount, applianceCount),
                                color = AppColors.TextSecondary,
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.sl_sink_stove_fmt, result.sinkToStoveMm?.toInt() ?: "—"),
                                color = AppColors.TextSecondary,
                                fontSize = 12.sp
                            )
                            Text(
                                stringResource(R.string.sl_perimeter_fmt, result.trianglePerimeterMm?.toInt() ?: "—"),
                                color = AppColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        for (warning in result.warnings) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = AppColors.WarningLight, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(warning, color = AppColors.WarningSoft, fontSize = 11.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { onApply(config, result.elements) },
                    enabled = result.elements.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("apply_smart_layout_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.PurpleLight)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.sl_apply), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    stringResource(R.string.sl_apply_note),
                    color = AppColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
        
    
}

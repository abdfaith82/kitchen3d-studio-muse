package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.geometry.SmartTilingEngine
import com.example.core.geometry.SmartTilingEngine.TilingPattern
import com.example.core.geometry.SmartTilingEngine.TilingRequest
import com.example.core.geometry.SmartTilingEngine.TilingSurface
import com.example.domain.model.KitchenElement
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure

/**
 * Smart tiling calculator dialog — v1.16 (智能铺砖 / التبليط الذكي).
 * Floor (with under-cabinet savings) or backsplash, tile size, pattern,
 * grout and an optional price per tile; live counts + waste % + cost.
 * "Apply" (floor only) sets the room's floor finish to the chosen tile
 * material — undoable, like any floor-material change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SmartTilingDialogContent(
    room: RoomStructure,
    elements: List<KitchenElement>,
    onApplyFloorMaterial: (MaterialFinish) -> Unit,
    onDismiss: () -> Unit
) {
    var surface by remember { mutableStateOf(TilingSurface.FLOOR) }
    var tileSize by remember { mutableStateOf(600f to 600f) }
    var pattern by remember { mutableStateOf(TilingPattern.STRAIGHT) }
    var groutMm by rememberSaveable { mutableStateOf(3f) }
    var priceText by rememberSaveable { mutableStateOf("") }
    var floorMaterial by remember { mutableStateOf(MaterialFinish.MARBLE_WHITE_FLOOR) }

    val request = remember(surface, tileSize, pattern, groutMm, priceText) {
        TilingRequest(
            surface = surface,
            tileWidthMm = tileSize.first,
            tileHeightMm = tileSize.second,
            groutMm = groutMm,
            pattern = pattern,
            sparePercent = 10f,
            pricePerTile = priceText.toFloatOrNull() ?: 0f
        )
    }
    val result = remember(room, elements, request) {
        if (surface == TilingSurface.FLOOR) {
            SmartTilingEngine.calculateFloor(room, elements, request)
        } else {
            SmartTilingEngine.calculateBacksplash(room, elements, request)
        }
    }

    val tileSizes = listOf(
        (300f to 300f) to "30×30",
        (300f to 600f) to "30×60",
        (600f to 600f) to "60×60",
        (800f to 800f) to "80×80",
        (600f to 1200f) to "60×120"
    )
    val tileMaterials = listOf(
        MaterialFinish.MARBLE_WHITE_FLOOR,
        MaterialFinish.BEIGE_TRAVERTINE_FLOOR,
        MaterialFinish.GREY_SLATE_FLOOR,
        MaterialFinish.CONCRETE_LOFT_FLOOR,
        MaterialFinish.DARK_EMPERADOR_FLOOR
    )

    Column(modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())) {
            Text(
                        text = stringResource(R.string.til_intro),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(14.dp))

                // Surface picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (s in TilingSurface.entries) {
                        val selected = surface == s
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { surface = s }
                                .testTag("tiling_surface_${s.name.lowercase()}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) AppColors.AccentLight else AppColors.Surface,
                            border = BorderStroke(1.dp, if (selected) AppColors.AccentSoft else AppColors.SurfaceVariant)
                        ) {
                            Text(
                                s.titleAr,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Tile size
                Text(stringResource(R.string.til_size_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for ((size, label) in tileSizes) {
                        val selected = tileSize == size
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { tileSize = size }
                                .testTag("tiling_size_${label.replace("×", "x")}"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) AppColors.AccentLight else AppColors.Surface,
                            border = BorderStroke(1.dp, if (selected) AppColors.AccentSoft else AppColors.SurfaceVariant)
                        ) {
                            Text(
                                label,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Pattern
                Text(stringResource(R.string.til_pattern_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in TilingPattern.entries) {
                        val selected = pattern == p
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pattern = p }
                                .testTag("tiling_pattern_${p.name.lowercase()}"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) AppColors.AccentLight else AppColors.Surface,
                            border = BorderStroke(1.dp, if (selected) AppColors.AccentSoft else AppColors.SurfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(p.titleAr, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(p.descriptionAr, color = AppColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Grout + price
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.til_grout_title), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (g in listOf(2f, 3f, 5f)) {
                                val selected = groutMm == g
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { groutMm = g }
                                        .testTag("tiling_grout_${g.toInt()}"),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) AppColors.AccentLight else AppColors.Surface,
                                    border = BorderStroke(1.dp, if (selected) AppColors.AccentSoft else AppColors.SurfaceVariant)
                                ) {
                                    Text(
                                        "${g.toInt()}",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.til_price_title), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = priceText,
                            onValueChange = { priceText = it.filter { c -> c.isDigit() || c == '.' } },
                            placeholder = { Text(stringResource(R.string.til_price_hint), fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("tiling_price_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = AppColors.AccentLight,
                                unfocusedBorderColor = AppColors.SurfaceVariant
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Results
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AppColors.Surface,
                    border = BorderStroke(1.dp, AppColors.SurfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.til_result_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(6.dp))
                        if (result.noteAr != null) {
                            Text(result.noteAr, color = AppColors.ErrorPale, fontSize = 12.sp)
                        } else {
                            Text(
                                stringResource(R.string.til_area_fmt, "%.2f".format(result.areaM2), result.areaWidthMm.toInt(), result.areaDepthMm.toInt()),
                                color = AppColors.TextSecondary, fontSize = 12.sp
                            )
                            Text(stringResource(R.string.til_full_cut_fmt, result.fullTiles, result.cutTiles), color = AppColors.TextSecondary, fontSize = 12.sp)
                            if (surface == TilingSurface.FLOOR) {
                                Text(stringResource(R.string.til_saved_fmt, result.hiddenTiles), color = AppColors.SuccessMint, fontSize = 12.sp)
                            }
                            Text(
                                stringResource(R.string.til_total_fmt, result.totalToBuy),
                                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.til_waste_fmt, "%.1f".format(result.wastePercent)),
                                color = AppColors.TextSecondary, fontSize = 12.sp
                            )
                            if (result.cost > 0f) {
                                Text(
                                    stringResource(R.string.til_cost_fmt, "%.2f".format(result.cost)),
                                    color = AppColors.TextSecondary, fontSize = 12.sp
                                )
                            }
                            if (pattern == TilingPattern.DIAGONAL_45) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.til_diagonal_note),
                                    color = AppColors.WarningSoft, fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                // Floor material apply (floor only)
                if (surface == TilingSurface.FLOOR && result.totalToBuy > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.til_floor_material_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (m in tileMaterials) {
                            val selected = floorMaterial == m
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { floorMaterial = m }
                                    .testTag("tiling_material_${m.id}"),
                                shape = RoundedCornerShape(10.dp),
                                color = Color(m.colorHex),
                                border = BorderStroke(
                                    2.dp,
                                    if (selected) Color.White else AppColors.SurfaceVariant
                                )
                            ) {
                                Box(modifier = Modifier.height(36.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(if (floorMaterial.nameRes != 0) stringResource(floorMaterial.nameRes) else floorMaterial.name, color = AppColors.TextSecondary, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onApplyFloorMaterial(floorMaterial) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("apply_tiling_floor_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentLight)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.til_apply_floor), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        
    
}

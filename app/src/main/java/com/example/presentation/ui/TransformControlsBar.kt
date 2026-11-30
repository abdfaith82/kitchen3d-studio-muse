package com.example.presentation.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.WallSide
import com.example.presentation.viewmodel.GizmoMode
import com.example.domain.model.KitchenElement
import kotlin.math.roundToInt

@Composable
fun TransformControlsBar(
    selectedElement: KitchenElement?,
    isSmartSnappingEnabled: Boolean,
    isTransformBarExpanded: Boolean,
    onMove: (Float, Float, Float) -> Unit,
    onRotate: (Float) -> Unit,
    onSetGizmoMode: (GizmoMode) -> Unit,
    onAlignWall: (WallSide) -> Unit,
    onToggleSnap: () -> Unit,
    onOpenAluminumCalculator: () -> Unit = {},
    onOpenMaterials: () -> Unit = {},
    onOpenFillerTool: () -> Unit = {},
    onToggleExpanded: () -> Unit = {},
    onScale: (Float) -> Unit = {},
    onResetScale: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val selected = selectedElement ?: return
    var activeStepMm by remember { mutableFloatStateOf(50f) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = AppColors.Background.copy(alpha = 0.90f),
        tonalElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            // Compact Primary Quick-Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(selected.material.colorHex))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text(
                            text = selected.name,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = stringResource(R.string.tcb_dims_fmt, (selected.dimensions.x / 10f).toInt(), (selected.dimensions.y / 10f).toInt(), (selected.dimensions.z / 10f).toInt(), selected.position.x.roundToInt(), selected.position.z.roundToInt()),
                            color = AppColors.Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Quick 4-Direction Step Pad directly on Primary Row so user can move X/Z anytime with 1 tap
                Row(
                    modifier = Modifier
                        .background(AppColors.Surface, RoundedCornerShape(8.dp))
                        .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = { onMove(-activeStepMm, 0f, 0f) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("quick_nudge_x_neg")
                    ) {
                        Icon(Icons.Default.KeyboardArrowLeft, contentDescription = stringResource(R.string.tcb_desc_left), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { onMove(activeStepMm, 0f, 0f) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("quick_nudge_x_pos")
                    ) {
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = stringResource(R.string.tcb_desc_right), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { onMove(0f, 0f, -activeStepMm) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("quick_nudge_z_neg")
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.tcb_desc_in), tint = AppColors.SuccessLight, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { onMove(0f, 0f, activeStepMm) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("quick_nudge_z_pos")
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.tcb_desc_out), tint = AppColors.SuccessLight, modifier = Modifier.size(16.dp))
                    }
                }

                // Automatic 1mm Filler Strip Tool Button
                FilledTonalButton(
                    onClick = onOpenFillerTool,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AppColors.Warning.copy(alpha = 0.25f),
                        contentColor = AppColors.WarningLight
                    ),
                    modifier = Modifier.height(28.dp).testTag("transform_bar_filler_tool_btn")
                ) {
                    Icon(Icons.Default.ViewColumn, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(stringResource(R.string.tcb_auto_filler), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }

                // Quick Aluminum & Melamine Calc Button for Selected Cabinet
                FilledTonalButton(
                    onClick = onOpenAluminumCalculator,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AppColors.AccentDark.copy(alpha = 0.28f),
                        contentColor = AppColors.Accent
                    ),
                    modifier = Modifier.height(28.dp).testTag("transform_bar_alu_calc_btn")
                ) {
                    Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(stringResource(R.string.tcb_calc_alu), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }

                // Quick Material / Camera Texture Button
                FilledTonalButton(
                    onClick = onOpenMaterials,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AppColors.Surface,
                        contentColor = AppColors.WarningLight
                    ),
                    modifier = Modifier.height(28.dp).testTag("transform_bar_material_btn")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(stringResource(R.string.tcb_material_camera), fontSize = 10.sp)
                }

                // Quick Rotate 90°
                FilledTonalButton(
                    onClick = { onRotate(90f) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp).testTag("rotate_90_button")
                ) {
                    Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(stringResource(R.string.tcb_rotate), fontSize = 10.sp)
                }

                // v1.4 — Scale selected element: enlarge / shrink / reset (was missing entirely)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .background(AppColors.Surface, RoundedCornerShape(8.dp))
                        .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    IconButton(
                        onClick = { onScale(1f / 1.10f) },
                        enabled = com.example.core.interaction.ElementScalePolicy.canScaleDown(selected.dimensions),
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("scale_down_button")
                    ) {
                        Icon(Icons.Default.ZoomOut, contentDescription = stringResource(R.string.tcb_desc_zoom_out), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = "${com.example.core.interaction.ElementScalePolicy.scalePercent(selected.dimensions, selected.type.defaultDimensions)}%",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { onScale(1.10f) },
                        enabled = com.example.core.interaction.ElementScalePolicy.canScaleUp(selected.dimensions),
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("scale_up_button")
                    ) {
                        Icon(Icons.Default.ZoomIn, contentDescription = stringResource(R.string.tcb_desc_zoom_in), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = onResetScale,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("scale_reset_button")
                    ) {
                        Icon(Icons.Default.AspectRatio, contentDescription = stringResource(R.string.tcb_desc_reset_size), tint = AppColors.Warning, modifier = Modifier.size(16.dp))
                    }
                }

                // Smart Snapping 1mm Badge (Sticky)
                FilterChip(
                    selected = isSmartSnappingEnabled,
                    onClick = onToggleSnap,
                    label = {
                        Text(
                            text = if (isSmartSnappingEnabled) stringResource(R.string.tcb_snap_on) else stringResource(R.string.tcb_snap_off),
                            fontSize = 10.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.AllInclusive,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = if (isSmartSnappingEnabled) AppColors.Success else Color.Gray
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AppColors.Success.copy(alpha = 0.2f),
                        selectedLabelColor = AppColors.SuccessLight
                    ),
                    modifier = Modifier.height(28.dp).testTag("toggle_snap_chip")
                )

                // Expand / Collapse Detailed Nudge & Alignment Controls
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = AppColors.Surface,
                    modifier = Modifier
                        .clickable { onToggleExpanded() }
                        .testTag("toggle_transform_details_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            if (isTransformBarExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = stringResource(R.string.tcb_move_details),
                            tint = AppColors.Accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (isTransformBarExpanded) stringResource(R.string.tcb_collapse) else stringResource(R.string.tcb_fine_move),
                            color = AppColors.Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Expandable Detailed Numeric Nudge (X, Z, Y) & Wall Alignment Controls
            AnimatedVisibility(visible = isTransformBarExpanded) {
                Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Coordinate Metrics (X, Y, Z in mm, Rotation, Dimensions) + Step Size Selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.Surface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MetricItem(label = stringResource(R.string.tcb_metric_x), value = stringResource(R.string.fill_mm_fmt, selected.position.x.toInt()))
                        MetricItem(label = stringResource(R.string.tcb_metric_y), value = stringResource(R.string.fill_mm_fmt, selected.position.y.toInt()))
                        MetricItem(label = stringResource(R.string.tcb_metric_z), value = stringResource(R.string.fill_mm_fmt, selected.position.z.toInt()))
                        MetricItem(label = stringResource(R.string.tcb_metric_angle), value = stringResource(R.string.tcb_deg_fmt, selected.rotationY.toInt()))
                        MetricItem(label = stringResource(R.string.tcb_metric_width), value = stringResource(R.string.fill_mm_fmt, selected.dimensions.x.toInt()))

                        // Step selector chips (1mm, 10mm, 50mm, 100mm)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(stringResource(R.string.tcb_step_label), color = AppColors.TextSecondary, fontSize = 11.sp)
                            listOf(1f to R.string.tcb_step_1mm, 10f to R.string.tcb_step_1cm, 50f to R.string.tcb_step_5cm, 100f to R.string.tcb_step_10cm).forEach { (stepVal, stepLbl) ->
                                val isStepSelected = activeStepMm == stepVal
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = if (isStepSelected) AppColors.AccentDark else AppColors.Background,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .clickable { activeStepMm = stepVal }
                                ) {
                                    Text(
                                        text = stringResource(stepLbl),
                                        color = if (isStepSelected) Color.White else AppColors.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Row 1: X Axis Nudge Buttons + Z Axis (Depth) Nudge Buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // X-Axis Nudge Buttons (Preserves exact testTags move_left_100..move_right_100)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.tcb_axis_x),
                                color = AppColors.Accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { onMove(-100f, 0f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_left_100")
                            ) {
                                Text("-100", color = AppColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(-10f, 0f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_left_10")
                            ) {
                                Text("-10", color = AppColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(-1f, 0f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_left_1")
                            ) {
                                Text("-1", color = AppColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(1f, 0f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_right_1")
                            ) {
                                Text("+1", color = AppColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(10f, 0f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_right_10")
                            ) {
                                Text("+10", color = AppColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(100f, 0f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_right_100")
                            ) {
                                Text("+100", color = AppColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        // Z-Axis (Depth Front/Back) Nudge Buttons
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.tcb_axis_z),
                                color = AppColors.SuccessLight,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { onMove(0f, 0f, -100f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_back_z_100")
                            ) {
                                Text("-100", color = AppColors.SuccessLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 0f, -10f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_back_z_10")
                            ) {
                                Text("-10", color = AppColors.SuccessLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 0f, -1f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_back_z_1")
                            ) {
                                Text("-1", color = AppColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 0f, 1f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_front_z_1")
                            ) {
                                Text("+1", color = AppColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 0f, 10f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_front_z_10")
                            ) {
                                Text("+10", color = AppColors.SuccessLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 0f, 100f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_front_z_100")
                            ) {
                                Text("+100", color = AppColors.SuccessLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Row 2: Y Axis (Elevation) Nudge Buttons + Quick Wall Alignment + Rotation
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.tcb_axis_y),
                                color = AppColors.WarningLight,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { onMove(0f, -50f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_down_y_50")
                            ) {
                                Text("-50", color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, -10f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_down_y_10")
                            ) {
                                Text("-10", color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, -1f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_down_y_1")
                            ) {
                                Text("-1", color = AppColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 1f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_up_y_1")
                            ) {
                                Text("+1", color = AppColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 10f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_up_y_10")
                            ) {
                                Text("+10", color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onMove(0f, 50f, 0f) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("move_up_y_50")
                            ) {
                                Text("+50", color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(stringResource(R.string.tcb_align_wall), color = AppColors.TextSecondary, fontSize = 10.sp)
                            WallAlignmentChip(title = stringResource(R.string.tcb_align_north), onClick = { onAlignWall(WallSide.NORTH) })
                            WallAlignmentChip(title = stringResource(R.string.tcb_align_south), onClick = { onAlignWall(WallSide.SOUTH) })
                            WallAlignmentChip(title = stringResource(R.string.tcb_align_west), onClick = { onAlignWall(WallSide.WEST) })
                            WallAlignmentChip(title = stringResource(R.string.tcb_align_east), onClick = { onAlignWall(WallSide.EAST) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = AppColors.TextSecondary, fontSize = 11.sp)
        Text(text = value, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
    }
}

@Composable
private fun WallAlignmentChip(title: String, onClick: () -> Unit) {
    SuggestionChip(
        onClick = onClick,
        label = { Text(title, fontSize = 11.sp) },
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = AppColors.Surface,
            labelColor = AppColors.Accent
        ),
        modifier = Modifier.height(26.dp)
    )
}

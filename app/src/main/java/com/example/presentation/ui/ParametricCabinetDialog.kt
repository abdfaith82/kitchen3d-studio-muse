package com.example.presentation.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.cam.DoorStyle
import com.example.core.cam.HandleStyle
import com.example.core.cam.ParametricCabinet
import com.example.core.filament.CabinetAssetLibrary
import com.example.core.filament.CabinetMeshPartRole
import com.example.core.filament.CabinetStyleArchetype
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.KitchenElement
import com.example.domain.model.MaterialFinish
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
internal fun ParametricCabinetDialogContent(
    initialElement: KitchenElement?,
    unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.METRIC,
    onApplyCabinet: (ParametricCabinet) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedArchetype by rememberSaveable(stateSaver = enumStateSaver(CabinetStyleArchetype.entries)) { mutableStateOf(CabinetStyleArchetype.MODERN_SLAB) }
    val archetypePresets = remember(selectedArchetype) {
        CabinetAssetLibrary.getPresetsByArchetype(selectedArchetype)
    }

    var widthMm by rememberSaveable { mutableFloatStateOf(initialElement?.dimensions?.x ?: 600f) }
    var heightMm by rememberSaveable { mutableFloatStateOf(initialElement?.dimensions?.y ?: 850f) }
    var depthMm by rememberSaveable { mutableFloatStateOf(initialElement?.dimensions?.z ?: 600f) }
    var toeKickMm by rememberSaveable {
        mutableFloatStateOf(if ((initialElement?.position?.y ?: 0f) >= 800f) 0f else 100f)
    }

    var shelvesCount by rememberSaveable { mutableIntStateOf(if (initialElement?.name?.contains("أدراج") == true) 0 else 1) }
    var drawersCount by rememberSaveable { mutableIntStateOf(if (initialElement?.name?.contains("أدراج") == true) 3 else 0) }

    var doorStyle by rememberSaveable(stateSaver = enumStateSaver(DoorStyle.entries)) { mutableStateOf(DoorStyle.SLAB_MODERN) }
    var handleStyle by rememberSaveable(stateSaver = enumStateSaver(HandleStyle.entries)) { mutableStateOf(HandleStyle.BAR_PULL) }
    var facadeMaterial by rememberSaveable(stateSaver = materialFinishStateSaver) { mutableStateOf(initialElement?.material ?: MaterialFinish.NATURAL_OAK) }
    var includeCountertop by rememberSaveable { mutableStateOf((initialElement?.position?.y ?: 0f) < 200f && heightMm <= 950f) }
    var hasInternalLed by rememberSaveable { mutableStateOf(doorStyle == DoorStyle.ALUMINUM_GLASS) }
    var hasGlassMullions by rememberSaveable { mutableStateOf(false) }
    var hasClassicCrown by rememberSaveable { mutableStateOf(false) }
    val defaultCabinetName = stringResource(R.string.pcab_default_name)
    var cabinetName by rememberSaveable { mutableStateOf(initialElement?.name ?: defaultCabinetName) }

    // Section 4: Interactive Cabinet Backing System (نعم يوجد ظهر / لا يوجد ظهر + تفريغ مجسم الـ 3D فوراً)
    var hasBackPanel by rememberSaveable { mutableStateOf(initialElement?.hasBackPanel ?: true) }
    var backPanelMaterialType by rememberSaveable { mutableStateOf(initialElement?.backPanelMaterialType ?: "MDF 6mm") }
    var backGrooveInsetMmText by rememberSaveable { mutableStateOf((initialElement?.backGrooveInsetMm ?: 10f).toInt().toString()) }
    var boardThicknessMmText by rememberSaveable { mutableStateOf((initialElement?.customBoardThicknessMm ?: 18f).toInt().toString()) }
    var topStretcherWidthMmText by rememberSaveable { mutableStateOf((initialElement?.topStretcherWidthMm ?: 100f).toInt().toString()) }
    var aluminumProfileWidthMmText by rememberSaveable { mutableStateOf((initialElement?.customAluminumProfileMm ?: 45f).toInt().toString()) }

    val parsedGrooveInset = backGrooveInsetMmText.toFloatOrNull() ?: 10f
    val parsedBoardThickness = boardThicknessMmText.toFloatOrNull() ?: 18f
    val parsedStretcherWidth = topStretcherWidthMmText.toFloatOrNull() ?: 100f
    val parsedAluminumWidth = aluminumProfileWidthMmText.toFloatOrNull() ?: 45f

    val parametricModel = remember(
        widthMm, heightMm, depthMm, toeKickMm,
        shelvesCount, drawersCount, doorStyle, handleStyle, facadeMaterial, cabinetName,
        hasBackPanel, backPanelMaterialType, parsedGrooveInset, parsedBoardThickness, parsedStretcherWidth, parsedAluminumWidth
    ) {
        ParametricCabinet(
            id = initialElement?.id ?: "param_cab",
            name = cabinetName,
            widthMm = widthMm,
            heightMm = heightMm,
            depthMm = depthMm,
            toeKickHeightMm = toeKickMm,
            panelThicknessMm = parsedBoardThickness,
            numberOfShelves = shelvesCount,
            numberOfDrawers = drawersCount,
            doorStyle = doorStyle,
            handleStyle = handleStyle,
            facadeMaterial = facadeMaterial,
            hasBackPanel = hasBackPanel,
            backPanelMaterialName = backPanelMaterialType,
            backGrooveInsetMm = if (hasBackPanel) parsedGrooveInset else 0f,
            topStretcherWidthMm = parsedStretcherWidth,
            aluminumProfileSectionSizeMm = parsedAluminumWidth
        )
    }

    // Generate live procedural box mesh assembly from CabinetAssetLibrary (hollows back immediately when hasBackPanel == false)
    val generatedAssetMesh = remember(
        parametricModel, includeCountertop, hasInternalLed, hasGlassMullions, hasClassicCrown
    ) {
        CabinetAssetLibrary.generateCabinetAssetMesh(
            cabinet = parametricModel,
            includeCountertop = includeCountertop,
            countertopMaterial = MaterialFinish.BLACK_GRANITE,
            hasInternalLed = hasInternalLed,
            hasGlassMullions = hasGlassMullions,
            hasClassicCrownMolding = hasClassicCrown
        )
    }

    Column(modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)) {
            Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = AppColors.AccentDark.copy(alpha = 0.25f)
                    ) {
                        Text(
                            text = stringResource(R.string.pcab_mesh_fmt, generatedAssetMesh.subMeshCount, generatedAssetMesh.totalTriangleCount),
                            fontSize = 10.sp,
                            color = AppColors.Accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.pcab_subtitle),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(8.dp))

                // Style Archetype Selector Tabs (Modern / Classic / Glass-Door)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(CabinetStyleArchetype.values(), key = { it }) { arch ->
                        FilterChip(
                            selected = selectedArchetype == arch,
                            onClick = { selectedArchetype = arch },
                            label = { Text(stringResource(arch.titleRes), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.AccentDark,
                                selectedLabelColor = Color.White,
                                containerColor = AppColors.Surface,
                                labelColor = AppColors.TextSecondary
                            ),
                            modifier = Modifier.testTag("archetype_tab_${arch.id}")
                        )
                    }
                }

                // Preset Carousel from CabinetAssetLibrary
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    items(archetypePresets, key = { it.id }) { preset ->
                        val presetTitle = stringResource(preset.titleRes)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AppColors.Surface,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (cabinetName == presetTitle) AppColors.Accent else AppColors.SurfaceVariant
                            ),
                            modifier = Modifier
                                .clickable {
                                    val def = preset.defaultCabinet
                                    cabinetName = presetTitle
                                    widthMm = def.widthMm
                                    heightMm = def.heightMm
                                    depthMm = def.depthMm
                                    toeKickMm = def.toeKickHeightMm
                                    shelvesCount = def.numberOfShelves
                                    drawersCount = def.numberOfDrawers
                                    doorStyle = def.doorStyle
                                    handleStyle = def.handleStyle
                                    facadeMaterial = def.facadeMaterial
                                    includeCountertop = preset.includeCountertop
                                    hasInternalLed = preset.hasInternalLed
                                    hasGlassMullions = preset.hasGlassMullions
                                    hasClassicCrown = preset.hasClassicCrownMolding
                                }
                                .testTag("preset_${preset.id}")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(presetTitle, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    MeasurementUnitSystem.formatDimensions(
                                        preset.defaultCabinet.widthMm,
                                        preset.defaultCabinet.heightMm,
                                        preset.defaultCabinet.depthMm,
                                        unitSystem
                                    ),
                                    color = AppColors.Accent,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    // Left Column: Interactive 3D Procedural Sub-Mesh Preview
                    Box(
                        modifier = Modifier
                            .weight(1.05f)
                            .fillMaxHeight()
                            .background(AppColors.BackgroundDeepest, RoundedCornerShape(14.dp))
                            .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(14.dp))
                            .padding(8.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cW = size.width
                            val cH = size.height

                            val scale = (cH * 0.56f) / max(heightMm + 120f, max(widthMm + 100f, depthMm + 100f))
                            val origin = Offset(cW * 0.5f, cH * 0.78f)

                            val isoAngle = Math.toRadians(28.0).toFloat()
                            val cosIso = cos(isoAngle)
                            val sinIso = sin(isoAngle)

                            fun toIso(v: com.example.core.math.Vector3): Offset {
                                val screenX = origin.x + (v.x - v.z) * cosIso * scale
                                val screenY = origin.y - (v.y * scale) + (v.x + v.z) * sinIso * scale
                                return Offset(screenX, screenY)
                            }

                            val sortedSubMeshes = generatedAssetMesh.subMeshes.sortedBy {
                                it.localCenter.z + it.localCenter.y * 0.15f + it.localCenter.x * 0.1f
                            }

                            sortedSubMeshes.forEach { sub ->
                                val c = sub.localCenter
                                val hx = sub.dimensions.x * 0.5f
                                val hy = sub.dimensions.y * 0.5f
                                val hz = sub.dimensions.z * 0.5f
                                val baseCol = Color(sub.mesh.colorHex).copy(alpha = sub.opacity)

                                val t0 = toIso(c.copy(x = c.x - hx, y = c.y + hy, z = c.z + hz))
                                val t1 = toIso(c.copy(x = c.x + hx, y = c.y + hy, z = c.z + hz))
                                val t2 = toIso(c.copy(x = c.x + hx, y = c.y + hy, z = c.z - hz))
                                val t3 = toIso(c.copy(x = c.x - hx, y = c.y + hy, z = c.z - hz))
                                val topPath = Path().apply {
                                    moveTo(t0.x, t0.y); lineTo(t1.x, t1.y); lineTo(t2.x, t2.y); lineTo(t3.x, t3.y); close()
                                }
                                drawPath(topPath, color = baseCol)

                                val r0 = toIso(c.copy(x = c.x + hx, y = c.y - hy, z = c.z + hz))
                                val r1 = toIso(c.copy(x = c.x + hx, y = c.y - hy, z = c.z - hz))
                                val r2 = toIso(c.copy(x = c.x + hx, y = c.y + hy, z = c.z - hz))
                                val r3 = toIso(c.copy(x = c.x + hx, y = c.y + hy, z = c.z + hz))
                                val rightPath = Path().apply {
                                    moveTo(r0.x, r0.y); lineTo(r1.x, r1.y); lineTo(r2.x, r2.y); lineTo(r3.x, r3.y); close()
                                }
                                drawPath(
                                    rightPath,
                                    color = baseCol.copy(
                                        red = (baseCol.red * 0.78f).coerceIn(0f, 1f),
                                        green = (baseCol.green * 0.78f).coerceIn(0f, 1f),
                                        blue = (baseCol.blue * 0.78f).coerceIn(0f, 1f)
                                    )
                                )

                                val f0 = toIso(c.copy(x = c.x - hx, y = c.y - hy, z = c.z + hz))
                                val f1 = toIso(c.copy(x = c.x + hx, y = c.y - hy, z = c.z + hz))
                                val f2 = toIso(c.copy(x = c.x + hx, y = c.y + hy, z = c.z + hz))
                                val f3 = toIso(c.copy(x = c.x - hx, y = c.y + hy, z = c.z + hz))
                                val frontPath = Path().apply {
                                    moveTo(f0.x, f0.y); lineTo(f1.x, f1.y); lineTo(f2.x, f2.y); lineTo(f3.x, f3.y); close()
                                }
                                drawPath(
                                    frontPath,
                                    color = baseCol.copy(
                                        red = (baseCol.red * 0.92f).coerceIn(0f, 1f),
                                        green = (baseCol.green * 0.92f).coerceIn(0f, 1f),
                                        blue = (baseCol.blue * 0.92f).coerceIn(0f, 1f)
                                    )
                                )

                                val strokeCol = if (sub.role == CabinetMeshPartRole.LED_LIGHT_STRIP) {
                                    AppColors.YellowLight
                                } else {
                                    AppColors.Background.copy(alpha = 0.4f)
                                }
                                drawPath(frontPath, color = strokeCol, style = Stroke(width = 1.2f))
                            }
                        }

                        // Overlay summary of generated procedural parts + Back Panel 3D status
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .background(AppColors.Background.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = cabinetName,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (hasBackPanel)
                                    stringResource(R.string.pcab_back_present_fmt, backPanelMaterialType, parsedGrooveInset.toInt())
                                else
                                    stringResource(R.string.pcab_back_absent),
                                color = if (hasBackPanel) AppColors.SuccessLight else AppColors.Warning,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    // Right Column: Controls, Cabinet Backing System & Manual Material Overrides
                    LazyColumn(
                        modifier = Modifier
                            .weight(1.25f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Section 4: Interactive Cabinet Backing Options (نظام التحكم بالظهر)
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
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                stringResource(R.string.pcab_backing_title),
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                if (hasBackPanel) stringResource(R.string.pcab_back_yes)
                                                else stringResource(R.string.pcab_back_no),
                                                color = if (hasBackPanel) AppColors.SuccessLight else AppColors.WarningLight,
                                                fontSize = 10.sp
                                            )
                                        }
                                        Switch(
                                            checked = hasBackPanel,
                                            onCheckedChange = { hasBackPanel = it },
                                            modifier = Modifier.testTag("cabinet_backing_toggle")
                                        )
                                    }

                                    if (hasBackPanel) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = backPanelMaterialType,
                                                onValueChange = { backPanelMaterialType = it },
                                                label = { Text(stringResource(R.string.pcab_back_material_label), fontSize = 10.sp) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("back_material_type_input")
                                            )
                                            OutlinedTextField(
                                                value = backGrooveInsetMmText,
                                                onValueChange = { backGrooveInsetMmText = it },
                                                label = { Text(stringResource(R.string.pcab_groove_label), fontSize = 10.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("back_groove_inset_input")
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Section 4: Manual Override UI for Board Thickness, Top Stretchers & Aluminum Profile
                        item {
                            Surface(
                                color = AppColors.Surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        stringResource(R.string.pcab_manual_override_title),
                                        color = AppColors.Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = boardThicknessMmText,
                                            onValueChange = { boardThicknessMmText = it },
                                            label = { Text(stringResource(R.string.pcab_melamine_label), fontSize = 10.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f).testTag("override_board_thickness_input")
                                        )
                                        OutlinedTextField(
                                            value = topStretcherWidthMmText,
                                            onValueChange = { topStretcherWidthMmText = it },
                                            label = { Text(stringResource(R.string.pcab_stretcher_label), fontSize = 10.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f).testTag("override_stretcher_width_input")
                                        )
                                        OutlinedTextField(
                                            value = aluminumProfileWidthMmText,
                                            onValueChange = { aluminumProfileWidthMmText = it },
                                            label = { Text(stringResource(R.string.pcab_aluminum_label), fontSize = 10.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f).testTag("override_aluminum_width_input")
                                        )
                                    }
                                }
                            }
                        }

                        // 1. Dimensions
                        item {
                            Text(stringResource(R.string.pcab_dims_title), color = AppColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            ParametricSlider(
                                label = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(R.string.pcab_width_imp_fmt, MeasurementUnitSystem.formatLength(widthMm, unitSystem))
                                else stringResource(R.string.pcab_width_metric_fmt, widthMm.toInt(), (widthMm / 10f).toInt()),
                                value = widthMm,
                                range = 300f..1600f,
                                onValueChange = { widthMm = it }
                            )
                            ParametricSlider(
                                label = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(R.string.pcab_height_imp_fmt, MeasurementUnitSystem.formatLength(heightMm, unitSystem))
                                else stringResource(R.string.pcab_height_metric_fmt, heightMm.toInt(), (heightMm / 10f).toInt()),
                                value = heightMm,
                                range = 450f..2450f,
                                onValueChange = { heightMm = it }
                            )
                            ParametricSlider(
                                label = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(R.string.pcab_depth_imp_fmt, MeasurementUnitSystem.formatLength(depthMm, unitSystem))
                                else stringResource(R.string.pcab_depth_metric_fmt, depthMm.toInt(), (depthMm / 10f).toInt()),
                                value = depthMm,
                                range = 300f..900f,
                                onValueChange = { depthMm = it }
                            )
                            // Precise typed entry for the same three sizes,
                            // in the active unit system (cm in metric, ft/in
                            // notation in imperial). Same component as the
                            // room-dimension fields.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                UnitLengthField(
                                    mmValue = widthMm,
                                    unitSystem = unitSystem,
                                    label = stringResource(R.string.input_width_label),
                                    onMmChange = { widthMm = it },
                                    modifier = Modifier.weight(1f),
                                    testTag = "cabinet_width_input",
                                    range = 300f..1600f
                                )
                                UnitLengthField(
                                    mmValue = heightMm,
                                    unitSystem = unitSystem,
                                    label = stringResource(R.string.input_height_label),
                                    onMmChange = { heightMm = it },
                                    modifier = Modifier.weight(1f),
                                    testTag = "cabinet_height_input",
                                    range = 450f..2450f
                                )
                                UnitLengthField(
                                    mmValue = depthMm,
                                    unitSystem = unitSystem,
                                    label = stringResource(R.string.input_depth_label),
                                    onMmChange = { depthMm = it },
                                    modifier = Modifier.weight(1f),
                                    testTag = "cabinet_depth_input",
                                    range = 300f..900f
                                )
                            }
                        }

                        // 2. Shelves, Drawers & Architectural Options
                        item {
                            HorizontalDivider(color = AppColors.SurfaceVariant)
                            Text(stringResource(R.string.pcab_sections_title), color = AppColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.pcab_shelves_fmt, shelvesCount), color = Color.White, fontSize = 12.sp)
                                Row {
                                    IconButton(onClick = { if (shelvesCount > 0) shelvesCount-- }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.pcab_shelves_dec), tint = Color.White)
                                    }
                                    IconButton(onClick = { if (shelvesCount < 6) shelvesCount++ }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.pcab_shelves_inc), tint = Color.White)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.pcab_drawers_fmt, drawersCount), color = Color.White, fontSize = 12.sp)
                                Row {
                                    IconButton(onClick = { if (drawersCount > 0) drawersCount-- }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.pcab_drawers_dec), tint = Color.White)
                                    }
                                    IconButton(onClick = { if (drawersCount < 5) drawersCount++ }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.pcab_drawers_inc), tint = Color.White)
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = includeCountertop,
                                    onClick = { includeCountertop = !includeCountertop },
                                    label = { Text(stringResource(R.string.pcab_countertop_chip), fontSize = 10.sp) }
                                )
                                FilterChip(
                                    selected = hasInternalLed,
                                    onClick = { hasInternalLed = !hasInternalLed },
                                    label = { Text(stringResource(R.string.pcab_led_chip), fontSize = 10.sp) }
                                )
                                FilterChip(
                                    selected = hasClassicCrown,
                                    onClick = { hasClassicCrown = !hasClassicCrown },
                                    label = { Text(stringResource(R.string.pcab_crown_chip), fontSize = 10.sp) }
                                )
                            }
                        }

                        // 3. Door Profile Styles
                        item {
                            HorizontalDivider(color = AppColors.SurfaceVariant)
                            Text(stringResource(R.string.pcab_door_title), color = AppColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                items(DoorStyle.values(), key = { it }) { style ->
                                    FilterChip(
                                        selected = doorStyle == style,
                                        onClick = { doorStyle = style },
                                        label = { Text(stringResource(style.titleRes).take(15), fontSize = 10.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AppColors.AccentDark,
                                            selectedLabelColor = Color.White
                                        )
                                    )
                                }
                            }
                        }

                        // 4. Handle Styles
                        item {
                            HorizontalDivider(color = AppColors.SurfaceVariant)
                            Text(stringResource(R.string.pcab_handle_title), color = AppColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                items(HandleStyle.values(), key = { it }) { style ->
                                    FilterChip(
                                        selected = handleStyle == style,
                                        onClick = { handleStyle = style },
                                        label = { Text(stringResource(style.titleRes).take(15), fontSize = 10.sp) },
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

                Spacer(modifier = Modifier.height(10.dp))

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.common_cancel), color = AppColors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onApplyCabinet(parametricModel)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                        modifier = Modifier.testTag("apply_parametric_cabinet_btn")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.pcab_apply))
                    }
                }
            }
        
    
}

@Composable
private fun ParametricSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(text = label, color = Color.White, fontSize = 11.sp)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AppColors.Accent,
                activeTrackColor = AppColors.AccentDark,
                inactiveTrackColor = AppColors.SurfaceVariant
            )
        )
    }
}

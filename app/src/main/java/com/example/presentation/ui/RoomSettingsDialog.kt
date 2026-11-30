package com.example.presentation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.*

/**
 * Section 3: Dedicated Kitchen Room Dimensions & Details Screen
 * (شاشة مقاسات وتفاصيل غرف المطبخ المستقلة)
 * - Individual wall lengths & manual corner junction angles (L-Shape, U-Shape, Rectangular + معالجة عيوب البناء)
 * - Architectural openings (Windows & Doors) with active Window Safety Zones (blocking upper solid cabinets above window, allowing sink below)
 * - Manual MEP utility points (Plumbing/Drain, Gas, Ventilation, Electrical Sockets in the 60cm backsplash zone)
 */
@Composable
fun RoomSettingsDialog(
    room: RoomStructure,
    unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.METRIC,
    onUpdateDimensions: (Float, Float, Float) -> Unit,
    onAddOpening: (wallId: String, type: OpeningType, offset: Float, width: Float, height: Float, sill: Float) -> Unit,
    onRemoveOpening: (wallId: String, openingId: String) -> Unit,
    onUpdateIndividualWall: (wallId: String, lengthMm: Float, heightMm: Float?, cornerAngleDegrees: Float?, isEnabled: Boolean?) -> Unit = { _, _, _, _, _ -> },
    onApplyRoomLayoutShape: (RoomLayoutShape) -> Unit = {},
    onAddUtilityPoint: (wallId: String, type: UtilityPointType, offsetMm: Float, elevationMm: Float, label: String) -> Unit = { _, _, _, _, _ -> },
    onRemoveUtilityPoint: (wallId: String, utilityId: String) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: أطوال الجدران وزوايا البناء, 1: النوافذ والأبواب ومناطق الأمان, 2: توزيع نقاط الخدمات (السباكة والغاز والفيش)
    var widthMm by rememberSaveable(room.widthMm) { mutableFloatStateOf(room.widthMm) }
    var depthMm by rememberSaveable(room.depthMm) { mutableFloatStateOf(room.depthMm) }
    var heightMm by rememberSaveable(room.heightMm) { mutableFloatStateOf(room.heightMm) }
    var selectedWallSide by rememberSaveable(stateSaver = enumStateSaver(WallSide.entries)) { mutableStateOf(WallSide.NORTH) }

    val currentWall = room.walls.find { it.side == selectedWallSide } ?: room.walls.firstOrNull()

    // Individual wall length, stored in mm. The field below shows it in
    // the active unit system (cm text in metric, ft/in notation in
    // imperial) and only ever holds a parsed value — invalid text keeps
    // the last good one, so Apply can never store garbage.
    var wallLengthMm by rememberSaveable(currentWall?.id, currentWall?.lengthMm) {
        mutableFloatStateOf(currentWall?.lengthMm ?: 4000f)
    }
    var wallCornerAngleText by rememberSaveable(currentWall?.id, currentWall?.cornerAngleDegrees) {
        mutableStateOf(String.format(java.util.Locale.US, "%.1f", currentWall?.cornerAngleDegrees ?: 90f))
    }

    // Opening manual input fields — stored in mm, typed in the active
    // unit system via UnitLengthField (Phase D Slice 6 imperial parser:
    // 10'6" / 10 ft 6 in / 6 1/2" / 10.5 ft in imperial, cm in metric).
    // Same component and same error handling as the room/cabinet fields:
    // invalid text never stores a value, the last good mm stays.
    var openingType by rememberSaveable(stateSaver = enumStateSaver(OpeningType.entries)) { mutableStateOf(OpeningType.WINDOW) }
    var openingOffsetMm by rememberSaveable { mutableFloatStateOf(1400f) }
    var openingWidthMm by rememberSaveable { mutableFloatStateOf(1200f) }
    var openingHeightMm by rememberSaveable { mutableFloatStateOf(1100f) }
    var openingSillMm by rememberSaveable { mutableFloatStateOf(1000f) }

    // MEP Utility manual input fields — same imperial input as above:
    // offset and elevation are dimensions too, stored in mm.
    var selectedUtilityType by rememberSaveable(stateSaver = enumStateSaver(UtilityPointType.entries)) { mutableStateOf(UtilityPointType.ELECTRICAL_SOCKET) }
    // Phase D Slice 1 (audit F16) — utility-point delete waits for
    // confirmation; the delete itself stays undoable (ModifyWallCommand).
    var pendingDeleteUtilityPoint by remember { mutableStateOf<Pair<String, WallUtilityPoint>?>(null) }
    var utilityOffsetMm by rememberSaveable { mutableFloatStateOf(1200f) }
    var utilityElevationMm by rememberSaveable(selectedUtilityType) {
        mutableFloatStateOf(selectedUtilityType.defaultElevationMm)
    }
    var utilityLabelText by rememberSaveable(selectedUtilityType) {
        mutableStateOf(selectedUtilityType.arabicTitle)
    }

    DialogScaffold(
        title = stringResource(R.string.room_title),
        icon = Icons.Default.Home,
        onDismiss = onDismiss,
        testTag = "room_settings_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        Column(modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)) {
            Text(
                        text = stringResource(R.string.room_subtitle),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(10.dp))

                // 3 Section Tabs
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = AppColors.Surface,
                    contentColor = Color.White
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.testTag("room_tab_walls"),
                        text = { Text(stringResource(R.string.room_tab_walls), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.testTag("room_tab_openings"),
                        text = { Text(stringResource(R.string.room_tab_openings), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        modifier = Modifier.testTag("room_tab_utilities"),
                        text = { Text(stringResource(R.string.room_tab_utilities), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Wall Selector Strip (Shared across tabs) — v1.5: the old
                // fixed Row held 4 long chips ("الشمالي (360 سم | 90°)") that
                // exceeded the phone width, so the chips were crushed into
                // vertical slivers and the rest ran off-screen (v1.4 video).
                // The strip now scrolls horizontally and the chips are short
                // (the angle lives in the editor card below, not the chip).
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.room_selected_wall), color = AppColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
                    WallSide.values().forEach { side ->
                        val wallObj = room.walls.find { it.side == side }
                        FilterChip(
                            selected = selectedWallSide == side,
                            onClick = { selectedWallSide = side },
                            label = {
                                Text(
                                    if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                        R.string.room_wall_chip_units, side.title,
                                        MeasurementUnitSystem.formatLength(wallObj?.lengthMm ?: 0f, unitSystem)
                                    ) else stringResource(R.string.room_wall_chip, side.title, ((wallObj?.lengthMm ?: 0f) / 10f).toInt()),
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.AccentDark,
                                selectedLabelColor = Color.White,
                                containerColor = AppColors.Surface,
                                labelColor = AppColors.TextSecondary
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (selectedTab) {
                        0 -> {
                            // 1. Kitchen Layout Shape Selector (L-Shape, U-Shape, Rectangular)
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            stringResource(R.string.room_layout_shape),
                                            color = AppColors.Accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            RoomLayoutShape.values().forEach { shape ->
                                                FilterChip(
                                                    selected = room.layoutShape == shape,
                                                    onClick = { onApplyRoomLayoutShape(shape) },
                                                    label = { Text(shape.arabicTitle, fontSize = 11.sp) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = AppColors.Success,
                                                        selectedLabelColor = Color.White
                                                    ),
                                                    modifier = Modifier.testTag("room_shape_${shape.name}")
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Individual Wall Length & Corner Junction Angle (معالجة عيوب البناء)
                            if (currentWall != null) {
                                item {
                                    Surface(
                                        color = AppColors.Surface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.AccentDark),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    stringResource(R.string.room_adjust_wall, currentWall.side.title),
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(stringResource(R.string.room_enable_wall_drawing), color = AppColors.TextSecondary, fontSize = 11.sp)
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Switch(
                                                        checked = currentWall.isEnabled,
                                                        onCheckedChange = { enabled ->
                                                            onUpdateIndividualWall(
                                                                currentWall.id,
                                                                currentWall.lengthMm,
                                                                currentWall.heightMm,
                                                                currentWall.cornerAngleDegrees,
                                                                enabled
                                                            )
                                                        }
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                UnitLengthField(
                                                    mmValue = wallLengthMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_wall_length_label_imperial
                                                        else R.string.room_wall_length_label
                                                    ),
                                                    onMmChange = { wallLengthMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "individual_wall_length_input"
                                                )
                                                OutlinedTextField(
                                                    value = wallCornerAngleText,
                                                    onValueChange = { wallCornerAngleText = it },
                                                    label = { Text(stringResource(R.string.room_corner_angle_label), fontSize = 11.sp) },
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    singleLine = true,
                                                    modifier = Modifier.weight(1f).testTag("wall_corner_angle_input")
                                                )
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            Button(
                                                onClick = {
                                                    val lenMm = wallLengthMm
                                                    val angle = (wallCornerAngleText.toFloatOrNull() ?: currentWall.cornerAngleDegrees).coerceIn(70f, 135f)
                                                    onUpdateIndividualWall(
                                                        currentWall.id,
                                                        lenMm,
                                                        heightMm,
                                                        angle,
                                                        currentWall.isEnabled
                                                    )
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                                modifier = Modifier.fillMaxWidth().testTag("apply_individual_wall_btn")
                                            ) {
                                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(stringResource(R.string.room_apply_wall))
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Global Room Bounding Sliders
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(stringResource(R.string.room_overall_dims), color = AppColors.TextSecondary, fontSize = 12.sp)

                                        DimensionSlider(
                                            label = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                                R.string.room_width_label_units,
                                                MeasurementUnitSystem.formatLength(widthMm, unitSystem)
                                            ) else stringResource(R.string.room_width_label, (widthMm / 10f).toInt(), widthMm.toInt()),
                                            value = widthMm,
                                            range = 1800f..8000f,
                                            onValueChange = { widthMm = it }
                                        )

                                        DimensionSlider(
                                            label = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                                R.string.room_depth_label_units,
                                                MeasurementUnitSystem.formatLength(depthMm, unitSystem)
                                            ) else stringResource(R.string.room_depth_label, (depthMm / 10f).toInt(), depthMm.toInt()),
                                            value = depthMm,
                                            range = 1800f..7000f,
                                            onValueChange = { depthMm = it }
                                        )

                                        DimensionSlider(
                                            label = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                                R.string.room_height_label_units,
                                                MeasurementUnitSystem.formatLength(heightMm, unitSystem)
                                            ) else stringResource(R.string.room_height_label, (heightMm / 10f).toInt(), heightMm.toInt()),
                                            value = heightMm,
                                            range = 2200f..3800f,
                                            onValueChange = { heightMm = it }
                                        )

                                        // Precise typed entry for the same three dimensions,
                                        // in the active unit system (cm in metric, ft/in
                                        // notation in imperial). Same component as the
                                        // wall-length and cabinet-size fields.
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
                                                testTag = "room_width_input",
                                                range = 1800f..8000f
                                            )
                                            UnitLengthField(
                                                mmValue = depthMm,
                                                unitSystem = unitSystem,
                                                label = stringResource(R.string.input_depth_label),
                                                onMmChange = { depthMm = it },
                                                modifier = Modifier.weight(1f),
                                                testTag = "room_depth_input",
                                                range = 1800f..7000f
                                            )
                                            UnitLengthField(
                                                mmValue = heightMm,
                                                unitSystem = unitSystem,
                                                label = stringResource(R.string.input_height_label),
                                                onMmChange = { heightMm = it },
                                                modifier = Modifier.weight(1f),
                                                testTag = "room_height_input",
                                                range = 2200f..3800f
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(4.dp))

                                        Button(
                                            onClick = { onUpdateDimensions(widthMm, depthMm, heightMm) },
                                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                            modifier = Modifier.fillMaxWidth().testTag("apply_room_dimensions")
                                        ) {
                                            Text(stringResource(R.string.room_apply_dims))
                                        }
                                    }
                                }
                            }
                        }

                        1 -> {
                            // Tab 1: Windows & Doors + Active Window Safety Zone
                            item {
                                Surface(
                                    color = AppColors.Surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Warning),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Shield, contentDescription = null, tint = AppColors.Warning)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                stringResource(R.string.room_window_safety_title),
                                                color = AppColors.WarningPale,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                            Text(
                                                stringResource(R.string.room_window_safety_body),
                                                color = AppColors.TextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }

                            if (currentWall != null) {
                                item {
                                    Surface(
                                        color = AppColors.Surface,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                stringResource(R.string.room_add_opening, currentWall.side.title),
                                                color = AppColors.Accent,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OpeningType.values().forEach { t ->
                                                    FilterChip(
                                                        selected = openingType == t,
                                                        onClick = {
                                                            openingType = t
                                                            if (t == OpeningType.DOOR) {
                                                                openingWidthMm = 900f
                                                                openingHeightMm = 2100f
                                                                openingSillMm = 0f
                                                            } else {
                                                                openingWidthMm = 1200f
                                                                openingHeightMm = 1100f
                                                                openingSillMm = 1000f
                                                            }
                                                        },
                                                        label = { Text(t.title, fontSize = 11.sp) }
                                                    )
                                                }
                                            }

                                            // Opening dimensions in the active unit system
                                            // (cm in metric, ft/in notation in imperial) —
                                            // same UnitLengthField as the room/cabinet inputs.
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                UnitLengthField(
                                                    mmValue = openingOffsetMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_offset_label_imperial
                                                        else R.string.room_offset_label
                                                    ),
                                                    onMmChange = { openingOffsetMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "opening_offset_input"
                                                )
                                                UnitLengthField(
                                                    mmValue = openingWidthMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_width_label_imperial
                                                        else R.string.room_width_cm_label
                                                    ),
                                                    onMmChange = { openingWidthMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "opening_width_input"
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                UnitLengthField(
                                                    mmValue = openingHeightMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_height_label_imperial
                                                        else R.string.room_height_cm_label
                                                    ),
                                                    onMmChange = { openingHeightMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "opening_height_input"
                                                )
                                                UnitLengthField(
                                                    mmValue = openingSillMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_sill_label_imperial
                                                        else R.string.room_sill_label
                                                    ),
                                                    onMmChange = { openingSillMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "opening_sill_input",
                                                    // A door sill sits at floor level: 0 mm is valid here.
                                                    allowZero = true
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Button(
                                                    onClick = {
                                                        onAddOpening(currentWall.id, openingType, openingOffsetMm, openingWidthMm, openingHeightMm, openingSillMm)
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(stringResource(R.string.room_add_manual), fontSize = 11.sp)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        onAddOpening(currentWall.id, OpeningType.DOOR, 600f, 900f, 2100f, 0f)
                                                    },
                                                    modifier = Modifier.testTag("add_door_button")
                                                ) {
                                                    Text(stringResource(R.string.room_add_door), fontSize = 11.sp)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        onAddOpening(currentWall.id, OpeningType.WINDOW, 1500f, 1200f, 1100f, 1000f)
                                                    },
                                                    modifier = Modifier.testTag("add_window_button")
                                                ) {
                                                    Text(stringResource(R.string.room_add_window), fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }

                                items(currentWall.openings, key = { it.id }) { op ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(AppColors.Surface, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                                    R.string.room_opening_dims_imperial, op.type.title,
                                                    MeasurementUnitSystem.formatLength(op.widthMm, unitSystem),
                                                    MeasurementUnitSystem.formatLength(op.heightMm, unitSystem)
                                                ) else stringResource(R.string.room_opening_dims, op.type.title, (op.widthMm / 10f).toInt(), (op.heightMm / 10f).toInt()),
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = (if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                                    R.string.room_opening_offset_imperial,
                                                    MeasurementUnitSystem.formatLength(op.offsetMm, unitSystem),
                                                    MeasurementUnitSystem.formatLength(op.sillHeightMm, unitSystem)
                                                ) else stringResource(R.string.room_opening_offset, (op.offsetMm / 10f).toInt(), (op.sillHeightMm / 10f).toInt())) +
                                                        if (op.type == OpeningType.WINDOW) stringResource(R.string.room_window_safety_active) else "",
                                                color = AppColors.Accent,
                                                fontSize = 10.sp
                                            )
                                        }
                                        IconButton(onClick = { onRemoveOpening(currentWall.id, op.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_delete), tint = AppColors.Error)
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            // Tab 2: Manual MEP Utility Points Distribution (Plumbing, Gas, Ventilation, Electrical Sockets in 60cm zone)
                            if (currentWall != null) {
                                item {
                                    Surface(
                                        color = AppColors.Surface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Success),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                stringResource(R.string.room_utilities_title, currentWall.side.title),
                                                color = AppColors.SuccessLight,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                stringResource(R.string.room_utilities_body),
                                                color = AppColors.TextSecondary,
                                                fontSize = 11.sp
                                            )

                                            Spacer(modifier = Modifier.height(8.dp))

                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                items(UtilityPointType.values(), key = { it }) { uType ->
                                                    FilterChip(
                                                        selected = selectedUtilityType == uType,
                                                        onClick = {
                                                            selectedUtilityType = uType
                                                            utilityElevationMm = uType.defaultElevationMm
                                                            utilityLabelText = uType.arabicTitle
                                                        },
                                                        label = { Text("${uType.codeBadge} - ${uType.arabicTitle}", fontSize = 10.sp) },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = AppColors.AccentDark,
                                                            selectedLabelColor = Color.White
                                                        ),
                                                        modifier = Modifier.testTag("utility_type_${uType.name}")
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // MEP offset/elevation in the active unit system
                                            // (cm in metric, ft/in notation in imperial) —
                                            // same UnitLengthField as the room/cabinet/opening
                                            // inputs; storage stays metric (mm).
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                UnitLengthField(
                                                    mmValue = utilityOffsetMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_utility_offset_label_imperial
                                                        else R.string.room_utility_offset_label
                                                    ),
                                                    onMmChange = { utilityOffsetMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "utility_offset_cm_input"
                                                )
                                                UnitLengthField(
                                                    mmValue = utilityElevationMm,
                                                    unitSystem = unitSystem,
                                                    label = stringResource(
                                                        if (selectedUtilityType.mustStayInBacksplash60cmZone)
                                                            if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_elevation_backsplash_imperial
                                                            else R.string.room_elevation_backsplash
                                                        else
                                                            if (unitSystem == MeasurementUnitSystem.IMPERIAL) R.string.room_elevation_floor_imperial
                                                            else R.string.room_elevation_floor
                                                    ),
                                                    onMmChange = { utilityElevationMm = it },
                                                    modifier = Modifier.weight(1f),
                                                    testTag = "utility_elevation_cm_input"
                                                )
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            Button(
                                                onClick = {
                                                    onAddUtilityPoint(
                                                        currentWall.id,
                                                        selectedUtilityType,
                                                        utilityOffsetMm,
                                                        utilityElevationMm,
                                                        utilityLabelText
                                                    )
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                                modifier = Modifier.fillMaxWidth().testTag("add_utility_point_btn")
                                            ) {
                                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(stringResource(R.string.room_add_utility, selectedUtilityType.arabicTitle))
                                            }
                                        }
                                    }
                                }

                                items(currentWall.utilityPoints, key = { it.id }) { pt ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(AppColors.Surface, RoundedCornerShape(8.dp))
                                            .border(1.dp, Color(pt.type.colorHex), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = "[${pt.type.codeBadge}] ${pt.label.ifBlank { pt.type.arabicTitle }}",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = (if (unitSystem == MeasurementUnitSystem.IMPERIAL) stringResource(
                                                    R.string.room_utility_dims_imperial,
                                                    MeasurementUnitSystem.formatLength(pt.offsetMm, unitSystem),
                                                    MeasurementUnitSystem.formatLength(pt.elevationMm, unitSystem)
                                                ) else stringResource(R.string.room_utility_dims, pt.offsetCm.toInt(), pt.elevationCm.toInt())) +
                                                        if (pt.isInBacksplash60cmZone) stringResource(R.string.room_utility_in_zone) else "",
                                                color = AppColors.SuccessLight,
                                                fontSize = 11.sp
                                            )
                                        }
                                        IconButton(onClick = { pendingDeleteUtilityPoint = currentWall.id to pt }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_delete), tint = AppColors.Error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark)
                    ) {
                        Text(stringResource(R.string.room_close_save), color = Color.White)
                    }
                }
            }
    }

    // Phase D Slice 1 (audit F16) — one shared pattern for deletions:
    // confirm first, then delete; the top-bar Undo still restores it.
    pendingDeleteUtilityPoint?.let { (wallId, pt) ->
        AlertDialog(
            onDismissRequest = { pendingDeleteUtilityPoint = null },
            title = { Text("حذف نقطة الخدمة؟", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "سيتم حذف نقطة «${pt.label.ifBlank { pt.type.arabicTitle }}» نهائياً. " +
                        "يمكنك التراجع عن الحذف فوراً من زر التراجع في الشريط العلوي."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteUtilityPoint = null
                    onRemoveUtilityPoint(wallId, pt.id)
                }) { Text("حذف", color = AppColors.Error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteUtilityPoint = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun DimensionSlider(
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

package com.example.presentation.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.core.math.Vector3
import com.example.core.sketch.CalibrationMarker
import com.example.core.sketch.DrawnStroke
import com.example.core.sketch.SketchTo3DEngine
import com.example.core.sketch.StrokeType
import com.example.domain.model.KitchenElement
import com.example.domain.model.RoomStructure
import com.example.presentation.viewmodel.KitchenEditorViewModel
import kotlin.math.*

/**
 * Phase C Slice 2 — pure decision for the sketch discard confirm.
 * The confirm only appears when there is actually something to lose:
 * unapplied strokes. An empty sketch closes silently, and a sketch that
 * was already applied through the "اعتماد السكتش" button never reaches
 * this check (the apply path clears it deliberately).
 */
internal fun sketchNeedsDiscardConfirm(strokes: List<DrawnStroke>): Boolean =
    strokes.isNotEmpty()

@Composable
fun SketchCanvasDialog(
    onApplyGeneratedRoom: (RoomStructure) -> Unit,
    onApplyGeneratedScene: ((RoomStructure, List<KitchenElement>) -> Unit)? = null,
    onDismiss: () -> Unit,
    // v1.12 (P0-2) — the ViewModel holds the sketch so it survives rotation.
    viewModel: KitchenEditorViewModel
) {
    val context = LocalContext.current
    // v1.12 (P0-2) — restore the sketch from the ViewModel on first
    // composition (after a rotation) instead of starting empty.
    var strokes by remember { mutableStateOf(viewModel.sketchStrokes.value) }
    var currentStrokePoints by remember { mutableStateOf(listOf<Offset>()) }
    var activeStrokeType by remember { mutableStateOf(StrokeType.WALL) }

    // Realistic Sketching & Instant 3D Settings (enabled by default as requested)
    var isMagneticAutoSnapEnabled by rememberSaveable { mutableStateOf(true) }
    var isInstant3DConversionEnabled by rememberSaveable { mutableStateOf(true) }
    var isFreehandMultiCornerEnabled by rememberSaveable { mutableStateOf(true) }
    var autoPopulateKitchenUnits by rememberSaveable { mutableStateOf(false) }
    // v1.19 — the live 3D preview now defaults OFF: it used to default ON,
    // so the 180dp preview strip was always reserved and the v1.14 fix
    // (free the space when the toggle is off) never showed any change.
    // The board now fills the dialog on open; the "معاينة 3D حي" chip
    // turns the preview back on whenever it is wanted.
    var showLive3DSplitPreview by rememberSaveable { mutableStateOf(false) }

    // Calibration state
    var isCalibrating by rememberSaveable { mutableStateOf(false) }
    var calibrationMarker by remember { mutableStateOf(viewModel.sketchCalibrationMarker.value) }
    var calibrationKnownDistanceMm by rememberSaveable { mutableFloatStateOf(1000f) }

    // Selected stroke for exact numeric length editing (like Room Planner / الفن الدمشقي)
    var selectedStrokeId by rememberSaveable { mutableStateOf<String?>(null) }
    var customLengthCmInput by rememberSaveable { mutableStateOf("") }

    // Optional background imported or camera-captured blueprint bitmap
    var backgroundBitmap by remember { mutableStateOf(viewModel.sketchBackgroundBitmap.value) }
    var canvasSize by remember { mutableStateOf(Offset(800f, 600f)) }

    // Live 3D conversion result updated immediately whenever strokes change
    val liveConversionResult = remember(
        strokes, calibrationMarker, canvasSize, autoPopulateKitchenUnits
    ) {
        SketchTo3DEngine.convertStrokesToScene(
            strokes = strokes,
            calibration = calibrationMarker,
            canvasWidthPx = max(300f, canvasSize.x),
            canvasHeightPx = max(300f, canvasSize.y),
            ceilingHeightMm = 2700f,
            autoPopulateCabinetsOnWalls = autoPopulateKitchenUnits
        )
    }

    // v1.11: the instant 3D sync to the main scene reuses the conversion above
    // instead of running it a second time per committed stroke (it used to run
    // once in `remember` and once in the old manual sync helper). One conversion
    // per commit, applied after composition. Keyed on strokes + autoPopulate so
    // the "auto cabinets" toggle also re-syncs; canvas resizes only refresh the
    // local preview and never touch the main scene.
    LaunchedEffect(strokes, autoPopulateKitchenUnits) {
        if (!isInstant3DConversionEnabled || strokes.isEmpty()) return@LaunchedEffect
        if (onApplyGeneratedScene != null) {
            onApplyGeneratedScene(liveConversionResult.room, liveConversionResult.generatedElements)
        } else {
            onApplyGeneratedRoom(liveConversionResult.room)
        }
    }

    // v1.12 (P0-2) — mirror the sketch into the ViewModel on every change so
    // a rotation restores it. Phase C Slice 2 — a plain close keeps the mirror
    // (reopening restores the drawing); only the apply path clears it.
    LaunchedEffect(strokes, calibrationMarker, backgroundBitmap) {
        viewModel.updateSketchState(strokes, calibrationMarker, backgroundBitmap)
    }

    // Phase C Slice 2 — the discard confirm for a plain close.
    var showDiscardSketchConfirm by rememberSaveable { mutableStateOf(false) }

    // Phase C Slice 2 — plain close no longer wipes the drawing: strokes stay
    // in the ViewModel mirror and are re-shown when the dialog reopens. Only
    // the explicit "اعتماد السكتش" apply path clears them (they are now in
    // the scene). A plain close with unapplied strokes asks first.
    fun requestCloseSketch() {
        if (sketchNeedsDiscardConfirm(strokes)) {
            showDiscardSketchConfirm = true
        } else {
            onDismiss()
        }
    }

    fun discardSketchAndClose() {
        viewModel.clearSketchState()
        onDismiss()
    }

    fun dismissSketch() {
        // Apply path: the sketch was converted into the scene, so clearing is intended.
        viewModel.clearSketchState()
        onDismiss()
    }

    // Zero-permission Photo Picker for importing floorplan images
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val bmp = context.contentResolver.openInputStream(it)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
                if (bmp != null) {
                    backgroundBitmap = bmp
                } else {
                    // v1.12 (P1-11) — a corrupt/unreadable pick used to fail silently.
                    Toast.makeText(context, "تعذّر قراءة الصورة المختارة — جرّب صورة أخرى", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(context, "تعذّر قراءة الصورة المختارة — جرّب صورة أخرى", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Camera capture for taking a live photo of a hand-drawn sketch or real kitchen wall
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp: Bitmap? ->
        if (bmp != null) {
            backgroundBitmap = bmp
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            cameraCaptureLauncher.launch(null)
        }
    }

    fun launchCameraForSketch() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            cameraCaptureLauncher.launch(null)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = ::requestCloseSketch,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
                .imePadding(),
            shape = RoundedCornerShape(20.dp),
            color = AppColors.Background,
            tonalElevation = 12.dp,
            border = BorderStroke(1.dp, AppColors.SurfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
            ) {
                // Top Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "الرسم اليدوي الهندسي الذكي وتحويله الفوري إلى 3D",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color.White
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AppColors.Success.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, AppColors.Success)
                            ) {
                                Text(
                                    text = if (isInstant3DConversionEnabled) "تحويل 3D فوري نشط ⚡" else "وضع سكتش",
                                    color = AppColors.SuccessLight,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "ارسم الجدران والخزائن باليد — الخطوط تلتصق ببعضها مغناطيسياً وتتحول إلى ثلاثي الأبعاد بمجرد رسمها",
                            fontSize = 11.sp,
                            color = AppColors.TextSecondary
                        )
                    }
                    IconButton(onClick = { requestCloseSketch() }) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = AppColors.TextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Row 1: Smart Toggles (Magnetic Auto-Glue, Instant 3D, Live 3D Split Preview, Auto-Cabinets)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilterChip(
                            selected = isMagneticAutoSnapEnabled,
                            onClick = { isMagneticAutoSnapEnabled = !isMagneticAutoSnapEnabled },
                            label = { Text("لاصق تلقائي للخطوط 🧲", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.Success.copy(alpha = 0.25f),
                                selectedLabelColor = AppColors.SuccessLight
                            ),
                            modifier = Modifier.testTag("toggle_magnetic_line_snap")
                        )
                    }
                    item {
                        FilterChip(
                            selected = isInstant3DConversionEnabled,
                            onClick = { isInstant3DConversionEnabled = !isInstant3DConversionEnabled },
                            label = { Text("تحويل 3D بمجرد الرسم ⚡", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.AccentDark.copy(alpha = 0.3f),
                                selectedLabelColor = AppColors.Accent
                            ),
                            modifier = Modifier.testTag("toggle_instant_3d_conversion")
                        )
                    }
                    item {
                        FilterChip(
                            selected = showLive3DSplitPreview,
                            onClick = { showLive3DSplitPreview = !showLive3DSplitPreview },
                            label = { Text("معاينة 3D حية أثناء الرسم", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.PurpleBright.copy(alpha = 0.28f),
                                selectedLabelColor = AppColors.PurpleFaint
                            ),
                            modifier = Modifier.testTag("toggle_live_3d_split_preview")
                        )
                    }
                    item {
                        FilterChip(
                            selected = isFreehandMultiCornerEnabled,
                            onClick = { isFreehandMultiCornerEnabled = !isFreehandMultiCornerEnabled },
                            label = { Text("رسم حر متعدد الزوايا (L/U)", fontSize = 11.sp) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = autoPopulateKitchenUnits,
                            onClick = {
                                autoPopulateKitchenUnits = !autoPopulateKitchenUnits
                            },
                            label = { Text("فرش خزائن تلقائي", fontSize = 11.sp) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Row 2: Stroke Type Selector + Camera / Gallery / Quick Room Shapes / Undo / Clear
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(StrokeType.values()) { type ->
                            FilterChip(
                                selected = activeStrokeType == type && !isCalibrating,
                                onClick = {
                                    activeStrokeType = type
                                    isCalibrating = false
                                },
                                label = { Text(type.title, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = when (type) {
                                        StrokeType.WALL -> AppColors.AccentDark
                                        StrokeType.BASE_CABINET -> AppColors.Success
                                        StrokeType.WALL_CABINET -> AppColors.PurpleBright
                                        StrokeType.ISLAND -> AppColors.Pink
                                        StrokeType.DOOR -> AppColors.Warning
                                        StrokeType.WINDOW -> AppColors.Accent
                                    },
                                    selectedLabelColor = Color.White,
                                    containerColor = AppColors.Surface,
                                    labelColor = AppColors.TextSecondary
                                )
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        // Camera Capture button for Sketch/Room background
                        FilledIconButton(
                            onClick = { launchCameraForSketch() },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = AppColors.Success),
                            modifier = Modifier.size(34.dp).testTag("camera_sketch_btn")
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = "تصوير بالكاميرا", modifier = Modifier.size(17.dp))
                        }

                        // Import blueprint background from gallery
                        FilledIconButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.size(34.dp).testTag("import_blueprint_btn")
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = "استيراد صورة مخطط", modifier = Modifier.size(17.dp))
                        }

                        // Calibration ruler toggle
                        FilledIconToggleButton(
                            checked = isCalibrating,
                            onCheckedChange = { isCalibrating = it },
                            modifier = Modifier.size(34.dp).testTag("toggle_calibration_btn")
                        ) {
                            Icon(Icons.Default.Straighten, contentDescription = "معايرة المقياس", modifier = Modifier.size(17.dp))
                        }

                        // Undo stroke
                        IconButton(
                            onClick = {
                                if (strokes.isNotEmpty()) {
                                    val updated = strokes.dropLast(1)
                                    strokes = updated
                                }
                            },
                            enabled = strokes.isNotEmpty(),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Undo, contentDescription = "تراجع", tint = if (strokes.isNotEmpty()) Color.White else Color.Gray)
                        }

                        // Clear
                        IconButton(
                            onClick = {
                                strokes = emptyList()
                                selectedStrokeId = null
                                calibrationMarker = null
                                backgroundBitmap = null
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "مسح", tint = AppColors.Error)
                        }
                    }
                }

                // Selected stroke exact numeric length editor (like Room Planner & الفن الدمشقي)
                val selectedStroke = strokes.find { it.id == selectedStrokeId }
                if (selectedStroke != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.Surface,
                        border = BorderStroke(1.dp, AppColors.Accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = "تعديل طول ${selectedStroke.type.shortTitle} المحدد (سم):",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = customLengthCmInput,
                                onValueChange = { customLengthCmInput = it },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(100.dp).height(46.dp),
                                textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, color = Color.White)
                            )
                            Button(
                                onClick = {
                                    val cm = customLengthCmInput.toFloatOrNull()
                                    if (cm != null && cm >= 20f) {
                                        val newMm = cm * 10f
                                        val updated = strokes.map {
                                            if (it.id == selectedStroke.id) it.copy(customLengthMmOverride = newMm) else it
                                        }
                                        strokes = updated
                                    }
                                    selectedStrokeId = null
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("تطبيق المقاس", fontSize = 11.sp)
                            }
                            TextButton(onClick = { selectedStrokeId = null }) {
                                Text("إغلاق", fontSize = 10.sp, color = AppColors.TextSecondary)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Main Area: Realistic 2D Sketch Blueprint Canvas + Live 3D Split Preview
                // v1.4 fix: the side-by-side Row squeezed both panes on portrait
                // phones (canvas ~200dp, preview ~150dp) — labels overlapped and
                // the preview was unusable (seen in the user's video). Portrait now
                // stacks vertically: full-width canvas + a 230dp preview below.
                val sketchCanvasPane: @Composable (Modifier) -> Unit = { paneModifier ->
                    // Left/Main: Realistic Architectural Blueprint Sketch Pad
                    Box(
                        modifier = paneModifier
                            .onGloballyPositioned { coords -> canvasSize = Offset(coords.size.width.toFloat(), coords.size.height.toFloat()) }
                            .background(Color(0xFF040D1A), RoundedCornerShape(14.dp))
                            .border(1.dp, Color(0xFF1E3A5F), RoundedCornerShape(14.dp))
                            .pointerInput(canvasSize) {
                                detectTapGestures { tapOffset ->
                                    // v1.12 (P1-15) — tap-to-edit now measures the distance to
                                    // the stroke itself (any point on any segment), not only to
                                    // its midpoint, so tapping near either end works.
                                    fun pointToSegmentDistance(p: Offset, a: Offset, b: Offset): Float {
                                        val abX = b.x - a.x
                                        val abY = b.y - a.y
                                        val lenSq = abX * abX + abY * abY
                                        if (lenSq <= 0f) return (p - a).getDistance()
                                        val t = (((p.x - a.x) * abX + (p.y - a.y) * abY) / lenSq).coerceIn(0f, 1f)
                                        return (p - Offset(a.x + abX * t, a.y + abY * t)).getDistance()
                                    }
                                    fun strokeDistance(p: Offset, st: DrawnStroke): Float {
                                        val pts = st.points
                                        if (pts.size < 2) return Float.MAX_VALUE
                                        var best = Float.MAX_VALUE
                                        for (i in 0 until pts.size - 1) {
                                            val d = pointToSegmentDistance(p, pts[i], pts[i + 1])
                                            if (d < best) best = d
                                        }
                                        return best
                                    }
                                    val hit = strokes.minByOrNull { st -> strokeDistance(tapOffset, st) }
                                    val hitDist = hit?.let { strokeDistance(tapOffset, it) } ?: Float.MAX_VALUE
                                    if (hit != null && hitDist <= 55f) {
                                        selectedStrokeId = hit.id
                                        val scale = calibrationMarker?.mmPerPixel ?: (4200f / max(300f, canvasSize.x * 0.68f))
                                        val mm = hit.customLengthMmOverride ?: (hit.lengthPx * scale)
                                        customLengthCmInput = (mm / 10f).roundToInt().toString()
                                    }
                                }
                            }
                            .pointerInput(
                                isCalibrating,
                                activeStrokeType,
                                isMagneticAutoSnapEnabled,
                                isFreehandMultiCornerEnabled
                            ) {
                                detectDragGestures(
                                    onDragStart = { startPos ->
                                        val initialPt = if (isMagneticAutoSnapEnabled && !isCalibrating) {
                                            SketchTo3DEngine.findNearestMagneticPoint(startPos, strokes)
                                                ?: strokes.lastOrNull()?.end?.takeIf { (it - startPos).getDistance() <= 95f }
                                                ?: startPos
                                        } else {
                                            startPos
                                        }
                                        currentStrokePoints = listOf(initialPt)
                                    },
                                    onDragEnd = {
                                        if (currentStrokePoints.size >= 2) {
                                            val s = currentStrokePoints.first()
                                            val rawEnd = currentStrokePoints.last()

                                            if (isCalibrating) {
                                                val snappedEnd = SketchTo3DEngine.snapToOrthogonal(s, rawEnd)
                                                calibrationMarker = CalibrationMarker(s, snappedEnd, calibrationKnownDistanceMm)
                                                isCalibrating = false
                                            } else if (isFreehandMultiCornerEnabled && currentStrokePoints.size >= 6) {
                                                val newSegments = SketchTo3DEngine.extractConnectedSegmentsFromFreehand(
                                                    rawPoints = currentStrokePoints,
                                                    strokeType = activeStrokeType,
                                                    existingStrokes = strokes,
                                                    snapRadiusPx = if (isMagneticAutoSnapEnabled) SketchTo3DEngine.DEFAULT_MAGNETIC_SNAP_RADIUS_PX else 8f,
                                                    autoStickToLastEndpoint = isMagneticAutoSnapEnabled
                                                )
                                                if (newSegments.isNotEmpty()) {
                                                    val updated = strokes + newSegments
                                                    strokes = updated
                                                }
                                            } else {
                                                val snapRes = if (isMagneticAutoSnapEnabled) {
                                                    SketchTo3DEngine.snapStrokeMagnetically(
                                                        rawStart = s,
                                                        rawEnd = rawEnd,
                                                        existingStrokes = strokes,
                                                        autoStickToLastEndpoint = true
                                                    )
                                                } else {
                                                    val ortho = SketchTo3DEngine.snapToOrthogonal(s, rawEnd)
                                                    com.example.core.sketch.SnappedStrokeResult(s, ortho, null, null)
                                                }
                                                if ((snapRes.end - snapRes.start).getDistance() >= 15f) {
                                                    val updated = strokes + DrawnStroke(
                                                        points = listOf(snapRes.start, snapRes.end),
                                                        type = activeStrokeType,
                                                        snappedToStartVertex = snapRes.snappedStartTarget != null,
                                                        snappedToEndVertex = snapRes.snappedEndTarget != null
                                                    )
                                                    strokes = updated
                                                }
                                            }
                                        }
                                        currentStrokePoints = emptyList()
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        currentStrokePoints = currentStrokePoints + change.position
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val scale = calibrationMarker?.mmPerPixel ?: (4200f / max(300f, size.width * 0.68f))

                            // 1. Background Blueprint / Camera Photo if present
                            backgroundBitmap?.let { bmp ->
                                drawImage(
                                    image = bmp.asImageBitmap(),
                                    dstOffset = IntOffset.Zero,
                                    dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
                                    alpha = 0.52f
                                )
                            }

                            // 2. Realistic Architectural Millimeter / Centimeter Blueprint Grid
                            val minorStep = 20f
                            val majorStep = 100f
                            var gx = 0f
                            while (gx < size.width) {
                                drawLine(AppColors.Accent.copy(alpha = 0.07f), Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 0.8f)
                                gx += minorStep
                            }
                            var gy = 0f
                            while (gy < size.height) {
                                drawLine(AppColors.Accent.copy(alpha = 0.07f), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 0.8f)
                                gy += minorStep
                            }
                            gx = 0f
                            while (gx < size.width) {
                                drawLine(AppColors.Accent.copy(alpha = 0.16f), Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1.4f)
                                gx += majorStep
                            }
                            gy = 0f
                            while (gy < size.height) {
                                drawLine(AppColors.Accent.copy(alpha = 0.16f), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.4f)
                                gy += majorStep
                            }

                            val dimPaint = Paint().apply {
                                color = android.graphics.Color.WHITE
                                textSize = 24f
                                isFakeBoldText = true
                                isAntiAlias = true
                                textAlign = android.graphics.Paint.Align.CENTER
                            }
                            val subPaint = Paint().apply {
                                color = android.graphics.Color.parseColor("#34D399")
                                textSize = 20f
                                isFakeBoldText = true
                                isAntiAlias = true
                                textAlign = android.graphics.Paint.Align.CENTER
                            }

                            // 3. Draw Completed Architectural Strokes (Double-line walls with hatching, cabinets with depth, live dimensions)
                            strokes.forEachIndexed { strokeIndex, stroke ->
                                val s = stroke.start
                                val e = stroke.end
                                if (s != null && e != null) {
                                    val isSelected = stroke.id == selectedStrokeId
                                    val strokeColor = when (stroke.type) {
                                        StrokeType.WALL -> if (isSelected) AppColors.Accent else AppColors.AccentDark
                                        StrokeType.BASE_CABINET -> AppColors.Success
                                        StrokeType.WALL_CABINET -> AppColors.PurpleBright
                                        StrokeType.ISLAND -> AppColors.Pink
                                        StrokeType.DOOR -> AppColors.Warning
                                        StrokeType.WINDOW -> AppColors.Accent
                                    }

                                    val dx = e.x - s.x
                                    val dy = e.y - s.y
                                    val len = hypot(dx, dy).coerceAtLeast(1f)
                                    val nx = -dy / len
                                    val ny = dx / len

                                    if (stroke.type == StrokeType.WALL) {
                                        // Realistic Double-Line Architectural Wall with thickness & core fill
                                        val halfThick = 8f
                                        val p1 = Offset(s.x + nx * halfThick, s.y + ny * halfThick)
                                        val p2 = Offset(e.x + nx * halfThick, e.y + ny * halfThick)
                                        val p3 = Offset(e.x - nx * halfThick, e.y - ny * halfThick)
                                        val p4 = Offset(s.x - nx * halfThick, s.y - ny * halfThick)
                                        val wallPoly = Path().apply {
                                            moveTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); lineTo(p4.x, p4.y); close()
                                        }
                                        drawPath(wallPoly, color = strokeColor.copy(alpha = 0.38f))
                                        drawPath(wallPoly, color = strokeColor, style = Stroke(width = 2.6f))
                                    } else if (stroke.type == StrokeType.BASE_CABINET || stroke.type == StrokeType.WALL_CABINET || stroke.type == StrokeType.ISLAND) {
                                        // Realistic Cabinet Footprint Box on Sketch
                                        val cabDepthPx = when (stroke.type) {
                                            StrokeType.WALL_CABINET -> 22f
                                            StrokeType.ISLAND -> 44f
                                            else -> 34f
                                        }
                                        val p1 = s
                                        val p2 = e
                                        val p3 = Offset(e.x + nx * cabDepthPx, e.y + ny * cabDepthPx)
                                        val p4 = Offset(s.x + nx * cabDepthPx, s.y + ny * cabDepthPx)
                                        val cabPoly = Path().apply {
                                            moveTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); lineTo(p4.x, p4.y); close()
                                        }
                                        drawPath(cabPoly, color = strokeColor.copy(alpha = 0.30f))
                                        drawPath(cabPoly, color = strokeColor, style = Stroke(width = 2.4f))
                                    } else {
                                        drawLine(strokeColor, s, e, strokeWidth = 6f)
                                    }

                                    // Magnetic Joint Snap Rings at vertices
                                    drawCircle(
                                        color = if (stroke.snappedToStartVertex) AppColors.Success else strokeColor,
                                        radius = 7f,
                                        center = s
                                    )
                                    drawCircle(
                                        color = if (stroke.snappedToEndVertex) AppColors.Success else strokeColor,
                                        radius = 7f,
                                        center = e
                                    )

                                    // Dimension label in cm on every drawn segment.
                                    // v1.4 fix: labels were drawn bare at a fixed offset, so
                                    // neighbouring labels overlapped each other and the
                                    // strokes (seen in the video). Each label now gets a
                                    // dark pill background and sits on the stroke normal,
                                    // alternating sides so adjacent labels never collide.
                                    val mid = Offset((s.x + e.x) * 0.5f, (s.y + e.y) * 0.5f)
                                    val lengthMm = stroke.customLengthMmOverride ?: (stroke.lengthPx * scale)
                                    val lengthCm = (lengthMm / 10f).roundToInt()
                                    val label = "${stroke.type.shortTitle}: $lengthCm سم"
                                    val labelSide = if (strokeIndex % 2 == 0) -1f else 1f
                                    val labelCx = mid.x + nx * 30f * labelSide
                                    val labelCy = mid.y + ny * 30f * labelSide
                                    val labelPaint = if (isSelected) subPaint else dimPaint
                                    val labelW = labelPaint.measureText(label)
                                    val labelRect = android.graphics.RectF(
                                        labelCx - labelW / 2f - 10f, labelCy - 22f,
                                        labelCx + labelW / 2f + 10f, labelCy + 8f
                                    )
                                    val labelBg = Paint().apply {
                                        color = android.graphics.Color.argb(215, 15, 23, 42)
                                        style = android.graphics.Paint.Style.FILL
                                        isAntiAlias = true
                                    }
                                    val labelBorder = Paint().apply {
                                        color = if (isSelected) android.graphics.Color.argb(255, 52, 211, 153)
                                        else android.graphics.Color.argb(200, 56, 189, 248)
                                        style = android.graphics.Paint.Style.STROKE
                                        strokeWidth = 2f
                                        isAntiAlias = true
                                    }
                                    drawContext.canvas.nativeCanvas.drawRoundRect(labelRect, 9f, 9f, labelBg)
                                    drawContext.canvas.nativeCanvas.drawRoundRect(labelRect, 9f, 9f, labelBorder)
                                    drawContext.canvas.nativeCanvas.drawText(label, labelCx, labelCy, labelPaint)
                                }
                            }

                            // 4. Draw Active Freehand / Magnetic Drag Stroke Preview with Live Dimension & Snap Rings
                            if (currentStrokePoints.size >= 2) {
                                val s = currentStrokePoints.first()
                                val cur = currentStrokePoints.last()

                                // Also show raw freehand trace faintly
                                val freehandPath = Path().apply {
                                    moveTo(s.x, s.y)
                                    currentStrokePoints.drop(1).forEach { pt -> lineTo(pt.x, pt.y) }
                                }
                                drawPath(
                                    path = freehandPath,
                                    color = Color.White.copy(alpha = 0.25f),
                                    style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                                )

                                val snapRes = if (isMagneticAutoSnapEnabled && !isCalibrating) {
                                    SketchTo3DEngine.snapStrokeMagnetically(
                                        rawStart = s,
                                        rawEnd = cur,
                                        existingStrokes = strokes,
                                        autoStickToLastEndpoint = true
                                    )
                                } else {
                                    val ortho = SketchTo3DEngine.snapToOrthogonal(s, cur)
                                    com.example.core.sketch.SnappedStrokeResult(s, ortho, null, null)
                                }

                                val previewColor = if (isCalibrating) AppColors.Success else AppColors.Accent
                                drawLine(previewColor, snapRes.start, snapRes.end, strokeWidth = 6f)

                                // Draw magnetic snap target rings when glued to existing vertices!
                                snapRes.snappedStartTarget?.let { target ->
                                    drawCircle(AppColors.Success, radius = 14f, center = target, style = Stroke(width = 3f))
                                }
                                snapRes.snappedEndTarget?.let { target ->
                                    drawCircle(AppColors.Success, radius = 16f, center = target, style = Stroke(width = 3.5f))
                                }

                                // Draw alignment guide lines if aligned with parallel wall
                                snapRes.alignedAxisCoordX?.let { ax ->
                                    drawLine(
                                        color = AppColors.Success.copy(alpha = 0.7f),
                                        start = Offset(ax, 0f),
                                        end = Offset(ax, size.height),
                                        strokeWidth = 1.5f,
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                                    )
                                }
                                snapRes.alignedAxisCoordY?.let { ay ->
                                    drawLine(
                                        color = AppColors.Success.copy(alpha = 0.7f),
                                        start = Offset(0f, ay),
                                        end = Offset(size.width, ay),
                                        strokeWidth = 1.5f,
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                                    )
                                }

                                val liveDistMm = (snapRes.end - snapRes.start).getDistance() * scale
                                val liveCm = (liveDistMm / 10f).roundToInt()
                                val mid = Offset((snapRes.start.x + snapRes.end.x) * 0.5f, (snapRes.start.y + snapRes.end.y) * 0.5f)
                                // v1.4: same pill treatment as the segment labels.
                                val liveLabel = "📏 $liveCm سم (${snapRes.angleDegrees.roundToInt()}°)" +
                                    if (snapRes.snappedEndTarget != null) " [التصاق مغناطيسي ✓]" else ""
                                val liveW = subPaint.measureText(liveLabel)
                                val liveRect = android.graphics.RectF(
                                    mid.x - liveW / 2f - 10f, mid.y - 42f,
                                    mid.x + liveW / 2f + 10f, mid.y - 12f
                                )
                                drawContext.canvas.nativeCanvas.drawRoundRect(liveRect, 9f, 9f, Paint().apply {
                                    color = android.graphics.Color.argb(215, 15, 23, 42)
                                    style = android.graphics.Paint.Style.FILL
                                    isAntiAlias = true
                                })
                                drawContext.canvas.nativeCanvas.drawText(liveLabel, mid.x, mid.y - 20f, subPaint)
                            }

                            // 5. Calibration Marker
                            calibrationMarker?.let { cal ->
                                drawLine(AppColors.Success, cal.startPx, cal.endPx, strokeWidth = 3f)
                                drawCircle(AppColors.Success, radius = 6f, center = cal.startPx)
                                drawCircle(AppColors.Success, radius = 6f, center = cal.endPx)
                            }
                        }

                        // Quick Preset Sketch Shapes Overlay at Bottom-Start of Sketch Canvas
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .background(AppColors.Background.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                                .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("قوالب رسم فورية:", color = AppColors.TextSecondary, fontSize = 10.sp)
                            AssistChip(
                                onClick = {
                                    val w = max(400f, canvasSize.x)
                                    val h = max(350f, canvasSize.y)
                                    val p1 = Offset(w * 0.18f, h * 0.22f)
                                    val p2 = Offset(w * 0.82f, h * 0.22f)
                                    val p3 = Offset(w * 0.82f, h * 0.78f)
                                    val p4 = Offset(w * 0.18f, h * 0.78f)
                                    val presetStrokes = listOf(
                                        DrawnStroke(points = listOf(p1, p2), type = StrokeType.WALL, snappedToStartVertex = true, snappedToEndVertex = true),
                                        DrawnStroke(points = listOf(p2, p3), type = StrokeType.WALL, snappedToStartVertex = true, snappedToEndVertex = true),
                                        DrawnStroke(points = listOf(p3, p4), type = StrokeType.WALL, snappedToStartVertex = true, snappedToEndVertex = true),
                                        DrawnStroke(points = listOf(p4, p1), type = StrokeType.WALL, snappedToStartVertex = true, snappedToEndVertex = true),
                                        DrawnStroke(points = listOf(Offset(w * 0.24f, h * 0.25f), Offset(w * 0.76f, h * 0.25f)), type = StrokeType.BASE_CABINET),
                                        DrawnStroke(points = listOf(Offset(w * 0.24f, h * 0.23f), Offset(w * 0.76f, h * 0.23f)), type = StrokeType.WALL_CABINET)
                                    )
                                    strokes = presetStrokes
                                },
                                label = { Text("غرفة كاملة + مطبخ 3D", fontSize = 10.sp, color = AppColors.Accent) }
                            )
                            AssistChip(
                                onClick = {
                                    val w = max(400f, canvasSize.x)
                                    val h = max(350f, canvasSize.y)
                                    val p1 = Offset(w * 0.18f, h * 0.75f)
                                    val p2 = Offset(w * 0.18f, h * 0.22f)
                                    val p3 = Offset(w * 0.82f, h * 0.22f)
                                    val presetStrokes = listOf(
                                        DrawnStroke(points = listOf(p1, p2), type = StrokeType.WALL, snappedToStartVertex = true, snappedToEndVertex = true),
                                        DrawnStroke(points = listOf(p2, p3), type = StrokeType.WALL, snappedToStartVertex = true, snappedToEndVertex = true),
                                        DrawnStroke(points = listOf(Offset(w * 0.22f, h * 0.25f), Offset(w * 0.78f, h * 0.25f)), type = StrokeType.BASE_CABINET),
                                        DrawnStroke(points = listOf(Offset(w * 0.21f, h * 0.28f), Offset(w * 0.21f, h * 0.70f)), type = StrokeType.BASE_CABINET)
                                    )
                                    strokes = presetStrokes
                                },
                                label = { Text("سكتش مطبخ L-Shape", fontSize = 10.sp, color = AppColors.SuccessLight) }
                            )
                        }
                    }

                }
                val sketchPreviewPane: @Composable (Modifier) -> Unit = { paneModifier ->
                    // Right Pane: Live 3D Isometric Room & Cabinets Preview (updates in real time as user draws!)
                    if (showLive3DSplitPreview) {
                        Surface(
                            modifier = paneModifier,
                            shape = RoundedCornerShape(14.dp),
                            color = AppColors.BackgroundDeepest,
                            border = BorderStroke(1.dp, AppColors.AccentDark)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "المجسم الثلاثي الأبعاد الفوري (3D Live)",
                                        color = AppColors.Accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = "${(liveConversionResult.room.widthMm / 10f).toInt()}×${(liveConversionResult.room.depthMm / 10f).toInt()} سم",
                                        color = AppColors.SuccessLight,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .background(Color(0xFF091326), RoundedCornerShape(10.dp))
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val rm = liveConversionResult.room
                                        val elems = liveConversionResult.generatedElements
                                        val cW = size.width
                                        val cH = size.height

                                        val maxDim = max(rm.widthMm, max(rm.depthMm, rm.heightMm)).coerceAtLeast(1000f)
                                        val isoScale = (min(cW, cH) * 0.46f) / maxDim
                                        val origin = Offset(cW * 0.5f, cH * 0.72f)
                                        val cosA = cos(Math.toRadians(30.0)).toFloat()
                                        val sinA = sin(Math.toRadians(30.0)).toFloat()

                                        fun toIso(v: Vector3): Offset {
                                            val cx = v.x - rm.widthMm * 0.5f
                                            val cz = v.z - rm.depthMm * 0.5f
                                            val sx = origin.x + (cx - cz) * cosA * isoScale
                                            val sy = origin.y - v.y * isoScale + (cx + cz) * sinA * isoScale
                                            return Offset(sx, sy)
                                        }

                                        // Draw 3D Floor slab
                                        val f0 = toIso(Vector3(0f, 0f, 0f))
                                        val f1 = toIso(Vector3(rm.widthMm, 0f, 0f))
                                        val f2 = toIso(Vector3(rm.widthMm, 0f, rm.depthMm))
                                        val f3 = toIso(Vector3(0f, 0f, rm.depthMm))
                                        val floorPath = Path().apply {
                                            moveTo(f0.x, f0.y); lineTo(f1.x, f1.y); lineTo(f2.x, f2.y); lineTo(f3.x, f3.y); close()
                                        }
                                        drawPath(floorPath, color = AppColors.Surface)
                                        drawPath(floorPath, color = AppColors.Accent, style = Stroke(width = 2f))

                                        // Draw 3D Extruded Walls
                                        val h = rm.heightMm
                                        rm.walls.filter { it.isEnabled }.forEach { w ->
                                            val (b0, b1) = when (w.side) {
                                                com.example.domain.model.WallSide.NORTH -> Pair(Vector3(0f, 0f, 0f), Vector3(rm.widthMm, 0f, 0f))
                                                com.example.domain.model.WallSide.SOUTH -> Pair(Vector3(0f, 0f, rm.depthMm), Vector3(rm.widthMm, 0f, rm.depthMm))
                                                com.example.domain.model.WallSide.WEST -> Pair(Vector3(0f, 0f, 0f), Vector3(0f, 0f, rm.depthMm))
                                                com.example.domain.model.WallSide.EAST -> Pair(Vector3(rm.widthMm, 0f, 0f), Vector3(rm.widthMm, 0f, rm.depthMm))
                                            }
                                            val p0 = toIso(b0)
                                            val p1 = toIso(b1)
                                            val p2 = toIso(b1.copy(y = h))
                                            val p3 = toIso(b0.copy(y = h))
                                            val wPath = Path().apply {
                                                moveTo(p0.x, p0.y); lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); close()
                                            }
                                            drawPath(wPath, color = AppColors.AccentDark.copy(alpha = 0.28f))
                                            drawPath(wPath, color = AppColors.Accent, style = Stroke(width = 2f))
                                        }

                                        // Draw 3D Cabinets generated from sketch
                                        elems.forEach { el ->
                                            val hx = el.dimensions.x * 0.5f
                                            val hy = el.dimensions.y
                                            val hz = el.dimensions.z * 0.5f
                                            val c = el.position
                                            val top0 = toIso(Vector3(c.x - hx, c.y + hy, c.z - hz))
                                            val top1 = toIso(Vector3(c.x + hx, c.y + hy, c.z - hz))
                                            val top2 = toIso(Vector3(c.x + hx, c.y + hy, c.z + hz))
                                            val top3 = toIso(Vector3(c.x - hx, c.y + hy, c.z + hz))
                                            val bot2 = toIso(Vector3(c.x + hx, c.y, c.z + hz))
                                            val bot3 = toIso(Vector3(c.x - hx, c.y, c.z + hz))

                                            val frontFace = Path().apply {
                                                moveTo(bot3.x, bot3.y); lineTo(bot2.x, bot2.y); lineTo(top2.x, top2.y); lineTo(top3.x, top3.y); close()
                                            }
                                            val topFace = Path().apply {
                                                moveTo(top0.x, top0.y); lineTo(top1.x, top1.y); lineTo(top2.x, top2.y); lineTo(top3.x, top3.y); close()
                                            }
                                            val col = Color(el.material.colorHex)
                                            drawPath(frontFace, color = col.copy(alpha = 0.90f))
                                            drawPath(topFace, color = col)
                                            drawPath(frontFace, color = Color.White.copy(alpha = 0.5f), style = Stroke(width = 1.4f))
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "الجدران المرسومة: ${liveConversionResult.wallSegmentsCount} | الوحدات 3D: ${liveConversionResult.generatedElements.size}" +
                                            if (liveConversionResult.isClosedLoop) " | [مخطط مغلق محكم ✓]" else "",
                                    color = AppColors.TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
                // Portrait stacks vertically, landscape keeps the side-by-side split.
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (maxWidth < maxHeight) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            sketchCanvasPane(Modifier.weight(1f).fillMaxWidth())
                            // v1.14 — the preview pane used to take a fixed
                            // 180dp even when its toggle was OFF (it rendered
                            // nothing, but the space was still reserved), so
                            // the sketch board stayed small. Only place it
                            // when the live preview is actually on, and the
                            // canvas takes the whole main area otherwise.
                            // v1.19 — 150dp is enough for the preview strip,
                            // giving the canvas 30dp more when it is on.
                            if (showLive3DSplitPreview) {
                                sketchPreviewPane(Modifier.fillMaxWidth().height(150.dp))
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            sketchCanvasPane(Modifier.weight(if (showLive3DSplitPreview) 1.35f else 1f).fillMaxHeight())
                            if (showLive3DSplitPreview) {
                                sketchPreviewPane(Modifier.weight(0.95f).fillMaxHeight())
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Bottom Convert & Apply to 3D Studio Action
                Button(
                    onClick = {
                        val res = SketchTo3DEngine.convertStrokesToScene(
                            strokes = strokes,
                            calibration = calibrationMarker,
                            canvasWidthPx = max(300f, canvasSize.x),
                            canvasHeightPx = max(300f, canvasSize.y),
                            ceilingHeightMm = 2700f,
                            autoPopulateCabinetsOnWalls = autoPopulateKitchenUnits
                        )
                        if (onApplyGeneratedScene != null) {
                            onApplyGeneratedScene(res.room, res.generatedElements)
                        } else {
                            onApplyGeneratedRoom(res.room)
                        }
                        dismissSketch()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("convert_sketch_to_3d_btn")
                ) {
                    Icon(Icons.Default.ViewInAr, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "اعتماد السكتش والانتقال للتصميم الثلاثي الأبعاد (${(liveConversionResult.room.widthMm / 10f).toInt()}×${(liveConversionResult.room.depthMm / 10f).toInt()} سم)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                // Phase C Slice 2 — discard confirm: only shown when there are
                // unapplied strokes (see sketchNeedsDiscardConfirm). "Keep" just
                // closes this confirm and the dialog; the drawing stays in the
                // ViewModel and is re-shown on reopen.
                if (showDiscardSketchConfirm) {
                    AlertDialog(
                        onDismissRequest = { showDiscardSketchConfirm = false },
                        title = { Text("تجاهل الرسم؟", fontWeight = FontWeight.Bold) },
                        text = { Text("لديك رسم غير مطبق سيتم تجاهله. يمكنك الاحتفاظ به والعودة إليه لاحقاً.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showDiscardSketchConfirm = false
                                discardSketchAndClose()
                            }) {
                                Text("تجاهل الرسم", color = AppColors.Error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDiscardSketchConfirm = false }) {
                                Text("الاحتفاظ بالرسم")
                            }
                        }
                    )
                }
            }
        }
    }
}

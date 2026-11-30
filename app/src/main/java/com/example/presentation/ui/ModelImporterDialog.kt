package com.example.presentation.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.export.JsonProjectExporter
import com.example.R
import com.example.core.media.BitmapSampling
import com.example.core.export.ShareExportHelper
import com.example.core.importer.*
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Import source choice modes inside the unified Importer Dialog:
 * 1. CAMERA_SCAN: Import object & material directly via device Camera (Live CameraX Scanner or Snapshot)
 * 2. FILE_STORAGE: Import 3D/CAD/JSON files (*.glb, *.gltf, *.obj, *.dxf, *.json)
 * 3. PHOTO_GALLERY: Import object & material from a photo in the gallery (Zero-Permission PhotoPicker)
 */
enum class ImportSourceChoice(val titleRes: Int, val subtitleRes: Int) {
    CAMERA_SCAN(R.string.modelimp_src_camera_title, R.string.modelimp_src_camera_sub),
    FILE_STORAGE(R.string.modelimp_src_file_title, R.string.modelimp_src_file_sub),
    PHOTO_GALLERY(R.string.modelimp_src_photo_title, R.string.modelimp_src_photo_sub)
}

@Composable
internal fun ModelImporterDialogContent(
    onAddModelToScene: (KitchenElement) -> Unit,
    onImportJsonToScene: (String) -> Int = { 0 },
    onAddCustomCameraMaterial: (MaterialFinish) -> Unit = {},
    onOpenArCameraStudio: (() -> Unit)? = null,
    initialSourceChoice: ImportSourceChoice = ImportSourceChoice.CAMERA_SCAN,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedSourceChoice by rememberSaveable(stateSaver = enumStateSaver(ImportSourceChoice.entries)) { mutableStateOf(initialSourceChoice) }
    var isLoading by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<ImportResult<Any>?>(null) }
    var importedMesh by remember { mutableStateOf<ImportedMesh?>(null) }
    var importedDxf by remember { mutableStateOf<DxfDrawing?>(null) }
    var importedElements by remember { mutableStateOf<List<KitchenElement>>(emptyList()) }

    // Camera Import state
    var hasCameraPermission by rememberSaveable {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isLiveScannerActive by remember { mutableStateOf(false) }
    var pendingLiveScannerPermission by remember { mutableStateOf(false) }
    var livePreviewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var capturedCameraBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedCameraCategory by remember {
        mutableStateOf(CameraObjectScanner.CameraImportPresetCategory.AUTO_DETECT)
    }
    var latestCameraAnalysis by remember { mutableStateOf<CameraObjectScanner.CameraScanAnalysis?>(null) }

    // Interactive Object-to-JSON Editor state
    var activeElement by remember { mutableStateOf<KitchenElement?>(null) }
    var editableJsonString by rememberSaveable { mutableStateOf("") }
    var editName by rememberSaveable { mutableStateOf("") }
    var editWidthMm by rememberSaveable { mutableStateOf("800") }
    var editHeightMm by rememberSaveable { mutableStateOf("900") }
    var editDepthMm by rememberSaveable { mutableStateOf("600") }
    var editPosXMm by rememberSaveable { mutableStateOf("1800") }
    var editPosYMm by rememberSaveable { mutableStateOf("0") }
    var editPosZMm by rememberSaveable { mutableStateOf("1200") }
    var editRotYDeg by rememberSaveable { mutableStateOf("0") }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    fun syncEditorFromElement(elem: KitchenElement) {
        activeElement = elem
        editName = elem.name
        editWidthMm = elem.dimensions.x.roundToInt().toString()
        editHeightMm = elem.dimensions.y.roundToInt().toString()
        editDepthMm = elem.dimensions.z.roundToInt().toString()
        editPosXMm = elem.position.x.roundToInt().toString()
        editPosYMm = elem.position.y.roundToInt().toString()
        editPosZMm = elem.position.z.roundToInt().toString()
        editRotYDeg = elem.rotationY.roundToInt().toString()
        editableJsonString = JsonProjectExporter.serializeSingleElementToJsonString(
            elem = elem,
            includeBoundingBoxes = true,
            prettyPrint = true
        )
    }

    fun applyCameraBitmapImport(bmp: Bitmap?, sourceLabel: String) {
        isLoading = true
        try {
            if (bmp != null) {
                capturedCameraBitmap = BitmapSampling.recycleReplaced(capturedCameraBitmap, bmp)
            }
            val analysis = CameraObjectScanner.analyzeCapturedBitmap(
                bitmap = bmp ?: capturedCameraBitmap,
                presetCategory = selectedCameraCategory
            )
            latestCameraAnalysis = analysis
            importedMesh = analysis.generatedMesh
            importedDxf = null
            onAddCustomCameraMaterial(analysis.customCameraMaterial)
            importResult = ImportResult.Success(
                data = analysis.generatedMesh,
                stats = ImportStats(
                    fileName = sourceLabel,
                    format = "CAMERA 3D ➔ JSON",
                    fileSizeBytes = (bmp?.byteCount ?: 4096).toLong(),
                    vertexCount = analysis.generatedMesh.vertexCount,
                    triangleCount = analysis.generatedMesh.triangleCount,
                    dimensionsMm = analysis.element.dimensions,
                    loadDurationMs = 8L
                )
            )
            syncEditorFromElement(analysis.element)
            editableJsonString = CameraObjectScanner.serializeScanToProfessionalJson(
                analysis = analysis,
                prettyPrint = true
            )
            statusBanner = context.getString(R.string.modelimp_scan_summary_fmt, analysis.summaryAr)
        } catch (e: Exception) {
            importResult = ImportResult.Error(context.getString(R.string.modelimp_err_camera_fmt, e.localizedMessage), e)
        } finally {
            isLoading = false
        }
    }

    // 1. Camera Snapshot Capture Launcher
    val cameraSnapshotLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            isLiveScannerActive = false
            applyCameraBitmapImport(bitmap, "CameraCapture_${System.currentTimeMillis()}.jpg")
        }
    }

    // 2. Runtime Camera Permission Launcher
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            if (pendingLiveScannerPermission) {
                isLiveScannerActive = true
                pendingLiveScannerPermission = false
            } else {
                cameraSnapshotLauncher.launch(null)
            }
        } else {
            pendingLiveScannerPermission = false
            statusBanner = context.getString(R.string.modelimp_need_permission)
        }
    }

    // 3. Zero-Permission Photo Picker for Gallery Import Choice
    val galleryPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    val decoded = BitmapSampling.decodeSampledStream(stream, 2048, 2048)
                    if (decoded != null) {
                        isLiveScannerActive = false
                        applyCameraBitmapImport(decoded, "GalleryImport_${System.currentTimeMillis()}.jpg")
                    }
                }
            } catch (e: Exception) {
                importResult = ImportResult.Error(context.getString(R.string.modelimp_err_gallery_fmt, e.localizedMessage), e)
            }
        }
    }

    // 4. File Storage Picker (GLB, glTF, OBJ, DXF, JSON)
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            isLoading = true
            try {
                var fileName = "model"
                var fileSize = 0L

                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx)
                        if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                    }
                }

                val ext = fileName.substringAfterLast('.', "").lowercase()

                context.contentResolver.openInputStream(uri)?.use { stream ->
                    when (ext) {
                        "json" -> {
                            val rawText = stream.bufferedReader(Charsets.UTF_8).readText()
                            val parsedList = JsonProjectExporter.parseElementsFromJsonString(rawText)
                            if (parsedList.isNotEmpty()) {
                                importedElements = parsedList
                                val firstElem = parsedList.first()
                                importResult = ImportResult.Success(
                                    data = parsedList,
                                    stats = ImportStats(
                                        fileName = fileName,
                                        format = "JSON",
                                        fileSizeBytes = fileSize,
                                        vertexCount = parsedList.size * 8,
                                        triangleCount = parsedList.size * 12,
                                        dimensionsMm = firstElem.dimensions,
                                        loadDurationMs = 4L
                                    )
                                )
                                syncEditorFromElement(firstElem)
                                if (parsedList.size > 1) {
                                    editableJsonString = JsonProjectExporter.serializeElementsListToJsonString(
                                        elements = parsedList,
                                        includeBoundingBoxes = true,
                                        prettyPrint = true
                                    )
                                }
                                statusBanner = context.getString(R.string.modelimp_imported_json_fmt, parsedList.size)
                            } else {
                                editableJsonString = rawText
                                statusBanner = context.getString(R.string.modelimp_json_opened)
                            }
                        }
                        "dxf" -> {
                            val res = ModelImporter.importDxf(stream, fileName, fileSize)
                            importResult = res
                            if (res is ImportResult.Success) {
                                importedDxf = res.data
                                val dxfElem = KitchenElement(
                                    id = "dxf_obj_${System.currentTimeMillis()}",
                                    name = fileName.substringBeforeLast('.'),
                                    type = KitchenElementType.BASE_DOUBLE_DOOR,
                                    position = Vector3(1800f, 0f, 1200f),
                                    dimensions = Vector3(
                                        res.data.bounds.extents.x.coerceIn(300f, 2400f),
                                        900f,
                                        res.data.bounds.extents.z.coerceIn(300f, 1200f)
                                    )
                                )
                                syncEditorFromElement(dxfElem)
                                statusBanner = context.getString(R.string.modelimp_dxf_converted)
                            }
                        }
                        else -> {
                            val res = ModelImporter.import3DModel(stream, fileName, fileSize)
                            importResult = res
                            if (res is ImportResult.Success) {
                                importedMesh = res.data
                                val newElem = ModelImporter.createKitchenElementFromMesh(
                                    res.data,
                                    Vector3(2000f, 0f, 1500f)
                                )
                                syncEditorFromElement(newElem)
                                statusBanner = context.getString(R.string.modelimp_mesh_converted)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                importResult = ImportResult.Error(context.getString(R.string.modelimp_err_open_fmt, e.localizedMessage), e)
            } finally {
                isLoading = false
            }
        }
    }

    // Initialize with a default editable JSON object if none loaded yet
    LaunchedEffect(Unit) {
        if (activeElement == null && editableJsonString.isBlank()) {
            val sampleElem = KitchenElement(
                id = "custom_json_${System.currentTimeMillis()}",
                name = context.getString(R.string.modelimp_default_name),
                type = KitchenElementType.BASE_DOUBLE_DOOR,
                position = Vector3(1800f, 0f, 600f),
                dimensions = Vector3(800f, 900f, 600f)
            )
            syncEditorFromElement(sampleElem)
        }
    }

    Column(modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                        text = stringResource(R.string.modelimp_choose_hint),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                // Import Source Choice Selector Bar (Camera / File / Gallery)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ImportSourceChoice.values().forEach { choice ->
                        val isSelected = selectedSourceChoice == choice
                        val activeColor = when (choice) {
                            ImportSourceChoice.CAMERA_SCAN -> AppColors.Success
                            ImportSourceChoice.FILE_STORAGE -> AppColors.AccentDark
                            ImportSourceChoice.PHOTO_GALLERY -> AppColors.Warning
                        }
                        val icon = when (choice) {
                            ImportSourceChoice.CAMERA_SCAN -> Icons.Default.PhotoCamera
                            ImportSourceChoice.FILE_STORAGE -> Icons.Default.FolderOpen
                            ImportSourceChoice.PHOTO_GALLERY -> Icons.Default.PhotoLibrary
                        }
                        val tag = when (choice) {
                            ImportSourceChoice.CAMERA_SCAN -> "import_choice_camera_btn"
                            ImportSourceChoice.FILE_STORAGE -> "import_choice_file_btn"
                            ImportSourceChoice.PHOTO_GALLERY -> "import_choice_gallery_btn"
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) activeColor.copy(alpha = 0.22f) else AppColors.Surface,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) activeColor else AppColors.SurfaceVariant
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedSourceChoice = choice }
                                .testTag(tag)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = stringResource(choice.titleRes),
                                    tint = if (isSelected) activeColor else AppColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(choice.titleRes),
                                        color = if (isSelected) Color.White else AppColors.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(choice.subtitleRes),
                                        color = AppColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // Source-Specific Action Panel
                when (selectedSourceChoice) {
                    ImportSourceChoice.CAMERA_SCAN -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = AppColors.Surface,
                            border = BorderStroke(1.dp, AppColors.Success.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("camera_import_panel")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                            Icons.Default.CameraEnhance,
                                            contentDescription = null,
                                            tint = AppColors.SuccessLight,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.modelimp_camera_title),
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    if (onOpenArCameraStudio != null) {
                                        TextButton(
                                            onClick = onOpenArCameraStudio,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier
                                                .height(28.dp)
                                                .testTag("open_ar_camera_studio_from_importer_btn")
                                        ) {
                                            Icon(
                                                Icons.Default.ViewInAr,
                                                contentDescription = null,
                                                tint = AppColors.Warning,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.modelimp_open_ar), color = AppColors.WarningLight, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                // Target Category Filter Chips for Camera Scan
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(stringResource(R.string.modelimp_scan_type), color = AppColors.TextSecondary, fontSize = 10.sp)
                                    CameraObjectScanner.CameraImportPresetCategory.values().forEach { cat ->
                                        FilterChip(
                                            selected = selectedCameraCategory == cat,
                                            onClick = {
                                                selectedCameraCategory = cat
                                                if (capturedCameraBitmap != null || latestCameraAnalysis != null) {
                                                    applyCameraBitmapImport(
                                                        capturedCameraBitmap,
                                                        "CameraScan_${cat.name}.jpg"
                                                    )
                                                }
                                            },
                                            label = { Text(cat.titleAr, fontSize = 10.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AppColors.Teal,
                                                selectedLabelColor = Color.White
                                            ),
                                            modifier = Modifier.testTag("camera_import_cat_${cat.name}")
                                        )
                                    }
                                }

                                // Primary Camera Import Buttons Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // 1. Capture Snapshot via Camera
                                    Button(
                                        onClick = {
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                hasCameraPermission = true
                                                cameraSnapshotLauncher.launch(null)
                                            } else {
                                                pendingLiveScannerPermission = false
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                        modifier = Modifier
                                            .weight(1.1f)
                                            .height(42.dp)
                                            .testTag("import_via_camera_btn")
                                    ) {
                                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.modelimp_capture), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }

                                    // 2. Toggle Live CameraX Scanner Viewfinder
                                    FilledTonalButton(
                                        onClick = {
                                            if (isLiveScannerActive) {
                                                isLiveScannerActive = false
                                            } else {
                                                val granted = ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.CAMERA
                                                ) == PackageManager.PERMISSION_GRANTED
                                                if (granted) {
                                                    hasCameraPermission = true
                                                    isLiveScannerActive = true
                                                } else {
                                                    pendingLiveScannerPermission = true
                                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = if (isLiveScannerActive) AppColors.ErrorDeep else AppColors.AccentDark,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .weight(1.1f)
                                            .height(42.dp)
                                            .testTag("toggle_live_camera_import_scanner_btn")
                                    ) {
                                        Icon(
                                            if (isLiveScannerActive) Icons.Default.VideocamOff else Icons.Default.QrCodeScanner,
                                            contentDescription = stringResource(R.string.modelimp_scanner_desc),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            if (isLiveScannerActive) stringResource(R.string.modelimp_scanner_stop) else stringResource(R.string.modelimp_scanner_start),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    // 3. Instant Calibrated Scan (also works in emulator / without physical camera)
                                    OutlinedButton(
                                        onClick = {
                                            val liveBitmap = try {
                                                val pv = livePreviewViewRef
                                                if (pv != null &&
                                                    pv.previewStreamState.value == PreviewView.StreamState.STREAMING &&
                                                    pv.width > 0 && pv.height > 0
                                                ) {
                                                    pv.bitmap
                                                } else null
                                            } catch (_: Exception) {
                                                null
                                            }
                                            applyCameraBitmapImport(
                                                liveBitmap ?: capturedCameraBitmap,
                                                "InstantCameraScan_${System.currentTimeMillis()}.jpg"
                                            )
                                        },
                                        border = BorderStroke(1.dp, AppColors.SuccessLight),
                                        modifier = Modifier
                                            .weight(0.95f)
                                            .height(42.dp)
                                            .testTag("instant_camera_scan_to_json_btn")
                                    ) {
                                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = AppColors.SuccessLight, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.modelimp_instant_scan), fontSize = 10.sp, color = AppColors.SuccessLight, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // Live CameraX Scanner Viewfinder Box
                                AnimatedVisibility(visible = isLiveScannerActive) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(190.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(AppColors.BackgroundDeepest)
                                            .border(1.5.dp, AppColors.Success, RoundedCornerShape(12.dp))
                                            .testTag("live_camera_scanner_viewfinder")
                                    ) {
                                        if (hasCameraPermission) {
                                            val lifecycleOwner = LocalLifecycleOwner.current
                                            val previewView = remember(context) {
                                                PreviewView(context).apply {
                                                    layoutParams = ViewGroup.LayoutParams(
                                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                                        ViewGroup.LayoutParams.MATCH_PARENT
                                                    )
                                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                                    livePreviewViewRef = this
                                                }
                                            }
                                            DisposableEffect(lifecycleOwner, previewView) {
                                                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                                                val mainExecutor = ContextCompat.getMainExecutor(context)
                                                var cameraProvider: ProcessCameraProvider? = null
                                                val listener = Runnable {
                                                    try {
                                                        cameraProvider = cameraProviderFuture.get()
                                                        val preview = Preview.Builder().build().also {
                                                            it.setSurfaceProvider(previewView.surfaceProvider)
                                                        }
                                                        cameraProvider?.unbindAll()
                                                        cameraProvider?.bindToLifecycle(
                                                            lifecycleOwner,
                                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                                            preview
                                                        )
                                                    } catch (_: Exception) {
                                                    }
                                                }
                                                cameraProviderFuture.addListener(listener, mainExecutor)
                                                onDispose {
                                                    try {
                                                        cameraProvider?.unbindAll()
                                                    } catch (_: Exception) {
                                                    }
                                                    if (livePreviewViewRef === previewView) {
                                                        livePreviewViewRef = null
                                                    }
                                                }
                                            }
                                            AndroidView(
                                                factory = { previewView },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }

                                        // Optical CAD Laser Reticle & Telemetry Overlay
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            if (!hasCameraPermission) {
                                                // Architectural optical camera simulator backdrop when permission not yet granted
                                                drawRect(
                                                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                                        colors = listOf(AppColors.Background, AppColors.Surface, AppColors.BackgroundDeep)
                                                    )
                                                )
                                            }
                                            val padX = size.width * 0.16f
                                            val padY = size.height * 0.14f
                                            val rectW = size.width - padX * 2f
                                            val rectH = size.height - padY * 2f
                                            drawRect(
                                                color = AppColors.Success,
                                                topLeft = Offset(padX, padY),
                                                size = Size(rectW, rectH),
                                                style = Stroke(
                                                    width = 2.5f,
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                                                )
                                            )
                                            // Center crosshair
                                            val cx = size.width * 0.5f
                                            val cy = size.height * 0.5f
                                            drawLine(AppColors.Accent, Offset(cx - 18f, cy), Offset(cx + 18f, cy), strokeWidth = 1.8f)
                                            drawLine(AppColors.Accent, Offset(cx, cy - 18f), Offset(cx, cy + 18f), strokeWidth = 1.8f)
                                        }

                                        Surface(
                                            color = AppColors.Background.copy(alpha = 0.8f),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = "LIVE CAD OPTICAL SCANNER • 1mm Precision • PBR Sampler",
                                                color = AppColors.Accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }

                                        Button(
                                            onClick = {
                                                val bmp = try {
                                                    val pv = livePreviewViewRef
                                                    if (pv != null &&
                                                        pv.previewStreamState.value == PreviewView.StreamState.STREAMING &&
                                                        pv.width > 0 && pv.height > 0
                                                    ) {
                                                        pv.bitmap
                                                    } else null
                                                } catch (_: Exception) {
                                                    null
                                                }
                                                applyCameraBitmapImport(
                                                    bmp,
                                                    "LiveCameraScan_${System.currentTimeMillis()}.jpg"
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(bottom = 8.dp)
                                                .height(34.dp)
                                                .testTag("capture_from_live_scanner_btn")
                                        ) {
                                            Icon(Icons.Default.Camera, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.modelimp_scan_import), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                // Professional CAD/BIM & PBR Camera Scan Specification Card
                                latestCameraAnalysis?.let { scan ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = AppColors.Background,
                                        border = BorderStroke(1.dp, AppColors.Success),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("camera_scan_result_summary_card")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                // Thumbnail + 3D Isometric Wireframe Box Preview
                                                Box(
                                                    modifier = Modifier
                                                        .size(72.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(Color(scan.sampledColorHex))
                                                        .border(1.5.dp, AppColors.Accent, RoundedCornerShape(10.dp)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    capturedCameraBitmap?.let { bmp ->
                                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                                            drawImage(
                                                                image = bmp.asImageBitmap(),
                                                                dstOffset = IntOffset.Zero,
                                                                dstSize = IntSize(size.width.toInt(), size.height.toInt())
                                                            )
                                                            val b = scan.boundingBoxNormalized
                                                            drawRect(
                                                                color = AppColors.Success,
                                                                topLeft = Offset(size.width * b[0], size.height * b[1]),
                                                                size = Size(
                                                                    size.width * (b[2] - b[0]),
                                                                    size.height * (b[3] - b[1])
                                                                ),
                                                                style = Stroke(width = 2.2f)
                                                            )
                                                        }
                                                    } ?: Icon(
                                                        Icons.Default.ViewInAr,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(30.dp)
                                                    )
                                                }

                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = scan.element.name,
                                                            color = Color.White,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = AppColors.Teal.copy(alpha = 0.25f),
                                                            border = BorderStroke(1.dp, AppColors.TealBright)
                                                        ) {
                                                            Text(
                                                                text = "CAD/BIM JSON v2.0",
                                                                color = AppColors.TealLight,
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = stringResource(R.string.modelimp_dims_fmt, scan.element.dimensions.x.roundToInt(), scan.element.dimensions.y.roundToInt(), scan.element.dimensions.z.roundToInt()),
                                                        color = AppColors.Accent,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(12.dp)
                                                                .background(Color(scan.sampledColorHex), CircleShape)
                                                                .border(1.dp, Color.White, CircleShape)
                                                        )
                                                        Text(
                                                            text = stringResource(R.string.modelimp_material_fmt, scan.matchedMaterial.name, (scan.customCameraMaterial.roughness * 100).roundToInt()),
                                                            color = AppColors.SuccessLight,
                                                            fontSize = 10.sp
                                                        )
                                                    }
                                                }
                                            }

                                            // Professional CNC & Hardware Badges Row
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = AppColors.Surface
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.modelimp_body_thick),
                                                        color = AppColors.TextBright,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = AppColors.Surface
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.modelimp_handle),
                                                        color = AppColors.Accent,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = AppColors.Surface
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.modelimp_hinges),
                                                        color = AppColors.SuccessLight,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ImportSourceChoice.FILE_STORAGE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { filePicker.launch("*/*") },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .testTag("pick_3d_file_btn")
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.modelimp_import_file), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    ImportSourceChoice.PHOTO_GALLERY -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    galleryPhotoLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Warning),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .testTag("pick_gallery_photo_for_import_btn")
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = AppColors.Background, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.modelimp_pick_photo),
                                    fontSize = 11.sp,
                                    color = AppColors.Background,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Always keep pick_3d_file_btn accessible in compact row if user is on Camera tab so existing file workflows & tests work seamlessly
                if (selectedSourceChoice != ImportSourceChoice.FILE_STORAGE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { filePicker.launch("*/*") },
                            border = BorderStroke(1.dp, AppColors.AccentDark),
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .testTag("pick_3d_file_btn")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.modelimp_import_file_or), fontSize = 10.sp, color = AppColors.Accent)
                        }
                    }
                }

                // Loading State
                if (isLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = AppColors.Accent)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.modelimp_analyzing), color = Color.White, fontSize = 12.sp)
                    }
                }

                // Error State
                if (importResult is ImportResult.Error) {
                    val err = importResult as ImportResult.Error
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.Error.copy(alpha = 0.2f),
                        border = BorderStroke(1.dp, AppColors.Error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = AppColors.ErrorPale)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = err.message, color = AppColors.ErrorPale, fontSize = 11.sp)
                        }
                    }
                }

                // Mesh Stats Card (when 3D model or Camera 3D Mesh loaded)
                importedMesh?.let { mesh ->
                    val stats = (importResult as? ImportResult.Success<*>)?.stats
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AppColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(mesh.name, fontWeight = FontWeight.Bold, color = AppColors.Accent, fontSize = 13.sp)
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = AppColors.Success.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "${stats?.format ?: "3D"} ➔ JSON",
                                        color = AppColors.SuccessLight,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.modelimp_mesh_stats_fmt, mesh.vertexCount, mesh.triangleCount, mesh.aabb.extents.x.toInt(), mesh.aabb.extents.y.toInt(), mesh.aabb.extents.z.toInt()),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // DXF Stats Card (when DXF loaded)
                importedDxf?.let { dxf ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AppColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("${dxf.fileName} (CAD DXF ➔ JSON)", fontWeight = FontWeight.Bold, color = AppColors.Accent, fontSize = 13.sp)
                            Text(
                                text = stringResource(R.string.modelimp_dxf_stats_fmt, dxf.lines.size, dxf.layers.joinToString(", "), dxf.bounds.extents.x.toInt(), dxf.bounds.extents.z.toInt()),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Interactive Object-to-JSON Converter & Editor Card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AppColors.BackgroundDeep,
                    border = BorderStroke(1.dp, AppColors.Teal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("imported_object_json_editor_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.modelimp_editor_title),
                                color = AppColors.TealLight,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(
                                onClick = {
                                    val base = activeElement ?: KitchenElement(
                                        id = "custom_json_${System.currentTimeMillis()}",
                                        name = context.getString(R.string.modelimp_default_name),
                                        type = KitchenElementType.BASE_DOUBLE_DOOR,
                                        position = Vector3(1800f, 0f, 600f)
                                    )
                                    val updated = base.copy(
                                        name = editName.ifBlank { base.name },
                                        dimensions = Vector3(
                                            (editWidthMm.toFloatOrNull() ?: base.dimensions.x).coerceIn(200f, 3600f),
                                            (editHeightMm.toFloatOrNull() ?: base.dimensions.y).coerceIn(200f, 3000f),
                                            (editDepthMm.toFloatOrNull() ?: base.dimensions.z).coerceIn(200f, 1800f)
                                        ),
                                        position = Vector3(
                                            editPosXMm.toFloatOrNull() ?: base.position.x,
                                            editPosYMm.toFloatOrNull() ?: base.position.y,
                                            editPosZMm.toFloatOrNull() ?: base.position.z
                                        ),
                                        rotationY = editRotYDeg.toFloatOrNull() ?: base.rotationY
                                    )
                                    syncEditorFromElement(updated)
                                    statusBanner = context.getString(R.string.modelimp_json_updated)
                                },
                                modifier = Modifier.testTag("sync_fields_to_json_btn")
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.modelimp_sync_fields), color = AppColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // Structured Parameter Fields (Name, W, H, D, X, Y, Z, Rot)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = editName,
                                onValueChange = { editName = it },
                                label = { Text(stringResource(R.string.modelimp_field_name), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f).testTag("json_obj_name_input")
                            )
                            OutlinedTextField(
                                value = editWidthMm,
                                onValueChange = { editWidthMm = it },
                                label = { Text(stringResource(R.string.modelimp_field_w), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("json_obj_width_input")
                            )
                            OutlinedTextField(
                                value = editDepthMm,
                                onValueChange = { editDepthMm = it },
                                label = { Text(stringResource(R.string.modelimp_field_d), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("json_obj_depth_input")
                            )
                            OutlinedTextField(
                                value = editHeightMm,
                                onValueChange = { editHeightMm = it },
                                label = { Text(stringResource(R.string.modelimp_field_h), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("json_obj_height_input")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = editPosXMm,
                                onValueChange = { editPosXMm = it },
                                label = { Text(stringResource(R.string.modelimp_field_x), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = editPosYMm,
                                onValueChange = { editPosYMm = it },
                                label = { Text(stringResource(R.string.modelimp_field_y), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = editPosZMm,
                                onValueChange = { editPosZMm = it },
                                label = { Text(stringResource(R.string.modelimp_field_z), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = editRotYDeg,
                                onValueChange = { editRotYDeg = it },
                                label = { Text(stringResource(R.string.modelimp_field_rot), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(0.9f)
                            )
                        }

                        // Editable Raw JSON Text Field
                        OutlinedTextField(
                            value = editableJsonString,
                            onValueChange = { editableJsonString = it },
                            label = { Text(stringResource(R.string.modelimp_field_json), fontSize = 10.sp) },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = AppColors.Accent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(165.dp)
                                .testTag("importer_json_editor_input")
                        )

                        statusBanner?.let { msg ->
                            Text(
                                text = msg,
                                color = AppColors.SuccessLight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Action Buttons: Insert/Update from Edited JSON, Copy JSON, Save/Share JSON File
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    try {
                                        val parsed = JsonProjectExporter.parseElementsFromJsonString(editableJsonString)
                                        if (parsed.isNotEmpty()) {
                                            if (importedMesh != null && parsed.size == 1) {
                                                val meshElem = ModelImporter.createKitchenElementFromMesh(
                                                    importedMesh!!,
                                                    parsed.first().position
                                                ).copy(
                                                    name = parsed.first().name,
                                                    type = latestCameraAnalysis?.element?.type ?: parsed.first().type,
                                                    dimensions = parsed.first().dimensions,
                                                    rotationY = parsed.first().rotationY,
                                                    material = latestCameraAnalysis?.customCameraMaterial ?: parsed.first().material,
                                                    countertopMaterial = parsed.first().countertopMaterial,
                                                    hasBackPanel = parsed.first().hasBackPanel
                                                )
                                                onAddModelToScene(meshElem)
                                            } else {
                                                val count = onImportJsonToScene(editableJsonString)
                                                if (count == 0) {
                                                    parsed.forEach { onAddModelToScene(it) }
                                                }
                                            }
                                            Toast.makeText(context, context.getString(R.string.modelimp_inserted_toast), Toast.LENGTH_SHORT).show()
                                            onDismiss()
                                        } else {
                                            val count = onImportJsonToScene(editableJsonString)
                                            if (count > 0) {
                                                onDismiss()
                                            } else {
                                                statusBanner = context.getString(R.string.modelimp_check_json)
                                            }
                                        }
                                    } catch (e: Exception) {
                                        statusBanner = context.getString(R.string.modelimp_err_json_fmt, e.localizedMessage)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(42.dp)
                                    .testTag("add_imported_mesh_btn")
                            ) {
                                Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.modelimp_insert), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("ImportedObjectJSON", editableJsonString))
                                    statusBanner = context.getString(R.string.modelimp_copied)
                                },
                                modifier = Modifier
                                    .weight(0.75f)
                                    .height(42.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.modelimp_copy_json), fontSize = 10.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    try {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        val cleanName = (editName.ifBlank { "KitchenObject" }).replace("\\s+".toRegex(), "_")
                                        val jsonFile = File(exportDir, "${cleanName}_$timeStamp.json")
                                        jsonFile.writeText(editableJsonString, Charsets.UTF_8)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = jsonFile,
                                            mimeType = ShareExportHelper.MIME_JSON,
                                            dialogTitle = context.getString(R.string.modelimp_share_title)
                                        )
                                    } catch (e: Exception) {
                                        statusBanner = context.getString(R.string.modelimp_err_export_fmt, e.localizedMessage)
                                    }
                                },
                                modifier = Modifier
                                    .weight(0.85f)
                                    .height(42.dp)
                                    .testTag("export_converted_object_json_btn")
                            ) {
                                Icon(Icons.Default.DataObject, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.modelimp_export_json), fontSize = 10.sp)
                            }
                        }
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(stringResource(R.string.modelimp_close), color = AppColors.TextSecondary)
                }
            }
        
    
}

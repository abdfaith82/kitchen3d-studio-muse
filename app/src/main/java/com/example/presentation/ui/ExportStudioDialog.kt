package com.example.presentation.ui
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.example.R
import com.example.core.media.BitmapSampling
import com.example.core.export.DxfExporter
import com.example.core.export.ImageExporter
import com.example.core.export.JsonProjectExporter
import com.example.core.export.PdfBlueprintExporter
import com.example.core.export.ShareExportHelper
import com.example.core.packaging.RoomPackageManifest
import com.example.core.packaging.RoomProjectPackager
import com.example.domain.repository.KitchenProject
import com.example.presentation.viewmodel.KitchenEditorViewModel
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ExportTab(@StringRes val titleRes: Int, val icon: ImageVector) {
    PDF_BLUEPRINT(R.string.export_tab_pdf_blueprint, Icons.Default.PictureAsPdf),
    DXF_CAD(R.string.export_tab_dxf, Icons.Default.Architecture),
    JSON_DATA(R.string.export_tab_json, Icons.Default.DataObject),
    ROOM_PACKAGE(R.string.export_tab_room, Icons.Default.Inventory2),
    JPG_SNAPSHOT(R.string.export_tab_jpg, Icons.Default.Image)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportStudioDialog(
    viewModel: KitchenEditorViewModel,
    onDismiss: () -> Unit,
    initialTab: ExportTab = ExportTab.PDF_BLUEPRINT
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }

    // Section 6: Layer Separation & PDF Configuration state
    var includeBlueprint by rememberSaveable { mutableStateOf(true) }
    var includeBom by rememberSaveable { mutableStateOf(true) }
    var includeCutList by rememberSaveable { mutableStateOf(true) }
    var includeStructuralLayer by rememberSaveable { mutableStateOf(true) }
    var includeMepUtilitiesLayer by rememberSaveable { mutableStateOf(true) }
    var includeCabinetsLayer by rememberSaveable { mutableStateOf(true) }
    var useCentimeters by rememberSaveable { mutableStateOf(true) }
    var workshopNameText by rememberSaveable(state.workshopName) { mutableStateOf(state.workshopName) }

    var isProcessing by remember { mutableStateOf(false) }
    var exportStatusMessage by remember { mutableStateOf<String?>(null) }
    var lastImportedManifest by remember { mutableStateOf<RoomPackageManifest?>(null) }

    // Section 6: Custom Workshop Logo Picker (إضافة شعار ورشتك يدوياً)
    val logoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    val bmp = BitmapSampling.decodeSampledStream(stream, 1024, 1024)
                    if (bmp != null) {
                        viewModel.updateWorkshopBranding(workshopNameText, bmp)
                        exportStatusMessage = context.getString(R.string.export_logo_added)
                    } else {
                        // v1.12 (P1-11): a corrupt/unreadable image used to fail silently.
                        exportStatusMessage = context.getString(R.string.export_logo_read_failed)
                    }
                }
            } catch (_: Exception) {
                exportStatusMessage = context.getString(R.string.export_logo_read_failed)
            }
        }
    }

    // File Picker for importing .room archive
    val roomFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                isProcessing = true
                val unpacked = RoomProjectPackager.importFromUri(context, uri)
                viewModel.applyImportedProject(unpacked.project)
                lastImportedManifest = unpacked.manifest
                exportStatusMessage = context.getString(R.string.export_room_imported_fmt, unpacked.project.name, unpacked.project.elements.size)
                Toast.makeText(context, context.getString(R.string.export_room_imported_offline), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_read_package), e)
                Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
            } finally {
                isProcessing = false
            }
        }
    }

    // File Picker for importing .json project or elements file
    val jsonFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                isProcessing = true
                val jsonText = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytes().toString(StandardCharsets.UTF_8)
                } ?: throw IllegalArgumentException(context.getString(R.string.export_json_read_failed))
                val importedProject = viewModel.importProjectOrElementsFromJson(jsonText)
                exportStatusMessage = context.getString(R.string.export_json_imported_fmt, importedProject.name, importedProject.elements.size)
                Toast.makeText(context, context.getString(R.string.export_json_imported_toast), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_import_json), e)
                Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
            } finally {
                isProcessing = false
            }
        }
    }

    val currentPdfConfig = remember(
        includeBlueprint, includeBom, includeCutList,
        includeStructuralLayer, includeMepUtilitiesLayer, includeCabinetsLayer,
        useCentimeters, workshopNameText, state.workshopLogoBitmap
    ) {
        PdfBlueprintExporter.PdfExportConfig(
            includeBlueprint = includeBlueprint,
            includeBom = includeBom,
            includeCutList = includeCutList,
            previewBitmap = null,
            includeStructuralAndOpeningsLayer = includeStructuralLayer,
            includeMepUtilitiesLayer = includeMepUtilitiesLayer,
            includeCabinetsLayer = includeCabinetsLayer,
            useCentimeters = useCentimeters,
            workshopName = workshopNameText.ifBlank { context.getString(R.string.export_default_workshop) },
            workshopLogoBitmap = state.workshopLogoBitmap
        )
    }

    DialogScaffold(
        title = stringResource(R.string.export_dialog_title),
        icon = Icons.Default.Share,
        onDismiss = onDismiss,
        testTag = "export_studio_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        Column(modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)) {
            Text(
                        text = stringResource(R.string.export_dialog_subtitle),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
            Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    val apkFile = ShareExportHelper.exportAndShareInstalledApk(context)
                                    val sizeMb = String.format(Locale.US, "%.1f", apkFile.length() / (1024f * 1024f))
                                    exportStatusMessage = context.getString(R.string.export_apk_extracted_fmt, sizeMb)
                                } catch (e: Exception) {
                                    exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_export_apk), e)
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.SuccessLight),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Success),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("btn_export_apk_package")
                        ) {
                            Icon(Icons.Default.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.export_op_export_apk), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                Spacer(modifier = Modifier.height(10.dp))

                // Navigation Tabs
                PrimaryTabRow(
                    selectedTabIndex = selectedTab.ordinal,
                    containerColor = AppColors.Surface,
                    contentColor = AppColors.Accent,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                ) {
                    ExportTab.values().forEach { tab ->
                        Tab(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            text = { Text(stringResource(tab.titleRes), fontSize = 11.sp, fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Tab Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppColors.Surface.copy(alpha = 0.6f))
                        .padding(16.dp)
                ) {
                    when (selectedTab) {
                        ExportTab.PDF_BLUEPRINT -> {
                            PdfBlueprintExportSection(
                                workshopName = workshopNameText,
                                onWorkshopNameChange = {
                                    workshopNameText = it
                                    viewModel.updateWorkshopBranding(it, state.workshopLogoBitmap)
                                },
                                workshopLogoBitmap = state.workshopLogoBitmap,
                                onPickWorkshopLogo = { logoPickerLauncher.launch("image/*") },
                                includeStructuralLayer = includeStructuralLayer,
                                onToggleStructuralLayer = { includeStructuralLayer = it },
                                includeMepUtilitiesLayer = includeMepUtilitiesLayer,
                                onToggleMepUtilitiesLayer = { includeMepUtilitiesLayer = it },
                                includeCabinetsLayer = includeCabinetsLayer,
                                onToggleCabinetsLayer = { includeCabinetsLayer = it },
                                useCentimeters = useCentimeters,
                                onToggleUseCentimeters = { useCentimeters = it },
                                includeBlueprint = includeBlueprint,
                                onToggleBlueprint = { includeBlueprint = it },
                                includeBom = includeBom,
                                onToggleBom = { includeBom = it },
                                includeCutList = includeCutList,
                                onToggleCutList = { includeCutList = it },
                                isProcessing = isProcessing,
                                onGeneratePdf = {
                                    isProcessing = true
                                    try {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        val cleanName = state.project.name.replace("\\s+".toRegex(), "_")
                                        val pdfFile = File(exportDir, "${cleanName}_BLUEPRINT_$timeStamp.pdf")

                                        val bom = viewModel.getBillOfMaterials()
                                        val cabinets = viewModel.getParametricCabinetsFromScene()

                                        // Generate 3D Architectural Rendered Preview Bitmap to embed in the PDF report
                                        val rendered3DBitmap = try {
                                            PdfBlueprintExporter.render3DPreviewBitmap(project = state.project)
                                        } catch (_: Exception) {
                                            null
                                        }

                                        PdfBlueprintExporter.exportToPdfFile(
                                            file = pdfFile,
                                            project = state.project,
                                            bom = bom,
                                            cabinets = cabinets,
                                            region = state.kitchenRegion,
                                            config = currentPdfConfig.copy(previewBitmap = rendered3DBitmap),
                                            resolve = { res, args -> context.getString(res, *args) }
                                        )

                                        exportStatusMessage = context.getString(R.string.export_pdf_report_fmt, pdfFile.length() / 1024)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = pdfFile,
                                            mimeType = ShareExportHelper.MIME_PDF,
                                            dialogTitle = context.getString(R.string.export_share_pdf_title)
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_create_pdf), e)
                                        Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
                                    } finally {
                                        isProcessing = false
                                    }
                                },
                                onGeneratePrintReadyImage = {
                                    isProcessing = true
                                    try {
                                        val highResBmp = PdfBlueprintExporter.renderHighResBlueprintBitmap(
                                            project = state.project,
                                            config = currentPdfConfig,
                                            resolve = { res, args -> context.getString(res, *args) }
                                        )
                                        val jpgFile = ImageExporter.exportBitmapToJpgFile(
                                            context = context,
                                            bitmap = highResBmp,
                                            projectName = "${state.project.name}_2D_Blueprint"
                                        )
                                        exportStatusMessage = context.getString(R.string.export_jpg_exported_fmt, jpgFile.length() / 1024)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = jpgFile,
                                            mimeType = ShareExportHelper.MIME_JPEG,
                                            dialogTitle = context.getString(R.string.export_share_image_title)
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_export_image), e)
                                    } finally {
                                        isProcessing = false
                                    }
                                },
                                onShareViaSocial = {
                                    isProcessing = true
                                    try {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        val cleanName = state.project.name.replace("\\s+".toRegex(), "_")
                                        val pdfFile = File(exportDir, "${cleanName}_SOCIAL_$timeStamp.pdf")
                                        val bom = viewModel.getBillOfMaterials()
                                        val cabinets = viewModel.getParametricCabinetsFromScene()
                                        val rendered3DBitmap = try {
                                            PdfBlueprintExporter.render3DPreviewBitmap(project = state.project)
                                        } catch (_: Exception) { null }
                                        PdfBlueprintExporter.exportToPdfFile(
                                            file = pdfFile,
                                            project = state.project,
                                            bom = bom,
                                            cabinets = cabinets,
                                            region = state.kitchenRegion,
                                            config = currentPdfConfig.copy(previewBitmap = rendered3DBitmap),
                                            resolve = { res, args -> context.getString(res, *args) }
                                        )
                                        val r = state.project.room
                                        val dimsText = context.getString(R.string.export_room_dims_text_fmt, (r.widthMm / 10f).toInt(), (r.depthMm / 10f).toInt(), (r.heightMm / 10f).toInt())
                                        exportStatusMessage = context.getString(R.string.export_blueprint_social_fmt, pdfFile.length() / 1024)
                                        ShareExportHelper.shareBlueprintViaSocialOrMessaging(
                                            context = context,
                                            file = pdfFile,
                                            mimeType = ShareExportHelper.MIME_PDF,
                                            projectName = state.project.name,
                                            workshopName = workshopNameText.ifBlank { state.workshopName },
                                            elementsCount = state.project.elements.size,
                                            roomDimensionsText = dimsText
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_share_file), e)
                                    } finally {
                                        isProcessing = false
                                    }
                                },
                                onShareViaEmail = { recipientEmail ->
                                    isProcessing = true
                                    try {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        val cleanName = state.project.name.replace("\\s+".toRegex(), "_")
                                        val pdfFile = File(exportDir, "${cleanName}_EMAIL_$timeStamp.pdf")
                                        val bom = viewModel.getBillOfMaterials()
                                        val cabinets = viewModel.getParametricCabinetsFromScene()
                                        val rendered3DBitmap = try {
                                            PdfBlueprintExporter.render3DPreviewBitmap(project = state.project)
                                        } catch (_: Exception) { null }
                                        PdfBlueprintExporter.exportToPdfFile(
                                            file = pdfFile,
                                            project = state.project,
                                            bom = bom,
                                            cabinets = cabinets,
                                            region = state.kitchenRegion,
                                            config = currentPdfConfig.copy(previewBitmap = rendered3DBitmap),
                                            resolve = { res, args -> context.getString(res, *args) }
                                        )
                                        val r = state.project.room
                                        val dimsText = context.getString(R.string.export_room_dims_text_fmt, (r.widthMm / 10f).toInt(), (r.depthMm / 10f).toInt(), (r.heightMm / 10f).toInt())
                                        exportStatusMessage = context.getString(R.string.export_blueprint_email_fmt, pdfFile.length() / 1024)
                                        ShareExportHelper.shareBlueprintViaEmail(
                                            context = context,
                                            file = pdfFile,
                                            mimeType = ShareExportHelper.MIME_PDF,
                                            recipientEmail = recipientEmail,
                                            projectName = state.project.name,
                                            workshopName = workshopNameText.ifBlank { state.workshopName },
                                            elementsCount = state.project.elements.size,
                                            roomDimensionsText = dimsText
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_setup_email), e)
                                    } finally {
                                        isProcessing = false
                                    }
                                }
                            )
                        }

                        ExportTab.DXF_CAD -> {
                            DxfCadExportSection(
                                viewModel = viewModel,
                                project = state.project,
                                isProcessing = isProcessing,
                                onExportDxfWithOptions = { dxfOptions ->
                                    isProcessing = true
                                    try {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        val cleanName = state.project.name.replace("\\s+".toRegex(), "_")
                                        val dxfFile = File(exportDir, "${cleanName}_CAD_$timeStamp.dxf")

                                        val result = viewModel.exportFloorPlanToDxfFile(dxfFile, dxfOptions)

                                        exportStatusMessage = context.getString(R.string.export_dxf_exported_fmt, result.totalEntitiesCount, dxfFile.length() / 1024)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = dxfFile,
                                            mimeType = ShareExportHelper.MIME_DXF,
                                            dialogTitle = context.getString(R.string.export_share_dxf_title)
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_create_dxf), e)
                                        Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
                                    } finally {
                                        isProcessing = false
                                    }
                                }
                            )
                        }

                        ExportTab.JSON_DATA -> {
                            JsonDataExportSection(
                                viewModel = viewModel,
                                project = state.project,
                                isProcessing = isProcessing,
                                onExportJsonWithOptions = { jsonOptions ->
                                    isProcessing = true
                                    try {
                                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        val cleanName = state.project.name.replace("\\s+".toRegex(), "_")
                                        val jsonFile = File(exportDir, "${cleanName}_${jsonOptions.exportMode.fileSuffix}_$timeStamp.json")

                                        val result = viewModel.exportProjectAndElementsToJsonFile(jsonFile, jsonOptions)

                                        exportStatusMessage = context.getString(R.string.export_json_exported_fmt, result.exportedElementsCount, jsonFile.length() / 1024f)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = jsonFile,
                                            mimeType = ShareExportHelper.MIME_JSON,
                                            dialogTitle = context.getString(R.string.export_share_json_title)
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_export_json), e)
                                        Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
                                    } finally {
                                        isProcessing = false
                                    }
                                },
                                onCopyJsonToClipboard = { jsonString, label ->
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, jsonString))
                                    exportStatusMessage = context.getString(R.string.export_json_copied_fmt, label)
                                    Toast.makeText(context, context.getString(R.string.export_json_copied_toast), Toast.LENGTH_SHORT).show()
                                },
                                onImportJsonFile = {
                                    jsonFilePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                }
                            )
                        }

                        ExportTab.ROOM_PACKAGE -> {
                            RoomPackageSection(
                                project = state.project,
                                lastImportedManifest = lastImportedManifest,
                                isProcessing = isProcessing,
                                onExportRoom = {
                                    isProcessing = true
                                    try {
                                        val roomFile = RoomProjectPackager.exportProjectToRoomPackage(
                                            context = context,
                                            project = state.project,
                                            thumbnailBitmap = null,
                                            enableEncryption = true
                                        )
                                        exportStatusMessage = context.getString(R.string.export_room_created_fmt, roomFile.length() / 1024)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = roomFile,
                                            mimeType = ShareExportHelper.MIME_ROOM,
                                            dialogTitle = context.getString(R.string.export_share_room_title)
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_export_package), e)
                                        Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
                                    } finally {
                                        isProcessing = false
                                    }
                                },
                                onImportRoom = {
                                    roomFilePickerLauncher.launch(arrayOf("*/*"))
                                }
                            )
                        }

                        ExportTab.JPG_SNAPSHOT -> {
                            JpgSnapshotSection(
                                project = state.project,
                                isProcessing = isProcessing,
                                onExportJpg = {
                                    isProcessing = true
                                    try {
                                        val highResBmp = PdfBlueprintExporter.renderHighResBlueprintBitmap(
                                            project = state.project,
                                            config = currentPdfConfig,
                                            resolve = { res, args -> context.getString(res, *args) }
                                        )
                                        val jpgFile = ImageExporter.exportBitmapToJpgFile(
                                            context = context,
                                            bitmap = highResBmp,
                                            projectName = state.project.name
                                        )
                                        exportStatusMessage = context.getString(R.string.export_jpg_saved_fmt, jpgFile.length() / 1024)
                                        ShareExportHelper.shareFile(
                                            context = context,
                                            file = jpgFile,
                                            mimeType = ShareExportHelper.MIME_JPEG,
                                            dialogTitle = context.getString(R.string.export_share_jpg_title)
                                        )
                                    } catch (e: Exception) {
                                        exportStatusMessage = exportFailureMessage(context, context.getString(R.string.export_op_export_photo), e)
                                        Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
                                    } finally {
                                        isProcessing = false
                                    }
                                }
                            )
                        }
                    }
                }

                if (isProcessing) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.Accent,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.export_processing), fontSize = 12.sp, color = AppColors.TextSecondary)
                    }
                } else if (exportStatusMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = AppColors.AccentDark.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = exportStatusMessage!!,
                            color = AppColors.Accent,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        
    }
}

@Composable
private fun PdfBlueprintExportSection(
    workshopName: String,
    onWorkshopNameChange: (String) -> Unit,
    workshopLogoBitmap: Bitmap?,
    onPickWorkshopLogo: () -> Unit,
    includeStructuralLayer: Boolean,
    onToggleStructuralLayer: (Boolean) -> Unit,
    includeMepUtilitiesLayer: Boolean,
    onToggleMepUtilitiesLayer: (Boolean) -> Unit,
    includeCabinetsLayer: Boolean,
    onToggleCabinetsLayer: (Boolean) -> Unit,
    useCentimeters: Boolean,
    onToggleUseCentimeters: (Boolean) -> Unit,
    includeBlueprint: Boolean,
    onToggleBlueprint: (Boolean) -> Unit,
    includeBom: Boolean,
    onToggleBom: (Boolean) -> Unit,
    includeCutList: Boolean,
    onToggleCutList: (Boolean) -> Unit,
    isProcessing: Boolean,
    onGeneratePdf: () -> Unit,
    onGeneratePrintReadyImage: () -> Unit,
    onShareViaSocial: () -> Unit = {},
    onShareViaEmail: (String) -> Unit = {}
) {
    var workshopEmail by rememberSaveable { mutableStateOf("") }
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 0. Direct Share with Workshops & Friends via Social Media & Email Card
        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(12.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Warning),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.export_share_direct),
                    color = AppColors.WarningLight,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = workshopEmail,
                    onValueChange = { workshopEmail = it },
                    label = { Text(stringResource(R.string.export_workshop_email_label), fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("workshop_email_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onShareViaSocial,
                        enabled = !isProcessing,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.SuccessDark),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(44.dp).testTag("btn_share_social_direct")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.export_share_social), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { onShareViaEmail(workshopEmail) },
                        enabled = !isProcessing,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.WarningDark),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(44.dp).testTag("btn_share_email_direct")
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.export_send_email), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 1. Custom Workshop Logo & Name Card (إضافة شعار ورشتك يدوياً)
        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(12.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.AccentDark),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    stringResource(R.string.export_branding_title),
                    color = AppColors.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = workshopName,
                        onValueChange = onWorkshopNameChange,
                        label = { Text(stringResource(R.string.export_workshop_name_label), fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("workshop_name_input")
                    )
                    OutlinedButton(
                        onClick = onPickWorkshopLogo,
                        modifier = Modifier.testTag("pick_workshop_logo_btn")
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (workshopLogoBitmap == null) stringResource(R.string.export_upload_logo) else stringResource(R.string.export_change_logo), fontSize = 11.sp)
                    }
                    if (workshopLogoBitmap != null) {
                        Image(
                            bitmap = workshopLogoBitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.export_logo_desc),
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(1.dp, AppColors.Accent, RoundedCornerShape(6.dp))
                        )
                    }
                }
            }
        }

        // 2. Layer Separation Card (فصل طبقات المخطط بالسنتمتر كدليل عمل للموقع)
        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(12.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Success),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.export_layers_title),
                        color = AppColors.SuccessLight,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    FilterChip(
                        selected = useCentimeters,
                        onClick = { onToggleUseCentimeters(!useCentimeters) },
                        label = { Text(if (useCentimeters) stringResource(R.string.export_unit_cm) else stringResource(R.string.export_unit_mm), fontSize = 10.sp) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = includeStructuralLayer,
                        onClick = { onToggleStructuralLayer(!includeStructuralLayer) },
                        label = { Text(stringResource(R.string.export_layer_room), fontSize = 10.sp) },
                        modifier = Modifier.testTag("layer_toggle_structural")
                    )
                    FilterChip(
                        selected = includeMepUtilitiesLayer,
                        onClick = { onToggleMepUtilitiesLayer(!includeMepUtilitiesLayer) },
                        label = { Text(stringResource(R.string.export_layer_mep), fontSize = 10.sp) },
                        modifier = Modifier.testTag("layer_toggle_mep_utilities")
                    )
                    FilterChip(
                        selected = includeCabinetsLayer,
                        onClick = { onToggleCabinetsLayer(!includeCabinetsLayer) },
                        label = { Text(stringResource(R.string.export_layer_cabinets), fontSize = 10.sp) },
                        modifier = Modifier.testTag("layer_toggle_cabinets")
                    )
                }
            }
        }

        // 3. Pages selection
        ExportCheckboxItem(
            title = stringResource(R.string.export_pdf_page1_title),
            desc = stringResource(R.string.export_pdf_page1_desc),
            icon = Icons.Default.Architecture,
            checked = includeBlueprint,
            onCheckedChange = onToggleBlueprint
        )

        ExportCheckboxItem(
            title = stringResource(R.string.export_pdf_page2_title),
            desc = stringResource(R.string.export_pdf_page2_desc),
            icon = Icons.Default.ReceiptLong,
            checked = includeBom,
            onCheckedChange = onToggleBom
        )

        ExportCheckboxItem(
            title = stringResource(R.string.export_pdf_page3_title),
            desc = stringResource(R.string.export_pdf_page3_desc),
            icon = Icons.Default.ContentCut,
            checked = includeCutList,
            onCheckedChange = onToggleCutList
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onGeneratePdf,
                enabled = !isProcessing && (includeBlueprint || includeBom || includeCutList),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("btn_generate_pdf"),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.export_pdf_button), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            Button(
                onClick = onGeneratePrintReadyImage,
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("btn_export_blueprint_print_image"),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.export_jpg_button), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun DxfCadExportSection(
    viewModel: KitchenEditorViewModel,
    project: KitchenProject,
    isProcessing: Boolean,
    onExportDxfWithOptions: (DxfExporter.DxfExportOptions) -> Unit
) {
    var includeWalls by rememberSaveable { mutableStateOf(true) }
    var includeOpenings by rememberSaveable { mutableStateOf(true) }
    var includeCabinets by rememberSaveable { mutableStateOf(true) }
    var includeAppliances by rememberSaveable { mutableStateOf(true) }
    var includeMepUtilities by rememberSaveable { mutableStateOf(true) }
    var includeWorkTriangle by rememberSaveable { mutableStateOf(true) }
    var includeDimensions by rememberSaveable { mutableStateOf(true) }
    var useCentimeters by rememberSaveable { mutableStateOf(false) }
    var includeCabinetCutList by rememberSaveable { mutableStateOf(true) }
    var includeCncNestedSheets by rememberSaveable { mutableStateOf(true) }
    var includeAluminumBarCutList by rememberSaveable { mutableStateOf(true) }
    var includeRouterGroovesAndDrilling by rememberSaveable { mutableStateOf(true) }
    var showRawDxfPreview by rememberSaveable { mutableStateOf(false) }

    val dxfOptions = remember(
        includeWalls, includeOpenings, includeCabinets, includeAppliances,
        includeMepUtilities, includeWorkTriangle, includeDimensions, useCentimeters,
        includeCabinetCutList, includeCncNestedSheets, includeAluminumBarCutList, includeRouterGroovesAndDrilling
    ) {
        DxfExporter.DxfExportOptions(
            includeWalls = includeWalls,
            includeOpenings = includeOpenings,
            includeCabinets = includeCabinets,
            includeAppliances = includeAppliances,
            includeMepUtilities = includeMepUtilities,
            includeWorkTriangle = includeWorkTriangle,
            includeDimensions = includeDimensions,
            includeLabels = true,
            includeTitleBlock = true,
            useCentimeters = useCentimeters,
            includeCabinetCutList = includeCabinetCutList,
            includeCncNestedSheets = includeCncNestedSheets,
            includeAluminumBarCutList = includeAluminumBarCutList,
            includeRouterGroovesAndDrilling = includeRouterGroovesAndDrilling
        )
    }

    val dxfResult = remember(project, dxfOptions) {
        viewModel.serializeFloorPlanWithMetadata(dxfOptions)
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.export_dxf_intro),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = stringResource(R.string.export_dxf_compat),
                    fontSize = 11.sp,
                    color = AppColors.TextSecondary
                )
            }
            FilterChip(
                selected = useCentimeters,
                onClick = { useCentimeters = !useCentimeters },
                label = { Text(if (useCentimeters) stringResource(R.string.export_dxf_unit_cm) else stringResource(R.string.export_dxf_unit_mm), fontSize = 10.sp) },
                modifier = Modifier.testTag("dxf_unit_toggle_chip")
            )
        }

        // Layer Filter Chips for 2D Floor Plan DXF Serialization
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = includeWalls,
                onClick = { includeWalls = !includeWalls },
                label = { Text(stringResource(R.string.export_dxf_walls_fmt, dxfResult.exportedWallsCount), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeOpenings,
                onClick = { includeOpenings = !includeOpenings },
                label = { Text(stringResource(R.string.export_dxf_openings_fmt, dxfResult.exportedOpeningsCount), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeCabinets,
                onClick = { includeCabinets = !includeCabinets },
                label = { Text(stringResource(R.string.export_dxf_cabinets_fmt, dxfResult.exportedCabinetsCount), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeMepUtilities,
                onClick = { includeMepUtilities = !includeMepUtilities },
                label = { Text(stringResource(R.string.export_dxf_mep_fmt, dxfResult.exportedMepPointsCount), fontSize = 10.sp) }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = includeAppliances,
                onClick = { includeAppliances = !includeAppliances },
                label = { Text(stringResource(R.string.export_dxf_appliances_fmt, dxfResult.exportedAppliancesCount), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeWorkTriangle,
                onClick = { includeWorkTriangle = !includeWorkTriangle },
                label = { Text(stringResource(R.string.export_dxf_work_triangle), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeDimensions,
                onClick = { includeDimensions = !includeDimensions },
                label = { Text(stringResource(R.string.export_dxf_dimensions_fmt, dxfResult.exportedDimensionsCount), fontSize = 10.sp) }
            )
            FilterChip(
                selected = showRawDxfPreview,
                onClick = { showRawDxfPreview = !showRawDxfPreview },
                label = { Text(if (showRawDxfPreview) stringResource(R.string.export_dxf_hide_code) else stringResource(R.string.export_dxf_preview_code), fontSize = 10.sp) },
                modifier = Modifier.testTag("toggle_raw_dxf_preview_chip")
            )
        }

        // CNC Cut-List & Nesting Layer Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = includeCabinetCutList,
                onClick = { includeCabinetCutList = !includeCabinetCutList },
                label = { Text(stringResource(R.string.export_dxf_cut_lists_fmt, dxfResult.exportedCncCutPartsCount), fontSize = 10.sp) },
                modifier = Modifier.testTag("dxf_toggle_cnc_cutlist_chip")
            )
            FilterChip(
                selected = includeCncNestedSheets,
                onClick = { includeCncNestedSheets = !includeCncNestedSheets },
                enabled = includeCabinetCutList,
                label = { Text(stringResource(R.string.export_dxf_sheets_fmt, dxfResult.exportedCncSheetsCount), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeRouterGroovesAndDrilling,
                onClick = { includeRouterGroovesAndDrilling = !includeRouterGroovesAndDrilling },
                enabled = includeCabinetCutList,
                label = { Text(stringResource(R.string.export_dxf_groove), fontSize = 10.sp) }
            )
            FilterChip(
                selected = includeAluminumBarCutList,
                onClick = { includeAluminumBarCutList = !includeAluminumBarCutList },
                enabled = includeCabinetCutList,
                label = { Text(stringResource(R.string.export_dxf_bars_fmt, dxfResult.exportedAluminumBarsCount), fontSize = 10.sp) }
            )
        }

        // Live CAD Statistics & Layer Table Summary
        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.export_dxf_total_fmt, dxfResult.totalEntitiesCount),
                        color = AppColors.SuccessLight,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.export_dxf_size_fmt, dxfResult.fileSizeBytes / 1024f),
                        color = AppColors.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                DxfLayerBadge(name = "WALLS", colorCode = 1, desc = stringResource(R.string.export_dxf_layer_walls_fmt, dxfResult.layerEntityCounts["WALLS"] ?: 0))
                DxfLayerBadge(name = "OPENINGS", colorCode = 2, desc = stringResource(R.string.export_dxf_layer_openings_fmt, dxfResult.layerEntityCounts["OPENINGS"] ?: 0))
                DxfLayerBadge(name = "CABINETS_BASE", colorCode = 3, desc = stringResource(R.string.export_dxf_layer_cabinets_base_fmt, dxfResult.layerEntityCounts["CABINETS_BASE"] ?: 0))
                DxfLayerBadge(name = "CABINETS_WALL", colorCode = 4, desc = stringResource(R.string.export_dxf_layer_cabinets_wall_fmt, dxfResult.layerEntityCounts["CABINETS_WALL"] ?: 0))
                DxfLayerBadge(name = "CNC_SHEET_BORDER", colorCode = 7, desc = stringResource(R.string.export_dxf_layer_sheet_fmt, dxfResult.layerEntityCounts["CNC_SHEET_BORDER"] ?: 0))
                DxfLayerBadge(name = "CNC_PANEL_CUT", colorCode = 3, desc = stringResource(R.string.export_dxf_layer_cut_fmt, dxfResult.layerEntityCounts["CNC_PANEL_CUT"] ?: 0))
                DxfLayerBadge(name = "CNC_ROUTER_GROOVE", colorCode = 1, desc = stringResource(R.string.export_dxf_layer_groove_fmt, dxfResult.layerEntityCounts["CNC_ROUTER_GROOVE"] ?: 0))
                DxfLayerBadge(name = "CNC_EDGE_BANDING", colorCode = 2, desc = stringResource(R.string.export_dxf_layer_edge_fmt, dxfResult.layerEntityCounts["CNC_EDGE_BANDING"] ?: 0))
                DxfLayerBadge(name = "CNC_ALU_BARS", colorCode = 4, desc = stringResource(R.string.export_dxf_layer_bars_fmt, dxfResult.layerEntityCounts["CNC_ALU_BARS"] ?: 0))
                DxfLayerBadge(name = "CNC_PART_LABELS", colorCode = 2, desc = stringResource(R.string.export_dxf_layer_labels_fmt, dxfResult.layerEntityCounts["CNC_PART_LABELS"] ?: 0))
            }
        }

        if (showRawDxfPreview) {
            Surface(
                color = AppColors.BackgroundDeepest,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("raw_dxf_code_preview_box")
            ) {
                Text(
                    text = dxfResult.dxfContent.take(1200) + "\n... [EOF]",
                    color = AppColors.Accent,
                    fontSize = 11.sp,
                    lineHeight = 12.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Button(
            onClick = { onExportDxfWithOptions(dxfOptions) },
            enabled = !isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("btn_export_dxf"),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Architecture, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.export_dxf_button), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun RoomPackageSection(
    project: KitchenProject,
    lastImportedManifest: RoomPackageManifest?,
    isProcessing: Boolean,
    onExportRoom: () -> Unit,
    onImportRoom: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.export_room_title),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Text(
            text = stringResource(R.string.export_room_desc),
            fontSize = 12.sp,
            color = AppColors.TextSecondary,
            lineHeight = 18.sp
        )

        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.export_room_current), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(stringResource(R.string.export_room_project_fmt, project.name), fontSize = 11.sp, color = AppColors.Accent)
                Text(stringResource(R.string.export_room_elements_fmt, project.elements.size), fontSize = 11.sp, color = AppColors.TextSecondary)
                Text(stringResource(R.string.export_room_dims_fmt, (project.room.widthMm / 10f).toInt(), (project.room.depthMm / 10f).toInt(), (project.room.heightMm / 10f).toInt()), fontSize = 11.sp, color = AppColors.TextSecondary)
            }
        }

        if (lastImportedManifest != null) {
            Surface(
                color = AppColors.SuccessDeep.copy(alpha = 0.3f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AppColors.SuccessLight, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.export_room_last_import_fmt, lastImportedManifest.projectName, lastImportedManifest.elementCount),
                        fontSize = 11.sp,
                        color = AppColors.SuccessPale
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onImportRoom,
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("btn_import_room"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Accent)
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.export_room_import_button), fontSize = 12.sp)
            }

            Button(
                onClick = onExportRoom,
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("btn_export_room"),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Indigo),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.export_room_export_button), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun JpgSnapshotSection(
    project: KitchenProject,
    isProcessing: Boolean,
    onExportJpg: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.export_jpg_title),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Text(
            text = stringResource(R.string.export_jpg_desc),
            fontSize = 12.sp,
            color = AppColors.TextSecondary,
            lineHeight = 18.sp
        )

        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.export_jpg_specs_title), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(stringResource(R.string.export_jpg_spec_format, 95), fontSize = 11.sp, color = AppColors.TextSecondary)
                Text(stringResource(R.string.export_jpg_spec_res), fontSize = 11.sp, color = AppColors.TextSecondary)
                Text(stringResource(R.string.export_jpg_spec_content), fontSize = 11.sp, color = AppColors.TextSecondary)
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = onExportJpg,
            enabled = !isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("btn_export_jpg"),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.PurpleBright),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.export_jpg_save_button), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ExportCheckboxItem(
    title: String,
    desc: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        color = if (checked) AppColors.AccentDark.copy(alpha = 0.12f) else AppColors.Background,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = CheckboxDefaults.colors(checkedColor = AppColors.AccentDark)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                icon,
                contentDescription = null,
                tint = if (checked) AppColors.Accent else AppColors.Border,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(desc, fontSize = 10.sp, color = AppColors.TextSecondary, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun DxfLayerBadge(name: String, colorCode: Int, desc: String) {
    val layerColor = when (colorCode) {
        1 -> AppColors.Error
        2 -> AppColors.WarningLight
        3 -> AppColors.Success
        4 -> AppColors.Accent
        6 -> AppColors.Fuchsia
        else -> Color.White
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(layerColor)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(name, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = layerColor)
        Spacer(modifier = Modifier.width(8.dp))
        Text("• $desc", fontSize = 10.sp, color = AppColors.TextSecondary)
    }
}

@Composable
private fun JsonDataExportSection(
    viewModel: KitchenEditorViewModel,
    project: KitchenProject,
    isProcessing: Boolean,
    onExportJsonWithOptions: (JsonProjectExporter.JsonExportOptions) -> Unit,
    onCopyJsonToClipboard: (String, String) -> Unit,
    onImportJsonFile: () -> Unit
) {
    val context = LocalContext.current
    var selectedMode by remember { mutableStateOf(JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM) }
    var includeRoomAndMep by rememberSaveable { mutableStateOf(true) }
    var includeSceneElements by rememberSaveable { mutableStateOf(true) }
    var includeBoundingBoxes by rememberSaveable { mutableStateOf(true) }
    var includeCatalogDefinitions by rememberSaveable { mutableStateOf(false) }
    var includeParametricCutList by rememberSaveable { mutableStateOf(true) }
    var includeAluminumAndSheetNesting by rememberSaveable { mutableStateOf(true) }
    var includeBillOfMaterials by rememberSaveable { mutableStateOf(true) }
    var useCentimeters by rememberSaveable { mutableStateOf(true) }
    var prettyPrint by rememberSaveable { mutableStateOf(true) }
    var showRawJsonPreview by rememberSaveable { mutableStateOf(true) }

    val jsonOptions = remember(
        selectedMode,
        includeRoomAndMep,
        includeSceneElements,
        includeBoundingBoxes,
        includeCatalogDefinitions,
        includeParametricCutList,
        includeAluminumAndSheetNesting,
        includeBillOfMaterials,
        useCentimeters,
        prettyPrint
    ) {
        JsonProjectExporter.JsonExportOptions(
            exportMode = selectedMode,
            includeRoomAndMep = includeRoomAndMep,
            includeSceneElements = includeSceneElements,
            includeElementBoundingBoxes = includeBoundingBoxes,
            includeCatalogDefinitions = includeCatalogDefinitions,
            includeParametricCutList = includeParametricCutList,
            includeAluminumAndSheetNesting = includeAluminumAndSheetNesting,
            includeBillOfMaterials = includeBillOfMaterials,
            useCentimeters = useCentimeters,
            prettyPrint = prettyPrint
        )
    }

    val jsonResult = remember(project, jsonOptions) {
        viewModel.serializeProjectAndElementsToJson(jsonOptions)
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.export_json_title),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = stringResource(R.string.export_json_desc),
                    fontSize = 11.sp,
                    color = AppColors.TextSecondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = prettyPrint,
                    onClick = { prettyPrint = !prettyPrint },
                    label = { Text(if (prettyPrint) stringResource(R.string.export_json_pretty) else stringResource(R.string.export_json_minified), fontSize = 10.sp) },
                    modifier = Modifier.testTag("json_pretty_toggle_chip")
                )
                FilterChip(
                    selected = showRawJsonPreview,
                    onClick = { showRawJsonPreview = !showRawJsonPreview },
                    label = { Text(if (showRawJsonPreview) stringResource(R.string.export_json_hide_preview) else stringResource(R.string.export_json_preview), fontSize = 10.sp) },
                    modifier = Modifier.testTag("toggle_raw_json_preview_chip")
                )
            }
        }

        // 1. Export Mode Selector Pills
        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.AccentDark.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.export_json_style_label),
                    color = AppColors.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedMode == JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM,
                        onClick = { selectedMode = JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM },
                        label = { Text(stringResource(R.string.export_json_full), fontSize = 10.sp) },
                        modifier = Modifier.testTag("json_mode_full_project")
                    )
                    FilterChip(
                        selected = selectedMode == JsonProjectExporter.JsonExportMode.ELEMENTS_ONLY,
                        onClick = { selectedMode = JsonProjectExporter.JsonExportMode.ELEMENTS_ONLY },
                        label = { Text(stringResource(R.string.export_json_elements_only_fmt, project.elements.size), fontSize = 10.sp) },
                        modifier = Modifier.testTag("json_mode_elements_only")
                    )
                    FilterChip(
                        selected = selectedMode == JsonProjectExporter.JsonExportMode.CATALOG_AND_ELEMENTS,
                        onClick = { selectedMode = JsonProjectExporter.JsonExportMode.CATALOG_AND_ELEMENTS },
                        label = { Text(stringResource(R.string.export_json_catalog_design), fontSize = 10.sp) },
                        modifier = Modifier.testTag("json_mode_catalog_elements")
                    )
                    FilterChip(
                        selected = selectedMode == JsonProjectExporter.JsonExportMode.CUT_LIST_AND_NESTING,
                        onClick = { selectedMode = JsonProjectExporter.JsonExportMode.CUT_LIST_AND_NESTING },
                        label = { Text(stringResource(R.string.export_json_cam_lists), fontSize = 10.sp) },
                        modifier = Modifier.testTag("json_mode_cam_cutlist")
                    )
                    FilterChip(
                        selected = selectedMode == JsonProjectExporter.JsonExportMode.ARCHVIZ_CONTROLNET_PROMPT,
                        onClick = { selectedMode = JsonProjectExporter.JsonExportMode.ARCHVIZ_CONTROLNET_PROMPT },
                        label = { Text("Image-to-Realism ArchViz JSON", fontSize = 10.sp) },
                        modifier = Modifier.testTag("json_mode_archviz_render")
                    )
                }
                Text(
                    text = selectedMode.subtitleAr,
                    color = AppColors.TextSecondary,
                    fontSize = 10.sp
                )
            }
        }

        // 2. Granular JSON Section Toggles
        if (selectedMode == JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = includeRoomAndMep,
                    onClick = { includeRoomAndMep = !includeRoomAndMep },
                    label = { Text(stringResource(R.string.export_json_room_mep_fmt, jsonResult.exportedWallsCount), fontSize = 10.sp) }
                )
                FilterChip(
                    selected = includeSceneElements,
                    onClick = { includeSceneElements = !includeSceneElements },
                    label = { Text(stringResource(R.string.export_json_elements_fmt, jsonResult.exportedElementsCount), fontSize = 10.sp) }
                )
                FilterChip(
                    selected = includeBoundingBoxes,
                    onClick = { includeBoundingBoxes = !includeBoundingBoxes },
                    enabled = includeSceneElements,
                    label = { Text(stringResource(R.string.export_json_aabb), fontSize = 10.sp) }
                )
                FilterChip(
                    selected = includeCatalogDefinitions,
                    onClick = { includeCatalogDefinitions = !includeCatalogDefinitions },
                    label = { Text(stringResource(R.string.export_json_catalog_defs), fontSize = 10.sp) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = includeParametricCutList,
                    onClick = { includeParametricCutList = !includeParametricCutList },
                    label = { Text(stringResource(R.string.export_json_cut_parts_fmt, jsonResult.exportedCutPartsCount), fontSize = 10.sp) }
                )
                FilterChip(
                    selected = includeAluminumAndSheetNesting,
                    onClick = { includeAluminumAndSheetNesting = !includeAluminumAndSheetNesting },
                    label = { Text(stringResource(R.string.export_json_nesting), fontSize = 10.sp) }
                )
                FilterChip(
                    selected = includeBillOfMaterials,
                    onClick = { includeBillOfMaterials = !includeBillOfMaterials },
                    label = { Text(stringResource(R.string.export_json_bom), fontSize = 10.sp) }
                )
            }
        }

        // 3. Live JSON Metadata Summary Card
        Surface(
            color = AppColors.Background,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.export_json_summary_fmt, jsonResult.exportedElementsCount),
                        color = AppColors.SuccessLight,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.export_json_size_fmt, jsonResult.fileSizeBytes / 1024f),
                        color = AppColors.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                DxfLayerBadge(
                    name = "elements[]",
                    colorCode = 3,
                    desc = stringResource(R.string.export_json_desc_elements_fmt, jsonResult.exportedElementsCount)
                )
                if (jsonResult.exportedWallsCount > 0) {
                    DxfLayerBadge(
                        name = "room.walls[]",
                        colorCode = 4,
                        desc = stringResource(R.string.export_json_desc_room_fmt, jsonResult.exportedWallsCount, jsonResult.exportedOpeningsCount, jsonResult.exportedMepPointsCount)
                    )
                }
                if (jsonResult.exportedCutPartsCount > 0) {
                    DxfLayerBadge(
                        name = "parametricCabinetCutLists[]",
                        colorCode = 2,
                        desc = stringResource(R.string.export_json_desc_cut_fmt, jsonResult.exportedCutPartsCount)
                    )
                }
                if (jsonResult.exportedMelamineSheetsCount > 0 || jsonResult.exportedAluminumBarsCount > 0) {
                    DxfLayerBadge(
                        name = "camNesting{}",
                        colorCode = 6,
                        desc = stringResource(R.string.export_json_desc_nesting_fmt, jsonResult.exportedMelamineSheetsCount, jsonResult.exportedAluminumBarsCount)
                    )
                }
                if (jsonResult.exportedCatalogTypesCount > 0) {
                    DxfLayerBadge(
                        name = "catalogDefinitions[]",
                        colorCode = 1,
                        desc = stringResource(R.string.export_json_desc_catalog_fmt, jsonResult.exportedCatalogTypesCount)
                    )
                }
            }
        }

        // 4. Interactive Live JSON Code Preview & In-Place Object Editor Box
        var isLiveJsonEditing by rememberSaveable { mutableStateOf(false) }
        var editableJsonText by rememberSaveable(jsonResult.jsonContent) { mutableStateOf(jsonResult.jsonContent) }
        var liveEditFeedback by remember { mutableStateOf<String?>(null) }

        if (showRawJsonPreview) {
            Surface(
                color = AppColors.BackgroundDeepest,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isLiveJsonEditing) AppColors.Success else AppColors.SurfaceVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("raw_json_code_preview_box")
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isLiveJsonEditing) {
                                stringResource(R.string.export_json_live_title)
                            } else {
                                stringResource(R.string.export_json_schema_title)
                            },
                            color = if (isLiveJsonEditing) AppColors.SuccessLight else AppColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = isLiveJsonEditing,
                                onClick = {
                                    isLiveJsonEditing = !isLiveJsonEditing
                                    if (isLiveJsonEditing && editableJsonText.isBlank()) {
                                        editableJsonText = jsonResult.jsonContent
                                    }
                                },
                                label = {
                                    Text(
                                        if (isLiveJsonEditing) stringResource(R.string.export_json_edit_active) else stringResource(R.string.export_json_edit_direct),
                                        fontSize = 10.sp
                                    )
                                },
                                modifier = Modifier.testTag("toggle_live_json_editor_chip")
                            )
                            OutlinedButton(
                                onClick = {
                                    onCopyJsonToClipboard(
                                        if (isLiveJsonEditing) editableJsonText else jsonResult.jsonContent,
                                        selectedMode.titleAr
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    // Phase D Slice 1 (audit F14) — 48dp touch target.
                                    .height(48.dp)
                                    .testTag("btn_copy_json_clipboard")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.export_json_copy), fontSize = 10.sp)
                            }
                        }
                    }

                    // Quick Object Selector chips when editing individual scene elements in JSON
                    if (project.elements.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.export_json_choose_object),
                                color = AppColors.TextSecondary,
                                fontSize = 10.sp
                            )
                            AssistChip(
                                onClick = {
                                    editableJsonText = JsonProjectExporter.serializeElementsListToJsonString(
                                        elements = project.elements,
                                        includeBoundingBoxes = includeBoundingBoxes,
                                        prettyPrint = true
                                    )
                                    isLiveJsonEditing = true
                                    liveEditFeedback = context.getString(R.string.export_json_live_loaded_all_fmt, project.elements.size)
                                },
                                label = { Text(stringResource(R.string.export_json_all_elements_fmt, project.elements.size), fontSize = 10.sp, color = AppColors.Accent) }
                            )
                            project.elements.forEachIndexed { idx, elem ->
                                AssistChip(
                                    onClick = {
                                        editableJsonText = JsonProjectExporter.serializeSingleElementToJsonString(
                                            elem = elem,
                                            includeBoundingBoxes = includeBoundingBoxes,
                                            prettyPrint = true
                                        )
                                        isLiveJsonEditing = true
                                        liveEditFeedback = context.getString(R.string.export_json_live_loaded_one_fmt, elem.name)
                                    },
                                    label = {
                                        Text(
                                            "${idx + 1}. ${elem.name} (${elem.dimensions.x.toInt()}×${elem.dimensions.z.toInt()})",
                                            fontSize = 10.sp,
                                            color = Color.White
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (isLiveJsonEditing) {
                        OutlinedTextField(
                            value = editableJsonText,
                            onValueChange = { editableJsonText = it },
                            label = { Text(stringResource(R.string.export_json_edit_hint), fontSize = 10.sp) },
                            textStyle = LocalTextStyle.current.copy(
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = AppColors.Accent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .testTag("live_json_editor_text_field")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = liveEditFeedback ?: stringResource(R.string.export_json_edit_default),
                                color = AppColors.SuccessLight,
                                fontSize = 10.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    try {
                                        val updatedProj = viewModel.importProjectOrElementsFromJson(editableJsonText)
                                        liveEditFeedback = context.getString(R.string.export_json_live_applied_fmt, updatedProj.elements.size)
                                    } catch (e: Exception) {
                                        liveEditFeedback = context.getString(R.string.export_json_live_error)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .testTag("btn_apply_live_json_edits")
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.export_json_apply), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Text(
                            text = if (jsonResult.jsonContent.length > 1400) {
                                jsonResult.jsonContent.take(1400) + "\n  ...\n}"
                            } else {
                                jsonResult.jsonContent
                            },
                            color = AppColors.Accent,
                            fontSize = 11.sp,
                            lineHeight = 13.sp
                        )
                    }
                }
            }
        }

        // 5. Primary Export, Elements-Only Export & Import Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onExportJsonWithOptions(jsonOptions) },
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1.2f)
                    .height(48.dp)
                    .testTag("btn_export_json_file"),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.DataObject, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.export_op_export_json), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            Button(
                onClick = {
                    val elementsOnlyOptions = jsonOptions.copy(
                        exportMode = JsonProjectExporter.JsonExportMode.ELEMENTS_ONLY,
                        includeSceneElements = true,
                        includeElementBoundingBoxes = true
                    )
                    onExportJsonWithOptions(elementsOnlyOptions)
                },
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1.2f)
                    .height(48.dp)
                    .testTag("btn_export_elements_json_file"),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.export_json_elements_only_button), fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }

            OutlinedButton(
                onClick = onImportJsonFile,
                enabled = !isProcessing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("btn_import_json_file"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Accent)
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.export_json_import_button), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * v1.12 (P1-10) — export/import failures used to reach the user as raw
 * English exception text ("خطأ: JSONException ..."). The detail goes to
 * Logcat; the user sees a fixed Arabic message with a retry hint.
 */
private fun exportFailureMessage(context: Context, operation: String, e: Exception): String {
    android.util.Log.e("ExportStudio", "$operation failed", e)
    return context.getString(R.string.export_failure_fmt, operation)
}

package com.example.presentation.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.media.BitmapSampling
import com.example.domain.model.FinishCategory
import com.example.domain.model.MaterialFinish

enum class MaterialTarget(@StringRes val titleRes: Int) {
    CABINET(R.string.materials_target_cabinets),
    COUNTERTOP(R.string.materials_target_countertop),
    FLOOR(R.string.materials_target_floor),
    WALL(R.string.materials_target_wall)
}

/**
 * Extracts the average perceptual color from a captured camera or gallery Bitmap
 * so the user can photograph real melamine/wood/aluminum/marble samples and apply them to 3D cabinets.
 */
private fun extractDominantColorHex(bitmap: Bitmap): Long {
    val w = bitmap.width.coerceAtLeast(1)
    val h = bitmap.height.coerceAtLeast(1)
    val startX = (w * 0.25f).toInt()
    val endX = (w * 0.75f).toInt().coerceAtLeast(startX + 1)
    val startY = (h * 0.25f).toInt()
    val endY = (h * 0.75f).toInt().coerceAtLeast(startY + 1)
    val stepX = ((endX - startX) / 12).coerceAtLeast(1)
    val stepY = ((endY - startY) / 12).coerceAtLeast(1)

    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0L

    var y = startY
    while (y < endY) {
        var x = startX
        while (x < endX) {
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            rSum += r
            gSum += g
            bSum += b
            count++
            x += stepX
        }
        y += stepY
    }

    if (count == 0L) return 0xFFD4A373
    val avgR = (rSum / count).coerceIn(0, 255)
    val avgG = (gSum / count).coerceIn(0, 255)
    val avgB = (bSum / count).coerceIn(0, 255)
    return (0xFFL shl 24) or (avgR shl 16) or (avgG shl 8) or avgB
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialPickerSheet(
    customCameraMaterials: List<MaterialFinish> = emptyList(),
    onAddCustomCameraMaterial: (MaterialFinish) -> Unit = {},
    onApplyCabinetMaterial: (MaterialFinish) -> Unit,
    onApplyCountertopMaterial: (MaterialFinish) -> Unit,
    onApplyFloorMaterial: (MaterialFinish) -> Unit,
    onApplyWallFinish: (MaterialFinish) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val defaultCustomMaterialName = stringResource(R.string.materials_default_captured_name)
    var target by remember { mutableStateOf(MaterialTarget.CABINET) }
    var capturedTextureBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var customMaterialName by rememberSaveable { mutableStateOf(defaultCustomMaterialName) }

    val applyFinishToTarget: (MaterialFinish) -> Unit = { finish ->
        when (target) {
            MaterialTarget.CABINET -> onApplyCabinetMaterial(finish)
            MaterialTarget.COUNTERTOP -> onApplyCountertopMaterial(finish)
            MaterialTarget.FLOOR -> onApplyFloorMaterial(finish)
            MaterialTarget.WALL -> onApplyWallFinish(finish)
        }
    }

    val handleCapturedBitmap: (Bitmap) -> Unit = { bmp ->
        capturedTextureBitmap = BitmapSampling.recycleReplaced(capturedTextureBitmap, bmp)
        val hex = extractDominantColorHex(bmp)
        val newMat = MaterialFinish(
            id = "cam_mat_${System.currentTimeMillis()}",
            name = "$customMaterialName (#${java.lang.Long.toHexString(hex and 0xFFFFFF).uppercase()})",
            colorHex = hex,
            roughness = 0.25f,
            metallic = 0.1f,
            category = FinishCategory.WOOD
        )
        onAddCustomCameraMaterial(newMat)
        applyFinishToTarget(newMat)
    }

    // Camera live capture launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp: Bitmap? ->
        bmp?.let { handleCapturedBitmap(it) }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            cameraLauncher.launch(null)
        }
    }

    // Zero-permission Photo Picker for gallery texture images
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    BitmapSampling.decodeSampledStream(stream, 1024, 1024)?.let { bmp ->
                        handleCapturedBitmap(bmp)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    val allFinishes = remember(customCameraMaterials) {
        customCameraMaterials + MaterialFinish.ALL_FINISHES
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // v1.12 — the sheet used to open only half-expanded, hiding the
        // finishes list below the fold (same fix as CatalogBottomSheet).
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColors.Background,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.materials_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.materials_subtitle),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = AppColors.TextSecondary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Camera & Gallery Texture Capture Card (Inspired by Reference Video 2)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AppColors.Surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Accent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        capturedTextureBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(R.string.materials_captured_sample_desc),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.5.dp, AppColors.Success, RoundedCornerShape(8.dp))
                            )
                        } ?: Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.Background)
                                .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = AppColors.Accent)
                        }

                        Column {
                            Text(
                                text = stringResource(R.string.materials_camera_input_title),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = if (capturedTextureBitmap != null)
                                    stringResource(R.string.materials_captured_applied, stringResource(target.titleRes))
                                else
                                    stringResource(R.string.materials_capture_prompt),
                                color = if (capturedTextureBitmap != null) AppColors.SuccessLight else AppColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    cameraLauncher.launch(null)
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("capture_camera_material_btn")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.materials_capture_camera), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("pick_gallery_material_btn")
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(15.dp), tint = AppColors.Accent)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.materials_gallery), fontSize = 11.sp, color = AppColors.Accent)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Target selector (Cabinet / Countertop / Floor / Wall)
            Text(stringResource(R.string.materials_apply_to), color = AppColors.TextSecondary, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MaterialTarget.values().forEach { t ->
                    FilterChip(
                        selected = target == t,
                        onClick = { target = t },
                        label = { Text(stringResource(t.titleRes), fontSize = 11.sp) },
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

            // Photorealistic Generated Material Swatches (رخام، خشب، جرانيت)
            Text(
                text = stringResource(R.string.materials_swatches_title),
                color = AppColors.Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val photoSwatches = listOf(
                    Triple(
                        stringResource(R.string.materials_swatch_carrara),
                        R.drawable.img_texture_carrara_marble_1794207893112,
                        MaterialFinish.CARRARA_MARBLE
                    ),
                    Triple(
                        stringResource(R.string.materials_swatch_oak),
                        R.drawable.img_texture_natural_oak_wood_1794207893591,
                        MaterialFinish.NATURAL_OAK
                    ),
                    Triple(
                        stringResource(R.string.materials_swatch_granite),
                        R.drawable.img_texture_black_galaxy_granite_1794207894395,
                        MaterialFinish.BLACK_GRANITE
                    )
                )
                photoSwatches.forEach { (titleAr, resId, finishObj) ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.Surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Accent.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(68.dp)
                            .clickable {
                                applyFinishToTarget(finishObj)
                                onDismiss()
                            }
                            .testTag("photo_swatch_${finishObj.id}")
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                painter = painterResource(id = resId),
                                contentDescription = titleAr,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.38f)),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Text(
                                    text = titleAr,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(4.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Finishes List
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 350.dp)
            ) {
                items(allFinishes, key = { it.id }) { finish ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AppColors.Surface,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (finish.id.startsWith("cam_mat_")) AppColors.Success else AppColors.SurfaceVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                applyFinishToTarget(finish)
                                onDismiss()
                            }
                            .testTag("finish_item_${finish.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(finish.colorHex))
                                    .border(1.5.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (finish.nameRes != 0) stringResource(finish.nameRes) else finish.name,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = Color.White
                                )
                                Text(
                                    text = if (finish.id.startsWith("cam_mat_")) stringResource(R.string.materials_custom_captured) else stringResource(finish.category.titleRes),
                                    fontSize = 11.sp,
                                    color = if (finish.id.startsWith("cam_mat_")) AppColors.SuccessLight else AppColors.TextSecondary
                                )
                            }
                            Text(
                                text = stringResource(R.string.materials_apply),
                                color = AppColors.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

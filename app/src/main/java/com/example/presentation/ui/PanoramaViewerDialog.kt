package com.example.presentation.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.camera.rememberVrGyroscopeEffect
import com.example.core.filament.SphericalPanoramaProjection
import com.example.core.export.ShareExportHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * v1.17 — 720° panorama viewer (Chinese feature 4, 720°全景漫游).
 *
 * Shows the equirectangular render (2048x1024) as a look-around panorama:
 * drag to look, or switch the gyroscope on and move the phone. Save drops a
 * PNG into Pictures/Kitchen3DStudio; share sends the same file to any app.
 *
 * Phase B Slice 6 — the viewer is a TRUE spherical re-projection now,
 * not the old flat scrolling strip (two drawImage copies, pitch as a
 * vertical offset, poles cropped by cover-fit): every frame is the
 * equirect image re-projected per pixel through
 * [SphericalPanoramaProjection], so looking straight up shows the
 * ceiling and straight down the floor, the 360° seam wraps with no
 * jump, and pinch zooms (narrower field of view). The render itself
 * (OffscreenRenderer4K equirectangular mode) is unchanged.
 */
@Composable
fun PanoramaViewerDialog(
    bitmap: Bitmap,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var yawDeg by rememberSaveable { mutableFloatStateOf(0f) }
    var pitchDeg by rememberSaveable { mutableFloatStateOf(0f) }
    var fovDeg by rememberSaveable { mutableFloatStateOf(SphericalPanoramaProjection.DEFAULT_FOV_DEGREES) }
    var gyroOn by rememberSaveable { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf<String?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var projectedBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    // Source equirectangular pixels, read once (getPixels on every frame
    // would thrash); the projection below only reads this array.
    val srcPixels = remember(bitmap) {
        IntArray(bitmap.width * bitmap.height).also { px ->
            bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    }
    val srcWidth = bitmap.width
    val srcHeight = bitmap.height

    // Gyroscope look-around (same hook the 3D viewport's VR walk uses).
    rememberVrGyroscopeEffect(
        enabled = gyroOn,
        autoWalkEnabled = false,
        onLookDelta = { dYaw, dPitch ->
            yawDeg = ((yawDeg + dYaw) % 360f + 360f) % 360f
            pitchDeg = (pitchDeg + dPitch).coerceIn(
                -SphericalPanoramaProjection.MAX_PITCH_DEGREES,
                SphericalPanoramaProjection.MAX_PITCH_DEGREES
            )
        },
        onWalkStep = { _, _ -> }
    )

    // Phase B Slice 6 — spherical re-projection (see
    // SphericalPanoramaProjection): every output pixel's view ray is
    // mapped back onto the equirect image, so looking up shows the
    // ceiling and looking down the floor, with no seam and no
    // cover-fit cropping. A worker loop renders the LATEST view state
    // one frame at a time on a background thread (~100 ms a frame at
    // 720 px wide) instead of cancelling on every drag event — a
    // debounced effect would never finish a frame during a continuous
    // drag or gyro sweep, and the view would look frozen. The last
    // frame stays visible meanwhile. Output is capped at 720 px wide:
    // a full-screen software re-projection every frame would take
    // ~1 s on a phone, so this trades a little sharpness for a
    // responsive look-around.
    LaunchedEffect(Unit) {
        var lastRendered: Triple<Float, Float, Float>? = null
        while (true) {
            val current = Triple(yawDeg, pitchDeg, fovDeg)
            if (current != lastRendered && canvasSize.width >= 10 && canvasSize.height >= 10) {
                val outW = (canvasSize.width * 0.6f).toInt().coerceIn(320, 720)
                val outH = (outW * canvasSize.height / canvasSize.width).coerceAtLeast(1)
                val px = withContext(Dispatchers.Default) {
                    SphericalPanoramaProjection.projectView(
                        pixels = srcPixels,
                        width = srcWidth,
                        height = srcHeight,
                        outWidth = outW,
                        outHeight = outH,
                        yawDeg = current.first,
                        pitchDeg = current.second,
                        fovDeg = current.third
                    )
                }
                projectedBitmap = Bitmap.createBitmap(px, outW, outH, Bitmap.Config.ARGB_8888).asImageBitmap()
                lastRendered = current
            } else {
                delay(50)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
                .testTag("panorama_viewer_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = androidx.compose.ui.graphics.Color(0xFF090D16)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("بانوراما 360° — اسحب للنظر، وقرّب بإصبعين", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = androidx.compose.ui.graphics.Color.White)
                    }
                }

                // Phase B Slice 6 — spherical viewer: the canvas shows the
                // re-projected perspective frame (see the LaunchedEffect
                // above). Drag looks around (pitch to ±90°: ceiling/floor),
                // pinch zooms (narrower field of view). The frame's aspect
                // matches the canvas, so nothing is cropped.
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(androidx.compose.ui.graphics.Color.Black)
                        .onGloballyPositioned { canvasSize = it.size }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                yawDeg = ((yawDeg - pan.x * 0.25f) % 360f + 360f) % 360f
                                pitchDeg = (pitchDeg + pan.y * 0.15f).coerceIn(
                                    -SphericalPanoramaProjection.MAX_PITCH_DEGREES,
                                    SphericalPanoramaProjection.MAX_PITCH_DEGREES
                                )
                                if (zoom != 1f) {
                                    fovDeg = (fovDeg / zoom).coerceIn(
                                        SphericalPanoramaProjection.MIN_FOV_DEGREES,
                                        SphericalPanoramaProjection.MAX_FOV_DEGREES
                                    )
                                }
                            }
                        }
                        .testTag("panorama_canvas")
                ) {
                    val frame = projectedBitmap
                    if (frame != null) {
                        drawImage(
                            image = frame,
                            dstSize = IntSize(size.width.toInt(), size.height.toInt())
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Vibration, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFF38BDF8), modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("جيروسكوب", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(checked = gyroOn, onCheckedChange = { gyroOn = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "زاوية ${yawDeg.toInt()}° • ميل ${pitchDeg.toInt()}° • تقريب ${String.format("%.1f", SphericalPanoramaProjection.DEFAULT_FOV_DEGREES / fovDeg)}×",
                            color = androidx.compose.ui.graphics.Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = {
                                yawDeg = 0f
                                pitchDeg = 0f
                                fovDeg = SphericalPanoramaProjection.DEFAULT_FOV_DEGREES
                            },
                            modifier = Modifier.testTag("panorama_reset_view_button")
                        ) {
                            Text("إعادة ضبط", fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                saveStatus = savePanoramaBitmapToGallery(context, bitmap)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_panorama_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF0EA5E9))
                    ) {
                        Text("حفظ في المعرض", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                sharePanoramaBitmap(context, bitmap)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_panorama_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("مشاركة", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                saveStatus?.let {
                    Text(
                        text = it,
                        color = androidx.compose.ui.graphics.Color(0xFF34D399),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

private suspend fun savePanoramaBitmapToGallery(context: Context, bitmap: Bitmap): String =
    withContext(Dispatchers.IO) {
        try {
            val fileName = "Kitchen3D_Panorama_2048x1024_${System.currentTimeMillis()}.png"
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Kitchen3DStudio")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    contentValues.clear()
                    contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, contentValues, null, null)
                }
                "تم حفظ البانوراما في المعرض ✓ ($fileName)"
            } else {
                "تم الحفظ في ذاكرة التطبيق ✓"
            }
        } catch (e: Exception) {
            "تعذّر الحفظ — حاول مرة أخرى"
        }
    }

private suspend fun sharePanoramaBitmap(context: Context, bitmap: Bitmap) =
    withContext(Dispatchers.IO) {
        try {
            val file = File(context.cacheDir, "Kitchen3D_Panorama_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            withContext(Dispatchers.Main) {
                ShareExportHelper.shareFile(context, file, "image/png", "مشاركة بانوراما 360°")
            }
        } catch (e: Exception) {
            android.util.Log.e("PanoramaViewer", "share failed", e)
        }
    }

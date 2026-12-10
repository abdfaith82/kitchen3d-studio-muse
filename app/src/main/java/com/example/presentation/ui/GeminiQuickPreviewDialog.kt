package com.example.presentation.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.core.ai.AiApiKeyStore
import com.example.core.ai.AiImageFailure
import com.example.core.ai.AiImageResult
import com.example.core.ai.AiProvider
import com.example.core.ai.GeminiImagePreviewClient
import com.example.core.export.ShareExportHelper
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Gemini quick preview v2.3 — "معاينة سريعة بجيميناي".
 *
 * Flow: capture the live Filament view with PixelCopy (no re-render) ->
 * send ONLY the screenshot JPEG to Gemini image generation -> show the
 * returned image with an honest AI label -> save to Downloads on demand.
 * The .gltf file and all project data stay on the device; only the
 * screenshot leaves it, and only to generativelanguage.googleapis.com.
 *
 * Honesty, in the UI itself: the key is free to create in AI Studio, but
 * image generation through the Gemini API is PAID (about $0.034 per
 * preview with Nano Banana 2.1; Google's official pricing pages list
 * Free Tier "Not available" for every Nano Banana image model as of
 * 2026-12-10). Free image generation exists only inside the consumer
 * Gemini app / Flow, not through an API key. A free key without billing
 * fails here with a plain Arabic explanation (BILLING_REQUIRED), never
 * a raw English error — and the key is never logged or shown.
 *
 * All user-facing text is hardcoded Arabic literals, like the top-bar
 * `labelText` actions: adding R.string keys would require all 11
 * locales for the StringsParityTest.
 */
private enum class GeminiPreviewPhase {
    NEEDS_KEY, CAPTURING, LOADING, SUCCESS, ERROR
}

private const val TAG = "GeminiQuickPreview"
private const val AI_STUDIO_KEY_URL = "https://aistudio.google.com/apikey"

@Composable
fun GeminiQuickPreviewDialog(
    surfaceView: SurfaceView?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(GeminiPreviewPhase.NEEDS_KEY) }
    var apiKeyInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // Which failure produced the error view: a wrong key (or one without
    // billing) needs a "change the key" way out, not just a retry.
    var lastFailure by remember { mutableStateOf<AiImageFailure?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewModel by remember { mutableStateOf("") }
    var savedPath by remember { mutableStateOf<String?>(null) }

    // Local helpers first: every composable below calls them, and a local
    // fun referenced before its declaration fails the build.
    fun fail(kind: AiImageFailure, detail: String?) {
        if (detail != null) Log.e(TAG, "Gemini preview failed: $kind ($detail)")
        lastFailure = kind
        errorMessage = when (kind) {
            AiImageFailure.INVALID_KEY ->
                "المفتاح غير صحيح — تحقق من نسخه كاملاً من AI Studio والصقه مجدداً."
            AiImageFailure.BILLING_REQUIRED ->
                "توليد الصور عبر مفتاح API مدفوع (نحو 0.034 دولار للصورة) — فعّل الفوترة في Google Cloud لمشروع المفتاح، أو جرّب مجانًا داخل تطبيق Gemini."
            AiImageFailure.QUOTA_EXCEEDED ->
                "بلغت حد الاستخدام اليومي — جرّب لاحقًا أو غدًا."
            AiImageFailure.NETWORK ->
                "تعذّر الاتصال بالإنترنت. تحقق من الاتصال ثم حاول مجدداً."
            AiImageFailure.TIMEOUT ->
                "انتهت مهلة التوليد (قد تستغرق الصورة دقائق). حاول مجدداً."
            AiImageFailure.EMPTY_RESPONSE ->
                "أرجع النموذج استجابة بلا صورة. حاول مجدداً."
            AiImageFailure.MODEL_UNAVAILABLE ->
                "نماذج توليد الصور غير متاحة حالياً. حاول مجدداً بعد قليل."
            AiImageFailure.SERVER_ERROR ->
                "تعذّر التوليد حالياً (خطأ من الخدمة). حاول مجدداً."
        }
        phase = GeminiPreviewPhase.ERROR
    }

    fun generateFromScreenshot(jpegBytes: ByteArray) {
        val key = AiApiKeyStore.loadApiKey(appContext, AiProvider.GEMINI)
        if (key.isNullOrBlank()) {
            phase = GeminiPreviewPhase.NEEDS_KEY
            return
        }
        phase = GeminiPreviewPhase.LOADING
        scope.launch {
            when (val result = GeminiImagePreviewClient.generatePreview(jpegBytes, key)) {
                is AiImageResult.Success -> {
                    val bitmap = BitmapFactory.decodeByteArray(
                        result.imageBytes, 0, result.imageBytes.size
                    )
                    if (bitmap == null) {
                        fail(AiImageFailure.EMPTY_RESPONSE, null)
                    } else {
                        previewBytes = result.imageBytes
                        previewBitmap = bitmap
                        previewModel = result.modelUsed
                        savedPath = null
                        phase = GeminiPreviewPhase.SUCCESS
                    }
                }
                is AiImageResult.Failure -> fail(result.kind, result.detail)
            }
        }
    }

    fun captureAndGenerate() {
        val view = surfaceView
        if (view == null || view.width <= 0 || view.height <= 0 ||
            view.holder.surface?.isValid != true
        ) {
            errorMessage = "العرض الحي Filament غير مفعّل حالياً — فعّله من شريط العرض (زر Filament) ثم أعد المحاولة."
            phase = GeminiPreviewPhase.ERROR
            return
        }
        phase = GeminiPreviewPhase.CAPTURING
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(view, bitmap, { copyResult ->
            if (copyResult != PixelCopy.SUCCESS) {
                Log.e(TAG, "PixelCopy failed: $copyResult")
                errorMessage = "تعذّر التقاط العرض الحي (رمز $copyResult) — أعد المحاولة."
                phase = GeminiPreviewPhase.ERROR
                return@request
            }
            val scaled = scaleToMaxWidth(bitmap, 1024)
            val out = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)) {
                errorMessage = "تعذّر تجهيز لقطة العرض الحي — أعد المحاولة."
                phase = GeminiPreviewPhase.ERROR
                return@request
            }
            generateFromScreenshot(out.toByteArray())
        }, Handler(Looper.getMainLooper()))
    }

    fun savePreview() {
        val bytes = previewBytes ?: return
        try {
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val cacheFile = File(appContext.cacheDir, "gemini_preview_$timeStamp.png")
            FileOutputStream(cacheFile).use { it.write(bytes) }
            val path = ShareExportHelper.copyToDownloads(appContext, cacheFile, "image/png")
            savedPath = path ?: "تعذّر الحفظ في التنزيلات."
        } catch (e: Exception) {
            Log.e(TAG, "Saving Gemini preview failed", e)
            savedPath = "تعذّر الحفظ في التنزيلات."
        }
    }

    fun openApiKeyPage() {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(AI_STUDIO_KEY_URL))
            )
        } catch (e: Exception) {
            Log.e(TAG, "Opening AI Studio key page failed", e)
            errorMessage = "تعذّر فتح المتصفح — افتح بنفسك: $AI_STUDIO_KEY_URL"
            phase = GeminiPreviewPhase.ERROR
        }
    }

    // Auto-start: a saved key goes straight to capture; otherwise the
    // key-setup view opens.
    LaunchedEffect(Unit) {
        if (AiApiKeyStore.hasApiKey(appContext, AiProvider.GEMINI)) {
            captureAndGenerate()
        } else {
            phase = GeminiPreviewPhase.NEEDS_KEY
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                Text(
                    text = "معاينة سريعة بجيميناي",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            Text(
                text = "معاينة ذكاء اصطناعي — قد تختلف التفاصيل عن النموذج الحقيقي، وليست رندرًا دقيقًا.",
                fontSize = 12.sp,
                color = AppColors.WarningLight
            )

            when (phase) {
                GeminiPreviewPhase.NEEDS_KEY -> {
                    Text(
                        text = "تحتاج مفتاح Gemini API مجاني من Google AI Studio. المفتاح نفسه مجاني، لكن توليد الصور عبر API مدفوع (نحو 0.034 دولار للصورة) ويتطلب تفعيل الفوترة — التوليد المجاني موجود فقط داخل تطبيق Gemini. يُحفظ المفتاح مشفّراً على جهازك فقط ولا يُرسل إلا إلى Google.",
                        fontSize = 12.sp,
                        color = AppColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it.trim() },
                        label = { Text("مفتاح Gemini API") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (apiKeyInput.isBlank()) {
                                    errorMessage = "الصق المفتاح أولاً."
                                    phase = GeminiPreviewPhase.ERROR
                                } else if (AiApiKeyStore.saveApiKey(appContext, AiProvider.GEMINI, apiKeyInput)) {
                                    apiKeyInput = ""
                                    captureAndGenerate()
                                } else {
                                    errorMessage = "تعذّر حفظ المفتاح على الجهاز — أعد المحاولة."
                                    phase = GeminiPreviewPhase.ERROR
                                }
                            },
                            enabled = apiKeyInput.isNotBlank()
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Text("حفظ المفتاح والمتابعة", modifier = Modifier.padding(start = 6.dp))
                        }
                        OutlinedButton(onClick = { openApiKeyPage() }) {
                            Text("الحصول على مفتاح")
                        }
                    }
                }
                GeminiPreviewPhase.CAPTURING -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("جارٍ التقاط العرض الحي…", modifier = Modifier.padding(start = 12.dp))
                    }
                }
                GeminiPreviewPhase.LOADING -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("جارٍ توليد المعاينة… قد تستغرق دقيقة.", modifier = Modifier.padding(start = 12.dp))
                    }
                }
                GeminiPreviewPhase.SUCCESS -> {
                    val bitmap = previewBitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "معاينة جيميناي للمطبخ",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (previewModel.isNotBlank()) {
                        Text(
                            text = "النموذج: $previewModel",
                            fontSize = 11.sp,
                            color = AppColors.TextSecondary
                        )
                    }
                    if (savedPath != null) {
                        Text(
                            text = "تم الحفظ في $savedPath",
                            fontSize = 12.sp,
                            color = AppColors.SuccessLight
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { savePreview() }) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Text("حفظ في التنزيلات", modifier = Modifier.padding(start = 6.dp))
                        }
                        OutlinedButton(onClick = { captureAndGenerate() }) {
                            Text("توليد معاينة جديدة")
                        }
                    }
                }
                GeminiPreviewPhase.ERROR -> {
                    Text(
                        text = errorMessage ?: "حدث خطأ غير متوقع.",
                        fontSize = 13.sp,
                        color = AppColors.ErrorLight
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { captureAndGenerate() }) {
                            Text("إعادة المحاولة")
                        }
                        // A wrong key (or one without billing) will fail
                        // again on retry — offer the key form instead.
                        if (lastFailure == AiImageFailure.INVALID_KEY ||
                            lastFailure == AiImageFailure.BILLING_REQUIRED
                        ) {
                            OutlinedButton(onClick = { phase = GeminiPreviewPhase.NEEDS_KEY }) {
                                Text("تغيير المفتاح")
                            }
                        }
                        TextButton(onClick = onDismiss) { Text("إغلاق") }
                    }
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) { Text("إغلاق") }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/** Downscale keeping the aspect ratio; the API input is ~1024px on the long edge. */
private fun scaleToMaxWidth(bitmap: Bitmap, maxWidth: Int): Bitmap {
    if (bitmap.width <= maxWidth) return bitmap
    val ratio = maxWidth.toFloat() / bitmap.width.toFloat()
    val height = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
}

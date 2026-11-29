package com.example.core.filament.spike

import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Phase B Slice 1 — the spike screen. A full-screen SurfaceView driven by
 * [FilamentSpikeRenderer], with a status line that says exactly what
 * happened (initializing / running with frame count / failed + reason).
 * This is a debug screen only: it is reachable from the Render Studio
 * dialog's "Filament" chip while [FilamentSpikeConfig.ENABLED] is true,
 * and it does not replace any existing view.
 */
@Composable
fun FilamentSpikeScreen(onDismiss: () -> Unit) {
    // The renderer needs no Context; it is created once per screen.
    val renderer = remember { FilamentSpikeRenderer() }
    val status by renderer.status.collectAsState()

    DisposableEffect(renderer) {
        onDispose { renderer.destroy() }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF090D16),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Filament Spike ${FilamentSpikeConfig.FILAMENT_VERSION}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = when (val s = status) {
                        is FilamentSpikeRenderer.Status.Initializing -> "جارٍ التهيئة…"
                        is FilamentSpikeRenderer.Status.Running -> "يعمل • ${s.framesRendered} إطار"
                        is FilamentSpikeRenderer.Status.Failed -> "فشل"
                    },
                    color = when (status) {
                        is FilamentSpikeRenderer.Status.Failed -> Color(0xFFFCA5A5)
                        is FilamentSpikeRenderer.Status.Running -> Color(0xFF86EFAC)
                        else -> Color(0xFFFBBF24)
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("filament_spike_status"),
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("filament_spike_close_btn")) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = Color.White)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black),
            ) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceView(ctx).also { surfaceView ->
                            surfaceView.holder.addCallback(renderer)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                val failure = (status as? FilamentSpikeRenderer.Status.Failed)?.message
                if (failure != null) {
                    Text(
                        text = "سبب الفشل: $failure",
                        color = Color(0xFFFCA5A5),
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("filament_spike_error"),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                Text(
                    text = "المتوقع: صندوق خشبي (خزانة 60×90×60 سم) على أرضية رمادية، " +
                        "سماء متدرجة، وظل الشمس على الأرض. إن ظهر الصندوق والظل " +
                        "فالمحرك يعمل — وهذه أول صورة Filament حقيقية في التطبيق.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "IBL + شمس بظلال • مادة lit تُترجم أثناء التشغيل (filamat) • R8 مفعّل",
                    color = Color(0xFF64748B),
                    fontSize = 11.sp,
                )
            }
        }
    }
}

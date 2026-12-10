package com.example.core.filament.live

import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.camera.CameraMode
import com.example.core.geometry.GrowthTourEngine
import com.example.presentation.viewmodel.KitchenEditorUiState

/**
 * Phase B Slice 3 — the Filament live viewport composable.
 *
 * Replaces the old Canvas projector inside Viewport3D while the Filament
 * flag is on. The scene is rebuilt only when the project or the sun
 * changes; the camera is updated on every orbit/pinch frame (a cheap
 * lookAt, no scene rebuild).
 *
 * The old gestures keep working: the orbit/pinch pointerInput lives on
 * Viewport3D's outer Box and the SurfaceView does not consume touches.
 * Tap-to-select and the gizmo bar do NOT work in this view yet — the
 * hit-test cache belongs to the Canvas projector — so Viewport3D hides
 * the gizmo bar while the Filament view is active. Selection itself is
 * untouched (2D view, menus and dialogs still select normally).
 *
 * If the renderer reports [FilamentKitchenRenderer.Status.Failed],
 * [onFilamentFailed] fires once and Viewport3D falls back to the old
 * Canvas view automatically — the user sees the old view plus the
 * failure reason in the status line, never a black screen.
 */
@Composable
fun FilamentLiveView(
    state: KitchenEditorUiState,
    onFilamentFailed: (String) -> Unit,
    modifier: Modifier = Modifier,
    // v2.3 — Gemini quick preview captures this SurfaceView with
    // PixelCopy; the callback fires once when the view is created.
    onSurfaceViewReady: ((SurfaceView) -> Unit)? = null,
) {
    // Phase F Slice 1 — the renderer needs the application context for
    // the bundled HDRI + PBR texture assets (hoisted above remember:
    // no @Composable calls inside a remember calculation).
    val appContext = LocalContext.current.applicationContext
    val renderer = remember { FilamentKitchenRenderer(appContext) }
    val status by renderer.status.collectAsState()

    DisposableEffect(renderer) {
        onDispose { renderer.destroy() }
    }

    // Same visible-element filtering as Viewport3D (hidden layers + growth tour).
    val room = state.project.room
    val elements = remember(state.project.elements, state.hiddenLayers, state.growthShownCount) {
        val visible = state.project.elements.filter { it.isVisible && it.layer !in state.hiddenLayers }
        val growthCount = state.growthShownCount
        if (growthCount != null) GrowthTourEngine.buildOrder(visible).take(growthCount) else visible
    }

    // Phase B Slice 5 — the scene rebuilds when the sun changes too:
    // its lux (0 at night switches the sun off) and the ceiling, which
    // is only included for the walk camera (inside the room), where it
    // is the sun-through-window model. The orbit view stays a
    // ceiling-less cutaway.
    val sceneParts = remember(
        elements, room,
        state.sunAzimuthDeg, state.sunElevationDeg, state.sunIntensityLux, state.cameraMode,
        // Phase F Slice 2 — the tier decides boxes vs detailed models.
        state.photorealQuality,
    ) {
        FilamentLiveSceneMapper.buildSceneParts(
            room = room,
            elements = elements,
            sunAzimuthDeg = state.sunAzimuthDeg,
            sunElevationDeg = state.sunElevationDeg,
            sunIntensityLux = state.sunIntensityLux,
            includeCeiling = state.cameraMode == CameraMode.FIRST_PERSON_WALK,
            quality = state.photorealQuality,
            // Live-view chandelier fix (2026-12-06): the chandelier's
            // real parts render at LOW too (its carcass is skipped).
            chandelierDetailsAtLow = true,
        )
    }
    val camera = remember(
        room,
        state.cameraMode,
        state.cameraYaw,
        state.cameraPitch,
        state.cameraZoom,
        state.cameraPanX,
        state.cameraPanY,
        state.walkCameraPosition,
        state.walkLookYaw,
        state.walkLookPitch,
        state.isCameraTweening,
    ) {
        FilamentLiveSceneMapper.buildCamera(
            room = room,
            cameraMode = state.cameraMode,
            yawDeg = state.cameraYaw,
            pitchDeg = state.cameraPitch,
            zoom = state.cameraZoom,
            panXMm = state.cameraPanX,
            panYMm = state.cameraPanY,
            walkPositionMm = state.walkCameraPosition,
            walkLookYawDeg = state.walkLookYaw,
            walkLookPitchDeg = state.walkLookPitch,
            isTweening = state.isCameraTweening,
        )
    }

    LaunchedEffect(sceneParts) { renderer.setSceneParts(sceneParts) }
    LaunchedEffect(camera) { renderer.setCamera(camera) }
    // Phase F Slice 1 — photoreal quality tier (SSAO / bloom / MSAA).
    // Phase F Slice 4 — the DOF toggle rides along: setDofEnabled
    // first, so applyQuality sees the fresh toggle when setQuality
    // applies it (both call applyQuality; the second call applies the
    // final consistent state).
    LaunchedEffect(state.photorealQuality, state.dofEnabled) {
        renderer.setDofEnabled(state.dofEnabled)
        renderer.setQuality(state.photorealQuality)
    }
    LaunchedEffect(status) {
        val failed = status as? FilamentKitchenRenderer.Status.Failed
        if (failed != null) onFilamentFailed(failed.message)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).also { surfaceView ->
                    surfaceView.holder.addCallback(renderer)
                    onSurfaceViewReady?.invoke(surfaceView)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        // Status pill: init time (ms) is the evidence for the runtime
        // filamat decision — the phone pass should report this number.
        Text(
            text = when (val s = status) {
                is FilamentKitchenRenderer.Status.Initializing -> "جارٍ تهيئة Filament…"
                is FilamentKitchenRenderer.Status.Running ->
                    "Filament • ${s.framesRendered} إطار • تهيئة ${s.initMs}ms • ${sceneParts.parts.size} جزء • ${sceneParts.models.size} نموذج"
                is FilamentKitchenRenderer.Status.Failed -> "فشل Filament — عودة للعرض القديم"
            },
            color = when (status) {
                is FilamentKitchenRenderer.Status.Failed -> Color(0xFFFCA5A5)
                is FilamentKitchenRenderer.Status.Running -> Color(0xFF86EFAC)
                else -> Color(0xFFFBBF24)
            },
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .testTag("filament_live_status"),
        )
    }
}

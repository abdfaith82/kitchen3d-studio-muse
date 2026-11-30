package com.example.presentation.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.media.BitmapSampling
import com.example.core.filament.*
import com.example.core.filament.spike.FilamentSpikeConfig
import com.example.core.filament.spike.FilamentSpikeScreen
import com.example.core.geometry.WallGeometryCutter
import com.example.core.math.Vector3
import com.example.domain.model.WallSide
import com.example.presentation.ui.RealisticKitchenRenderer3D.renderCabinetRealisticDetails
import com.example.presentation.ui.RealisticKitchenRenderer3D.renderCeilingAndBacksplashLighting
import com.example.presentation.ui.RealisticKitchenRenderer3D.renderRealisticFloor
import com.example.presentation.viewmodel.KitchenEditorUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.*

private enum class CinematicCameraShot(
    val titleRes: Int,
    val yaw: Float,
    val pitch: Float,
    val distanceFactor: Float,
    val fovDeg: Float
) {
    HERO_EYE_LEVEL(R.string.render_shot_hero, 32f, 18f, 1.28f, 44f),
    WIDE_ARCHITECTURAL(R.string.render_shot_wide, 42f, 28f, 1.42f, 50f),
    ISLAND_FOCUS(R.string.render_shot_island, 18f, 22f, 1.08f, 40f),
    CORNER_DRAMATIC(R.string.render_shot_corner, -36f, 20f, 1.25f, 45f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RenderStudioDialogContent(
    state: KitchenEditorUiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Default to Tab 0 = Dedicated 4K Cinematic Render Studio Screen
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    // Phase B Slice 1 — Filament feasibility spike entry point.
    var showFilamentSpike by remember { mutableStateOf(false) }
    // Phase D Slice 1 (audit F7) — short titles + icons in a scrollable row:
    // 5 long titles in a fixed PrimaryTabRow clipped on 360dp phones, so the
    // Lighting and Camera tabs were unreadable. ScrollableTabRow keeps every
    // tab reachable; the short titles fit even without scrolling.
    val tabTitles = listOf(
        R.string.render_tab_studio,
        R.string.render_tab_lighting,
        R.string.render_tab_camera,
        R.string.render_tab_materials,
        R.string.render_tab_archviz
    )
    val tabIcons = listOf(
        Icons.Default.Movie,
        Icons.Default.Lightbulb,
        Icons.Default.CameraAlt,
        Icons.Default.Palette,
        Icons.Default.DataObject
    )

    val deviceSpec = remember { DeviceProfiler.profile(context) }
    var qualityLevel by rememberSaveable(stateSaver = enumStateSaver(QualityLevel.entries)) { mutableStateOf(deviceSpec.recommendedQuality) }

    // Active Cinematic Mood Preset (defaults to Architectural Ultra 8K)
    var activeMoodPreset by rememberSaveable(stateSaver = enumStateSaver(CinematicMoodPreset.entries)) { mutableStateOf(CinematicMoodPreset.ARCHITECTURAL_ULTRA_8K) }

    // v1.12 (P1-4) — the last Cinematic Pro setup the user applied. Its lens,
    // exposure, grain and post values seed this studio instead of being
    // silently dropped; the mood preset below remains the fallback.
    val cinematicPost = state.appliedCinematicSettings?.toPostProcessConfig()
    val cinematicLensFov = state.appliedCinematicSettings?.lens?.verticalFovDeg
    val cinematicExposureEv = state.appliedCinematicSettings?.exposureEv ?: 0f

    // Lighting parameters (synced when a preset is tapped, or fine-tuned manually)
    var sunAzimuth by rememberSaveable { mutableFloatStateOf(activeMoodPreset.sunAzimuth) }
    var sunElevation by rememberSaveable { mutableFloatStateOf(activeMoodPreset.sunElevation) }
    var sunLux by rememberSaveable { mutableFloatStateOf(activeMoodPreset.sunIntensityLux) }
    var sunKelvin by rememberSaveable { mutableFloatStateOf(activeMoodPreset.sunTempKelvin) }
    var selectedEnvPreset by rememberSaveable(stateSaver = enumStateSaver(EnvironmentPreset.entries)) { mutableStateOf(activeMoodPreset.envPreset) }

    // Under-Cabinet LED parameters
    var isLedEnabled by rememberSaveable { mutableStateOf(activeMoodPreset.ledEnabled) }
    var ledKelvin by rememberSaveable { mutableFloatStateOf(activeMoodPreset.ledTempKelvin) }
    var ledLumens by rememberSaveable { mutableFloatStateOf(activeMoodPreset.ledFluxLumens) }

    // Camera & Cinematic Lens parameters
    var previewYaw by rememberSaveable { mutableFloatStateOf(state.cameraYaw) }
    var previewPitch by rememberSaveable { mutableFloatStateOf(state.cameraPitch.coerceIn(10f, 45f)) }
    var previewDistanceFactor by rememberSaveable { mutableFloatStateOf(1.28f) }
    var previewFovDeg by rememberSaveable { mutableFloatStateOf(cinematicLensFov ?: 44f) }
    var selectedCameraShot by rememberSaveable(stateSaver = enumStateSaver(CinematicCameraShot.entries)) { mutableStateOf(CinematicCameraShot.HERO_EYE_LEVEL) }

    var aperture by rememberSaveable { mutableFloatStateOf(activeMoodPreset.apertureFStop) }
    var shutterSpeedFrac by rememberSaveable { mutableFloatStateOf(60f) }
    var iso by rememberSaveable { mutableFloatStateOf(activeMoodPreset.iso) }
    var useAces by rememberSaveable { mutableStateOf(true) }

    // Cinematic Post-Processing parameters (v1.12: seeded from Cinematic Pro when applied)
    var bloomIntensity by rememberSaveable { mutableFloatStateOf(cinematicPost?.bloomIntensity ?: activeMoodPreset.postConfig.bloomIntensity) }
    var vignetteStrength by rememberSaveable { mutableFloatStateOf(cinematicPost?.vignetteStrength ?: activeMoodPreset.postConfig.vignetteStrength) }
    var warmthShift by rememberSaveable { mutableFloatStateOf(cinematicPost?.warmthShift ?: activeMoodPreset.postConfig.warmthShift) }
    var contrastBoost by rememberSaveable { mutableFloatStateOf(cinematicPost?.contrastBoost ?: activeMoodPreset.postConfig.contrastBoost) }
    var cinematicLetterbox by rememberSaveable { mutableStateOf(cinematicPost?.cinematicLetterbox ?: activeMoodPreset.postConfig.cinematicLetterbox) }
    var includeCountertopStaging by rememberSaveable { mutableStateOf(cinematicPost?.includeCountertopStaging ?: activeMoodPreset.postConfig.includeCountertopStaging) }
    var filmGrain by rememberSaveable { mutableFloatStateOf(cinematicPost?.filmGrain ?: 0f) }

    // Offscreen 4K Render state (Default to UHD_4K so the user gets 4K cinematic output out-of-the-box)
    var selectedResolution by rememberSaveable(stateSaver = enumStateSaver(RenderResolutionPreset.entries)) { mutableStateOf(RenderResolutionPreset.UHD_4K) }
    // v1.11: 2x2 jittered anti-aliasing (photographic edges) — on by default;
    // the parallel tile renderer pays for its 4x ray cost.
    var enableAntiAliasing by rememberSaveable { mutableStateOf(true) }
    var isRendering by remember { mutableStateOf(false) }
    // v1.12 (P1-1) — the running render job, so it can be cancelled.
    var renderJob by remember { mutableStateOf<Job?>(null) }
    // v1.12 (P1-2) — the size this device will actually render. Slice 7:
    // the UI no longer keeps its own 8K→4K rule — it calls the renderer's
    // heap guard, so the chip, button and progress text always agree
    // with the real render size.
    val effectiveSize: Pair<Int, Int> = remember(selectedResolution) {
        // Phase B Slice 7 — dimension truth: use the renderer's own heap
        // guard instead of a second hand-rolled rule, so the chip, the
        // button and the progress text can never disagree with the render.
        OffscreenRenderer4K.resolveRenderSize(selectedResolution, equirectangular = false)
    }
    val is8kFallback = selectedResolution == RenderResolutionPreset.UHD_8K &&
        effectiveSize.first < selectedResolution.width
    // Slice 4 — kept: the in-progress cancel button below calls this.
    // (Hub-level dismiss cancels the render via the dialog scope instead.)
    fun cancelRender() {
        renderJob?.cancel()
        renderJob = null
        isRendering = false
    }
    var renderProgress by remember { mutableStateOf<RenderProgress?>(null) }
    var lastRenderResult by remember { mutableStateOf<RenderResult?>(null) }
    var showRenderedOutputView by rememberSaveable { mutableStateOf(false) }
    var gallerySaveStatus by remember { mutableStateOf<String?>(null) }
    // v1.17 — panorama state + daylight hour + false-colour brightness map.
    var panoramaBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPanorama by remember { mutableStateOf(false) }
    var daylightHour by rememberSaveable { mutableFloatStateOf(12f) }
    var showFalseColor by rememberSaveable { mutableStateOf(false) }
    var falseColorBitmap by remember { mutableStateOf<Bitmap?>(null) }
    // Phase E step 6 sub-slice 1: the dialog used to hold up to 3 big
    // bitmaps (4K render + panorama + false-colour) and never recycle
    // any of them. Recycle all three when the dialog leaves composition.
    DisposableEffect(Unit) {
        onDispose {
            BitmapSampling.recycleIfLive(lastRenderResult?.bitmap)
            BitmapSampling.recycleIfLive(panoramaBitmap)
            BitmapSampling.recycleIfLive(falseColorBitmap)
        }
    }
    LaunchedEffect(showFalseColor, lastRenderResult) {
        if (showFalseColor && lastRenderResult != null) {
            val freshFalseColor = withContext(Dispatchers.Default) {
                FalseColorBrightnessMap.applyToBitmap(lastRenderResult!!.bitmap)
            }
            falseColorBitmap = BitmapSampling.recycleReplaced(falseColorBitmap, freshFalseColor)
        }
    }

    fun applyMoodPreset(preset: CinematicMoodPreset) {
        activeMoodPreset = preset
        sunAzimuth = preset.sunAzimuth
        sunElevation = preset.sunElevation
        sunLux = preset.sunIntensityLux
        sunKelvin = preset.sunTempKelvin
        selectedEnvPreset = preset.envPreset
        isLedEnabled = preset.ledEnabled
        ledKelvin = preset.ledTempKelvin
        ledLumens = preset.ledFluxLumens
        aperture = preset.apertureFStop
        iso = preset.iso
        bloomIntensity = preset.postConfig.bloomIntensity
        vignetteStrength = preset.postConfig.vignetteStrength
        warmthShift = preset.postConfig.warmthShift
        contrastBoost = preset.postConfig.contrastBoost
        cinematicLetterbox = preset.postConfig.cinematicLetterbox
        includeCountertopStaging = preset.postConfig.includeCountertopStaging
        filmGrain = preset.postConfig.filmGrain
    }

    fun triggerCinematicRender() {
        if (isRendering) return
        isRendering = true
        renderProgress = null
        gallerySaveStatus = null
        // v1.12 (P1-1) — keep the Job so the render can be cancelled, and
        // reset isRendering in finally: a thrown render used to leave the
        // dialog permanently locked (no close, no retry).
        renderJob = scope.launch {
            try {
            val room = state.project.room
            val elements = state.project.elements.filter { it.isVisible }

            val distance = max(room.widthMm, room.depthMm) * previewDistanceFactor
            val yawRad = Math.toRadians(previewYaw.toDouble()).toFloat()
            val pitchRad = Math.toRadians(previewPitch.toDouble()).toFloat()
            val roomCenter = Vector3(room.widthMm * 0.5f, room.heightMm * 0.34f, room.depthMm * 0.5f)

            val eye = Vector3(
                roomCenter.x + distance * cos(pitchRad) * sin(yawRad),
                (roomCenter.y + distance * sin(pitchRad)).coerceAtLeast(220f),
                roomCenter.z + distance * cos(pitchRad) * cos(yawRad)
            )

            val ledStrips = UnderCabinetLedGenerator.generateLedStrips(
                elements = elements,
                colorTempKelvin = ledKelvin,
                lumensPerMeter = ledLumens,
                isEnabled = isLedEnabled
            )

            val exposure = CameraExposure(
                apertureFNumber = aperture,
                shutterSpeedSeconds = 1.0f / shutterSpeedFrac,
                iso = iso,
                evCompensation = cinematicExposureEv,
                useAcesToneMapping = useAces
            )

            val sun = DirectionalSunLight(
                azimuthDegrees = sunAzimuth,
                elevationDegrees = sunElevation,
                colorTemperatureKelvin = sunKelvin,
                illuminanceLux = sunLux
            )

            val postConfig = CinematicPostProcessConfig(
                bloomIntensity = bloomIntensity,
                vignetteStrength = vignetteStrength,
                warmthShift = warmthShift,
                contrastBoost = contrastBoost,
                cinematicLetterbox = cinematicLetterbox,
                includeCountertopStaging = includeCountertopStaging,
                filmGrain = filmGrain,
                // v1.13 — the Cinematic Pro aperture reaches the export as a
                // real depth-of-field blur (null when no cinematic settings
                // were applied, so plain renders are unchanged).
                depthOfField = cinematicPost?.depthOfField
            )

            val res = OffscreenRenderer4K.renderScene(
                context = context,
                room = room,
                elements = elements,
                cameraEye = eye,
                cameraTarget = roomCenter,
                fovDegrees = previewFovDeg,
                sunLight = sun,
                envPreset = selectedEnvPreset,
                ledStrips = ledStrips,
                exposure = exposure,
                resolutionPreset = selectedResolution,
                postProcessConfig = postConfig,
                enableAntiAliasing = enableAntiAliasing,
                onProgress = { prog ->
                    renderProgress = prog
                }
            )
            BitmapSampling.recycleIfLive(lastRenderResult?.bitmap)
            lastRenderResult = res
            showRenderedOutputView = true
            } finally {
                isRendering = false
            }
        }
    }

    // v1.17 — 360° panorama: same sun/LED/exposure as the cinematic render,
    // but the camera sits at eye level in the room centre and the renderer
    // traces an equirectangular image instead of a perspective one.
    fun triggerPanoramaRender() {
        if (isRendering || isRenderingPanorama) return
        isRenderingPanorama = true
        renderProgress = null
        gallerySaveStatus = null
        renderJob = scope.launch {
            try {
                val room = state.project.room
                val elements = state.project.elements.filter { it.isVisible }
                val roomCenter = Vector3(room.widthMm * 0.5f, room.heightMm * 0.34f, room.depthMm * 0.5f)

                val ledStrips = UnderCabinetLedGenerator.generateLedStrips(
                    elements = elements,
                    colorTempKelvin = ledKelvin,
                    lumensPerMeter = ledLumens,
                    isEnabled = isLedEnabled
                )

                val exposure = CameraExposure(
                    apertureFNumber = aperture,
                    shutterSpeedSeconds = 1.0f / shutterSpeedFrac,
                    iso = iso,
                    evCompensation = cinematicExposureEv,
                    useAcesToneMapping = useAces
                )

                val sun = DirectionalSunLight(
                    azimuthDegrees = sunAzimuth,
                    elevationDegrees = sunElevation,
                    colorTemperatureKelvin = sunKelvin,
                    illuminanceLux = sunLux
                )

                val postConfig = CinematicPostProcessConfig(
                    bloomIntensity = bloomIntensity,
                    vignetteStrength = vignetteStrength,
                    warmthShift = warmthShift,
                    contrastBoost = contrastBoost,
                    cinematicLetterbox = false,
                    includeCountertopStaging = includeCountertopStaging,
                    filmGrain = filmGrain,
                    depthOfField = null
                )

                val res = OffscreenRenderer4K.renderScene(
                    context = context,
                    room = room,
                    elements = elements,
                    cameraEye = PanoramaEngine.panoramaEye(room.widthMm, room.depthMm),
                    cameraTarget = roomCenter,
                    fovDegrees = previewFovDeg,
                    sunLight = sun,
                    envPreset = selectedEnvPreset,
                    ledStrips = ledStrips,
                    exposure = exposure,
                    resolutionPreset = selectedResolution,
                    postProcessConfig = postConfig,
                    enableAntiAliasing = enableAntiAliasing,
                    equirectangular = true,
                    onProgress = { prog ->
                        renderProgress = prog
                    }
                )
                panoramaBitmap = BitmapSampling.recycleReplaced(panoramaBitmap, res.bitmap)
            } finally {
                isRenderingPanorama = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                                title = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = AppColors.WarningDark.copy(alpha = 0.22f),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Warning)
                                        ) {
                                            Text(
                                                text = "4K / 8K",
                                                color = AppColors.WarningLight,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        Column {
                                            Text(
                                                stringResource(R.string.render_header_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                            Text(
                                                stringResource(R.string.render_header_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = AppColors.TextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                },

                                actions = {
                                    AssistChip(
                                        // v1.12 — the chip used to be a dead button showing the
                                        // requested size; it now shows the effective render size
                                        // and taps cycle through the resolutions.
                                        onClick = {
                                            val all = RenderResolutionPreset.entries
                                            selectedResolution = all[(all.indexOf(selectedResolution) + 1) % all.size]
                                        },
                                        label = {
                                            Text(
                                                "${effectiveSize.first}×${effectiveSize.second}",
                                                fontSize = 11.sp,
                                                color = AppColors.Accent,
                                                fontWeight = FontWeight.Bold
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.HighQuality,
                                                contentDescription = null,
                                                tint = AppColors.Accent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = AppColors.Surface
                                        )
                                    )
                                    // Phase B Slice 1 — Filament spike entry (debug only).
                                    if (FilamentSpikeConfig.ENABLED) {
                                        AssistChip(
                                            onClick = { showFilamentSpike = true },
                                            label = {
                                                Text(
                                                    "Filament",
                                                    fontSize = 11.sp,
                                                    color = AppColors.SuccessMint,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Default.Science,
                                                    contentDescription = null,
                                                    tint = AppColors.SuccessMint,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = AppColors.SuccessDeepest
                                            ),
                                            modifier = Modifier.testTag("filament_spike_entry_chip")
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = AppColors.Background
                                )
                            )

                            // Tabs Navigation — ScrollableTabRow (audit F7): the old
                            // PrimaryTabRow squeezed 5 long titles into 360dp and clipped
                            // the Lighting/Camera tabs. Short titles + icons + scrolling
                            // keeps every tab reachable on a phone.
                            ScrollableTabRow(
                                selectedTabIndex = selectedTab,
                                containerColor = AppColors.Background,
                                contentColor = AppColors.WarningLight,
                                edgePadding = 12.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                tabTitles.forEachIndexed { index, title ->
                                    Tab(
                                        selected = selectedTab == index,
                                        onClick = { selectedTab = index },
                                        modifier = Modifier.testTag("render_studio_tab_$index"),
                                        icon = {
                                            Icon(
                                                tabIcons[index],
                                                contentDescription = null,
                                                tint = if (selectedTab == index) AppColors.WarningLight else AppColors.TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        text = {
                                            Text(
                                                stringResource(title),
                                                fontSize = 12.sp,
                                                color = if (selectedTab == index) AppColors.WarningLight else AppColors.TextSecondary,
                                                fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal
                                            )
                                        }
                                    )
                                }
                            }

                // Main Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    when (selectedTab) {
                        0 -> Cinematic4KStudioMainScreen(
                            state = state,
                            activeMoodPreset = activeMoodPreset,
                            onSelectMoodPreset = ::applyMoodPreset,
                            selectedCameraShot = selectedCameraShot,
                            onSelectCameraShot = { shot ->
                                selectedCameraShot = shot
                                previewYaw = shot.yaw
                                previewPitch = shot.pitch
                                previewDistanceFactor = shot.distanceFactor
                                previewFovDeg = shot.fovDeg
                            },
                            previewYaw = previewYaw,
                            previewPitch = previewPitch,
                            previewDistanceFactor = previewDistanceFactor,
                            onOrbitPreview = { dyaw, dpitch ->
                                previewYaw = (previewYaw + dyaw) % 360f
                                previewPitch = (previewPitch + dpitch).coerceIn(8f, 65f)
                            },
                            sunAzimuth = sunAzimuth,
                            sunElevation = sunElevation,
                            sunKelvin = sunKelvin,
                            isLedEnabled = isLedEnabled,
                            bloomIntensity = bloomIntensity,
                            onBloomChange = { bloomIntensity = it },
                            vignetteStrength = vignetteStrength,
                            onVignetteChange = { vignetteStrength = it },
                            warmthShift = warmthShift,
                            onWarmthChange = { warmthShift = it },
                            contrastBoost = contrastBoost,
                            onContrastChange = { contrastBoost = it },
                            cinematicLetterbox = cinematicLetterbox,
                            onToggleLetterbox = { cinematicLetterbox = !cinematicLetterbox },
                            includeCountertopStaging = includeCountertopStaging,
                            onToggleCountertopStaging = { includeCountertopStaging = it },
                            selectedResolution = selectedResolution,
                            onSelectResolution = { selectedResolution = it },
                            isRendering = isRendering,
                            progress = renderProgress,
                            lastResult = lastRenderResult,
                            showRenderedOutputView = showRenderedOutputView,
                            onToggleOutputView = { showRenderedOutputView = it },
                            gallerySaveStatus = gallerySaveStatus,
                            showFalseColor = showFalseColor,
                            onToggleFalseColor = { showFalseColor = !showFalseColor },
                            falseColorBitmap = falseColorBitmap,
                            onSaveToGallery = { bitmap ->
                                scope.launch {
                                    // v1.12 (P1-2) — name the file with the size that was
                                    // actually rendered, not the requested preset.
                                    val savedMsg = saveRenderBitmapToGallery(
                                        context,
                                        bitmap,
                                        lastRenderResult?.width ?: selectedResolution.width,
                                        lastRenderResult?.height ?: selectedResolution.height
                                    )
                                    gallerySaveStatus = savedMsg
                                }
                            }
                        )
                        1 -> LightingTabContent(
                            sunAzimuth = sunAzimuth,
                            onSunAzimuthChange = { sunAzimuth = it },
                            sunElevation = sunElevation,
                            onSunElevationChange = { sunElevation = it },
                            sunLux = sunLux,
                            onSunLuxChange = { sunLux = it },
                            sunKelvin = sunKelvin,
                            onSunKelvinChange = { sunKelvin = it },
                            daylightHour = daylightHour,
                            onDaylightHourChange = { daylightHour = it },
                            sunLatitudeDeg = state.sunLatitudeDeg,
                            sunLongitudeDeg = state.sunLongitudeDeg,
                            timeZoneOffsetHours = state.kitchenRegion.timeZoneOffsetHours,
                            selectedEnv = selectedEnvPreset,
                            onSelectEnv = { selectedEnvPreset = it },
                            isLedEnabled = isLedEnabled,
                            onLedEnabledChange = { isLedEnabled = it },
                            ledKelvin = ledKelvin,
                            onLedKelvinChange = { ledKelvin = it },
                            ledLumens = ledLumens,
                            onLedLumensChange = { ledLumens = it }
                        )
                        2 -> CameraExposureTabContent(
                            aperture = aperture,
                            onApertureChange = { aperture = it },
                            shutterFrac = shutterSpeedFrac,
                            onShutterChange = { shutterSpeedFrac = it },
                            iso = iso,
                            onIsoChange = { iso = it },
                            useAces = useAces,
                            onUseAcesChange = { useAces = it }
                        )
                        3 -> MaterialsAndDeviceTabContent(
                            deviceSpec = deviceSpec,
                            currentQuality = qualityLevel,
                            onSelectQuality = { qualityLevel = it }
                        )
                        4 -> ArchVizJsonPipelineTabContent(
                            state = state,
                            sunKelvin = sunKelvin,
                            ledKelvin = ledKelvin,
                            aperture = aperture,
                            onTriggerRender = {
                                selectedTab = 0
                                triggerCinematicRender()
                            }
                        )
                    }
                }

                // Persistent Bottom 4K Cinematic Render Action Bar
                Surface(
                    color = AppColors.Background,
                    tonalElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        if (isRendering) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.render_rendering_fmt, effectiveSize.first, effectiveSize.second),
                                    color = AppColors.WarningLight,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "${renderProgress?.percent ?: 0}%",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (renderProgress?.percent ?: 0) / 100f },
                                color = AppColors.Warning,
                                trackColor = AppColors.Surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = renderProgress?.stageDescription ?: stringResource(R.string.render_init_raytrace),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = ::cancelRender,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cancel_render_button"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.ErrorPale)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.render_cancel), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        } else {
                            // v1.12 (P1-12) — the old single row squeezed the render
                            // button until its label clipped on portrait phones.
                            // Pills + AA toggle now scroll in their own row, and the
                            // render button gets a full-width row of its own.
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Resolution quick selector pills
                                    items(RenderResolutionPreset.entries, key = { it }) { preset ->
                                        val isSelected = selectedResolution == preset
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSelected) AppColors.BlueDeep else AppColors.Surface,
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                if (isSelected) AppColors.Accent else AppColors.SurfaceVariant
                                            ),
                                            modifier = Modifier
                                                .clickable { selectedResolution = preset }
                                                .testTag("select_res_${preset.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = when (preset) {
                                                    RenderResolutionPreset.FHD_1080P -> "1080p"
                                                    RenderResolutionPreset.QHD_2K -> "2K QHD"
                                                    RenderResolutionPreset.UHD_4K -> "4K UHD"
                                                    RenderResolutionPreset.UHD_8K -> "8K"
                                                },
                                                color = if (isSelected) Color.White else AppColors.TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                                            )
                                        }
                                    }
                                    // v1.11: anti-aliasing toggle (2x2 supersampling)
                                    item {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (enableAntiAliasing) AppColors.BlueDeep else AppColors.Surface,
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                if (enableAntiAliasing) AppColors.Accent else AppColors.SurfaceVariant
                                            ),
                                            modifier = Modifier
                                                .clickable { enableAntiAliasing = !enableAntiAliasing }
                                                .testTag("toggle_render_aa")
                                        ) {
                                            Text(
                                                text = if (enableAntiAliasing) stringResource(R.string.render_aa_on) else stringResource(R.string.render_aa_off),
                                                color = if (enableAntiAliasing) Color.White else AppColors.TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = if (enableAntiAliasing) FontWeight.Bold else FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                                            )
                                        }
                                    }
                                }

                                // Primary 4K Cinematic Render Button (full width)
                                Button(
                                    onClick = ::triggerCinematicRender,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("start_4k_render_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.WarningDark,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Default.CameraEnhance, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.render_start_fmt, effectiveSize.first, effectiveSize.second),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                                // v1.17 — 360° panorama render (eye level, room centre).
                                Button(
                                    onClick = ::triggerPanoramaRender,
                                    enabled = !isRendering && !isRenderingPanorama,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("start_panorama_render_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.AccentLight,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isRenderingPanorama) stringResource(R.string.render_pano_rendering_fmt, renderProgress?.percent ?: 0) else stringResource(R.string.render_pano_idle),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                                // v1.12 (P1-2) — say plainly when 8K falls back to a smaller size.
                                if (is8kFallback) {
                                    Text(
                                        text = stringResource(R.string.render_8k_fallback_fmt, effectiveSize.first, effectiveSize.second),
                                        color = AppColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        
    

    // v1.17 — the panorama viewer opens over the studio once its render lands.
    if (panoramaBitmap != null) {
        PanoramaViewerDialog(
            bitmap = panoramaBitmap!!,
            onDismiss = { panoramaBitmap = null }
        )
    }

    // Phase B Slice 1 — Filament feasibility spike: a debug screen that
    // renders one box with real Filament. The old renderer is untouched.
    if (showFilamentSpike) {
        Dialog(
            onDismissRequest = { showFilamentSpike = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            FilamentSpikeScreen(onDismiss = { showFilamentSpike = false })
        }
    }
}

@Composable
private fun Cinematic4KStudioMainScreen(
    state: KitchenEditorUiState,
    activeMoodPreset: CinematicMoodPreset,
    onSelectMoodPreset: (CinematicMoodPreset) -> Unit,
    selectedCameraShot: CinematicCameraShot,
    onSelectCameraShot: (CinematicCameraShot) -> Unit,
    previewYaw: Float,
    previewPitch: Float,
    previewDistanceFactor: Float,
    onOrbitPreview: (Float, Float) -> Unit,
    sunAzimuth: Float,
    sunElevation: Float,
    sunKelvin: Float,
    isLedEnabled: Boolean,
    bloomIntensity: Float,
    onBloomChange: (Float) -> Unit,
    vignetteStrength: Float,
    onVignetteChange: (Float) -> Unit,
    warmthShift: Float,
    onWarmthChange: (Float) -> Unit,
    contrastBoost: Float,
    onContrastChange: (Float) -> Unit,
    cinematicLetterbox: Boolean,
    onToggleLetterbox: () -> Unit,
    includeCountertopStaging: Boolean,
    onToggleCountertopStaging: (Boolean) -> Unit,
    selectedResolution: RenderResolutionPreset,
    onSelectResolution: (RenderResolutionPreset) -> Unit,
    isRendering: Boolean,
    progress: RenderProgress?,
    lastResult: RenderResult?,
    showRenderedOutputView: Boolean,
    onToggleOutputView: (Boolean) -> Unit,
    gallerySaveStatus: String?,
    onSaveToGallery: (Bitmap) -> Unit,
    // v1.17 — false-colour relative-brightness map over the rendered output (Slice 7: not a lux measurement).
    showFalseColor: Boolean = false,
    onToggleFalseColor: () -> Unit = {},
    falseColorBitmap: Bitmap? = null
) {
    // v1.17 — when the lux map is on and computed, it replaces the render.
    val displayBitmap = if (showFalseColor && falseColorBitmap != null) falseColorBitmap else lastResult?.bitmap
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Interactive Live Cinematic 4K Viewport / Rendered Output Stage
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF050811)),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AppColors.Warning.copy(alpha = 0.27f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Stage Top Overlay Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.Background)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (showRenderedOutputView && lastResult != null) AppColors.Success else AppColors.Warning)
                            )
                            Text(
                                text = if (showRenderedOutputView && lastResult != null) {
                                    stringResource(R.string.render_result_fmt, lastResult.width, lastResult.height, lastResult.durationMs / 1000f)
                                } else {
                                    stringResource(R.string.render_live_preview_hint)
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (lastResult != null) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (!showRenderedOutputView) AppColors.AccentDark else AppColors.Surface,
                                    modifier = Modifier.clickable { onToggleOutputView(false) }
                                ) {
                                    Text(
                                        text = stringResource(R.string.render_live_frame),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (showRenderedOutputView) AppColors.WarningDark else AppColors.Surface,
                                    modifier = Modifier.clickable { onToggleOutputView(true) }
                                ) {
                                    Text(
                                        text = stringResource(R.string.render_result),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (cinematicLetterbox) AppColors.WarningDark else AppColors.Surface,
                                modifier = Modifier
                                    .clickable { onToggleLetterbox() }
                                    .testTag("toggle_cinemascope_btn")
                            ) {
                                Text(
                                    text = if (cinematicLetterbox) "CinemaScope 21:9 ✓" else "16:9 UHD",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            // v1.17 — false-colour brightness map toggle (Slice 7: relative brightness, not lux).
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (showFalseColor) AppColors.ErrorDeep else AppColors.Surface,
                                modifier = Modifier.clickable { onToggleFalseColor() }
                            ) {
                                Text(
                                    text = if (showFalseColor) stringResource(R.string.render_falsecolor_on) else stringResource(R.string.render_falsecolor_off),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (showFalseColor && lastResult != null) {
                        Text(
                            text = stringResource(R.string.render_falsecolor_hint),
                            color = AppColors.TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    var isBeforeAfterSplitMode by rememberSaveable { mutableStateOf(false) }
                    var splitComparisonRatio by rememberSaveable { mutableFloatStateOf(0.52f) }

                    // Viewport Canvas OR Rendered 4K Bitmap Display (with Before/After Split Comparison support)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .background(Color.Black)
                    ) {
                        if (showRenderedOutputView && lastResult != null) {
                            if (isBeforeAfterSplitMode) {
                                // Base Layer: Live 3D CAD Viewport
                                LiveCinematicPreviewCanvas(
                                    state = state,
                                    cameraYaw = previewYaw,
                                    cameraPitch = previewPitch,
                                    distanceFactor = previewDistanceFactor,
                                    sunAzimuth = sunAzimuth,
                                    sunElevation = sunElevation,
                                    sunKelvin = sunKelvin,
                                    isLedEnabled = isLedEnabled,
                                    bloomIntensity = bloomIntensity,
                                    vignetteStrength = vignetteStrength,
                                    warmthShift = warmthShift,
                                    cinematicLetterbox = cinematicLetterbox,
                                    onOrbit = onOrbitPreview
                                )
                                // Overlay Right/Left Split: Ray-Traced 4K/8K Output
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(splitComparisonRatio.coerceIn(0.05f, 0.95f))
                                        .clip(RoundedCornerShape(0.dp))
                                ) {
                                    Image(
                                        bitmap = (displayBitmap ?: lastResult.bitmap).asImageBitmap(),
                                        contentDescription = stringResource(R.string.render_output_image_desc),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                // Split Divider Line & Labels
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.TopCenter)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Surface(shape = RoundedCornerShape(6.dp), color = AppColors.Purple.copy(alpha = 0.8f)) {
                                        Text(
                                            stringResource(R.string.render_after_fmt, (splitComparisonRatio * 100).roundToInt()),
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    Surface(shape = RoundedCornerShape(6.dp), color = AppColors.Background.copy(alpha = 0.8f)) {
                                        Text(
                                            stringResource(R.string.render_before),
                                            color = AppColors.Accent,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Slider(
                                    value = splitComparisonRatio,
                                    onValueChange = { splitComparisonRatio = it },
                                    valueRange = 0.08f..0.92f,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth(0.65f)
                                        .padding(bottom = 4.dp)
                                        .testTag("before_after_split_slider")
                                )
                            } else {
                                Image(
                                    bitmap = (displayBitmap ?: lastResult.bitmap).asImageBitmap(),
                                    contentDescription = stringResource(R.string.render_output_4k_desc),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("rendered_4k_image_preview")
                                )
                            }

                            // Toggle Before/After Split Comparison Pill
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isBeforeAfterSplitMode) AppColors.Purple else AppColors.Background.copy(alpha = 0.8f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.PurpleSoft),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp)
                                    .clickable { isBeforeAfterSplitMode = !isBeforeAfterSplitMode }
                                    .testTag("toggle_before_after_split_btn")
                            ) {
                                Text(
                                    text = if (isBeforeAfterSplitMode) stringResource(R.string.render_compare_on) else stringResource(R.string.render_compare_off),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        } else {
                            LiveCinematicPreviewCanvas(
                                state = state,
                                cameraYaw = previewYaw,
                                cameraPitch = previewPitch,
                                distanceFactor = previewDistanceFactor,
                                sunAzimuth = sunAzimuth,
                                sunElevation = sunElevation,
                                sunKelvin = sunKelvin,
                                isLedEnabled = isLedEnabled,
                                bloomIntensity = bloomIntensity,
                                vignetteStrength = vignetteStrength,
                                warmthShift = warmthShift,
                                cinematicLetterbox = cinematicLetterbox,
                                onOrbit = onOrbitPreview
                            )
                        }

                        // Save to Gallery Floating Action Pill when a render is available
                        if (lastResult != null) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                gallerySaveStatus?.let { msg ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = AppColors.SuccessDeep.copy(alpha = 0.87f)
                                    ) {
                                        Text(
                                            text = msg,
                                            color = AppColors.SuccessPale,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                Button(
                                    onClick = { onSaveToGallery(lastResult.bitmap) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.SuccessDark,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .height(34.dp)
                                        .testTag("save_4k_render_gallery_btn")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.render_save_gallery), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. One-Tap Cinematic Mood Presets (أنماط الإخراج السينمائي الجاهزة)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.render_section_moods),
                            color = AppColors.WarningLight,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AppColors.WarningLight, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CinematicMoodPreset.entries, key = { it }) { preset ->
                            val isSelected = activeMoodPreset == preset
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) AppColors.WarningDeep.copy(alpha = 0.65f) else AppColors.Surface,
                                border = androidx.compose.foundation.BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) AppColors.Warning else AppColors.SurfaceVariant
                                ),
                                modifier = Modifier
                                    .width(215.dp)
                                    .clickable { onSelectMoodPreset(preset) }
                                    .testTag("mood_preset_${preset.name.lowercase()}")
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = preset.titleAr,
                                        color = if (isSelected) AppColors.WarningPale else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = preset.subtitleAr,
                                        color = AppColors.TextSecondary,
                                        fontSize = 10.sp,
                                        lineHeight = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Cinematic Camera Shots (زوايا الكاميرا والعدسات المعمارية)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.render_section_shots),
                        color = AppColors.Accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CinematicCameraShot.entries, key = { it }) { shot ->
                            val isSelected = selectedCameraShot == shot
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectCameraShot(shot) },
                                label = { Text(stringResource(shot.titleRes), fontSize = 11.sp) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Videocam,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // 4. Cinematic Post-Processing & Optical Lens Controls (المؤثرات البصرية والعدسة السينمائية)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.render_section_post),
                        color = AppColors.SuccessLight,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.render_bloom), color = AppColors.TextBright, fontSize = 11.sp)
                        Text("${(bloomIntensity * 100).roundToInt()}%", color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = bloomIntensity,
                        onValueChange = onBloomChange,
                        valueRange = 0f..1.4f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.render_vignette), color = AppColors.TextBright, fontSize = 11.sp)
                        Text("${(vignetteStrength * 100).roundToInt()}%", color = AppColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = vignetteStrength,
                        onValueChange = onVignetteChange,
                        valueRange = 0f..0.85f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.render_warmth), color = AppColors.TextBright, fontSize = 11.sp)
                        Text("${(warmthShift * 100).roundToInt()}%", color = AppColors.Warning, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = warmthShift,
                        onValueChange = onWarmthChange,
                        valueRange = -0.35f..0.45f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.render_contrast), color = AppColors.TextBright, fontSize = 11.sp)
                        Text("${String.format("%.2f", contrastBoost)}x", color = AppColors.SuccessLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = contrastBoost,
                        onValueChange = onContrastChange,
                        valueRange = 0.90f..1.45f
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = AppColors.Surface)
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.render_staging_title),
                                color = AppColors.WarningPale,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.render_staging_subtitle),
                                color = AppColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = includeCountertopStaging,
                            onCheckedChange = onToggleCountertopStaging,
                            modifier = Modifier.testTag("toggle_countertop_staging_switch")
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive Live Cinematic Preview Canvas that renders the 3D kitchen with real-time
 * Golden Hour / 3000K Night LED lighting, volumetric sun rays, bloom halos, optical vignette,
 * and CinemaScope 2.39:1 aspect ratio bars.
 */
@Composable
private fun LiveCinematicPreviewCanvas(
    state: KitchenEditorUiState,
    cameraYaw: Float,
    cameraPitch: Float,
    distanceFactor: Float,
    sunAzimuth: Float,
    sunElevation: Float,
    sunKelvin: Float,
    isLedEnabled: Boolean,
    bloomIntensity: Float,
    vignetteStrength: Float,
    warmthShift: Float,
    cinematicLetterbox: Boolean,
    onOrbit: (Float, Float) -> Unit
) {
    val room = state.project.room
    val elements = state.project.elements.filter { it.isVisible }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onOrbit(-dragAmount.x * 0.35f, dragAmount.y * 0.28f)
                }
            }
            .testTag("live_cinematic_preview_canvas")
    ) {
        val canvasW = size.width
        val canvasH = size.height

        // 1. Cinematic Sky / Environment Backdrop
        val sunRgb = ColorTemperatureConverter.kelvinToRgb(sunKelvin)
        val warmTint = Color(
            red = (sunRgb.x * (1f + warmthShift * 0.25f)).coerceIn(0f, 1f),
            green = (sunRgb.y * (1f + warmthShift * 0.08f)).coerceIn(0f, 1f),
            blue = (sunRgb.z * (1f - warmthShift * 0.20f)).coerceIn(0f, 1f)
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF070B14),
                    warmTint.copy(alpha = 0.22f),
                    Color(0xFF050811)
                ),
                startY = 0f,
                endY = canvasH
            )
        )

        // 2. Projective 3D Camera Setup
        val roomCenter = Vector3(room.widthMm * 0.5f, room.heightMm * 0.34f, room.depthMm * 0.5f)
        val yawRad = Math.toRadians(cameraYaw.toDouble()).toFloat()
        val pitchRad = Math.toRadians(cameraPitch.toDouble()).toFloat()
        val distance = max(room.widthMm, room.depthMm) * distanceFactor

        val cameraEye = Vector3(
            roomCenter.x + distance * cos(pitchRad) * sin(yawRad),
            (roomCenter.y + distance * sin(pitchRad)).coerceAtLeast(200f),
            roomCenter.z + distance * cos(pitchRad) * cos(yawRad)
        )
        val forward = (roomCenter - cameraEye).normalized()
        val right = forward.cross(Vector3.UNIT_Y).let { if (it.lengthSquared() > 0.001f) it.normalized() else Vector3.UNIT_X }
        val up = right.cross(forward).normalized()
        val fovScale = min(canvasW, canvasH) * 1.12f

        fun project3DTo2D(p: Vector3): Pair<Offset, Float>? {
            val toPoint = p - cameraEye
            val camZ = toPoint.dot(forward)
            val safeZ = if (camZ <= 25f) {
                if (camZ <= -400f) return null
                25f
            } else camZ
            val camX = toPoint.dot(right)
            val camY = toPoint.dot(up)
            val sx = canvasW * 0.5f + (camX / safeZ) * fovScale
            val sy = canvasH * 0.5f - (camY / safeZ) * fovScale
            return Pair(Offset(sx, sy), safeZ)
        }

        // Phase B Slice 6 — same near-plane clipping as the live view:
        // faces straddling the near plane are clipped, not dropped whole.
        fun toCameraSpace(p: Vector3): Vector3 {
            val d = p - cameraEye
            return Vector3(d.dot(right), d.dot(up), d.dot(forward))
        }

        fun projectCameraSpace(cam: Vector3): Pair<Offset, Float>? {
            val safeZ = if (cam.z <= 25f) {
                if (cam.z <= -400f) return null
                25f
            } else cam.z
            val sx = canvasW * 0.5f + (cam.x / safeZ) * fovScale
            val sy = canvasH * 0.5f - (cam.y / safeZ) * fovScale
            return Pair(Offset(sx, sy), safeZ)
        }

        val cameraSpaceProjector = CameraSpaceProjector(
            toCameraSpace = ::toCameraSpace,
            projectCameraSpace = ::projectCameraSpace,
            nearMm = 25f
        )

        val sunAzRad = Math.toRadians(sunAzimuth.toDouble()).toFloat()
        val sunElRad = Math.toRadians(sunElevation.toDouble()).toFloat()
        val lightDir = Vector3(
            cos(sunElRad) * sin(sunAzRad),
            sin(sunElRad),
            cos(sunElRad) * cos(sunAzRad)
        ).normalized()

        // 3. Render Realistic Floor & Reflections
        renderRealisticFloor(
            room = room,
            elements = elements,
            project = ::project3DTo2D,
            sunAzimuthDeg = sunAzimuth,
            sunElevationDeg = sunElevation,
            cameraSpace = cameraSpaceProjector
        )

        // 4. Render Background Walls
        val wallColor = Color(room.wallFinish.colorHex)
        room.walls.filter { it.isEnabled }.forEach { wall ->
            val wallSamplePt = when (wall.side) {
                WallSide.NORTH -> Vector3(room.widthMm * 0.5f, room.heightMm * 0.5f, 0f)
                WallSide.SOUTH -> Vector3(room.widthMm * 0.5f, room.heightMm * 0.5f, room.depthMm)
                WallSide.WEST -> Vector3(0f, room.heightMm * 0.5f, room.depthMm * 0.5f)
                WallSide.EAST -> Vector3(room.widthMm, room.heightMm * 0.5f, room.depthMm * 0.5f)
            }
            val toCamera = (cameraEye - wallSamplePt).normalized()
            if (wall.innerNormal.dot(toCamera) < 0.08f) return@forEach

            val blocks = WallGeometryCutter.decomposeWall(wall)
            for (block in blocks) {
                val startOffset = block.startOffsetMm
                val endOffset = block.startOffsetMm + block.lengthMm
                val bY = block.bottomElevationMm
                val tY = block.topElevationMm

                val (w0, w1) = when (wall.side) {
                    WallSide.NORTH -> Pair(Vector3(startOffset, bY, 0f), Vector3(endOffset, bY, 0f))
                    WallSide.SOUTH -> Pair(Vector3(startOffset, bY, room.depthMm), Vector3(endOffset, bY, room.depthMm))
                    WallSide.WEST -> Pair(Vector3(0f, bY, startOffset), Vector3(0f, bY, endOffset))
                    WallSide.EAST -> Pair(Vector3(room.widthMm, bY, startOffset), Vector3(room.widthMm, bY, endOffset))
                }
                // Phase B Slice 7 — the wall quad is clipped at the near
                // plane (like every other face) instead of being dropped
                // whole when one corner sits behind the camera.
                val clippedWall = projectClippedPolygon(
                    listOf(w0, w1, w1.copy(y = tY), w0.copy(y = tY)),
                    cameraSpaceProjector
                )
                if (clippedWall != null) {
                    val wallPath = Path().apply {
                        moveTo(clippedWall[0].x, clippedWall[0].y)
                        for (i in 1 until clippedWall.size) lineTo(clippedWall[i].x, clippedWall[i].y)
                        close()
                    }
                    val shade = (0.55f + 0.45f * max(0f, wall.innerNormal.dot(lightDir))).coerceIn(0.48f, 1.0f)
                    drawPath(
                        wallPath,
                        color = wallColor.copy(
                            red = (wallColor.red * shade).coerceIn(0f, 1f),
                            green = (wallColor.green * shade).coerceIn(0f, 1f),
                            blue = (wallColor.blue * shade).coerceIn(0f, 1f)
                        )
                    )
                }
            }
        }

        // 5. Render Ceiling & Backsplash LEDs
        if (isLedEnabled) {
            renderCeilingAndBacksplashLighting(
                room = room,
                elements = elements,
                project = ::project3DTo2D,
                cameraSpace = cameraSpaceProjector
            )
        }

        // 6. Render Sorted 3D Kitchen Cabinets
        val sortedElements = elements.sortedByDescending { elem ->
            val center = elem.position + Vector3(0f, elem.dimensions.y * 0.5f, 0f)
            (center - cameraEye).length()
        }
        sortedElements.forEach { elem ->
            renderCabinetRealisticDetails(
                elem = elem,
                cameraEye = cameraEye,
                lightDir = lightDir,
                isSelected = false,
                project = ::project3DTo2D,
                isColliding = false,
                cameraSpace = cameraSpaceProjector
            )
        }

        // 7. Cinematic HDR Bloom / Warmth Glow Wash
        if (bloomIntensity > 0.05f) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        warmTint.copy(alpha = (bloomIntensity * 0.18f).coerceIn(0f, 0.35f)),
                        Color.Transparent
                    ),
                    center = Offset(canvasW * 0.5f, canvasH * 0.42f),
                    radius = max(canvasW, canvasH) * 0.65f
                )
            )
        }

        // 8. Optical Lens Vignette
        if (vignetteStrength > 0.02f) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = (vignetteStrength * 0.72f).coerceIn(0f, 0.85f))
                    ),
                    center = Offset(canvasW * 0.5f, canvasH * 0.5f),
                    radius = max(canvasW, canvasH) * 0.58f
                )
            )
        }

        // 9. CinemaScope 2.39:1 Letterbox Framing Bars or Rule-of-Thirds Composition Grid
        if (cinematicLetterbox) {
            val barH = canvasH * 0.11f
            drawRect(Color(0xFF030509), topLeft = Offset.Zero, size = Size(canvasW, barH))
            drawRect(Color(0xFF030509), topLeft = Offset(0f, canvasH - barH), size = Size(canvasW, barH))
        } else {
            // Subtle architectural camera composition grid
            val gridColor = Color.White.copy(alpha = 0.12f)
            drawLine(gridColor, Offset(canvasW / 3f, 0f), Offset(canvasW / 3f, canvasH), strokeWidth = 1f)
            drawLine(gridColor, Offset(canvasW * 2f / 3f, 0f), Offset(canvasW * 2f / 3f, canvasH), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, canvasH / 3f), Offset(canvasW, canvasH / 3f), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, canvasH * 2f / 3f), Offset(canvasW, canvasH * 2f / 3f), strokeWidth = 1f)
        }
    }
}

private suspend fun saveRenderBitmapToGallery(
    context: Context,
    bitmap: Bitmap,
    actualWidth: Int,
    actualHeight: Int
): String = withContext(Dispatchers.IO) {
    try {
        val fileName = "Kitchen3D_Cinematic_${actualWidth}x${actualHeight}_${System.currentTimeMillis()}.png"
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
            context.getString(R.string.render_saved_gallery_fmt, fileName)
        } else {
            context.getString(R.string.render_saved_memory)
        }
    } catch (e: Exception) {
        context.getString(R.string.render_saved_local)
    }
}

@Composable
private fun LightingTabContent(
    sunAzimuth: Float,
    onSunAzimuthChange: (Float) -> Unit,
    sunElevation: Float,
    onSunElevationChange: (Float) -> Unit,
    sunLux: Float,
    onSunLuxChange: (Float) -> Unit,
    sunKelvin: Float,
    onSunKelvinChange: (Float) -> Unit,
    selectedEnv: EnvironmentPreset,
    onSelectEnv: (EnvironmentPreset) -> Unit,
    isLedEnabled: Boolean,
    onLedEnabledChange: (Boolean) -> Unit,
    ledKelvin: Float,
    onLedKelvinChange: (Float) -> Unit,
    ledLumens: Float,
    onLedLumensChange: (Float) -> Unit,
    // v1.17 — time-of-day slider (drives the sun setters above).
    daylightHour: Float,
    onDaylightHourChange: (Float) -> Unit,
    // Phase B Slice 5 — persisted sun location for the NOAA model.
    sunLatitudeDeg: Float,
    sunLongitudeDeg: Float,
    timeZoneOffsetHours: Float
) {
    // v1.17 — one tap/slide applies the whole sun setup for an hour of the day.
    // Phase B Slice 5 — the sun comes from the NOAA model at the persisted
    // location (state sun lat/lon, region time zone), so the slider, the
    // export and the panorama all share the real sun for that day.
    fun applyDaylight(h: Float) {
        onDaylightHourChange(h)
        val s = DaylightSimulation.sunForHour(
            h,
            sunLatitudeDeg,
            sunLongitudeDeg,
            LocalDate.now(),
            timeZoneOffsetHours
        )
        onSunAzimuthChange(s.azimuthDegrees)
        onSunElevationChange(s.elevationDegrees)
        onSunKelvinChange(s.colorTemperatureKelvin)
        onSunLuxChange(s.illuminanceLux)
        onLedEnabledChange(s.ledOn)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        stringResource(R.string.render_lighting_ambient),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(EnvironmentPreset.entries, key = { it }) { preset ->
                            FilterChip(
                                selected = selectedEnv == preset,
                                onClick = { onSelectEnv(preset) },
                                label = { Text(preset.titleAr, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }

        // v1.17 — time-of-day: one slider (and four scenario chips) drives the
        // whole sun setup — azimuth, elevation, colour temperature, lux, LED.
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.render_daylight_title),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Icon(Icons.Default.WbSunny, contentDescription = null, tint = AppColors.Warning)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    // Phase B Slice 5 — NOAA sun for the persisted location,
                    // with the real sunrise/sunset shown next to the hour.
                    val daylight = DaylightSimulation.sunForHour(
                        daylightHour,
                        sunLatitudeDeg,
                        sunLongitudeDeg,
                        LocalDate.now(),
                        timeZoneOffsetHours
                    )
                    Text(
                        stringResource(R.string.render_daylight_info_fmt, DaylightSimulation.hourLabel(daylightHour), daylight.labelAr, daylight.elevationDegrees.roundToInt(), daylight.colorTemperatureKelvin.roundToInt(), DaylightSimulation.hourLabel(daylight.sunriseHour), DaylightSimulation.hourLabel(daylight.sunsetHour)),
                        color = AppColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = daylightHour,
                        onValueChange = { applyDaylight(it) },
                        valueRange = 0f..24f,
                        modifier = Modifier.testTag("daylight_hour_slider")
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DaylightSimulation.SCENARIOS, key = { it.first }) { (label, hour) ->
                            FilterChip(
                                selected = kotlin.math.abs(daylightHour - hour) < 0.5f,
                                onClick = { applyDaylight(hour) },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.render_daylight_hint),
                        color = AppColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.render_sun_direct),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Icon(Icons.Default.WbSunny, contentDescription = null, tint = AppColors.Warning)
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.render_azimuth_fmt, sunAzimuth.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = sunAzimuth,
                        onValueChange = onSunAzimuthChange,
                        valueRange = 0f..360f
                    )

                    Text(stringResource(R.string.render_elevation_fmt, sunElevation.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = sunElevation,
                        onValueChange = onSunElevationChange,
                        valueRange = 10f..85f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.render_kelvin_fmt, sunKelvin.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        val sunColorRgb = ColorTemperatureConverter.kelvinToRgb(sunKelvin)
                        Box(
                            modifier = Modifier
                                .size(24.dp, 16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(sunColorRgb.x, sunColorRgb.y, sunColorRgb.z))
                        )
                    }
                    Slider(
                        value = sunKelvin,
                        onValueChange = onSunKelvinChange,
                        valueRange = 2700f..7500f
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                stringResource(R.string.render_led_title),
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                stringResource(R.string.render_led_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextSecondary
                            )
                        }
                        Switch(
                            checked = isLedEnabled,
                            onCheckedChange = onLedEnabledChange
                        )
                    }

                    // v2.0 Phase C Slice 5 (audit F5) — plain if instead of
                    // AnimatedVisibility: an animated wrapper inside a LazyColumn
                    // item can measure 0 height on first open and leave a hollow
                    // gap (same v1.19 materials-board fix).
                    if (isLedEnabled) {
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(R.string.render_led_kelvin_fmt, ledKelvin.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                                val ledColorRgb = ColorTemperatureConverter.kelvinToRgb(ledKelvin)
                                Box(
                                    modifier = Modifier
                                        .size(24.dp, 16.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(ledColorRgb.x, ledColorRgb.y, ledColorRgb.z))
                                )
                            }
                            Slider(
                                value = ledKelvin,
                                onValueChange = onLedKelvinChange,
                                valueRange = 2500f..6500f
                            )

                            Text(stringResource(R.string.render_led_lumens_fmt, ledLumens.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = ledLumens,
                                onValueChange = onLedLumensChange,
                                valueRange = 400f..2000f
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialsAndDeviceTabContent(
    deviceSpec: DeviceProfiler.DeviceSpec,
    currentQuality: QualityLevel,
    onSelectQuality: (QualityLevel) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Memory, contentDescription = null, tint = AppColors.Accent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.render_device_specs),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        deviceSpec.summaryAr,
                        color = AppColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(QualityLevel.LOW, QualityLevel.MEDIUM, QualityLevel.HIGH), key = { it }) { q ->
                            FilterChip(
                                selected = currentQuality == q,
                                onClick = { onSelectQuality(q) },
                                label = { Text(q.labelAr, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                stringResource(R.string.render_pbr_library),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall
            )
        }

        items(PbrMaterial.ALL_PBR_PRESETS, key = { it.id }) { mat ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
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
                            .background(Color(mat.baseColor.x, mat.baseColor.y, mat.baseColor.z))
                            .border(1.dp, AppColors.Disabled, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mat.nameAr, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                        Text(
                            "Roughness: ${mat.roughness} | Metallic: ${mat.metallic}" +
                                    if (mat.clearcoat > 0f) " | Clearcoat: ${mat.clearcoat}" else "" +
                                    if (mat.transmission > 0f) " | Refraction IOR: ${mat.ior}" else "",
                            fontSize = 11.sp,
                            color = AppColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraExposureTabContent(
    aperture: Float,
    onApertureChange: (Float) -> Unit,
    shutterFrac: Float,
    onShutterChange: (Float) -> Unit,
    iso: Float,
    onIsoChange: (Float) -> Unit,
    useAces: Boolean,
    onUseAcesChange: (Boolean) -> Unit
) {
    val tempExposure = CameraExposure(
        apertureFNumber = aperture,
        shutterSpeedSeconds = 1f / shutterFrac,
        iso = iso,
        useAcesToneMapping = useAces
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    stringResource(R.string.render_camera_settings),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(10.dp))

                Text(stringResource(R.string.render_aperture_fmt, aperture), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = aperture,
                    onValueChange = onApertureChange,
                    valueRange = 1.4f..16.0f
                )

                Text(stringResource(R.string.render_shutter_fmt, shutterFrac.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = shutterFrac,
                    onValueChange = onShutterChange,
                    valueRange = 10f..500f
                )

                Text(stringResource(R.string.render_iso_fmt, iso.roundToInt()), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = iso,
                    onValueChange = onIsoChange,
                    valueRange = 50f..1600f
                )

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(stringResource(R.string.render_ev_label), fontSize = 12.sp, color = AppColors.TextSecondary)
                        Text(
                            String.format("%.2f EV", tempExposure.ev100),
                            fontWeight = FontWeight.Bold,
                            color = AppColors.WarningLight,
                            fontSize = 16.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.render_aces_curve), fontSize = 12.sp, color = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(checked = useAces, onCheckedChange = onUseAcesChange)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchVizJsonPipelineTabContent(
    state: KitchenEditorUiState,
    sunKelvin: Float,
    ledKelvin: Float,
    aperture: Float,
    onTriggerRender: () -> Unit
) {
    val context = LocalContext.current
    var focalLengthMm by rememberSaveable { mutableIntStateOf(24) }
    var conditioningScale by rememberSaveable { mutableFloatStateOf(0.95f) }
    var guidanceScale by rememberSaveable { mutableFloatStateOf(7.5f) }
    var denoisingStrength by rememberSaveable { mutableFloatStateOf(0.65f) }
    var copyFeedback by remember { mutableStateOf<String?>(null) }

    val payload = remember(
        state.project,
        sunKelvin,
        ledKelvin,
        aperture,
        focalLengthMm,
        conditioningScale,
        guidanceScale,
        denoisingStrength
    ) {
        ArchVizPromptEngine.generateRenderPayload(
            project = state.project,
            focalLengthMm = focalLengthMm,
            apertureFStop = aperture,
            sunKelvin = sunKelvin,
            ledKelvin = ledKelvin,
            conditioningScale = conditioningScale.toDouble(),
            guidanceScale = guidanceScale.toDouble(),
            denoisingStrength = denoisingStrength.toDouble()
        )
    }

    val jsonString = payload.jsonString

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("archviz_json_pipeline_tab"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Purple)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.render_archviz_title),
                                fontWeight = FontWeight.ExtraBold,
                                color = AppColors.PurpleBg,
                                fontSize = 14.sp
                            )
                            Text(
                                stringResource(R.string.render_archviz_steps),
                                color = AppColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Button(
                            onClick = onTriggerRender,
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Purple),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.CameraEnhance, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.render_now), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Lens & ControlNet Sliders
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.render_tiltshift), color = AppColors.TextSecondary, fontSize = 11.sp)
                        listOf(24, 35).forEach { mm ->
                            val isSel = focalLengthMm == mm
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) AppColors.Purple else AppColors.Surface,
                                modifier = Modifier.clickable { focalLengthMm = mm }
                            ) {
                                Text(
                                    "${mm}mm f/${String.format("%.1f", aperture)}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Conditioning Scale: ${String.format("%.2f", conditioningScale)}",
                                color = AppColors.TextSecondary,
                                fontSize = 10.sp
                            )
                            Slider(
                                value = conditioningScale,
                                onValueChange = { conditioningScale = it },
                                valueRange = 0.50f..1.00f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Guidance Scale: ${String.format("%.1f", guidanceScale)}",
                                color = AppColors.TextSecondary,
                                fontSize = 10.sp
                            )
                            Slider(
                                value = guidanceScale,
                                onValueChange = { guidanceScale = it },
                                valueRange = 4.0f..12.0f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Denoising Strength: ${String.format("%.2f", denoisingStrength)}",
                                color = AppColors.TextSecondary,
                                fontSize = 10.sp
                            )
                            Slider(
                                value = denoisingStrength,
                                onValueChange = { denoisingStrength = it },
                                valueRange = 0.35f..0.85f
                            )
                        }
                    }
                }
            }
        }

        // Engineered JSON Output Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF050811)),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.render_json_export),
                            color = AppColors.Accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            copyFeedback?.let { msg ->
                                Text(msg, color = AppColors.SuccessLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("ArchViz_JSON", jsonString))
                                    copyFeedback = context.getString(R.string.render_copied_json)
                                },
                                modifier = Modifier.testTag("copy_archviz_json_btn")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp), tint = AppColors.Accent)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.render_copy_json), color = AppColors.Accent, fontSize = 11.sp)
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.BackgroundDeep,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, AppColors.Surface, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = jsonString,
                            color = AppColors.SuccessPalest,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.testTag("archviz_json_output_text")
                        )
                    }
                }
            }
        }
    }
}


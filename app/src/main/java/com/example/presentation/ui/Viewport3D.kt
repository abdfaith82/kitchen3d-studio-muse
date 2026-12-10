package com.example.presentation.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.camera.CameraMode
import com.example.core.camera.CameraNavigationPreset
import com.example.core.camera.VrCameraNavSubMode
import com.example.core.camera.VrCameraSensorNavigationOverlay
import com.example.core.camera.rememberVrGyroscopeEffect
import com.example.core.geometry.GrowthTourEngine
import com.example.core.geometry.WallGeometryCutter
import com.example.core.interaction.CameraMotionPolicy
import com.example.core.math.Vector3
import com.example.core.units.MeasurementUnitSystem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.example.core.filament.live.FilamentLiveView
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.OpeningType
import com.example.domain.model.WallSide
import com.example.presentation.ui.RealisticKitchenRenderer3D.renderCabinetRealisticDetails
import com.example.presentation.ui.RealisticKitchenRenderer3D.renderCeilingAndBacksplashLighting
import com.example.presentation.ui.RealisticKitchenRenderer3D.renderRealisticFloor
import com.example.presentation.viewmodel.KitchenEditorUiState
import com.example.presentation.viewmodel.CameraState
import kotlinx.coroutines.delay
import kotlin.math.*

/**
 * Photorealistic 3D Projective Viewport rendering shaded parametric cabinets, recessed toe-kicks,
 * overhanging granite/marble countertops, smoked glass LED vitrines, illuminated niche columns,
 * recessed ceiling spotlights, linear LED channels, glossy floor reflections, and Section 1 Direct
 * Element 3D Gizmo Menus (التحكم المباشر على العنصر - Gizmo Menus).
 */
enum class Viewport3DInteractionMode(val labelRes: Int) {
    AUTO_SMART(R.string.vp3_mode_auto),
    MOVE_MODEL_XZ(R.string.vp3_mode_move),
    MOVE_ELEVATION_Y(R.string.vp3_mode_elev),
    CAMERA_ORBIT_ONLY(R.string.vp3_mode_camera)
}

private class Viewport3DHitTestCache {
    val projectedElementCenters = HashMap<String, Offset>()
    val projectedElementBounds = HashMap<String, android.graphics.RectF>()
    var frontToBackElementIds: List<String> = emptyList()
    var gizmoOriginScreen: Offset? = null
    var gizmoAxisXEndScreen: Offset? = null
    var gizmoAxisYEndScreen: Offset? = null
    var gizmoAxisZEndScreen: Offset? = null
    var currentCameraEye: Vector3 = Vector3(2000f, 1800f, 5400f)
    var currentForward: Vector3 = Vector3(0f, -0.25f, -0.96f).normalized()
    var currentRight: Vector3 = Vector3.UNIT_X
    var currentUp: Vector3 = Vector3.UNIT_Y
    var currentFovScale: Float = 900f
    var currentCanvasSize: Offset = Offset(1080f, 1920f)
}

@Composable
fun Viewport3D(
    state: KitchenEditorUiState,
    cameraState: CameraState,
    onOrbit: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onSelectElement: (String) -> Unit,
    onMoveSelected: (Float, Float, Float) -> Unit,
    onMoveElementToPosition: ((String, Vector3) -> Unit)? = null,
    onCommitTransform: ((String, Vector3, Float, Vector3) -> Unit)? = null,
    onPlaceFurnitureAt: ((Float, Float) -> Unit)? = null,
    onResizeSelected: ((String, Float, Float, Float) -> Unit)? = null,
    onPan: ((Float, Float) -> Unit)? = null,
    onWalkMovement: ((Float, Float) -> Unit)? = null,
    onWalkLook: ((Float, Float) -> Unit)? = null,
    onPresetSelected: ((CameraNavigationPreset) -> Unit)? = null,
    onToggleSprint: (() -> Unit)? = null,
    onExitWalk: (() -> Unit)? = null,
    onResetPan: (() -> Unit)? = null,
    // v2.0 viewport fix — full camera reset ("fit to screen"), the
    // recovery action for a stranded view (zoom alone cannot re-centre
    // a panned-away camera). Wired to the overlay's fit button.
    onResetView: (() -> Unit)? = null,
    onOpenFillerTool: (() -> Unit)? = null,
    onOpenRenderStudio: (() -> Unit)? = null,
    onToggleVrGyro: (() -> Unit)? = null,
    onToggleVrSplit: (() -> Unit)? = null,
    onToggleVrAutoWalk: (() -> Unit)? = null,
    onToggleVrCameraSensor: (() -> Unit)? = null,
    onUpdateVrCameraSensitivity: ((Float) -> Unit)? = null,
    onUpdateVrCameraSubMode: ((VrCameraNavSubMode) -> Unit)? = null,
    onUpdateLightingSimulation: ((Float, Float, Float, Float) -> Unit)? = null,
    onChangeWallFinish: ((MaterialFinish) -> Unit)? = null,
    onChangeFloorMaterial: ((MaterialFinish) -> Unit)? = null,
    // v1.15 — harmony presets now recolour the cabinets too (one tap).
    onApplyCabinetFinishToAll: ((MaterialFinish) -> Unit)? = null,
    // Phase B Slice 3 — Filament live view flag (persisted in DataStore,
    // default false = old Canvas view) + its toggle callback.
    filamentLiveEnabled: Boolean = false,
    onToggleFilamentLive: (() -> Unit)? = null,
    // v2.3 — Gemini quick preview: the live SurfaceView, forwarded from
    // FilamentLiveView so the screen can PixelCopy it.
    onLiveSurfaceViewReady: ((android.view.SurfaceView) -> Unit)? = null,
    // Phase F Slice 1 — cycles the photoreal quality tier (LOW/MEDIUM/HIGH).
    onCyclePhotorealQuality: (() -> Unit)? = null,
    // Phase F Slice 4 — DOF toggle + cinematic preset (HIGH + DOF on).
    onToggleDof: (() -> Unit)? = null,
    onApplyCinematicPreset: (() -> Unit)? = null,
    externalDragType: KitchenElementType? = null,
    externalDragRootOffset: Offset? = null,
    onExternalDragWorldUpdate: ((Float, Float) -> Unit)? = null,
    // Phase D Slice 1 (audit F19) — the hide-all-panels switch in
    // KitchenStudioScreen hides this panel along with the others.
    panelsHidden: Boolean = false,
    modifier: Modifier = Modifier
) {
    val room = state.project.room
    // Phase E step 6 sub-slice 4 — this derivation used to run on every
    // recomposition / draw pass; it is now keyed on its exact inputs.
    // Camera-orbit frames change only camera fields, but UiState is a
    // new copy each time; keying on project/hiddenLayers/growthCount
    // (same instances across orbit frames) skips the re-filter.
    val elements = remember(state.project, state.hiddenLayers, state.growthShownCount) {
        val visible = state.project.elements.filter { it.isVisible && it.layer !in state.hiddenLayers }
        // v1.17 — growth tour: reveal only the first N elements in build order.
        val growthCount = state.growthShownCount
        if (growthCount != null) GrowthTourEngine.buildOrder(visible).take(growthCount) else visible
    }
    val collidingIdSet = remember(state.collisionResult) {
        state.collisionResult?.collidingElementIds?.toSet() ?: emptySet()
    }
    val selectedIds = state.selectedElementIds
    val singleSelected = state.singleSelectedElement

    var interactionMode3D by remember { mutableStateOf(Viewport3DInteractionMode.AUTO_SMART) }
    var archVizMode by remember { mutableStateOf(ArchVizRenderMode.PHOTOREAL_DAYLIGHT) }
    var isWallFloorHarmonyOpen by remember { mutableStateOf(false) }

    // Phase B Slice 3 — Filament live view. The flag comes from persisted
    // settings (UiState.isFilamentLiveEnabled); filamentLiveFailed flips
    // to true the moment the renderer reports init failure, and the old
    // Canvas view comes back automatically — never a black screen.
    // Toggling the chip resets the failure so init is retried.
    var filamentLiveFailed by remember { mutableStateOf(false) }
    val useFilamentLive = filamentLiveEnabled && !filamentLiveFailed
    LaunchedEffect(filamentLiveEnabled) {
        filamentLiveFailed = false
    }

    // Hardware Gyroscope & Rotation Vector 360° VR Walkthrough Hook
    rememberVrGyroscopeEffect(
        enabled = state.isVrGyroModeEnabled && state.cameraMode == CameraMode.FIRST_PERSON_WALK,
        autoWalkEnabled = state.isVrAutoWalkEnabled,
        onLookDelta = { dYaw, dPitch -> onWalkLook?.invoke(dYaw, dPitch) },
        onWalkStep = { fwd, strafe -> onWalkMovement?.invoke(fwd, strafe) }
    )

    // Center of the room in 3D mm (eye-level architectural target)
    val roomCenter = Vector3(room.widthMm * 0.5f, room.heightMm * 0.34f, room.depthMm * 0.5f)

    // Non-reactive hit-testing & projection cache (mutated inside Canvas without triggering recomposition flicker)
    val hitCache = remember { Viewport3DHitTestCache() }
    var activeDraggedGizmoAxis by remember { mutableStateOf<Char?>(null) }
    var viewportOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var viewportSizePx by remember { mutableStateOf(Offset(1080f, 1920f)) }
    // Phase E step 6 sub-slice 2 — per-frame allocations hoisted out of
    // the Canvas draw scope: these objects are created once here and
    // reused every frame instead of being allocated on every draw pass.
    val gizmoLabelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 22f
            isFakeBoldText = true
            isAntiAlias = true
        }
    }
    val gizmoBadgePaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 18f
            isFakeBoldText = true
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    // Collision-tinted: the fill/stroke colours are set at each use site.
    val gizmoBadgeBgPaint = remember {
        android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.FILL
            isAntiAlias = true
        }
    }
    val gizmoBadgeStrokePaint = remember {
        android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 2f
            isAntiAlias = true
        }
    }
    // One scratch Path, reset() before each rebuild; every path below is
    // drawn immediately after it is built, so sequential reuse is safe.
    val scratchPath = remember { Path() }
    // Backdrop gradient depends only on the viewport height, which
    // viewportSizePx already tracks (updated on layout, line ~309).
    val backdropBrush = remember(viewportSizePx) {
        androidx.compose.ui.graphics.Brush.verticalGradient(
            colors = listOf(
                Color(0xFF0B1325),
                Color(0xFF14213D),
                Color(0xFF090F1E)
            ),
            startY = 0f,
            endY = viewportSizePx.y
        )
    }

    // Direct 3D Element Dragging & Drop Placement State (uses cumulative smoothed delta from dragStartPos3D)
    var isDraggingElement3D by remember { mutableStateOf(false) }
    var draggedElementId3D by remember { mutableStateOf<String?>(null) }
    var dragStartPos3D by remember { mutableStateOf<Vector3?>(null) }
    var dragStartRot3D by remember { mutableStateOf<Float?>(null) }
    var dragStartDims3D by remember { mutableStateOf<Vector3?>(null) }
    var accumDragDelta3D by remember { mutableStateOf(Vector3.ZERO) }
    var smoothedDragDelta3D by remember { mutableStateOf(Vector3.ZERO) }
    var placementGhostWorldPos by remember { mutableStateOf<Vector3?>(null) }

    // Helper: Find the frontmost 3D element under a 2D screen point using full projected 3D bounding box + center fallback
    fun hitTestElement3D(screenPt: Offset): String? {
        for (elemId in hitCache.frontToBackElementIds) {
            val rect = hitCache.projectedElementBounds[elemId]
            if (rect != null && rect.contains(screenPt.x, screenPt.y)) {
                return elemId
            }
        }
        val nearestCenter = hitCache.projectedElementCenters.entries
            .minByOrNull { (_, centerPt) -> (centerPt - screenPt).getDistanceSquared() }
        if (nearestCenter != null && (nearestCenter.value - screenPt).getDistance() <= 105f) {
            return nearestCenter.key
        }
        return null
    }

    // Helper: Intersect a 2D screen point with a horizontal 3D plane Y = planeY (with horizon fallback)
    fun screenToHorizontalPlane(screenPt: Offset, planeY: Float): Vector3? {
        val cw = hitCache.currentCanvasSize.x
        val ch = hitCache.currentCanvasSize.y
        val fov = hitCache.currentFovScale
        if (cw <= 1f || ch <= 1f || fov <= 1f) return null
        val nx = (screenPt.x - cw * 0.5f) / fov
        val ny = (ch * 0.5f - screenPt.y) / fov
        val rayDir = (hitCache.currentForward + (hitCache.currentRight * nx) + (hitCache.currentUp * ny)).normalized()
        if (abs(rayDir.y) >= 0.015f) {
            val t = (planeY - hitCache.currentCameraEye.y) / rayDir.y
            if (t in 50f..35000f) {
                val hit = hitCache.currentCameraEye + (rayDir * t)
                return Vector3(
                    x = hit.x.coerceIn(0f, room.widthMm),
                    y = planeY,
                    z = hit.z.coerceIn(0f, room.depthMm)
                )
            }
        }
        // Fallback when finger is near/above the horizon: map screen X/Y smoothly into room coordinates
        val uRatio = (screenPt.x / cw).coerceIn(0.05f, 0.95f)
        val vRatio = (screenPt.y / ch).coerceIn(0.05f, 0.95f)
        return Vector3(
            x = (uRatio * room.widthMm).coerceIn(0f, room.widthMm),
            y = planeY,
            z = (vRatio * room.depthMm).coerceIn(0f, room.depthMm)
        )
    }

    // Update live 3D ghost position when dragging an element directly from a menu into the 3D workspace
    var externalGhostWorldPos by remember { mutableStateOf<Vector3?>(null) }
    LaunchedEffect(externalDragType, externalDragRootOffset, viewportOriginInRoot, viewportSizePx) {
        if (externalDragType != null && externalDragRootOffset != null) {
            val localPt = externalDragRootOffset - viewportOriginInRoot
            val cw = viewportSizePx.x
            val ch = viewportSizePx.y
            if (localPt.x in -40f..(cw + 40f) && localPt.y in -40f..(ch + 40f)) {
                val clampedLocal = Offset(
                    localPt.x.coerceIn(0f, cw),
                    localPt.y.coerceIn(0f, ch)
                )
                val hit = screenToHorizontalPlane(clampedLocal, externalDragType.defaultElevationY)
                if (hit != null) {
                    externalGhostWorldPos = hit
                    onExternalDragWorldUpdate?.invoke(hit.x, hit.z)
                }
            }
        } else {
            externalGhostWorldPos = null
        }
    }

    // Smooth 60fps Touch Inertia Momentum Tracking (active only when finger is released)
    var orbitVelocity by remember { mutableStateOf(Offset.Zero) }
    var panVelocity by remember { mutableStateOf(Offset.Zero) }
    var isInteracting by remember { mutableStateOf(false) }
    // v1.13 (P1-16/P1-18) — drag-vs-orbit is decided ONCE per gesture, from
    // the finger-down point (not the drifted centroid), and a two-finger
    // parallel move is a pan, not an orbit. gestureDownPoint is captured in
    // onPress below; gestureClassified3D stops re-testing on every pan event.
    var gestureDownPoint by remember { mutableStateOf<Offset?>(null) }
    var gestureClassified3D by remember { mutableStateOf(false) }
    var twoFingerPanActive by remember { mutableStateOf(false) }

    val currentState by rememberUpdatedState(state)

    LaunchedEffect(isInteracting) {
        if (!isInteracting) {
            // v1.6 — the old fling spun the camera 40–70° after release
            // (a per-gesture-event delta applied per frame with a slow 0.93
            // decay). Velocity is now capped by the policy (≤1.5°/frame,
            // 0.88 decay → ≤ ~11.4° overshoot), and a button/preset tween
            // kills the fling instead of fighting it.
            while (!isInteracting && !currentState.isCameraTweening &&
                (orbitVelocity.getDistanceSquared() > 0.02f || panVelocity.getDistanceSquared() > 0.02f)
            ) {
                withFrameNanos {
                    if (currentState.isCameraTweening) {
                        orbitVelocity = Offset.Zero
                        panVelocity = Offset.Zero
                        return@withFrameNanos
                    }
                    if (currentState.cameraMode == CameraMode.FIRST_PERSON_WALK) {
                        onWalkLook?.invoke(orbitVelocity.x, orbitVelocity.y)
                    } else {
                        if (orbitVelocity != Offset.Zero) {
                            onOrbit(orbitVelocity.x, orbitVelocity.y)
                        }
                        if (panVelocity != Offset.Zero) {
                            onPan?.invoke(panVelocity.x, panVelocity.y)
                        }
                    }
                    orbitVelocity *= CameraMotionPolicy.FLING_DECAY_PER_FRAME
                    panVelocity *= CameraMotionPolicy.FLING_DECAY_PER_FRAME
                }
            }
            if (!isInteracting) {
                orbitVelocity = Offset.Zero
                panVelocity = Offset.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                viewportOriginInRoot = coords.positionInRoot()
                val w = coords.size.width.toFloat()
                val h = coords.size.height.toFloat()
                if (w > 1f && h > 1f) {
                    viewportSizePx = Offset(w, h)
                    hitCache.currentCanvasSize = Offset(w, h)
                }
            }
            .pointerInput(state.cameraMode) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val latestState = currentState
                    val selectedElem = latestState.singleSelectedElement
                    isInteracting = true

                    // 1. Pinch-to-zoom + Two-finger pan (smoothly damped)
                    if (abs(zoom - 1f) > 0.005f) {
                        activeDraggedGizmoAxis = null
                        isDraggingElement3D = false
                        val dampedZoom = 1f + (zoom - 1f) * 0.85f
                        onZoom(dampedZoom)
                        if (pan != Offset.Zero) {
                            // v1.6 — two-finger pan X was inverted (the scene
                            // moved left when the fingers moved right).
                            val (pdx, pdy) = CameraMotionPolicy.panDeltaForDrag(pan.x * 1.6f, pan.y * 1.6f)
                            onPan?.invoke(pdx, pdy)
                            val (pvx, pvy) = CameraMotionPolicy.panDeltaForDrag(pan.x * 0.8f, pan.y * 0.8f)
                            panVelocity = Offset(pvx, pvy)
                        }
                        return@detectTransformGestures
                    }

                    // v1.13 (P1-18) — a two-finger parallel move (no pinch) is a
                    // pan, not an orbit: detectTransformGestures reports it as
                    // pan with zoom ≈ 1, which used to fall through to the orbit
                    // branch below. Walk mode has no pan target, so it keeps
                    // the old look-around behaviour.
                    if (twoFingerPanActive && pan != Offset.Zero &&
                        latestState.cameraMode != CameraMode.FIRST_PERSON_WALK
                    ) {
                        activeDraggedGizmoAxis = null
                        isDraggingElement3D = false
                        val (pdx, pdy) = CameraMotionPolicy.panDeltaForDrag(pan.x * 1.6f, pan.y * 1.6f)
                        onPan?.invoke(pdx, pdy)
                        val (pvx, pvy) = CameraMotionPolicy.panDeltaForDrag(pan.x * 0.8f, pan.y * 0.8f)
                        panVelocity = Offset(pvx, pvy)
                        return@detectTransformGestures
                    }

                    // 2. If in Furniture Placement Mode, dragging moves the 3D ghost preview on the floor/wall
                    if (latestState.isFurniturePlacementMode && pan != Offset.Zero) {
                        val targetY = latestState.activePlacementType.defaultElevationY
                        val hitPt = screenToHorizontalPlane(centroid, targetY)
                        if (hitPt != null) {
                            placementGhostWorldPos = hitPt
                            return@detectTransformGestures
                        }
                    }

                    // 3. Direct 3D Element Dragging (Gizmo Axis OR Cabinet/Model Body Free Floor/Wall Plane Move)
                    if (pan != Offset.Zero && interactionMode3D != Viewport3DInteractionMode.CAMERA_ORBIT_ONLY) {
                        val gO = hitCache.gizmoOriginScreen
                        val gX = hitCache.gizmoAxisXEndScreen
                        val gY = hitCache.gizmoAxisYEndScreen
                        val gZ = hitCache.gizmoAxisZEndScreen

                        if (!gestureClassified3D && !isDraggingElement3D && activeDraggedGizmoAxis == null) {
                            // v1.13 (P1-16) — classify ONCE per gesture, from the
                            // finger-down point. The old code re-tested on the
                            // drifted centroid on every pan event, so a drag
                            // starting on a cabinet edge often became an orbit.
                            gestureClassified3D = true
                            val hitPoint = gestureDownPoint ?: centroid
                            val hitRadius = 76f
                            val hitGizmo = if (selectedElem != null && gO != null) {
                                when {
                                    gX != null && (hitPoint - gX).getDistance() <= hitRadius -> 'X'
                                    gY != null && (hitPoint - gY).getDistance() <= hitRadius -> 'Y'
                                    gZ != null && (hitPoint - gZ).getDistance() <= hitRadius -> 'Z'
                                    (hitPoint - gO).getDistance() <= hitRadius -> {
                                        if (interactionMode3D == Viewport3DInteractionMode.MOVE_ELEVATION_Y) 'Y' else 'F'
                                    }
                                    else -> null
                                }
                            } else null

                            if (hitGizmo != null && selectedElem != null && !selectedElem.isLocked) {
                                activeDraggedGizmoAxis = hitGizmo
                                isDraggingElement3D = true
                                draggedElementId3D = selectedElem.id
                                dragStartPos3D = selectedElem.position
                                dragStartRot3D = selectedElem.rotationY
                                dragStartDims3D = selectedElem.dimensions
                                accumDragDelta3D = Vector3.ZERO
                                smoothedDragDelta3D = Vector3.ZERO
                            } else if (interactionMode3D == Viewport3DInteractionMode.MOVE_MODEL_XZ ||
                                interactionMode3D == Viewport3DInteractionMode.MOVE_ELEVATION_Y
                            ) {
                                // v1.13 (P1-16) — no more `?: selectedElem?.id`
                                // fallback: dragging empty space in a Move mode
                                // used to grab the selected cabinet, making it
                                // impossible to orbit there. Empty space orbits.
                                val hitId = hitTestElement3D(hitPoint)
                                val targetElem = latestState.project.elements.find { it.id == hitId }
                                if (targetElem != null && !targetElem.isLocked) {
                                    if (selectedElem?.id != targetElem.id) {
                                        onSelectElement(targetElem.id)
                                    }
                                    activeDraggedGizmoAxis = if (interactionMode3D == Viewport3DInteractionMode.MOVE_ELEVATION_Y) 'Y' else 'F'
                                    isDraggingElement3D = true
                                    draggedElementId3D = targetElem.id
                                    dragStartPos3D = targetElem.position
                                    dragStartRot3D = targetElem.rotationY
                                    dragStartDims3D = targetElem.dimensions
                                    accumDragDelta3D = Vector3.ZERO
                                    smoothedDragDelta3D = Vector3.ZERO
                                }
                            } else {
                                // Auto Smart Mode: check if user touched inside any 3D cabinet/model projected bounding box
                                val hitId = hitTestElement3D(hitPoint)
                                if (hitId != null) {
                                    val targetElem = latestState.project.elements.find { it.id == hitId }
                                    if (targetElem != null && !targetElem.isLocked) {
                                        if (selectedElem?.id != targetElem.id) {
                                            onSelectElement(targetElem.id)
                                        }
                                        activeDraggedGizmoAxis = 'F'
                                        isDraggingElement3D = true
                                        draggedElementId3D = targetElem.id
                                        dragStartPos3D = targetElem.position
                                        dragStartRot3D = targetElem.rotationY
                                        dragStartDims3D = targetElem.dimensions
                                        accumDragDelta3D = Vector3.ZERO
                                        smoothedDragDelta3D = Vector3.ZERO
                                    }
                                }
                            }
                        }

                        if (isDraggingElement3D && activeDraggedGizmoAxis != null) {
                            orbitVelocity = Offset.Zero
                            panVelocity = Offset.Zero
                            // Calculate camera-relative horizontal basis vectors so dragging matches finger direction!
                            val rawRight = Vector3(hitCache.currentRight.x, 0f, hitCache.currentRight.z)
                            val floorRight = if (rawRight.lengthSquared() > 0.001f) rawRight.normalized() else Vector3.UNIT_X
                            val rawFwd = Vector3(hitCache.currentForward.x, 0f, hitCache.currentForward.z)
                            val floorFwd = if (rawFwd.lengthSquared() > 0.001f) rawFwd.normalized() else Vector3.UNIT_Z

                            val activeElem = latestState.project.elements.find { it.id == draggedElementId3D } ?: selectedElem
                            val distToCam = if (activeElem != null) {
                                (activeElem.position - hitCache.currentCameraEye).length().coerceIn(800f, 9000f)
                            } else 3200f
                            val mmPerPixel = (distToCam / hitCache.currentFovScale.coerceAtLeast(350f)).coerceIn(1.1f, 4.8f)

                            val stepDelta = when (activeDraggedGizmoAxis) {
                                'X' -> {
                                    val signX = if (floorRight.x >= -0.15f) 1f else -1f
                                    Vector3(pan.x * mmPerPixel * signX, 0f, 0f)
                                }
                                'Y' -> {
                                    Vector3(0f, -pan.y * mmPerPixel, 0f)
                                }
                                'Z' -> {
                                    val deltaZ = (-pan.y * floorFwd.z + pan.x * floorRight.z) * mmPerPixel
                                    Vector3(0f, 0f, deltaZ)
                                }
                                else -> {
                                    (floorRight * (pan.x * mmPerPixel)) + (floorFwd * (-pan.y * mmPerPixel))
                                }
                            }

                            accumDragDelta3D = accumDragDelta3D + stepDelta
                            // Smooth exponential interpolation (0.72f) eliminates micro-jitter during 3D touch dragging
                            smoothedDragDelta3D = Vector3(
                                x = smoothedDragDelta3D.x + (accumDragDelta3D.x - smoothedDragDelta3D.x) * 0.72f,
                                y = smoothedDragDelta3D.y + (accumDragDelta3D.y - smoothedDragDelta3D.y) * 0.72f,
                                z = smoothedDragDelta3D.z + (accumDragDelta3D.z - smoothedDragDelta3D.z) * 0.72f
                            )
                            val startPos = dragStartPos3D
                            val draggedId = draggedElementId3D
                            if (onMoveElementToPosition != null && startPos != null && draggedId != null) {
                                onMoveElementToPosition(draggedId, startPos + smoothedDragDelta3D)
                            } else {
                                onMoveSelected(stepDelta.x, stepDelta.y, stepDelta.z)
                            }
                            return@detectTransformGestures
                        }
                    }

                    // v1.13 (P1-16) — no per-event drag reset here anymore:
                    // the classification above runs once per gesture, and drag
                    // state is cleared on release (onPress) / tap, so a gesture
                    // can no longer flip between drag and orbit mid-stroke.
                    if (pan != Offset.Zero) {
                        if (latestState.cameraMode == CameraMode.FIRST_PERSON_WALK) {
                            // v1.6 — walk-look yaw was inverted (drag right
                            // looked left). Pitch already followed the finger.
                            val (dyaw, dpitch) = CameraMotionPolicy.walkLookDeltaForDrag(pan.x, pan.y)
                            onWalkLook?.invoke(dyaw, dpitch)
                            val (cvx, cvy) = CameraMotionPolicy.cappedFlingVelocity(
                                orbitVelocity.x * 0.35f + dyaw * 0.65f,
                                orbitVelocity.y * 0.35f + dpitch * 0.65f
                            )
                            orbitVelocity = Offset(cvx, cvy)
                        } else {
                            // v1.6 — THE core bug: the orbit drag moved the
                            // scene OPPOSITE to the finger on both axes
                            // (verified by projecting a fixed wall point).
                            // The scene now follows the finger.
                            val (dyaw, dpitch) = CameraMotionPolicy.orbitDeltaForDrag(pan.x, pan.y)
                            onOrbit(dyaw, dpitch)
                            val (cvx, cvy) = CameraMotionPolicy.cappedFlingVelocity(
                                orbitVelocity.x * 0.35f + dyaw * 0.65f,
                                orbitVelocity.y * 0.35f + dpitch * 0.65f
                            )
                            orbitVelocity = Offset(cvx, cvy)
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { pressPt ->
                        isInteracting = true
                        orbitVelocity = Offset.Zero
                        panVelocity = Offset.Zero
                        // v1.13 (P1-16) — a new gesture starts here: remember
                        // where the finger went down; the transform detector
                        // classifies drag-vs-orbit from this point, once.
                        gestureDownPoint = pressPt
                        gestureClassified3D = false
                        val latestState = currentState
                        if (latestState.isFurniturePlacementMode) {
                            val targetY = latestState.activePlacementType.defaultElevationY
                            placementGhostWorldPos = screenToHorizontalPlane(pressPt, targetY)
                        }
                        tryAwaitRelease()
                        isInteracting = false
                        // Commit Undo/Redo command if an element was dragged in 3D
                        if (isDraggingElement3D && draggedElementId3D != null && dragStartPos3D != null && dragStartRot3D != null && dragStartDims3D != null) {
                            onCommitTransform?.invoke(
                                draggedElementId3D!!,
                                dragStartPos3D!!,
                                dragStartRot3D!!,
                                dragStartDims3D!!
                            )
                        }
                        // If user dragged & released in Furniture Placement mode, drop and lock furniture at ghost pos
                        if (latestState.isFurniturePlacementMode && placementGhostWorldPos != null) {
                            val dropPt = placementGhostWorldPos!!
                            placementGhostWorldPos = null
                            onPlaceFurnitureAt?.invoke(dropPt.x, dropPt.z)
                        }
                        isDraggingElement3D = false
                        activeDraggedGizmoAxis = null
                        draggedElementId3D = null
                        accumDragDelta3D = Vector3.ZERO
                        smoothedDragDelta3D = Vector3.ZERO
                        gestureDownPoint = null
                        gestureClassified3D = false
                    },
                    onTap = { tapOffset ->
                        val latestState = currentState
                        activeDraggedGizmoAxis = null
                        isDraggingElement3D = false
                        gestureDownPoint = null
                        gestureClassified3D = false
                        accumDragDelta3D = Vector3.ZERO

                        // Check if tapping an existing element first (using full 2D projected bounding box + center fallback)
                        val hitId = hitTestElement3D(tapOffset)
                        if (hitId != null) {
                            onSelectElement(hitId)
                            return@detectTapGestures
                        }

                        // Otherwise, if in Furniture Placement Mode, place & lock furniture at the tapped 3D floor/wall point
                        if (latestState.isFurniturePlacementMode && onPlaceFurnitureAt != null) {
                            val targetY = latestState.activePlacementType.defaultElevationY
                            val worldHit = screenToHorizontalPlane(tapOffset, targetY)
                            if (worldHit != null) {
                                onPlaceFurnitureAt(worldHit.x, worldHit.z)
                            }
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                // v1.13 (P1-18) — passive two-finger tracker: counts pressed
                // pointers without consuming anything, so the transform
                // detector above can tell a parallel two-finger move (pan)
                // from a one-finger drag (orbit / element move).
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        twoFingerPanActive = event.changes.count { it.pressed } >= 2
                    }
                }
            }
    ) {
        // Phase B Slice 3 — the Filament live view replaces the old Canvas
        // projector while the flag is on (and Filament has not failed).
        // The old Canvas code below is NOT deleted: it is the fallback.
        if (!useFilamentLive) {
            Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height
            hitCache.currentCanvasSize = Offset(canvasW, canvasH)

            // Studio Architectural Backdrop Gradient (prevents flat void appearance)
            drawRect(
                brush = backdropBrush
            )

            val cameraEye: Vector3
            val forward: Vector3
            val right: Vector3
            val up: Vector3
            // Aspect-ratio-aware perspective focal length (~48° natural architectural lens)
            val fovScale = min(canvasW, canvasH) * 1.05f

            if (state.cameraMode == CameraMode.FIRST_PERSON_WALK) {
                cameraEye = state.walkCameraPosition
                val yawRad = Math.toRadians(state.walkLookYaw.toDouble()).toFloat()
                val pitchRad = Math.toRadians(state.walkLookPitch.toDouble()).toFloat()

                forward = Vector3(
                    x = cos(pitchRad) * sin(yawRad),
                    y = sin(pitchRad),
                    z = cos(pitchRad) * cos(yawRad)
                ).normalized()
                val worldUp = Vector3.UNIT_Y
                val r = forward.cross(worldUp)
                right = if (r.lengthSquared() > 0.001f) r.normalized() else Vector3.UNIT_X
                up = right.cross(forward).normalized()
            } else {
                val yawRad = Math.toRadians(state.cameraYaw.toDouble()).toFloat()
                val pitchRad = Math.toRadians(state.cameraPitch.toDouble()).toFloat()
                val distance = (max(room.widthMm, room.depthMm) * 1.38f) / state.cameraZoom

                val target = roomCenter + Vector3(state.cameraPanX, state.cameraPanY * 0.6f, 0f)
                val eyeX = target.x + distance * cos(pitchRad) * sin(yawRad)
                val eyeY = (target.y + distance * sin(pitchRad)).coerceAtLeast(180f)
                val eyeZ = target.z + distance * cos(pitchRad) * cos(yawRad)
                // v1.12 (P1-19) — during a preset glide the tween owns the eye
                // (the lerped position in walkCameraPosition). The orbit formula
                // would jump at the mode flip, so the tween eye wins while
                // tweening; at the end it equals the orbit-derived eye, so the
                // hand-back is seamless.
                cameraEye = if (state.isCameraTweening) state.walkCameraPosition else Vector3(eyeX, eyeY, eyeZ)

                val fwd = (target - cameraEye)
                forward = if (fwd.lengthSquared() > 0.001f) fwd.normalized() else Vector3(0f, 0f, -1f)
                val worldUp = Vector3.UNIT_Y
                val r = forward.cross(worldUp)
                right = if (r.lengthSquared() > 0.001f) r.normalized() else Vector3.UNIT_X
                up = right.cross(forward).normalized()
            }

            hitCache.currentCameraEye = cameraEye
            hitCache.currentForward = forward
            hitCache.currentRight = right
            hitCache.currentUp = up
            hitCache.currentFovScale = fovScale

            fun project3DTo2D(p: Vector3): Pair<Offset, Float>? {
                val toPoint = p - cameraEye
                val camZ = toPoint.dot(forward)
                // Near-plane clamp so close floor/wall vertices still project instead of vanishing
                val safeZ = if (camZ <= 25f) {
                    if (camZ <= -400f) return null
                    25f
                } else camZ

                val camX = toPoint.dot(right)
                val camY = toPoint.dot(up)

                val screenX = canvasW * 0.5f + (camX / safeZ) * fovScale
                val screenY = canvasH * 0.5f - (camY / safeZ) * fovScale
                return Pair(Offset(screenX, screenY), safeZ)
            }

            // Phase B Slice 6 — camera-space projector for near-plane
            // clipping (walk close to a cabinet, orbit-zoom inside the
            // room, look up at the ceiling): faces straddling the near
            // plane are clipped instead of dropped whole. The 25 mm near
            // plane matches project3DTo2D's clamp above.
            fun toCameraSpace(p: Vector3): Vector3 {
                val d = p - cameraEye
                return Vector3(d.dot(right), d.dot(up), d.dot(forward))
            }

            fun projectCameraSpace(cam: Vector3): Pair<Offset, Float>? {
                val safeZ = if (cam.z <= 25f) {
                    if (cam.z <= -400f) return null
                    25f
                } else cam.z
                val screenX = canvasW * 0.5f + (cam.x / safeZ) * fovScale
                val screenY = canvasH * 0.5f - (cam.y / safeZ) * fovScale
                return Pair(Offset(screenX, screenY), safeZ)
            }

            val cameraSpaceProjector = CameraSpaceProjector(
                toCameraSpace = ::toCameraSpace,
                projectCameraSpace = ::projectCameraSpace,
                nearMm = 25f
            )

            val azRad = Math.toRadians(state.sunAzimuthDeg.toDouble()).toFloat()
            val elRad = Math.toRadians(state.sunElevationDeg.toDouble()).toFloat()
            val lightDir = Vector3(
                x = cos(elRad) * sin(azRad),
                y = sin(elRad).coerceAtLeast(0.12f),
                z = cos(elRad) * cos(azRad)
            ).normalized()

            renderRealisticFloor(
                room = room,
                elements = elements,
                project = ::project3DTo2D,
                archVizMode = archVizMode,
                sunAzimuthDeg = state.sunAzimuthDeg,
                sunElevationDeg = state.sunElevationDeg,
                cameraSpace = cameraSpaceProjector
            )

            // Draw 3D Floor Door-Opening Clearance Zones (when insufficient or selected)
            if (state.showErgonomicOverlay) {
                state.validationReport.doorClearanceZones.forEach { zone ->
                    if (zone.isInsufficient || zone.elementId in selectedIds) {
                        val depthMm = if (zone.isInsufficient) {
                            zone.availableClearanceMm.coerceIn(220f, zone.recommendedWalkwayMm)
                        } else {
                            zone.requiredDoorSwingMm
                        }
                        val rightVec = Vector3(-zone.frontNormal.z, 0f, zone.frontNormal.x).normalized()
                        val halfSpanMm = 260f
                        val c0 = zone.frontOriginMm - (rightVec * halfSpanMm) + Vector3(0f, 8f, 0f)
                        val c1 = zone.frontOriginMm + (rightVec * halfSpanMm) + Vector3(0f, 8f, 0f)
                        val c2 = c1 + (zone.frontNormal * depthMm)
                        val c3 = c0 + (zone.frontNormal * depthMm)

                        // Phase B Slice 6 — the zone quad is clipped at
                        // the near plane instead of dropped whole when a
                        // corner falls behind the camera.
                        val zonePts = projectClippedPolygon(
                            listOf(c0, c1, c2, c3), cameraSpaceProjector
                        )
                        if (zonePts != null) {
                            val zonePath = scratchPath.apply {
                                reset()
                                moveTo(zonePts[0].x, zonePts[0].y)
                                for (i in 1 until zonePts.size) lineTo(zonePts[i].x, zonePts[i].y)
                                close()
                            }
                            val zColor = when {
                                zone.isCriticalSwingBlocked -> AppColors.Error
                                zone.isInsufficient -> AppColors.Warning
                                else -> AppColors.Success
                            }
                            drawPath(zonePath, color = zColor.copy(alpha = 0.24f))
                            drawPath(zonePath, color = zColor.copy(alpha = 0.85f), style = Stroke(width = 2.2f))
                        }
                    }
                }
            }

            // Draw Room Walls with Smart Architectural Cutaway (foreground walls auto-fade so they never block the kitchen)
            val rawWallColor = Color(room.wallFinish.colorHex)
            val wallColor = when (archVizMode) {
                ArchVizRenderMode.ARCHITECTURAL_CLAY -> Color(0xFFECE8DF)
                ArchVizRenderMode.TECHNICAL_XRAY -> Color(0xFF0E1D33)
                ArchVizRenderMode.LUXURY_NIGHT_3000K -> rawWallColor.copy(
                    red = (rawWallColor.red * 0.65f).coerceIn(0f, 1f),
                    green = (rawWallColor.green * 0.62f).coerceIn(0f, 1f),
                    blue = (rawWallColor.blue * 0.68f).coerceIn(0f, 1f)
                )
                ArchVizRenderMode.PHOTOREAL_DAYLIGHT -> rawWallColor
            }
            room.walls.filter { it.isEnabled }.forEach { wall ->
                val wallSamplePt = when (wall.side) {
                    WallSide.NORTH -> Vector3(room.widthMm * 0.5f, room.heightMm * 0.5f, 0f)
                    WallSide.SOUTH -> Vector3(room.widthMm * 0.5f, room.heightMm * 0.5f, room.depthMm)
                    WallSide.WEST -> Vector3(0f, room.heightMm * 0.5f, room.depthMm * 0.5f)
                    WallSide.EAST -> Vector3(room.widthMm, room.heightMm * 0.5f, room.depthMm * 0.5f)
                }
                val toCamera = (cameraEye - wallSamplePt).normalized()
                val facingCameraDot = wall.innerNormal.dot(toCamera)
                // v1.5 — GRADUAL cutaway: the old binary switch (dot < 0.08)
                // made the wall pop in/out in a single frame while orbiting
                // (the jump seen in the v1.4 video). The wall now fades
                // smoothly as the camera swings around it: full at
                // dot >= 0.35, gone at dot <= 0.05, and a low curb keeps the
                // room bounds readable while it is mostly faded.
                val cutawayAlpha = if (state.cameraMode == CameraMode.FIRST_PERSON_WALK) 1f
                else ((facingCameraDot - 0.05f) / 0.30f).coerceIn(0f, 1f)

                fun drawCutawayCurb() {
                    // Sleek 60mm low architectural plinth curb for foreground
                    // cutaway walls so room bounds remain clear.
                    val (c0, c1) = when (wall.side) {
                        WallSide.NORTH -> Pair(Vector3(0f, 0f, 0f), Vector3(room.widthMm, 45f, 0f))
                        WallSide.SOUTH -> Pair(Vector3(0f, 0f, room.depthMm), Vector3(room.widthMm, 45f, room.depthMm))
                        WallSide.WEST -> Pair(Vector3(0f, 0f, 0f), Vector3(0f, 45f, room.depthMm))
                        WallSide.EAST -> Pair(Vector3(room.widthMm, 0f, 0f), Vector3(room.widthMm, 45f, room.depthMm))
                    }
                    val p0 = project3DTo2D(c0)?.first
                    val p1 = project3DTo2D(Vector3(c1.x, 0f, c1.z))?.first
                    if (p0 != null && p1 != null) {
                        drawLine(AppColors.TextSecondary.copy(alpha = 0.33f), p0, p1, strokeWidth = 2.5f)
                    }
                }

                if (cutawayAlpha <= 0.02f) {
                    drawCutawayCurb()
                    return@forEach
                }
                if (cutawayAlpha < 0.6f) drawCutawayCurb()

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
                    val w0Top = w0.copy(y = tY)
                    val w1Top = w1.copy(y = tY)

                    // Phase B Slice 6 — wall blocks are clipped at the
                    // near plane (walk mode: the wall beside you no longer
                    // pops out of existence when a corner passes behind
                    // the eye).
                    val wallPts = projectClippedPolygon(
                        listOf(w0, w1, w1Top, w0Top), cameraSpaceProjector
                    )

                    if (wallPts != null) {
                        val wallPath = scratchPath.apply {
                            reset()
                            moveTo(wallPts[0].x, wallPts[0].y)
                            for (i in 1 until wallPts.size) lineTo(wallPts[i].x, wallPts[i].y)
                            close()
                        }
                        val shade = (0.58f + 0.42f * max(0f, wall.innerNormal.dot(lightDir))).coerceIn(0.52f, 1.0f)
                        val shadedTop = wallColor.copy(
                            red = (wallColor.red * shade).coerceIn(0f, 1f),
                            green = (wallColor.green * shade).coerceIn(0f, 1f),
                            blue = (wallColor.blue * shade).coerceIn(0f, 1f),
                            alpha = 0.96f * cutawayAlpha
                        )
                        val shadedBottom = wallColor.copy(
                            red = (wallColor.red * shade * 0.86f).coerceIn(0f, 1f),
                            green = (wallColor.green * shade * 0.86f).coerceIn(0f, 1f),
                            blue = (wallColor.blue * shade * 0.86f).coerceIn(0f, 1f),
                            alpha = 0.98f * cutawayAlpha
                        )
                        drawPath(
                            wallPath,
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(shadedTop, shadedBottom),
                                startY = wallPts.minOf { it.y },
                                endY = wallPts.maxOf { it.y }
                            )
                        )
                        drawPath(wallPath, color = AppColors.Surface.copy(alpha = 0.27f).copy(alpha = 0.27f * cutawayAlpha), style = Stroke(width = 1.3f))
                    }
                }

                // Render Window Zebra Blinds / Daylight Glass & Door Frames
                wall.openings.forEach { opening ->
                    val (opStart, opEnd) = when (wall.side) {
                        WallSide.NORTH -> Pair(
                            Vector3(opening.offsetMm, opening.sillHeightMm, 0f),
                            Vector3(opening.offsetMm + opening.widthMm, opening.sillHeightMm + opening.heightMm, 0f)
                        )
                        WallSide.SOUTH -> Pair(
                            Vector3(opening.offsetMm, opening.sillHeightMm, room.depthMm),
                            Vector3(opening.offsetMm + opening.widthMm, opening.sillHeightMm + opening.heightMm, room.depthMm)
                        )
                        WallSide.WEST -> Pair(
                            Vector3(0f, opening.sillHeightMm, opening.offsetMm),
                            Vector3(0f, opening.sillHeightMm + opening.heightMm, opening.offsetMm + opening.widthMm)
                        )
                        WallSide.EAST -> Pair(
                            Vector3(room.widthMm, opening.sillHeightMm, opening.offsetMm),
                            Vector3(room.widthMm, opening.sillHeightMm + opening.heightMm, opening.offsetMm + opening.widthMm)
                        )
                    }
                    // Phase B Slice 6 — window/door frames are clipped
                    // at the near plane like the walls.
                    val framePts = projectClippedPolygon(
                        listOf(
                            opStart,
                            Vector3(opEnd.x, opStart.y, opEnd.z),
                            opEnd,
                            Vector3(opStart.x, opEnd.y, opStart.z)
                        ),
                        cameraSpaceProjector
                    )

                    if (framePts != null) {
                        val framePath = scratchPath.apply {
                            reset()
                            moveTo(framePts[0].x, framePts[0].y)
                            for (i in 1 until framePts.size) lineTo(framePts[i].x, framePts[i].y)
                            close()
                        }
                        val frameColor = if (opening.type == OpeningType.DOOR) Color(0xCC4A3525) else AppColors.AccentPale.copy(alpha = 0.67f)
                        drawPath(framePath, color = frameColor.copy(alpha = frameColor.alpha * cutawayAlpha))
                        drawPath(framePath, color = AppColors.Background.copy(alpha = cutawayAlpha), style = Stroke(width = 3.5f))
                    }
                }
            }

            renderCeilingAndBacksplashLighting(
                room = room,
                elements = elements,
                project = ::project3DTo2D,
                archVizMode = archVizMode,
                cameraSpace = cameraSpaceProjector
            )

            // Draw live 3D Volumetric Cabinet Ghost Preview when dragging from a menu OR dragging in 3D placement mode
            val activeGhostType = externalDragType ?: state.activePlacementType
            val activeRawGhostPos = externalGhostWorldPos ?: placementGhostWorldPos
            activeRawGhostPos?.let { rawGhostPos ->
                val ghostDims = activeGhostType.defaultDimensions
                val tempCandidate = com.example.domain.model.KitchenElement(
                    id = "ghost_preview_3d",
                    name = activeGhostType.title,
                    type = activeGhostType,
                    position = rawGhostPos,
                    dimensions = ghostDims
                )
                val snapRes = com.example.core.geometry.SmartSnapper.snap(
                    target = tempCandidate,
                    existingElements = elements,
                    room = room,
                    snapThresholdMm = state.snapThresholdMm,
                    preventOverlap = true
                )
                val ghostPos = snapRes.position
                val isGhostColliding = snapRes.hasCollisionOrViolation
                val isRot = snapRes.rotationY == 90f || snapRes.rotationY == 270f
                val hw = (if (isRot) ghostDims.z else ghostDims.x) * 0.5f
                val hd = (if (isRot) ghostDims.x else ghostDims.z) * 0.5f
                val gh = ghostDims.y

                val b0 = project3DTo2D(Vector3(ghostPos.x - hw, ghostPos.y, ghostPos.z - hd))?.first
                val b1 = project3DTo2D(Vector3(ghostPos.x + hw, ghostPos.y, ghostPos.z - hd))?.first
                val b2 = project3DTo2D(Vector3(ghostPos.x + hw, ghostPos.y, ghostPos.z + hd))?.first
                val b3 = project3DTo2D(Vector3(ghostPos.x - hw, ghostPos.y, ghostPos.z + hd))?.first

                val t0 = project3DTo2D(Vector3(ghostPos.x - hw, ghostPos.y + gh, ghostPos.z - hd))?.first
                val t1 = project3DTo2D(Vector3(ghostPos.x + hw, ghostPos.y + gh, ghostPos.z - hd))?.first
                val t2 = project3DTo2D(Vector3(ghostPos.x + hw, ghostPos.y + gh, ghostPos.z + hd))?.first
                val t3 = project3DTo2D(Vector3(ghostPos.x - hw, ghostPos.y + gh, ghostPos.z + hd))?.first

                val ghostFill = if (isGhostColliding) AppColors.Error.copy(alpha = 0.4f) else AppColors.Success.copy(alpha = 0.27f)
                val ghostTopFill = if (isGhostColliding) AppColors.Error.copy(alpha = 0.53f) else AppColors.SuccessLight.copy(alpha = 0.4f)
                val ghostStroke = if (isGhostColliding) AppColors.Error else AppColors.Success

                if (b0 != null && b1 != null && b2 != null && b3 != null) {
                    val ghostFloorPath = scratchPath.apply {
                        reset()
                        moveTo(b0.x, b0.y)
                        lineTo(b1.x, b1.y)
                        lineTo(b2.x, b2.y)
                        lineTo(b3.x, b3.y)
                        close()
                    }
                    drawPath(ghostFloorPath, color = ghostFill)
                    drawPath(ghostFloorPath, color = ghostStroke, style = Stroke(width = if (isGhostColliding) 4.2f else 3f))
                    if (isGhostColliding) {
                        drawLine(AppColors.Error, b0, b2, strokeWidth = 3f)
                        drawLine(AppColors.Error, b1, b3, strokeWidth = 3f)
                    }
                }

                // Draw 3D volumetric cabinet prism so user sees the exact 3D cabinet height & shape while dragging
                if (b0 != null && b1 != null && b2 != null && b3 != null && t0 != null && t1 != null && t2 != null && t3 != null) {
                    val topPath = scratchPath.apply {
                        reset()
                        moveTo(t0.x, t0.y)
                        lineTo(t1.x, t1.y)
                        lineTo(t2.x, t2.y)
                        lineTo(t3.x, t3.y)
                        close()
                    }
                    drawPath(topPath, color = ghostTopFill)
                    drawPath(topPath, color = ghostStroke, style = Stroke(width = 2.6f))
                    drawLine(ghostStroke, b0, t0, strokeWidth = 2.2f)
                    drawLine(ghostStroke, b1, t1, strokeWidth = 2.2f)
                    drawLine(ghostStroke, b2, t2, strokeWidth = 2.2f)
                    drawLine(ghostStroke, b3, t3, strokeWidth = 2.2f)
                }
            }

            val sortedElements = elements.map { elem ->
                val center = elem.position + Vector3(0f, elem.dimensions.y * 0.5f, 0f)
                val dist = (center - cameraEye).length()
                Pair(elem, dist)
            }.sortedByDescending { it.second }

            val activeCol = state.collisionResult

            hitCache.projectedElementCenters.clear()
            hitCache.projectedElementBounds.clear()
            hitCache.frontToBackElementIds = sortedElements.asReversed().map { it.first.id }
            hitCache.gizmoOriginScreen = null
            hitCache.gizmoAxisXEndScreen = null
            hitCache.gizmoAxisYEndScreen = null
            hitCache.gizmoAxisZEndScreen = null

            sortedElements.forEach { (elem, _) ->
                val center3D = elem.position + Vector3(0f, elem.dimensions.y * 0.5f, 0f)
                project3DTo2D(center3D)?.first?.let { screenPt ->
                    hitCache.projectedElementCenters[elem.id] = screenPt
                }

                // Compute 2D projected bounding box across all 8 corners of the 3D element for accurate touch hit-testing
                val aabb = elem.getAABB()
                val corners3D = listOf(
                    Vector3(aabb.min.x, aabb.min.y, aabb.min.z),
                    Vector3(aabb.max.x, aabb.min.y, aabb.min.z),
                    Vector3(aabb.max.x, aabb.min.y, aabb.max.z),
                    Vector3(aabb.min.x, aabb.min.y, aabb.max.z),
                    Vector3(aabb.min.x, aabb.max.y, aabb.min.z),
                    Vector3(aabb.max.x, aabb.max.y, aabb.min.z),
                    Vector3(aabb.max.x, aabb.max.y, aabb.max.z),
                    Vector3(aabb.min.x, aabb.max.y, aabb.max.z)
                )
                var minScreenX = Float.POSITIVE_INFINITY
                var minScreenY = Float.POSITIVE_INFINITY
                var maxScreenX = Float.NEGATIVE_INFINITY
                var maxScreenY = Float.NEGATIVE_INFINITY
                var projectedCornerCount = 0
                for (corner in corners3D) {
                    val pCorner = project3DTo2D(corner)?.first
                    if (pCorner != null) {
                        minScreenX = min(minScreenX, pCorner.x)
                        minScreenY = min(minScreenY, pCorner.y)
                        maxScreenX = max(maxScreenX, pCorner.x)
                        maxScreenY = max(maxScreenY, pCorner.y)
                        projectedCornerCount++
                    }
                }
                if (projectedCornerCount >= 2) {
                    val padPx = 12f
                    hitCache.projectedElementBounds[elem.id] = android.graphics.RectF(
                        minScreenX - padPx,
                        minScreenY - padPx,
                        maxScreenX + padPx,
                        maxScreenY + padPx
                    )
                }

                val isElemSelected = elem.id in selectedIds
                val isElemColliding = (isElemSelected && activeCol?.hasCollision == true) || elem.id in collidingIdSet

                // Phase B Slice 5 — the old view's fixed-offset contact
                // shadows are gone: they were fixed-alpha footprint
                // polygons (a 1.12x penumbra + a core, offset down-screen
                // by fixed pixels) that faked grounding without any light
                // transport. The Filament live view grounds cabinets with
                // real shadow-mapped sun/LED light instead; the old view
                // keeps its flat shading. (The
                // realismSettings.contactShadows toggle was removed with
                // the setting itself (Phase B Slice 7); nothing reads it.)
                renderCabinetRealisticDetails(
                    elem = elem,
                    cameraEye = cameraEye,
                    lightDir = lightDir,
                    isSelected = isElemSelected,
                    project = ::project3DTo2D,
                    isColliding = isElemColliding,
                    archVizMode = archVizMode,
                    cameraSpace = cameraSpaceProjector
                )

                // Section 1: Draw Direct 3D Axis Gizmo Arrows (X/Y/Z) & On-Canvas Dimension Pill directly above the selected cabinet
                if (singleSelected != null && elem.id == singleSelected.id) {
                    val topCenter3D = elem.position + Vector3(0f, elem.dimensions.y + 40f, 0f)
                    val axisLenMm = 320f
                    val pO = project3DTo2D(center3D)?.first
                    val pX = project3DTo2D(center3D + Vector3(axisLenMm, 0f, 0f))?.first
                    val pY = project3DTo2D(center3D + Vector3(0f, axisLenMm, 0f))?.first
                    val pZ = project3DTo2D(center3D + Vector3(0f, 0f, axisLenMm))?.first
                    val pTop = project3DTo2D(topCenter3D)?.first

                    hitCache.gizmoOriginScreen = pO
                    hitCache.gizmoAxisXEndScreen = pX
                    hitCache.gizmoAxisYEndScreen = pY
                    hitCache.gizmoAxisZEndScreen = pZ

                    val labelPaint = gizmoLabelPaint

                    if (pO != null && pX != null) {
                        drawLine(AppColors.Error, pO, pX, strokeWidth = 5f)
                        drawCircle(AppColors.Error, radius = 10f, center = pX)
                        drawContext.canvas.nativeCanvas.drawText("X", pX.x + 8f, pX.y + 6f, labelPaint)
                    }
                    if (pO != null && pY != null) {
                        drawLine(AppColors.Success, pO, pY, strokeWidth = 5f)
                        drawCircle(AppColors.Success, radius = 10f, center = pY)
                        drawContext.canvas.nativeCanvas.drawText("Y", pY.x + 8f, pY.y - 6f, labelPaint)
                    }
                    if (pO != null && pZ != null) {
                        drawLine(AppColors.Accent, pO, pZ, strokeWidth = 5f)
                        drawCircle(AppColors.Accent, radius = 10f, center = pZ)
                        drawContext.canvas.nativeCanvas.drawText("Z", pZ.x + 8f, pZ.y + 6f, labelPaint)
                    }
                    if (pO != null) {
                        drawCircle(if (isElemColliding) AppColors.Error else Color.White, radius = 8f, center = pO)
                    }

                    // Draw compact 3D floating dimension tag directly on Canvas above the cabinet
                    val anchorPt = pTop ?: pO
                    if (anchorPt != null) {
                        val badgeText = MeasurementUnitSystem.formatDimensions(
                            widthMm = elem.dimensions.x,
                            heightMm = elem.dimensions.y,
                            depthMm = elem.dimensions.z,
                            unitSystem = state.unitSystem
                        )
                        val badgePaint = gizmoBadgePaint
                        val bgPaint = gizmoBadgeBgPaint.also {
                            it.color = if (isElemColliding) android.graphics.Color.argb(220, 127, 29, 29)
                            else android.graphics.Color.argb(215, 15, 23, 42)
                        }
                        val strokePaint = gizmoBadgeStrokePaint.also {
                            it.color = if (isElemColliding) android.graphics.Color.argb(255, 239, 68, 68)
                            else android.graphics.Color.argb(235, 56, 189, 248)
                        }
                        val tw = badgePaint.measureText(badgeText)
                        val bx = anchorPt.x.coerceIn(tw * 0.5f + 16f, canvasW - tw * 0.5f - 16f)
                        val by = (anchorPt.y - 22f).coerceIn(36f, canvasH - 36f)
                        val rect = android.graphics.RectF(bx - tw * 0.5f - 10f, by - 22f, bx + tw * 0.5f + 10f, by + 6f)
                        drawContext.canvas.nativeCanvas.drawRoundRect(rect, 8f, 8f, bgPaint)
                        drawContext.canvas.nativeCanvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                        drawContext.canvas.nativeCanvas.drawText(badgeText, bx, by - 2f, badgePaint)
                    }
                }
            }

            state.activeSnapGuideLines.forEach { guide ->
                val pStart = project3DTo2D(guide.start)
                val pEnd = project3DTo2D(guide.end)
                if (pStart != null && pEnd != null) {
                    val guideColor = when {
                        guide.isCollisionWarning -> AppColors.Error
                        guide.isWallGuide -> AppColors.Success
                        else -> AppColors.Cyan
                    }
                    drawLine(
                        color = guideColor,
                        start = pStart.first,
                        end = pEnd.first,
                        strokeWidth = if (guide.isCollisionWarning) 4.5f else 3.5f
                    )
                    drawCircle(color = guideColor, radius = if (guide.isCollisionWarning) 7f else 5.5f, center = pStart.first)
                    drawCircle(color = guideColor, radius = if (guide.isCollisionWarning) 7f else 5.5f, center = pEnd.first)
                }
            }

            // Artificial 3000K / Ambient Lighting Simulation Overlay
            if (state.artificialLightIntensity > 1.02f) {
                val warmBoostAlpha = ((state.artificialLightIntensity - 1.0f) * 0.22f).coerceIn(0f, 0.16f)
                drawRect(color = Color(0xFFFFD68A).copy(alpha = warmBoostAlpha))
            } else if (state.artificialLightIntensity < 0.65f) {
                val dimAlpha = ((0.65f - state.artificialLightIntensity) * 0.45f).coerceIn(0f, 0.32f)
                drawRect(color = AppColors.BackgroundDeepest.copy(alpha = dimAlpha))
            }

            // VR Stereoscopic Dual-Eye Split Overlay when VR Headset Split is active
            if (state.isVrStereoscopicSplit) {
                val midX = canvasW * 0.5f
                drawLine(
                    color = AppColors.Accent,
                    start = Offset(midX, 0f),
                    end = Offset(midX, canvasH),
                    strokeWidth = 4f
                )
                // Left & Right eye reticles
                val leftEyeCenter = Offset(canvasW * 0.25f, canvasH * 0.5f)
                val rightEyeCenter = Offset(canvasW * 0.75f, canvasH * 0.5f)
                drawCircle(AppColors.Accent.copy(alpha = 0.67f), radius = 8f, center = leftEyeCenter, style = Stroke(width = 2f))
                drawCircle(AppColors.Accent.copy(alpha = 0.67f), radius = 8f, center = rightEyeCenter, style = Stroke(width = 2f))
            }
            }
        } else {
            FilamentLiveView(
                state = state,
                onFilamentFailed = { filamentLiveFailed = true },
                onSurfaceViewReady = onLiveSurfaceViewReady,
            )
        }

        // Phase B Slice 3 — Filament live-view toggle chip (TopStart, always
        // visible so the user can switch back to the old view in one tap).
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = AppColors.Background.copy(alpha = 0.84f),
            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 52.dp, start = 10.dp)
                .testTag("filament_live_toggle")
        ) {
            Row(
                modifier = Modifier
                    .clickable { onToggleFilamentLive?.invoke() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (useFilamentLive) "● Filament" else "○ Filament",
                    color = if (useFilamentLive) AppColors.SuccessMint else AppColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Phase F Slice 1 — photoreal quality chip, directly under the
        // Filament chip and only while the Filament view is on. One tap
        // cycles LOW → MEDIUM → HIGH (the tier is persisted).
        if (useFilamentLive) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppColors.Background.copy(alpha = 0.84f),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 92.dp, start = 10.dp)
                    .testTag("photoreal_quality_chip")
            ) {
                Row(
                    modifier = Modifier
                        .clickable { onCyclePhotorealQuality?.invoke() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "جودة: ${state.photorealQuality.labelAr}",
                        color = AppColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Phase F Slice 4 — DOF toggle chip, under the quality chip and
        // only while the Filament view is on. One tap flips the toggle
        // (persisted); DOF is really on only on HIGH with this on.
        if (useFilamentLive) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppColors.Background.copy(alpha = 0.84f),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 132.dp, start = 10.dp)
                    .testTag("dof_toggle_chip")
            ) {
                Row(
                    modifier = Modifier
                        .clickable { onToggleDof?.invoke() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "عمق الميدان: ${if (state.dofEnabled) "مفعّل" else "متوقف"}",
                        color = if (state.dofEnabled) AppColors.SuccessMint else AppColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Phase F Slice 4 — cinematic preset chip, under the DOF chip
        // and only while the Filament view is on. One tap sets HIGH +
        // DOF on (SSR + bloom + MSAA + TAA + DOF).
        if (useFilamentLive) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppColors.Background.copy(alpha = 0.84f),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 172.dp, start = 10.dp)
                    .testTag("cinematic_preset_chip")
            ) {
                Row(
                    modifier = Modifier
                        .clickable { onApplyCinematicPreset?.invoke() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "سينمائي",
                        color = AppColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Section 1: Stationary Docked 3D Gizmo Control Bar (التحكم المباشر على العنصر - ثابت أسفل الشاشة حتى لا يقفز أثناء النقر)
        var isGizmoCardCollapsed by remember { mutableStateOf(false) }
        // Phase B Slice 3 — the gizmo bar is driven by the Canvas
        // projector's hit-test cache, which is stale in the Filament view.
        if (singleSelected != null && !state.isCleanCanvasMode && !useFilamentLive) {
            val isSelectedColliding = state.collisionResult?.hasCollision == true

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 50.dp)
                    .width(if (isGizmoCardCollapsed) 185.dp else 290.dp)
                    .border(
                        width = if (isSelectedColliding) 1.8.dp else 1.dp,
                        color = if (isSelectedColliding) AppColors.Error else Color.White.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .testTag("direct_element_gizmo_menu"),
                shape = RoundedCornerShape(14.dp),
                color = if (isSelectedColliding) AppColors.ErrorDeepest.copy(alpha = 0.90f) else AppColors.Background.copy(alpha = 0.88f),
                tonalElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.vp3_selected_dims_fmt, singleSelected.name, (singleSelected.dimensions.x / 10f).toInt(), (singleSelected.dimensions.y / 10f).toInt(), (singleSelected.dimensions.z / 10f).toInt()),
                            color = if (isSelectedColliding) AppColors.ErrorPale else AppColors.Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        IconButton(
                            onClick = { isGizmoCardCollapsed = !isGizmoCardCollapsed },
                            modifier = Modifier.size(20.dp)
                        ) {
                            Icon(
                                if (isGizmoCardCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                contentDescription = stringResource(R.string.vp3_collapse_desc),
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    if (isSelectedColliding) {
                        Text(
                            text = state.collisionResult?.message?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.vp3_collision_fallback),
                            color = AppColors.ErrorSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.testTag("collision_indicator_3d_badge")
                        )
                    }
                    if (!isGizmoCardCollapsed) {
                        Text(
                            text = stringResource(R.string.vp3_position_fmt, (singleSelected.position.x / 10f).toInt(), (singleSelected.position.z / 10f).toInt(), (singleSelected.position.y / 10f).toInt()),
                            color = AppColors.SuccessLight,
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        // Direct 3D Axis Nudge & Dimension Buttons (stationary under user's finger)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // X Axis
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("X:", color = AppColors.Error, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { onMoveSelected(-50f, 0f, 0f) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "X-", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onMoveSelected(50f, 0f, 0f) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = "X+", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                            // Z Axis (Depth)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Z:", color = AppColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { onMoveSelected(0f, 0f, -50f) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Z-", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onMoveSelected(0f, 0f, 50f) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Z+", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                            // Y Axis (Enforces Section 2 Lower Safety Limit >= Base + 60cm)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Y:", color = AppColors.Success, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                IconButton(
                                    onClick = { onMoveSelected(0f, -50f, 0f) },
                                    modifier = Modifier.size(24.dp).testTag("gizmo_move_down_y")
                                ) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Y-", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { onMoveSelected(0f, 50f, 0f) },
                                    modifier = Modifier.size(24.dp).testTag("gizmo_move_up_y")
                                ) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Y+", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                            // Width +/- 5cm
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.vp3_width_label), color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                IconButton(
                                    onClick = {
                                        val minAllowedW = if (singleSelected.type.isFillerStrip) 10f else 100f
                                        val newW = (singleSelected.dimensions.x - 50f).coerceAtLeast(minAllowedW)
                                        onResizeSelected?.invoke(singleSelected.id, newW, singleSelected.dimensions.y, singleSelected.dimensions.z)
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "W-", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                                IconButton(
                                    onClick = {
                                        val newW = (singleSelected.dimensions.x + 50f).coerceAtMost(2400f)
                                        onResizeSelected?.invoke(singleSelected.id, newW, singleSelected.dimensions.y, singleSelected.dimensions.z)
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "W+", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3D Interaction Mode Selector & Quick Filler Button (Top-End floating pill so users can lock Model Dragging vs Camera Orbit)
        if (!state.isCleanCanvasMode) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppColors.Background.copy(alpha = 0.84f),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 52.dp, end = 10.dp)
                    .testTag("viewport_3d_interaction_mode_bar")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Viewport3DInteractionMode.entries.forEach { mode ->
                        val isSel = interactionMode3D == mode
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSel) AppColors.AccentDark else AppColors.Surface,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (isSel) AppColors.Accent else AppColors.SurfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .pointerInput(mode) {
                                    detectTapGestures { interactionMode3D = mode }
                                }
                                .testTag("mode_3d_${mode.name.lowercase()}")
                        ) {
                            Text(
                                text = stringResource(mode.labelRes),
                                color = if (isSel) Color.White else AppColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }

                    if (onOpenFillerTool != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AppColors.Warning.copy(alpha = 0.25f),
                            modifier = Modifier
                                .border(1.dp, AppColors.Warning, RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures { onOpenFillerTool() }
                                }
                                .testTag("viewport_3d_open_filler_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.vp3_filler),
                                color = AppColors.WarningPale,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Architectural 3D Visualization (ArchViz) Real-Time Style Switcher & 4K/8K Render Studio Trigger
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppColors.Background.copy(alpha = 0.86f),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Disabled),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 86.dp, end = 10.dp)
                    .testTag("viewport_3d_archviz_style_bar")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArchVizRenderMode.entries.forEach { styleMode ->
                        val isSel = archVizMode == styleMode
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSel) AppColors.Purple else AppColors.Surface,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (isSel) AppColors.PurpleSoft else AppColors.SurfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .pointerInput(styleMode) {
                                    detectTapGestures { archVizMode = styleMode }
                                }
                                .testTag("archviz_mode_${styleMode.name.lowercase()}")
                        ) {
                            Text(
                                text = styleMode.labelAr,
                                color = if (isSel) Color.White else AppColors.TextBright,
                                fontSize = 11.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }

                    if (onOpenRenderStudio != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AppColors.PurpleBright.copy(alpha = 0.28f),
                            modifier = Modifier
                                .border(1.dp, AppColors.PurpleSoft, RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures { onOpenRenderStudio() }
                                }
                                .testTag("viewport_3d_open_render_studio_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.vp3_render),
                                color = AppColors.PurpleBg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 3D Lighting Simulation Engine & VR 360° Gyroscope Walkthrough Bar
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppColors.Background.copy(alpha = 0.88f),
                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Accent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 120.dp, end = 10.dp)
                    .testTag("viewport_3d_lighting_vr_bar")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Sunlight & Artificial Lighting Presets
                    val lightingPresets = listOf(
                        Triple(R.string.vp3_light_morning, 65f to 35f, 0.85f),
                        Triple(R.string.vp3_light_noon, 15f to 75f, 1.0f),
                        Triple(R.string.vp3_light_sunset, -55f to 22f, 1.18f),
                        Triple(R.string.vp3_light_night, 0f to 10f, 1.38f)
                    )
                    lightingPresets.forEach { (label, sunAngles, ledIntensity) ->
                        val isActiveLight = abs(state.sunAzimuthDeg - sunAngles.first) < 8f &&
                            abs(state.sunElevationDeg - sunAngles.second) < 8f
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isActiveLight) AppColors.WarningDark else AppColors.Surface,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (isActiveLight) AppColors.WarningLight else AppColors.SurfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .pointerInput(label) {
                                    detectTapGestures {
                                        // Phase B Slice 5 — the night preset
                                        // switches the sun OFF (0 lux: no
                                        // directional light, no night shadows)
                                        // and leaves only the LEDs; the day
                                        // presets keep the full 100,000 lux.
                                        onUpdateLightingSimulation?.invoke(
                                            sunAngles.first,
                                            sunAngles.second,
                                            ledIntensity,
                                            if (ledIntensity > 1.25f) 0f else 100_000f
                                        )
                                        if (ledIntensity > 1.25f) {
                                            archVizMode = ArchVizRenderMode.LUXURY_NIGHT_3000K
                                        } else if (archVizMode == ArchVizRenderMode.LUXURY_NIGHT_3000K) {
                                            archVizMode = ArchVizRenderMode.PHOTOREAL_DAYLIGHT
                                        }
                                    }
                                }
                        ) {
                            Text(
                                text = stringResource(label),
                                color = if (isActiveLight) Color.White else AppColors.TextBright,
                                fontSize = 11.sp,
                                fontWeight = if (isActiveLight) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }

                    // VR 360° Gyroscope Toggle
                    if (onToggleVrGyro != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (state.isVrGyroModeEnabled) AppColors.SuccessDark else AppColors.Surface,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (state.isVrGyroModeEnabled) AppColors.SuccessLight else AppColors.Accent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                .pointerInput(state.isVrGyroModeEnabled) {
                                    detectTapGestures { onToggleVrGyro() }
                                }
                                .testTag("toggle_vr_360_gyro_btn")
                        ) {
                            Text(
                                text = if (state.isVrGyroModeEnabled) stringResource(R.string.vp3_vr_on) else stringResource(R.string.vp3_vr_off),
                                color = if (state.isVrGyroModeEnabled) Color.White else AppColors.AccentSoft,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // VR Camera Sensor Navigation Toggle (Pan, Tilt & Walk via Camera Optical Flow)
                    if (onToggleVrCameraSensor != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (state.isVrCameraSensorEnabled) AppColors.Teal else AppColors.Surface,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (state.isVrCameraSensorEnabled) AppColors.TealLight else AppColors.Success,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                .pointerInput(state.isVrCameraSensorEnabled) {
                                    detectTapGestures { onToggleVrCameraSensor() }
                                }
                                .testTag("toggle_vr_camera_sensor_btn")
                        ) {
                            Text(
                                text = if (state.isVrCameraSensorEnabled) stringResource(R.string.vp3_vr_cam_on) else stringResource(R.string.vp3_vr_cam_off),
                                color = if (state.isVrCameraSensorEnabled) Color.White else AppColors.SuccessPale,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (state.isVrGyroModeEnabled) {
                        if (onToggleVrAutoWalk != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (state.isVrAutoWalkEnabled) AppColors.AccentDark else AppColors.Surface,
                                modifier = Modifier
                                    .border(1.dp, AppColors.Accent, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                    .pointerInput(state.isVrAutoWalkEnabled) {
                                        detectTapGestures { onToggleVrAutoWalk() }
                                    }
                                    .testTag("toggle_vr_auto_walk_btn")
                            ) {
                                Text(
                                    text = if (state.isVrAutoWalkEnabled) stringResource(R.string.vp3_walk_stop) else stringResource(R.string.vp3_walk_auto),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (onToggleVrSplit != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (state.isVrStereoscopicSplit) AppColors.Purple else AppColors.Surface,
                                modifier = Modifier
                                    .border(1.dp, AppColors.PurplePale, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                    .pointerInput(state.isVrStereoscopicSplit) {
                                        detectTapGestures { onToggleVrSplit() }
                                    }
                                    .testTag("toggle_vr_split_btn")
                            ) {
                                Text(
                                    text = stringResource(R.string.vp3_vr_glasses),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // 3D Wall & Floor Color Harmony Switcher Toggle Button
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isWallFloorHarmonyOpen) AppColors.AccentDark else AppColors.Surface,
                        modifier = Modifier
                            .border(
                                width = 1.dp,
                                color = if (isWallFloorHarmonyOpen) AppColors.Accent else AppColors.Warning,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .pointerInput(isWallFloorHarmonyOpen) {
                                detectTapGestures { isWallFloorHarmonyOpen = !isWallFloorHarmonyOpen }
                            }
                            .testTag("toggle_wall_floor_harmony_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.vp3_harmony_toggle),
                            color = if (isWallFloorHarmonyOpen) Color.White else AppColors.WarningPale,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Interactive 3D Wall & Floor Visual Harmony Tool (أداة تغيير ألوان الحوائط والأرضيات في بيئة 3D لمعاينة التناسق البصري)
            if (isWallFloorHarmonyOpen && !panelsHidden) {
                val wallCol = Color(room.wallFinish.colorHex)
                val floorCol = Color(room.floorMaterial.colorHex)
                val cabMat = elements.firstOrNull()?.material ?: MaterialFinish.NATURAL_OAK
                val cabCol = Color(cabMat.colorHex)

                val wallLum = 0.299f * wallCol.red + 0.587f * wallCol.green + 0.114f * wallCol.blue
                val floorLum = 0.299f * floorCol.red + 0.587f * floorCol.green + 0.114f * floorCol.blue
                val cabLum = 0.299f * cabCol.red + 0.587f * cabCol.green + 0.114f * cabCol.blue
                val contrastDiff = (abs(wallLum - cabLum) + abs(floorLum - cabLum) * 0.8f).coerceIn(0.08f, 0.95f)
                val harmonyScore = (78 + (contrastDiff * 22f).toInt()).coerceIn(82, 99)

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AppColors.Background.copy(alpha = 0.94f),
                    border = androidx.compose.foundation.BorderStroke(1.2.dp, AppColors.Accent),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 154.dp, end = 10.dp)
                        .responsivePanelWidth(maxWidth = 340.dp)
                        .testTag("viewport_3d_wall_floor_harmony_bar")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = stringResource(R.string.vp3_harmony_title),
                                    color = AppColors.Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.vp3_harmony_score_fmt, harmonyScore),
                                    color = AppColors.SuccessLight,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.vp3_close),
                                tint = AppColors.TextSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { isWallFloorHarmonyOpen = false }
                            )
                        }

                        // 1. Curated Harmony Presets (حائط + أرضية بضغطة واحدة)
                        Text(stringResource(R.string.vp3_harmony_duos), color = AppColors.WarningLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MaterialFinish.HARMONY_PRESETS.forEach { preset ->
                                val isPresetActive = room.wallFinish.id == preset.wallFinish.id &&
                                    room.floorMaterial.id == preset.floorMaterial.id
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isPresetActive) AppColors.AccentDark else AppColors.Surface,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isPresetActive) AppColors.Accent else AppColors.SurfaceVariant
                                    ),
                                    modifier = Modifier
                                        .clickable {
                                            onChangeWallFinish?.invoke(preset.wallFinish)
                                            onChangeFloorMaterial?.invoke(preset.floorMaterial)
                                            // v1.15 — the preset used to stop at
                                            // wall/floor and leave the cabinets
                                            // untouched; one tap now recolours
                                            // them to the recommended finish too.
                                            onApplyCabinetFinishToAll?.invoke(preset.recommendedCabinetFinish)
                                        }
                                        .testTag("harmony_preset_${preset.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(preset.wallFinish.colorHex))
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(preset.floorMaterial.colorHex))
                                        )
                                        Text(
                                            text = stringResource(preset.titleRes),
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Direct Wall Colors Row
                        Text(stringResource(R.string.vp3_wall_colors_fmt, if (room.wallFinish.nameRes != 0) stringResource(room.wallFinish.nameRes) else room.wallFinish.name), color = Color.White, fontSize = 11.sp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MaterialFinish.WALL_PALETTE.forEach { wallMat ->
                                val isSel = room.wallFinish.id == wallMat.id
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(wallMat.colorHex))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) AppColors.Accent else Color.White.copy(alpha = 0.45f),
                                            shape = CircleShape
                                        )
                                        .clickable { onChangeWallFinish?.invoke(wallMat) }
                                        .testTag("wall_color_swatch_${wallMat.id}")
                                )
                            }
                        }

                        // 3. Direct Floor Colors Row
                        Text(stringResource(R.string.vp3_floor_colors_fmt, if (room.floorMaterial.nameRes != 0) stringResource(room.floorMaterial.nameRes) else room.floorMaterial.name), color = Color.White, fontSize = 11.sp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MaterialFinish.FLOOR_PALETTE.forEach { floorMat ->
                                val isSel = room.floorMaterial.id == floorMat.id
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(floorMat.colorHex))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) AppColors.Warning else Color.White.copy(alpha = 0.45f),
                                            shape = CircleShape
                                        )
                                        .clickable { onChangeFloorMaterial?.invoke(floorMat) }
                                        .testTag("floor_color_swatch_${floorMat.id}")
                                )
                            }
                        }
                    }
                }
            }

            // Real-Time VR Camera Sensor Optical-Flow Navigation Overlay (Pan, Tilt, and Walk)
            VrCameraSensorNavigationOverlay(
                enabled = state.isVrCameraSensorEnabled,
                sensitivity = state.vrCameraSensitivity,
                subMode = state.vrCameraSubMode,
                onSensitivityChange = { sens -> onUpdateVrCameraSensitivity?.invoke(sens) },
                onSubModeChange = { mode -> onUpdateVrCameraSubMode?.invoke(mode) },
                onLookDelta = { dYaw, dPitch ->
                    if (state.cameraMode == CameraMode.FIRST_PERSON_WALK) {
                        onWalkLook?.invoke(dYaw, dPitch)
                    } else {
                        onOrbit(dYaw, dPitch)
                    }
                },
                onWalkStep = { fwd, strafe ->
                    onWalkMovement?.invoke(fwd, strafe)
                },
                onClose = { onToggleVrCameraSensor?.invoke() },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 154.dp, start = 10.dp)
            )
        }

        // Overlay camera navigation presets and walkthrough HUD
        CameraNavigationOverlay(
            cameraState = cameraState,
            selectedElementIds = state.selectedElementIds,
            isCleanCanvasMode = state.isCleanCanvasMode,
            onPresetSelected = { preset -> onPresetSelected?.invoke(preset) },
            onWalkMovement = { fwd, strafe -> onWalkMovement?.invoke(fwd, strafe) },
            onToggleSprint = { onToggleSprint?.invoke() },
            onExitWalk = { onExitWalk?.invoke() },
            onResetPan = { onResetPan?.invoke() },
            onResetView = { onResetView?.invoke() }
        )
    }
}

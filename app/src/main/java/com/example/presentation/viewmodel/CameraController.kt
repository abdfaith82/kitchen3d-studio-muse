package com.example.presentation.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.KitchenDatabase
import com.example.data.local.autosave.AutoSaveTrigger
import com.example.data.local.autosave.AutoSaveUiState
import com.example.data.local.autosave.ProjectAutoSaveManager
import com.example.data.local.entity.AutoSaveSnapshotEntity
import com.example.data.local.relation.SavedCameraState
import com.example.core.cam.AluminumBarNestingOptimizer
import com.example.core.cam.AluminumNestingConfig
import com.example.core.cam.AluminumNestingResult
import com.example.core.cam.CabinetryAluminumCutInput
import com.example.core.cam.CustomMaterialOverridePreset
import com.example.core.cam.DoorStyle
import com.example.core.cam.HandleStyle
import com.example.core.cam.ParametricCabinet
import com.example.core.cam.StandardMaterialDimensionsConfig
import com.example.core.cam.StandardMelamineSheetSize
import com.example.core.command.*
import com.example.core.geometry.*
import com.example.core.math.MathUtils
import com.example.core.math.Vector3
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.domain.model.*
import com.example.domain.repository.BillOfMaterials
import com.example.domain.repository.KitchenProject
import com.example.domain.repository.KitchenProjectRepository
import com.example.core.camera.*
import com.example.core.ai.AiDesignUiState
import com.example.core.ai.AiApiKeyStore
import com.example.core.ai.AiProvider
import com.example.core.ai.GeminiKitchenDesignService
import com.example.core.ai.KitchenAiStylePreference
import com.example.core.export.JsonProjectExporter
import com.example.core.filament.CinematicRenderSettings
import com.example.core.filament.CinematicTimeOfDay
import com.example.core.filament.RealismSettings
import com.example.core.filament.ReferenceRealismEngine
import com.example.core.filament.RenderQuality
import com.example.core.interaction.ElementScalePolicy
import com.example.core.persistence.ProjectSettleDebouncer
import com.example.core.i18n.AppLanguage
import com.example.core.i18n.KitchenRegion
import com.example.core.units.MeasurementUnitSystem
import com.example.data.settings.SettingsRepository
import com.example.domain.model.ReferenceKitchenPreset
import com.example.data.remote.FirestoreKitchenComponent
import com.example.data.remote.FirestoreKitchenDesign
import com.example.data.remote.FirestoreKitchenRepository
import com.example.data.remote.KitchenCostCalculator
import com.example.data.remote.ProjectCostDistribution
import android.view.Choreographer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID
import kotlinx.coroutines.CoroutineScope

/**
 * Slice 8 (v2.0 Phase A) — CameraController: orbit / pan / zoom, pose
 * tweens (frame-synced via Choreographer), turntable auto-rotate,
 * first-person walk + VR camera modes. Owns the two animation Jobs.
 * State is mutated only via [ProjectStateHolder.stateFlow]; coroutines
 * run on the passed [scope] (the ViewModel's viewModelScope).
 */
class CameraController(
    private val holder: ProjectStateHolder,
    private val scope: CoroutineScope
) {
    private var cameraAnimationJob: Job? = null
    private var cameraAutoRotateJob: Job? = null

    private fun currentRenderedEye(): Vector3 {
        val s = holder.stateFlow.value
        return if (s.cameraMode == CameraMode.FIRST_PERSON_WALK) {
            s.walkCameraPosition
        } else {
            CameraTweenEngine.orbitEyeFor(
                s.project.room,
                s.cameraYaw,
                s.cameraPitch,
                s.cameraZoom,
                Vector3(s.cameraPanX, s.cameraPanY, 0f)
            )
        }
    }

    fun setCameraMode(mode: CameraMode) {
        // v1.12 (P1-21) — entering walk mode used to leave the turntable
        // spinning the hidden orbit yaw, so exiting walk showed the room
        // rotated far from where the user left it.
        stopCameraAutoRotate()
        if (mode == CameraMode.FIRST_PERSON_WALK) {
            val safeSpawn = WalkthroughCollisionEngine.getSafeWalkSpawnPosition(
                room = holder.stateFlow.value.project.room,
                elements = holder.stateFlow.value.project.elements
            )
            holder.stateFlow.update {
                it.copy(
                    cameraMode = mode,
                    walkCameraPosition = safeSpawn,
                    walkLookYaw = it.cameraYaw,
                    walkLookPitch = 0f,
                    walkCollisionFeedback = null
                )
            }
        } else {
            holder.stateFlow.update { it.copy(cameraMode = mode) }
        }
    }

    fun updateCameraOrbit(deltaYaw: Float, deltaPitch: Float, fromAutoRotate: Boolean = false) {
        // v1.6 — a drag arriving mid-tween used to be DROPPED for up to
        // 320 ms (the button tween blocked it, so the view felt dead right
        // after tapping a panel button). The user's finger now wins: a
        // manual orbit cancels the running tween and applies immediately.
        // The auto-rotate tick is the only caller that must not cancel a
        // tween (it is already stopped whenever a tween starts).
        if (holder.stateFlow.value.isCameraTweening) {
            if (fromAutoRotate) return
            cameraAnimationJob?.cancel()
            holder.stateFlow.update { it.copy(isCameraTweening = false) }
        }
        // v1.5 — any manual orbit (drag or panel) stops the turntable, so the
        // camera never fights the user's finger. The auto-rotate job itself
        // passes fromAutoRotate = true and is the only caller exempted.
        if (!fromAutoRotate) stopCameraAutoRotate()
        holder.stateFlow.update {
            val newYaw = (it.cameraYaw + deltaYaw) % 360f
            val maxPitch = if (it.cameraMode == CameraMode.TOP_DOWN) 89.8f else 88f
            val minPitch = if (it.cameraMode == CameraMode.TOP_DOWN) 75f else 5f
            val newPitch = (it.cameraPitch + deltaPitch).coerceIn(minPitch, maxPitch)
            it.copy(
                cameraYaw = (newYaw + 360f) % 360f,
                cameraPitch = newPitch
            )
        }
    }

    fun updateCameraPan(deltaX: Float, deltaY: Float) {
        // v1.6 — same as orbit/zoom: a two-finger pan arriving mid-tween
        // cancels the tween instead of being dropped for 320 ms.
        if (holder.stateFlow.value.isCameraTweening) {
            cameraAnimationJob?.cancel()
            holder.stateFlow.update { it.copy(isCameraTweening = false) }
        }
        // v1.12 (P1-21) — a two-finger pan used to leave the turntable
        // spinning under the user's fingers.
        stopCameraAutoRotate()
        holder.stateFlow.update {
            // v1.12 (P1-20) — the pan was unclamped: a few swipes slid the
            // kitchen completely off-screen, and the lost view was even saved.
            // Bound it to half the room's largest dimension.
            val room = it.project.room
            val maxPan = maxOf(room.widthMm, room.depthMm) * 0.5f
            it.copy(
                cameraPanX = (it.cameraPanX + deltaX).coerceIn(-maxPan, maxPan),
                cameraPanY = (it.cameraPanY + deltaY).coerceIn(-maxPan, maxPan)
            )
        }
    }

    fun resetCameraPan() {
        holder.stateFlow.update { it.copy(cameraPanX = 0f, cameraPanY = 0f) }
    }

    /**
     * v2.0 viewport fix — full camera reset (yaw/pitch/zoom/pan/mode) to
     * the default framing. The animated PERSPECTIVE preset already IS
     * exactly that pose (yaw 35, pitch 30, zoom 1.0, pan 0, ORBIT mode),
     * so the reset reuses it instead of duplicating the numbers. This is
     * the recovery action for a camera stranded small/off-centre: zoom
     * alone cannot re-centre a panned-away view.
     */
    fun resetCameraView() {
        animateCameraToPreset(CameraNavigationPreset.PERSPECTIVE)
    }

    fun updateCameraZoom(factor: Float, fromAutoRotate: Boolean = false) {
        // v1.6 — same as updateCameraOrbit: a pinch arriving mid-tween
        // cancels the tween instead of being dropped for 320 ms.
        if (holder.stateFlow.value.isCameraTweening) {
            if (fromAutoRotate) return
            cameraAnimationJob?.cancel()
            holder.stateFlow.update { it.copy(isCameraTweening = false) }
        }
        if (!fromAutoRotate) stopCameraAutoRotate()
        holder.stateFlow.update {
            val newZoom = (it.cameraZoom * factor).coerceIn(0.35f, 4.0f)
            it.copy(cameraZoom = newZoom)
        }
    }

    private suspend fun awaitNextFrame(): Long = suspendCancellableCoroutine { cont ->
        val callback = Choreographer.FrameCallback { frameTimeNanos ->
            if (cont.isActive) cont.resume(frameTimeNanos)
        }
        cont.invokeOnCancellation {
            Choreographer.getInstance().removeFrameCallback(callback)
        }
        Choreographer.getInstance().postFrameCallback(callback)
    }

    private suspend fun runPoseTween(
        start: CameraPose,
        target: CameraPose,
        durationMs: Long,
        applyPose: (CameraPose) -> Unit
    ) {
        val startNanos = awaitNextFrame()
        while (true) {
            val now = awaitNextFrame()
            val progress = ((now - startNanos) / 1_000_000f / durationMs).coerceIn(0f, 1f)
            val interpolated = CameraTweenEngine.interpolatePose(
                start = start,
                target = target,
                progress = progress,
                easing = CameraTweenEngine::easeInOutCubic
            )
            applyPose(interpolated)
            if (progress >= 1f) break
        }
    }

    fun animateCameraDelta(deltaYaw: Float, deltaPitch: Float, zoomFactor: Float, durationMs: Long = 320L) {
        stopCameraAutoRotate()
        cameraAnimationJob?.cancel()
        val s = holder.stateFlow.value
        val isWalk = s.cameraMode == CameraMode.FIRST_PERSON_WALK
        val startYaw = if (isWalk) s.walkLookYaw else s.cameraYaw
        val startPitch = if (isWalk) s.walkLookPitch else s.cameraPitch
        val maxPitch = if (s.cameraMode == CameraMode.TOP_DOWN) 89.8f else 88f
        val minPitch = if (s.cameraMode == CameraMode.TOP_DOWN) 75f else 5f
        val targetYaw = (startYaw + deltaYaw) % 360f
        val targetPitch = (startPitch + deltaPitch).coerceIn(minPitch, maxPitch)
        val targetZoom = (s.cameraZoom * zoomFactor).coerceIn(0.35f, 4.0f)
        if (targetYaw == startYaw && targetPitch == startPitch && targetZoom == s.cameraZoom) return
        val startPose = CameraPose(
            mode = s.cameraMode,
            // v1.12 (P1-19) — start from the eye the viewport actually renders.
            eyePosition = currentRenderedEye(),
            yawDegrees = startYaw,
            pitchDegrees = startPitch,
            zoomFactor = s.cameraZoom,
            panOffset = Vector3(s.cameraPanX, s.cameraPanY, 0f)
        )
        val targetPose = startPose.copy(
            yawDegrees = (targetYaw + 360f) % 360f,
            pitchDegrees = targetPitch,
            zoomFactor = targetZoom
        )
        cameraAnimationJob = scope.launch {
            // v1.12 (P1-19) — seed the tween eye before the first frame so the
            // viewport (which uses it while tweening) never flashes a stale eye.
            holder.stateFlow.update { it.copy(isCameraTweening = true, walkCameraPosition = startPose.eyePosition) }
            try {
                // v1.13 — frame-synced: one update per vsync, progress from
                // real frame times (was: 20 fixed steps with delay(16ms)).
                runPoseTween(startPose, targetPose, durationMs) { interpolated ->
                    holder.stateFlow.update {
                        it.copy(
                            cameraYaw = interpolated.yawDegrees,
                            cameraPitch = interpolated.pitchDegrees,
                            cameraZoom = interpolated.zoomFactor,
                            walkCameraPosition = interpolated.eyePosition,
                            walkLookYaw = interpolated.yawDegrees,
                            walkLookPitch = interpolated.pitchDegrees
                        )
                    }
                }
                holder.stateFlow.update {
                    it.copy(
                        isCameraTweening = false,
                        cameraYaw = targetPose.yawDegrees,
                        cameraPitch = targetPose.pitchDegrees,
                        cameraZoom = targetPose.zoomFactor,
                        walkLookYaw = targetPose.yawDegrees,
                        walkLookPitch = targetPose.pitchDegrees
                    )
                }
            } finally {
                // v1.6 — a tween cancelled mid-flight (user grabbed the view)
                // must never leave the camera locked: clear the flag and keep
                // the pose wherever the tween had reached.
                holder.stateFlow.update { it.copy(isCameraTweening = false) }
            }
        }
    }

    fun toggleCameraAutoRotate() {
        val turningOn = !holder.stateFlow.value.isCameraAutoRotate
        cameraAutoRotateJob?.cancel()
        cameraAutoRotateJob = null
        holder.stateFlow.update { it.copy(isCameraAutoRotate = turningOn) }
        if (!turningOn) return
        cameraAutoRotateJob = scope.launch {
            while (holder.stateFlow.value.isCameraAutoRotate) {
                // v1.5 — 8°/s instead of 20°/s: the old speed spun the room
                // too fast to follow (seen in the v1.4 video). fromAutoRotate
                // so the orbit does not cancel itself via updateCameraOrbit.
                updateCameraOrbit(0.4f, 0f, fromAutoRotate = true)
                delay(50)
            }
        }
    }

    fun stopCameraAutoRotate() {
        if (!holder.stateFlow.value.isCameraAutoRotate) return
        cameraAutoRotateJob?.cancel()
        cameraAutoRotateJob = null
        holder.stateFlow.update { it.copy(isCameraAutoRotate = false) }
    }

    fun updateWalkMovement(forwardInput: Float, strafeInput: Float, deltaTimeSec: Float = 0.033f) {
        if (holder.stateFlow.value.cameraMode != CameraMode.FIRST_PERSON_WALK) return

        val state = holder.stateFlow.value
        val speedMultiplier = if (state.isWalkSprinting) 2.2f else 1.0f
        val distance = 1600f * speedMultiplier * deltaTimeSec

        val yawRad = Math.toRadians(state.walkLookYaw.toDouble()).toFloat()
        val fwd = Vector3(kotlin.math.sin(yawRad), 0f, kotlin.math.cos(yawRad)).normalized()
        val right = Vector3(kotlin.math.cos(yawRad), 0f, -kotlin.math.sin(yawRad)).normalized()

        val moveVec = (fwd * (forwardInput * distance)) + (right * (strafeInput * distance))
        val candidatePos = state.walkCameraPosition + moveVec

        val collisionResult = WalkthroughCollisionEngine.resolveMovement(
            currentPos = state.walkCameraPosition,
            candidatePos = candidatePos,
            room = state.project.room,
            elements = state.project.elements,
            eyeHeightMm = WalkthroughCollisionEngine.DEFAULT_EYE_HEIGHT_MM
        )

        holder.stateFlow.update {
            it.copy(
                walkCameraPosition = collisionResult.resolvedPosition,
                walkCollisionFeedback = if (collisionResult.hasCollided) {
                    "تم منع اختراق: ${collisionResult.collidedObstacleName ?: "جدار"}"
                } else null
            )
        }
    }

    fun updateWalkLook(deltaYaw: Float, deltaPitch: Float) {
        if (holder.stateFlow.value.cameraMode != CameraMode.FIRST_PERSON_WALK) return
        // v1.12 (P1-21) — looking around while walking stops the turntable.
        stopCameraAutoRotate()
        holder.stateFlow.update {
            val newYaw = (it.walkLookYaw + deltaYaw) % 360f
            val newPitch = (it.walkLookPitch - deltaPitch).coerceIn(-75f, 75f)
            it.copy(
                walkLookYaw = (newYaw + 360f) % 360f,
                walkLookPitch = newPitch
            )
        }
    }

    fun toggleWalkSprint() {
        holder.stateFlow.update { it.copy(isWalkSprinting = !it.isWalkSprinting) }
    }

    fun animateCameraToPreset(preset: CameraNavigationPreset, durationMs: Long = 750L) {
        cameraAnimationJob?.cancel()
        // v1.12 (P1-21) — a preset glide is followed by the turntable resuming
        // on its own if it is not stopped here (the single choke point for
        // all preset taps).
        stopCameraAutoRotate()

        val room = holder.stateFlow.value.project.room
        val selected = holder.stateFlow.value.singleSelectedElement
        val currentPose = CameraPose(
            mode = holder.stateFlow.value.cameraMode,
            // v1.12 (P1-19) — start from the eye the viewport actually renders.
            eyePosition = currentRenderedEye(),
            yawDegrees = if (holder.stateFlow.value.cameraMode == CameraMode.FIRST_PERSON_WALK) holder.stateFlow.value.walkLookYaw else holder.stateFlow.value.cameraYaw,
            pitchDegrees = if (holder.stateFlow.value.cameraMode == CameraMode.FIRST_PERSON_WALK) holder.stateFlow.value.walkLookPitch else holder.stateFlow.value.cameraPitch,
            zoomFactor = holder.stateFlow.value.cameraZoom,
            panOffset = Vector3(holder.stateFlow.value.cameraPanX, holder.stateFlow.value.cameraPanY, 0f)
        )

        val targetPose = CameraTweenEngine.computePresetPose(preset, room, selected, currentPose)

        cameraAnimationJob = scope.launch {
            holder.stateFlow.update {
                it.copy(
                    isCameraTweening = true,
                    walkCameraPosition = currentPose.eyePosition,
                    activeCameraPreset = preset
                )
            }

            try {
                // v1.13 — frame-synced: one update per vsync, progress from
                // real frame times (was: 30 fixed steps with delay(25ms),
                // visibly steppy on 60 Hz and worse on 120 Hz screens).
                runPoseTween(currentPose, targetPose, durationMs) { interpolated ->
                    holder.stateFlow.update {
                        it.copy(
                            cameraMode = interpolated.mode,
                            cameraYaw = interpolated.yawDegrees,
                            cameraPitch = interpolated.pitchDegrees,
                            cameraZoom = interpolated.zoomFactor,
                            cameraPanX = interpolated.panOffset.x,
                            cameraPanY = interpolated.panOffset.y,
                            walkCameraPosition = interpolated.eyePosition,
                            walkLookYaw = interpolated.yawDegrees,
                            walkLookPitch = interpolated.pitchDegrees
                        )
                    }
                }

                holder.stateFlow.update {
                    it.copy(
                        isCameraTweening = false,
                        cameraMode = targetPose.mode,
                        cameraYaw = targetPose.yawDegrees,
                        cameraPitch = targetPose.pitchDegrees,
                        cameraZoom = targetPose.zoomFactor,
                        cameraPanX = targetPose.panOffset.x,
                        cameraPanY = targetPose.panOffset.y,
                        walkCameraPosition = targetPose.eyePosition,
                        walkLookYaw = targetPose.yawDegrees,
                        walkLookPitch = targetPose.pitchDegrees
                    )
                }
            } finally {
                // v1.6 — same as animateCameraDelta: a cancelled preset tween
                // must never leave the camera locked.
                holder.stateFlow.update { it.copy(isCameraTweening = false) }
            }
        }
    }

    fun applyCameraPreset(preset: CameraPreset) {
        val navPreset = when (preset) {
            CameraPreset.PERSPECTIVE -> CameraNavigationPreset.PERSPECTIVE
            CameraPreset.ISOMETRIC -> CameraNavigationPreset.ISOMETRIC
            CameraPreset.TOP_DOWN -> CameraNavigationPreset.TOP_VIEW
            CameraPreset.FRONT -> CameraNavigationPreset.FRONT_ELEVATION
        }
        animateCameraToPreset(navPreset)
    }

    fun toggleVrGyroMode() {
        val enabling = !holder.stateFlow.value.isVrGyroModeEnabled
        if (enabling && holder.stateFlow.value.cameraMode != CameraMode.FIRST_PERSON_WALK) {
            setCameraMode(CameraMode.FIRST_PERSON_WALK)
        }
        holder.stateFlow.update {
            it.copy(
                isVrGyroModeEnabled = enabling,
                isVrAutoWalkEnabled = if (!enabling) false else it.isVrAutoWalkEnabled,
                isVrStereoscopicSplit = if (!enabling) false else it.isVrStereoscopicSplit
            )
        }
    }

    fun toggleVrStereoscopicSplit() {
        val nextSplit = !holder.stateFlow.value.isVrStereoscopicSplit
        if (nextSplit && !holder.stateFlow.value.isVrGyroModeEnabled) {
            toggleVrGyroMode()
        }
        holder.stateFlow.update { it.copy(isVrStereoscopicSplit = nextSplit) }
    }

    fun toggleVrAutoWalk() {
        holder.stateFlow.update { it.copy(isVrAutoWalkEnabled = !it.isVrAutoWalkEnabled) }
    }

    fun toggleVrCameraSensorMode() {
        val enabling = !holder.stateFlow.value.isVrCameraSensorEnabled
        if (enabling && holder.stateFlow.value.cameraMode != CameraMode.FIRST_PERSON_WALK) {
            setCameraMode(CameraMode.FIRST_PERSON_WALK)
        }
        holder.stateFlow.update {
            it.copy(
                isVrCameraSensorEnabled = enabling,
                isVrGyroModeEnabled = if (enabling && it.vrCameraSubMode == VrCameraNavSubMode.OPTICAL_WALK_PLUS_GYRO_LOOK) true else it.isVrGyroModeEnabled
            )
        }
    }

    fun updateVrCameraSensitivity(sensitivity: Float) {
        holder.stateFlow.update { it.copy(vrCameraSensitivity = sensitivity.coerceIn(0.4f, 2.5f)) }
    }

    fun updateVrCameraSubMode(subMode: VrCameraNavSubMode) {
        holder.stateFlow.update {
            it.copy(
                vrCameraSubMode = subMode,
                isVrGyroModeEnabled = if (subMode == VrCameraNavSubMode.OPTICAL_WALK_PLUS_GYRO_LOOK && it.isVrCameraSensorEnabled) true else it.isVrGyroModeEnabled
            )
        }
    }

}

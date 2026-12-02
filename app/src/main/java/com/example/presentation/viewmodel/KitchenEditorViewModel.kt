package com.example.presentation.viewmodel

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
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


class KitchenEditorViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: KitchenProjectRepository = KitchenProjectRepositoryImpl(
        dao = KitchenDatabase.getInstance(application).kitchenProjectDao()
    ),
    // Slice 6 (v2.0 Phase A) — persisted Global Studio settings. Defaults to
    // the real DataStore; tests inject a repository backed by a temp file.
    private val settingsRepository: SettingsRepository = SettingsRepository(application)
) : AndroidViewModel(application) {

    private val commandHistory = CommandHistory(maxCapacity = 150)
    // v1.13 — nudge coalescing: the last transform command + when it landed.
    // A burst of nudge taps on the same element within 1.5 s merges into
    // ONE undo entry instead of one entry per tap.
    private var lastTransformCommand: TransformCommand? = null
    private var lastTransformAtMs: Long = 0L

    // v1.12 (P0-2) — sketch state lives here so rotating the phone no longer
    // wipes the hand-drawn sketch (the dialog's remember{} state died on
    // every config change). The dialog mirrors its local state here on each
    // change and restores from here on first composition. Phase C Slice 2 —
    // a plain close keeps it (reopening restores the drawing); only the
    // explicit apply path calls clearSketchState().
    private val _sketchStrokes = MutableStateFlow<List<com.example.core.sketch.DrawnStroke>>(emptyList())
    val sketchStrokes: StateFlow<List<com.example.core.sketch.DrawnStroke>> = _sketchStrokes.asStateFlow()
    private val _sketchCalibrationMarker = MutableStateFlow<com.example.core.sketch.CalibrationMarker?>(null)
    val sketchCalibrationMarker: StateFlow<com.example.core.sketch.CalibrationMarker?> = _sketchCalibrationMarker.asStateFlow()
    private val _sketchBackgroundBitmap = MutableStateFlow<android.graphics.Bitmap?>(null)
    val sketchBackgroundBitmap: StateFlow<android.graphics.Bitmap?> = _sketchBackgroundBitmap.asStateFlow()

    fun updateSketchState(
        strokes: List<com.example.core.sketch.DrawnStroke>,
        marker: com.example.core.sketch.CalibrationMarker?,
        bitmap: android.graphics.Bitmap?
    ) {
        _sketchStrokes.value = strokes
        _sketchCalibrationMarker.value = marker
        _sketchBackgroundBitmap.value = bitmap
    }

    fun clearSketchState() {
        _sketchStrokes.value = emptyList()
        _sketchCalibrationMarker.value = null
        _sketchBackgroundBitmap.value = null
    }

    private val geminiKitchenDesignService = GeminiKitchenDesignService(resolve = { res, args -> str(res, *args) })

    private val firestoreRepository: FirestoreKitchenRepository? by lazy {
        try {
            FirestoreKitchenRepository(getApplication())
        } catch (_: Exception) {
            null
        }
    }

    private var cloudDesignsJob: Job? = null
    private var cloudComponentsJob: Job? = null

    private val autoSaveManager = ProjectAutoSaveManager(
        scope = viewModelScope,
        repository = repository
    )

    // Slice 5 (v2.0 Phase A) — drag settle debouncer: the live drag path
    // (moveElementToTargetPosition / moveSelected) only updates in-memory
    // Slice 8 (v2.0 Phase A) — state + settle live in ProjectStateHolder;
    // feature logic lives in Materials / Camera / GlobalSettings controllers.
    // This ViewModel keeps its EXACT public API and delegates to them, so
    // the 7 files that reference it compile unchanged.
    private val stateHolder = ProjectStateHolder(
        scope = viewModelScope,
        repository = repository,
        autoSaveManager = autoSaveManager,
        resolve = { res, args -> str(res, *args) }
    )

    /**
     * Locale-aware string resolution (Batch 11): resolves model titles used
     * as new-element names and the ergonomic-issue resolver. Uses the
     * application context so it works from any ViewModel function.
     */
    private fun str(@StringRes resId: Int, vararg args: Any): String =
        getApplication<Application>().getString(resId, *args)

    private val _uiState: MutableStateFlow<KitchenEditorUiState> get() = stateHolder.stateFlow
    val uiState: StateFlow<KitchenEditorUiState> get() = stateHolder.state

    // Phase E step 6 sub-slice 5 — first per-domain flow, split out of the
    // 121-field UiState: the camera domain. stateIn + data-class equals
    // means collectors see a new instance only when a camera field changes,
    // so the navigation overlay and cinematic camera tab skip recomposition
    // on project/selection/material edits.
    val cameraState: StateFlow<CameraState> = stateHolder.state
        .map { it.cameraState }
        .stateIn(viewModelScope, SharingStarted.Eagerly, stateHolder.state.value.cameraState)

    // Phase E step 6 sub-slice 6 — a non-drag edit must not be lost if the
    // process dies inside the 400 ms settle window. The flush runs in the
    // holder's clear-surviving scope, not viewModelScope (cancelled as part
    // of clearing, right after onCleared returns), so the Room write lands.
    override fun onCleared() {
        stateHolder.flushPendingOnCleared()
        super.onCleared()
    }

    // Slice 6 — true once a settings setter ran (moved up here: the
    // settings controller below needs the flag at construction time).
    private var settingsTouchedByUser = false

    // v2.0 viewport fix — the project id whose saved camera was already
    // restored once (see restoreSavedCamera). The old continuous restore
    // collector re-applied the stored camera on EVERY Room emission, so a
    // pinch-zoom was fought by a stale re-emission of the pre-pinch value
    // until the persist write landed.
    private var cameraRestoredProjectId: String? = null

    private val materialsController = MaterialsController(stateHolder, commandHistory, application)
    private val cameraController = CameraController(stateHolder, viewModelScope)
    private val settingsController = GlobalSettingsController(
        holder = stateHolder,
        settingsRepository = settingsRepository,
        scope = viewModelScope,
        autoSaveManager = autoSaveManager,
        markSettingsTouched = { settingsTouchedByUser = true }
    )

    val savedProjects: StateFlow<List<com.example.data.local.entity.ProjectMetadataEntity>> = repository.getAllSavedProjects()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )


    init {
        // v1.7/v1.8 — restore the saved provider key states (encrypted on-device).
        _uiState.update {
            it.copy(
                hasGeminiApiKey = AiApiKeyStore.hasApiKey(application, AiProvider.GEMINI),
                hasGroqApiKey = AiApiKeyStore.hasApiKey(application, AiProvider.GROQ)
            )
        }
        // Slice 6 (v2.0 Phase A) — restore persisted Global Studio settings
        // (language / units / region / currency) on launch, before any user
        // interaction, so the stored language survives a restart. One-shot
        // load (not a collector): later changes go through the setters below,
        // which update state immediately and persist; the
        // settingsTouchedByUser guard keeps a slow first read from
        // overwriting a choice the user just made.
        viewModelScope.launch {
            val saved = settingsRepository.settings.first()
            if (!settingsTouchedByUser) {
                _uiState.update {
                    it.copy(
                        appLanguage = saved.appLanguage,
                        unitSystem = saved.unitSystem,
                        kitchenRegion = saved.kitchenRegion,
                        currencyCode = saved.currencyCode,
                        // Phase B Slice 3 — restore the Filament live-view flag.
                        isFilamentLiveEnabled = saved.filamentLiveEnabled,
                        // Phase F Slice 1 — restore the photoreal quality tier.
                        photorealQuality = saved.photorealQuality,
                        // Phase F Slice 4 — restore the DOF toggle.
                        dofEnabled = saved.dofEnabled,
                        // Phase B Slice 5 — restore the persisted sun location.
                        sunLatitudeDeg = saved.latitudeDeg,
                        sunLongitudeDeg = saved.longitudeDeg
                    )
                }
            }
        }
        viewModelScope.launch {
            autoSaveManager.state.collect { autoSaveUi ->
                _uiState.update { it.copy(autoSaveState = autoSaveUi) }
            }
        }
        viewModelScope.launch {
            repository.getProject().collect { proj ->
                // Offload 3D OBB overlap sanitization to Dispatchers.Default so MainActivity's
                // initial SurfaceSyncGroup frame is never blocked on the Main UI thread
                val cleanProj = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val sanitizedElements = CollisionDetector.resolveAllSceneOverlaps(proj.elements, proj.room)
                    if (sanitizedElements != proj.elements) {
                        proj.copy(elements = sanitizedElements)
                    } else {
                        proj
                    }
                }
                // Phase E step 5 — stale-echo guard (regression test in
                // KitchenEditorViewModelTest: "initial repository echo does
                // not clobber a newer local edit"). The repository lags
                // uiState by up to the 400 ms settle window, so an emission
                // can be older than the live state; adopting it wholesale
                // used to revert the user's just-made edit (e.g. a floor
                // change made right after launch snapped back when the
                // initial sanitize echo landed). Adopt wholesale ONLY for
                // a different project id — that is loadSavedProject, the
                // one flow that relies on this collector (every other
                // writer updates uiState directly). For the same project,
                // adopt only overlap-sanitized element positions, and only
                // when room and elements are otherwise identical to the
                // live state; any other same-id emission is a stale echo
                // and is dropped.
                _uiState.update { cur ->
                    val current = cur.project
                    when {
                        cleanProj.id != current.id -> cur.copy(project = cleanProj)
                        cleanProj.room == current.room && current.elements == proj.elements ->
                            cur.copy(project = current.copy(elements = cleanProj.elements))
                        else -> cur
                    }
                }
                // v2.0 viewport fix — one-shot saved-camera restore per
                // project, hooked to the project adoption above (see
                // restoreSavedCamera). The old continuous collector is
                // gone: it re-applied the stored camera on EVERY Room
                // emission, fighting the user's pinch, and it restored a
                // degenerate saved camera wholesale with no validation.
                // The marker makes the restore run once per project id;
                // switching projects (A → B → A) restores each one again.
                val adoptedId = _uiState.value.project.id
                if (cameraRestoredProjectId != adoptedId) {
                    // The marker is set inside restoreSavedCamera only
                    // after a successful apply, so a failed read retries
                    // on the next emission instead of stranding the view.
                    restoreSavedCamera(adoptedId, cleanProj.room)
                }
            }
        }
        viewModelScope.launch {
            commandHistory.state.collect { historyState ->
                _uiState.update { it.copy(undoRedoState = historyState) }
            }
        }
        // Slice 8 — the project-change collector + settle block now live
        // in ProjectStateHolder (started when the holder is constructed).
        // Auto-persist camera coordinates to SQLite Room database & update Auto-Save Manager
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _uiState
                .map {
                    SavedCameraState(
                        mode = it.cameraMode.name,
                        yaw = it.cameraYaw,
                        pitch = it.cameraPitch,
                        zoom = it.cameraZoom,
                        panX = it.cameraPanX,
                        panY = it.cameraPanY,
                        walkEyeHeightMm = 1600f,
                        walkPosX = it.walkCameraPosition.x,
                        walkPosY = it.walkCameraPosition.y,
                        walkPosZ = it.walkCameraPosition.z,
                        walkLookYaw = it.walkLookYaw,
                        walkLookPitch = it.walkLookPitch
                    )
                }
                .distinctUntilChanged()
                .collect { camState ->
                    autoSaveManager.updateCameraCoordinates(camState)
                    repository.saveCameraState(_uiState.value.project.id, camState)
                }
        }
    }



    // ==========================================
    // 1. TRANSFORMATIONS & COMMAND PATTERN
    // ==========================================

    /**
     * Moves selected elements by an explicit delta step (e.g., 1mm, 10mm, 50mm, 100mm nudge buttons).
     * Defaults to [useSnapping] = false so explicit directional button clicks move by the exact
     * millimeter step without being pulled back by the 80mm magnetic wall/neighbor snap radius,
     * while still clamping inside room boundaries and preventing physical cabinet overlap.
     */
    fun moveSelected(deltaX: Float, deltaY: Float, deltaZ: Float, useSnapping: Boolean = false) {
        val selected = _uiState.value.selectedElements
        if (selected.isEmpty()) return

        val room = _uiState.value.project.room
        val allElements = _uiState.value.project.elements

        val updatedElements = allElements.toMutableList()
        val guideLines = mutableListOf<SnapGuideLine>()
        var lastCollision: CollisionResult? = null
        var safetyBannerMsg: String? = null

        selected.forEach { elem ->
            if (elem.isLocked || elem.layer in _uiState.value.lockedLayers) return@forEach

            val (effW, effD) = CollisionDetector.getEffectiveFootprint(elem)
            val halfW = effW * 0.5f
            val halfD = effD * 0.5f
            val maxRoomX = (room.widthMm - halfW).coerceAtLeast(halfW)
            val maxRoomZ = (room.depthMm - halfD).coerceAtLeast(halfD)
            val maxRoomY = (room.heightMm - elem.dimensions.y).coerceAtLeast(0f)

            val rawPos = Vector3(
                x = (elem.position.x + deltaX).coerceIn(halfW, maxRoomX),
                y = (elem.position.y + deltaY).coerceIn(0f, maxRoomY),
                z = (elem.position.z + deltaZ).coerceIn(halfD, maxRoomZ)
            ).roundTo1mm()

            val candidate = elem.copy(position = rawPos)

            val snappedElement = if (useSnapping && _uiState.value.isSmartSnappingEnabled) {
                val snapRes = SmartSnapper.snap(
                    target = candidate,
                    existingElements = updatedElements,
                    room = room,
                    snapThresholdMm = _uiState.value.snapThresholdMm,
                    autoAlignRotationToWall = false,
                    preventOverlap = true
                )
                guideLines.addAll(snapRes.guideLines)
                if (snapRes.wasOverlapPrevented && snapRes.collisionReasonAr != null) {
                    safetyBannerMsg = snapRes.collisionReasonAr
                }
                candidate.copy(position = snapRes.position, rotationY = snapRes.rotationY)
            } else {
                candidate.copy(position = rawPos.roundTo1mm())
            }

            // Section 2: Enforce lower safety limit (base height + 60 cm = 600 mm minimum gap)
            val elevConstraint = ElevationAndSafetyEngine.enforceWallCabinetLowerSafetyLimit(
                candidate = snappedElement,
                existingElements = updatedElements,
                roomHeightMm = room.heightMm
            )
            if (elevConstraint.wasClampedByLowerSafetyLimit) {
                safetyBannerMsg = elevConstraint.safetyMessageAr
                    ?: str(R.string.vm_safety_lower_long)
            }

            val preResolvedElement = snappedElement.copy(
                position = elevConstraint.resolvedPosition,
                linkedBaseElementId = elevConstraint.linkedBaseElementId ?: snappedElement.linkedBaseElementId
            )

            // Strict Cabinet Overlap Prevention: never allow physical intersection with other cabinets
            val antiOverlap = CollisionDetector.resolveNonOverlappingMovement(
                original = elem,
                candidate = preResolvedElement,
                existingElements = updatedElements,
                room = room,
                toleranceMm = 1.0f
            )
            val finalElement = antiOverlap.resolvedElement
            if (antiOverlap.wasOverlapPrevented && antiOverlap.messageAr != null) {
                safetyBannerMsg = antiOverlap.messageAr
                antiOverlap.blockedByElementIds.forEach { blockId ->
                    updatedElements.find { it.id == blockId }?.let { blockElem ->
                        guideLines.add(
                            SnapGuideLine(
                                start = finalElement.position + Vector3(0f, finalElement.dimensions.y * 0.5f, 0f),
                                end = blockElem.position + Vector3(0f, blockElem.dimensions.y * 0.5f, 0f),
                                labelMm = str(R.string.vm_safety_overlap_block),
                                isWallGuide = false,
                                isCollisionWarning = false
                            )
                        )
                    }
                }
            }

            // Check remaining safety zones and standard ergonomic clearance with 1mm precision
            val colCheck = CollisionDetector.checkCollision(
                candidate = finalElement,
                existingElements = updatedElements,
                room = room,
                includeErgonomicClearance = true
            )
            if (colCheck.hasCollision) {
                lastCollision = colCheck
                if (safetyBannerMsg == null && colCheck.message.isNotBlank()) {
                    safetyBannerMsg = colCheck.message
                }
            }

            val idx = updatedElements.indexOfFirst { it.id == elem.id }
            if (idx != -1) {
                updatedElements[idx] = finalElement
            }
        }

        val updatedProject = _uiState.value.project.copy(elements = updatedElements)
        _uiState.update {
            it.copy(
                project = updatedProject,
                activeSnapGuideLines = guideLines,
                collisionResult = lastCollision,
                safetyConstraintBanner = safetyBannerMsg
            )
        }
    }

    /**
     * Moves a specific element to an absolute target position computed from cumulative drag delta
     * (`dragStartPos + totalWorldDelta`). This eliminates magnetic snap lock during continuous 2D/3D/AR
     * touch dragging while preserving 1mm wall/neighbor snapping and physical anti-overlap.
     */
    fun moveElementToTargetPosition(
        elementId: String,
        rawTargetPos: Vector3,
        useSnapping: Boolean = true,
        snapStepMm: Float = 1.0f,
        autoAlignRotation: Boolean = false
    ) {
        val allElements = _uiState.value.project.elements
        val elem = allElements.find { it.id == elementId } ?: return
        if (elem.isLocked || elem.layer in _uiState.value.lockedLayers) return

        val room = _uiState.value.project.room
        val (effW, effD) = CollisionDetector.getEffectiveFootprint(elem)
        val halfW = effW * 0.5f
        val halfD = effD * 0.5f
        val maxRoomX = (room.widthMm - halfW).coerceAtLeast(halfW)
        val maxRoomZ = (room.depthMm - halfD).coerceAtLeast(halfD)
        val maxRoomY = (room.heightMm - elem.dimensions.y).coerceAtLeast(0f)

        val clampedRawPos = Vector3(
            x = rawTargetPos.x.coerceIn(halfW, maxRoomX),
            y = rawTargetPos.y.coerceIn(0f, maxRoomY),
            z = rawTargetPos.z.coerceIn(halfD, maxRoomZ)
        )
        val quantizedRawPos = SmartSnapper.quantizeToGridMm(clampedRawPos, snapStepMm.coerceAtLeast(1f))
        if ((quantizedRawPos - elem.position).lengthSquared() < 0.25f) return
        val candidate = elem.copy(position = quantizedRawPos)

        val updatedElements = allElements.toMutableList()
        val guideLines = mutableListOf<SnapGuideLine>()
        var safetyBannerMsg: String? = null

        val snappedElement = if (useSnapping && _uiState.value.isSmartSnappingEnabled) {
            val snapRes = SmartSnapper.snap(
                target = candidate,
                existingElements = updatedElements,
                room = room,
                snapThresholdMm = _uiState.value.snapThresholdMm,
                gridStepMm = snapStepMm.coerceAtLeast(1f),
                autoAlignRotationToWall = autoAlignRotation,
                preventOverlap = true
            )
            guideLines.addAll(snapRes.guideLines)
            if (snapRes.wasOverlapPrevented && snapRes.collisionReasonAr != null) {
                safetyBannerMsg = snapRes.collisionReasonAr
            }
            candidate.copy(position = snapRes.position, rotationY = snapRes.rotationY)
        } else {
            candidate
        }

        val elevConstraint = ElevationAndSafetyEngine.enforceWallCabinetLowerSafetyLimit(
            candidate = snappedElement,
            existingElements = updatedElements,
            roomHeightMm = room.heightMm
        )
        if (elevConstraint.wasClampedByLowerSafetyLimit) {
            safetyBannerMsg = elevConstraint.safetyMessageAr
                ?: str(R.string.vm_safety_lower_short)
        }

        val preResolvedElement = snappedElement.copy(
            position = elevConstraint.resolvedPosition,
            linkedBaseElementId = elevConstraint.linkedBaseElementId ?: snappedElement.linkedBaseElementId
        )

        val antiOverlap = CollisionDetector.resolveNonOverlappingMovement(
            original = elem,
            candidate = preResolvedElement,
            existingElements = updatedElements,
            room = room,
            toleranceMm = 1.0f
        )
        val finalElement = antiOverlap.resolvedElement
        if (antiOverlap.wasOverlapPrevented && antiOverlap.messageAr != null) {
            safetyBannerMsg = antiOverlap.messageAr
            antiOverlap.blockedByElementIds.forEach { blockId ->
                updatedElements.find { it.id == blockId }?.let { blockElem ->
                    guideLines.add(
                        SnapGuideLine(
                            start = finalElement.position + Vector3(0f, finalElement.dimensions.y * 0.5f, 0f),
                            end = blockElem.position + Vector3(0f, blockElem.dimensions.y * 0.5f, 0f),
                            labelMm = str(R.string.vm_safety_overlap_block),
                            isWallGuide = false,
                            isCollisionWarning = false
                        )
                    )
                }
            }
        }

        val colCheck = CollisionDetector.checkCollision(
            candidate = finalElement,
            existingElements = updatedElements,
            room = room,
            includeErgonomicClearance = true
        )

        val idx = updatedElements.indexOfFirst { it.id == elem.id }
        if (idx != -1) {
            updatedElements[idx] = finalElement
        }

        _uiState.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                activeSnapGuideLines = guideLines,
                collisionResult = if (colCheck.hasCollision) colCheck else null,
                safetyConstraintBanner = safetyBannerMsg
            )
        }
    }

    /**
     * Phase E step 6 sub-slice 7 — drag-end persistence for the perspective
     * overlay: its element drags previously persisted via the 400 ms settle
     * only, so backgrounding the app inside the window lost the drop.
     * Flush-only by design — unlike [commitTransformCommand] it creates NO
     * undo entry: overlay drags never had one, and adding one would change
     * undo behaviour. The flush carries the freshest project.
     */
    fun flushPendingSettle() {
        stateHolder.flushSettleNow(_uiState.value.project)
    }

    fun commitTransformCommand(elementId: String, oldPos: Vector3, oldRot: Float, oldDims: Vector3) {
        // Slice 5 — commit-on-release: this is the drag-end callback for every
        // drag path (Viewport2D onDragEnd/onDragCancel, Viewport3D pointer-up,
        // TransformControlsBar nudge). Flush any pending debounced Room write
        // IMMEDIATELY with the freshest project so no position is lost if the
        // app is backgrounded right after the drag. Placed before the
        // no-change early return: a drag that ends where it started still
        // flushes intermediate positions. Undo behavior is untouched below —
        // the 1.5 s nudge coalescing still merges one drag into ONE undo entry.
        stateHolder.flushSettleNow(_uiState.value.project)
        val currentElem = _uiState.value.project.elements.find { it.id == elementId } ?: return
        if (currentElem.position == oldPos && currentElem.rotationY == oldRot && currentElem.dimensions == oldDims) return

        val now = System.currentTimeMillis()
        val prev = lastTransformCommand
        // v1.13 — nudge coalescing: if the top undo entry is our own last
        // transform on the SAME element within 1.5 s (a burst of nudge taps,
        // or a nudge followed by a drag), replace it with one command that
        // keeps the ORIGINAL old pose and only updates the new pose — so 10
        // taps undo in one step instead of ten. The `===` check proves the
        // entry was not undone or replaced by another action in between.
        if (prev != null && now - lastTransformAtMs <= 1500L &&
            commandHistory.peekTop() === prev && prev.elementId == elementId
        ) {
            val merged = TransformCommand(
                elementId = elementId,
                oldPosition = prev.oldPosition,
                newPosition = currentElem.position,
                oldRotationY = prev.oldRotationY,
                newRotationY = currentElem.rotationY,
                oldDimensions = prev.oldDimensions,
                newDimensions = currentElem.dimensions,
                applyTransform = { id, pos, rot, dims ->
                    applyElementTransform(id, pos, rot, dims)
                },
                elementName = currentElem.name
            )
            if (commandHistory.replaceTop(merged)) {
                lastTransformCommand = merged
                lastTransformAtMs = now
            }
            return
        }

        val cmd = TransformCommand(
            elementId = elementId,
            oldPosition = oldPos,
            newPosition = currentElem.position,
            oldRotationY = oldRot,
            newRotationY = currentElem.rotationY,
            oldDimensions = oldDims,
            newDimensions = currentElem.dimensions,
            applyTransform = { id, pos, rot, dims ->
                applyElementTransform(id, pos, rot, dims)
            },
            elementName = currentElem.name
        )
        commandHistory.execute(cmd)
        lastTransformCommand = cmd
        lastTransformAtMs = now
    }

    fun applyElementTransform(id: String, pos: Vector3, rot: Float, dims: Vector3) {
        val currentList = _uiState.value.project.elements
        val room = _uiState.value.project.room
        val roomHeightMm = room.heightMm
        val targetElem = currentList.find { it.id == id } ?: return
        val oldBaseTopY = targetElem.position.y + targetElem.dimensions.y

        val elevConstraint = ElevationAndSafetyEngine.enforceWallCabinetLowerSafetyLimit(
            candidate = targetElem.copy(position = pos, rotationY = rot, dimensions = dims),
            existingElements = currentList,
            roomHeightMm = roomHeightMm
        )

        val preResolvedElem = targetElem.copy(
            position = elevConstraint.resolvedPosition,
            rotationY = rot,
            dimensions = dims,
            linkedBaseElementId = elevConstraint.linkedBaseElementId ?: targetElem.linkedBaseElementId
        )

        // Prevent physical overlap when rotating, resizing, or numerically moving a cabinet
        val antiOverlap = CollisionDetector.resolveNonOverlappingMovement(
            original = targetElem,
            candidate = preResolvedElem,
            existingElements = currentList,
            room = room,
            toleranceMm = 1.0f
        )
        val nonOverlappingElem = antiOverlap.resolvedElement

        var updatedElements = currentList.map {
            if (it.id == id) nonOverlappingElem else it
        }

        // Section 2: Dynamic vertical linking — if a base cabinet height/elevation changed, auto-shift upper wall cabinets to maintain 60cm gap
        var dynamicLinkMsg: String? = null
        if (targetElem.type.category == ElementCategory.BASE_CABINET &&
            (dims.y != targetElem.dimensions.y || nonOverlappingElem.position.y != targetElem.position.y)
        ) {
            val beforeYMap = updatedElements.associate { it.id to it.position.y }
            updatedElements = ElevationAndSafetyEngine.propagateDynamicBaseHeightToWallCabinets(
                modifiedBaseId = id,
                oldBaseTopY = oldBaseTopY,
                elements = updatedElements,
                roomHeightMm = roomHeightMm
            )
            val shiftedCount = updatedElements.count { (beforeYMap[it.id] ?: it.position.y) != it.position.y }
            if (shiftedCount > 0) {
                dynamicLinkMsg = str(R.string.vm_dynamic_link_fmt, shiftedCount)
            }
        }

        val modifiedElem = updatedElements.find { it.id == id }
        val colCheck = modifiedElem?.let {
            CollisionDetector.checkCollision(
                candidate = it,
                existingElements = updatedElements,
                room = room,
                includeErgonomicClearance = true
            )
        }

        val safetyMsg = when {
            antiOverlap.wasOverlapPrevented && antiOverlap.messageAr != null -> antiOverlap.messageAr
            dynamicLinkMsg != null -> dynamicLinkMsg
            elevConstraint.wasClampedByLowerSafetyLimit ->
                elevConstraint.safetyMessageAr ?: str(R.string.vm_safety_lower_fixed)
            colCheck?.hasCollision == true && colCheck.message.isNotBlank() -> colCheck.message
            else -> _uiState.value.safetyConstraintBanner
        }

        _uiState.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                collisionResult = if (colCheck?.hasCollision == true) colCheck else null,
                safetyConstraintBanner = safetyMsg
            )
        }
    }

    fun rotateSelected(deltaDegrees: Float) {
        val selected = _uiState.value.selectedElements
        if (selected.isEmpty()) return

        selected.forEach { elem ->
            val oldRot = elem.rotationY
            val newRot = (oldRot + deltaDegrees) % 360f
            applyElementTransform(elem.id, elem.position, newRot, elem.dimensions)
            commitTransformCommand(elem.id, elem.position, oldRot, elem.dimensions)
        }
    }

    fun setExactNumericTransform(
        elementId: String,
        posX: Float,
        posY: Float,
        posZ: Float,
        rotY: Float,
        dimW: Float,
        dimH: Float,
        dimD: Float
    ) {
        val elem = _uiState.value.project.elements.find { it.id == elementId } ?: return
        val oldPos = elem.position
        val oldRot = elem.rotationY
        val oldDims = elem.dimensions

        val newPos = Vector3(posX, posY, posZ).roundTo1mm()
        val newRot = rotY % 360f
        val newDims = Vector3(dimW, dimH, dimD).roundTo1mm()

        applyElementTransform(elementId, newPos, newRot, newDims)
        commitTransformCommand(elementId, oldPos, oldRot, oldDims)
    }

    // Quick Alignment Tools
    fun alignSelectedFlushToWall(side: WallSide) {
        val elem = _uiState.value.singleSelectedElement ?: return
        val oldPos = elem.position
        val oldRot = elem.rotationY
        val room = _uiState.value.project.room

        val isRot = elem.rotationY == 90f || elem.rotationY == 270f
        val effW = if (isRot) elem.dimensions.z else elem.dimensions.x
        val effD = if (isRot) elem.dimensions.x else elem.dimensions.z
        val halfW = effW * 0.5f
        val halfD = effD * 0.5f

        val newPos = when (side) {
            WallSide.NORTH -> elem.position.copy(z = halfD)
            WallSide.SOUTH -> elem.position.copy(z = room.depthMm - halfD)
            WallSide.WEST -> elem.position.copy(x = halfW)
            WallSide.EAST -> elem.position.copy(x = room.widthMm - halfW)
        }
        applyElementTransform(elem.id, newPos.roundTo1mm(), oldRot, elem.dimensions)
        commitTransformCommand(elem.id, oldPos, oldRot, elem.dimensions)
    }

    // ==========================================
    // 2. MULTI-SELECTION & GROUPING
    // ==========================================

    fun selectElement(id: String, isShiftOrToggle: Boolean = false) {
        val elem = _uiState.value.project.elements.find { it.id == id } ?: return
        if (elem.layer in _uiState.value.hiddenLayers) return

        _uiState.update { state ->
            val newSelection = when {
                state.isMultiSelectMode || isShiftOrToggle -> {
                    if (id in state.selectedElementIds) {
                        state.selectedElementIds - id
                    } else {
                        state.selectedElementIds + id
                    }
                }
                else -> setOf(id)
            }
            val colCheck = if (newSelection.size == 1) {
                state.project.elements.find { it.id == newSelection.first() }?.let { selElem ->
                    CollisionDetector.checkCollision(
                        candidate = selElem,
                        existingElements = state.project.elements,
                        room = state.project.room,
                        includeErgonomicClearance = true
                    ).takeIf { it.hasCollision }
                }
            } else null
            state.copy(
                selectedElementIds = newSelection,
                activeSnapGuideLines = emptyList(),
                collisionResult = colCheck
            )
        }
    }

    fun toggleMultiSelectMode() {
        _uiState.update { it.copy(isMultiSelectMode = !it.isMultiSelectMode) }
    }

    fun selectAll() {
        val allVisibleIds = _uiState.value.project.elements
            .filter { it.isVisible && it.layer !in _uiState.value.hiddenLayers }
            .map { it.id }
            .toSet()
        _uiState.update { it.copy(selectedElementIds = allVisibleIds) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedElementIds = emptySet(), activeSnapGuideLines = emptyList(), collisionResult = null) }
    }

    fun groupSelectedElements(customName: String? = null) {
        val selectedIds = _uiState.value.selectedElementIds.toList()
        if (selectedIds.size < 2) return

        val groupId = "group_${UUID.randomUUID().toString().take(8)}"
        val groupName = customName ?: str(R.string.vm_group_default_fmt, selectedIds.size)
        val newGroup = KitchenGroup(id = groupId, name = groupName, elementIds = selectedIds)

        val cmd = GroupElementsCommand(
            group = newGroup,
            onGroup = { grp ->
                val updatedElements = _uiState.value.project.elements.map {
                    if (it.id in grp.elementIds) it.copy(groupId = grp.id) else it
                }
                val updatedGroups = _uiState.value.project.groups + grp
                _uiState.update { it.copy(project = it.project.copy(elements = updatedElements, groups = updatedGroups)) }
            },
            onUngroup = { gId ->
                val updatedElements = _uiState.value.project.elements.map {
                    if (it.groupId == gId) it.copy(groupId = null) else it
                }
                val updatedGroups = _uiState.value.project.groups.filter { it.id != gId }
                _uiState.update { it.copy(project = it.project.copy(elements = updatedElements, groups = updatedGroups)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun ungroupSelected() {
        val selected = _uiState.value.selectedElements
        val groupIds = selected.mapNotNull { it.groupId }.distinct()
        if (groupIds.isEmpty()) return

        val targetGroups = _uiState.value.project.groups.filter { it.id in groupIds }
        if (targetGroups.isEmpty()) return

        val cmd = UngroupElementsCommand(
            groups = targetGroups,
            onUngroupAll = { idsToRemove ->
                val idSet = idsToRemove.toSet()
                val updatedElements = _uiState.value.project.elements.map {
                    if (it.groupId in idSet) it.copy(groupId = null) else it
                }
                val updatedGroups = _uiState.value.project.groups.filter { it.id !in idSet }
                _uiState.update { it.copy(project = it.project.copy(elements = updatedElements, groups = updatedGroups)) }
            },
            onRestoreGroups = { groupsToRestore ->
                var updatedElements = _uiState.value.project.elements
                groupsToRestore.forEach { grp ->
                    updatedElements = updatedElements.map {
                        if (it.id in grp.elementIds) it.copy(groupId = grp.id) else it
                    }
                }
                val existingIds = _uiState.value.project.groups.map { it.id }.toSet()
                val updatedGroups = _uiState.value.project.groups + groupsToRestore.filter { it.id !in existingIds }
                _uiState.update { it.copy(project = it.project.copy(elements = updatedElements, groups = updatedGroups)) }
            }
        )
        commandHistory.execute(cmd)
    }

    // ==========================================
    // 3. ROOM ARCHITECTURE & DYNAMIC OPENINGS
    // ==========================================

    fun updateRoomDimensions(widthMm: Float, depthMm: Float, heightMm: Float) {
        val oldRoom = _uiState.value.project.room
        val updatedRoom = oldRoom.updateDimensions(widthMm, depthMm, heightMm)
        if (oldRoom == updatedRoom) return

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = str(R.string.vm_cmd_room_dims_title_fmt, updatedRoom.widthMm.toInt(), updatedRoom.depthMm.toInt()),
            description = str(R.string.vm_cmd_room_dims_desc_fmt, updatedRoom.widthMm.toInt(), updatedRoom.depthMm.toInt(), updatedRoom.heightMm.toInt()),
            onApplyRoom = { room ->
                _uiState.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun addWallOpening(
        wallId: String,
        type: OpeningType,
        offsetMm: Float,
        widthMm: Float,
        heightMm: Float,
        sillHeightMm: Float
    ) {
        val wall = _uiState.value.project.room.walls.find { it.id == wallId } ?: return
        val newOpening = WallOpening(
            id = "opening_${UUID.randomUUID().toString().take(6)}",
            type = type,
            offsetMm = offsetMm,
            widthMm = widthMm,
            heightMm = heightMm,
            sillHeightMm = sillHeightMm
        )
        val updatedWall = wall.copy(openings = wall.openings + newOpening)

        val cmd = ModifyWallCommand(
            oldWall = wall,
            newWall = updatedWall,
            customTitle = str(R.string.vm_cmd_add_element_fmt, type.title, wall.side.title),
            customDescription = str(R.string.vm_cmd_add_element_desc_fmt, offsetMm.toInt(), widthMm.toInt()),
            onApply = { w ->
                val newRoom = _uiState.value.project.room.updateWall(w)
                _uiState.update { it.copy(project = it.project.copy(room = newRoom)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun removeWallOpening(wallId: String, openingId: String) {
        val wall = _uiState.value.project.room.walls.find { it.id == wallId } ?: return
        val removedOpening = wall.openings.find { it.id == openingId }
        val updatedWall = wall.copy(openings = wall.openings.filter { it.id != openingId })

        val cmd = ModifyWallCommand(
            oldWall = wall,
            newWall = updatedWall,
            customTitle = str(R.string.vm_cmd_delete_opening_fmt, removedOpening?.type?.title ?: str(R.string.vm_opening_word), wall.side.title),
            onApply = { w ->
                val newRoom = _uiState.value.project.room.updateWall(w)
                _uiState.update { it.copy(project = it.project.copy(room = newRoom)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeFloorMaterial(material: MaterialFinish) = materialsController.changeFloorMaterial(material)

    fun changeWallFinish(material: MaterialFinish) = materialsController.changeWallFinish(material)

    // ==========================================
    // Cinematic Pro Studio — global styles, cinematic light, camera pose
    // (added for the Cinematic Pro dialog; each step reuses the existing
    // undoable commands / lighting simulation, so nothing else changes)
    // ==========================================

    /** Applies a world kitchen style: wall + floor (undoable, one tap). */
    fun applyGlobalKitchenStyle(style: GlobalKitchenStyle) = materialsController.applyGlobalKitchenStyle(style)

    // ==========================================
    // Global Studio v2.0 — language, region, units,
    // reference presets, photorealism
    // ==========================================

    fun setAppLanguage(language: AppLanguage) = settingsController.setAppLanguage(language)

    /** Phase D Slice 3 — clear the one-shot locale recreate request (MainActivity calls this before Activity.recreate()). */
    fun consumeLocaleRecreateRequest() = settingsController.consumeLocaleRecreateRequest()

    /** Phase B Slice 3 — delegate the Filament live-view flag toggle. */
    fun setFilamentLiveEnabled(enabled: Boolean) = settingsController.setFilamentLiveEnabled(enabled)

    /** Phase F Slice 1 — delegate the photoreal quality tier cycle. */
    fun cyclePhotorealQuality() = settingsController.cyclePhotorealQuality()

    /** Phase F Slice 4 — delegate the DOF toggle. */
    fun toggleDofEnabled() = settingsController.toggleDofEnabled()

    /** Phase F Slice 4 — delegate the cinematic preset (HIGH + DOF on). */
    fun applyCinematicPreset() = settingsController.applyCinematicPreset()

    /** Picking a region also adopts its default language + units; either can be overridden after. */
    fun setKitchenRegion(region: KitchenRegion) = settingsController.setKitchenRegion(region)

    /** Phase B Slice 5 — override the persisted sun location (latitude/longitude). */
    fun setSunLocation(latitudeDeg: Float, longitudeDeg: Float) =
        settingsController.setSunLocation(latitudeDeg, longitudeDeg)

    fun setUnitSystem(system: MeasurementUnitSystem) = settingsController.setUnitSystem(system)

    /**
     * Recolours every element in the project to the given cabinet /
     * countertop finishes. v1.12 (P1-6): this used to be a direct state
     * update with no undo entry, so Undo after a style/preset tap reverted
     * the walls but never the cabinets. It is now one undoable batch
     * command, exactly like changeSelectedMaterial.
     */
    /**
     * v1.15 — cabinet-only recolour used by the wall/floor harmony presets
     * in the 3D viewport: one tap recolours every cabinet to the preset's
     * recommended finish (countertops untouched), as one undoable batch
     * command, like applyFinishesToAllElements (v1.12 P1-6).
     */
    fun applyCabinetFinishToAllElements(cabinetFinish: MaterialFinish) = materialsController.applyCabinetFinishToAllElements(cabinetFinish)

    fun applyFinishesToAllElements(
        cabinetFinish: MaterialFinish,
        countertopFinish: MaterialFinish
    ) = materialsController.applyFinishesToAllElements(cabinetFinish, countertopFinish)

    /**
     * One-tap reference kitchen: room size + layout + wall/floor (undoable
     * commands) + every element's finishes + cinematic light + camera pose
     * + the photo's photorealism settings.
     */
    fun applyReferencePreset(preset: ReferenceKitchenPreset) {
        updateRoomDimensions(preset.widthMm, preset.depthMm, preset.heightMm)
        applyRoomLayoutShape(preset.layoutShape)
        changeWallFinish(preset.wallFinish)
        changeFloorMaterial(preset.floorMaterial)
        applyFinishesToAllElements(preset.cabinetFinish, preset.countertopFinish)
        applyCinematicTimeOfDay(preset.timeOfDay)
        setCameraPose(preset.cameraYaw, preset.cameraPitch, preset.cameraZoom)
        applyRealismSettings(ReferenceRealismEngine.forPreset(preset))
        _uiState.update {
            it.copy(
                appliedReferencePresetId = preset.name,
                safetyConstraintBanner = str(R.string.vm_cmd_apply_preset_banner_fmt, str(preset.titleRes), preset.dimensionsText(it.unitSystem))
            )
        }
    }

    /**
     * v1.12 — stores the Cinematic Pro setup so Render Studio opens with the
     * same lens, exposure, grain and post-process values. The dialog also
     * keeps calling applyCinematicTimeOfDay / setCameraPose for the live
     * scene; this only adds the stored setup for the 4K export.
     */
    fun applyCinematicSettings(settings: CinematicRenderSettings) {
        _uiState.update { it.copy(appliedCinematicSettings = settings) }
    }

    /** Stores photorealism settings and drives the live light from them (LED glow → artificial light). */
    fun applyRealismSettings(settings: RealismSettings) {
        val clean = settings.sanitized()
        _uiState.update { it.copy(realismSettings = clean) }
        updateLightingSimulation(
            artificialLightIntensity = (0.9f + clean.ledGlow * 0.35f).coerceIn(0f, 1.5f)
        )
    }

    /** Applies a cinematic time of day to the live lighting simulation. */
    fun applyCinematicTimeOfDay(time: CinematicTimeOfDay) {
        updateLightingSimulation(
            sunAzimuthDeg = time.sunAzimuth,
            sunElevationDeg = time.sunElevation,
            // Phase B Slice 5 — the mood's own lux drives the live sun
            // (a night mood's dim fill is honest here because the mood
            // states it; the daylight simulation and the night preset
            // use a true 0 instead).
            sunIntensityLux = time.sunLux,
            artificialLightIntensity = time.ledIntensity
        )
    }

    /** Sets the camera pose directly (lens zoom + keyframe path playback). */
    fun setCameraPose(
        yawDegrees: Float,
        pitchDegrees: Float,
        zoomFactor: Float,
        panX: Float? = null,
        panY: Float? = null
    ) {
        if (_uiState.value.isCameraTweening) return
        _uiState.update {
            // v2.0 viewport fix — yaw/pitch/zoom were clamped here, but
            // pan passed through raw: a pose with a huge pan could still
            // strand the room off-screen. Same ±maxPan bound as the live
            // two-finger pan (CameraController.updateCameraPan).
            val maxPan = CameraFraming.maxPanMm(it.project.room.widthMm, it.project.room.depthMm)
            it.copy(
                cameraYaw = (((yawDegrees % 360f) + 360f) % 360f),
                cameraPitch = pitchDegrees.coerceIn(5f, 89.8f),
                cameraZoom = zoomFactor.coerceIn(0.35f, 4.0f),
                cameraPanX = (panX ?: it.cameraPanX).coerceIn(-maxPan, maxPan),
                cameraPanY = (panY ?: it.cameraPanY).coerceIn(-maxPan, maxPan)
            )
        }
    }

    // Section 3: Individual Wall Lengths, Corner Angles & Layout Shape (L-Shape, U-Shape, Rectangular)
    fun updateIndividualWall(
        wallId: String,
        lengthMm: Float,
        heightMm: Float? = null,
        cornerAngleDegrees: Float? = null,
        isEnabled: Boolean? = null
    ) {
        val oldRoom = _uiState.value.project.room
        val updatedRoom = oldRoom.updateIndividualWall(
            wallId = wallId,
            newLengthMm = lengthMm,
            newCornerAngleDeg = cornerAngleDegrees,
            isEnabled = isEnabled
        )
        if (oldRoom == updatedRoom) return

        val targetWall = updatedRoom.walls.find { it.id == wallId }
        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = str(R.string.vm_cmd_wall_title_fmt, targetWall?.side?.title ?: wallId),
            description = str(R.string.vm_cmd_wall_desc_fmt, lengthMm.toInt(), (cornerAngleDegrees ?: targetWall?.cornerAngleDegrees ?: 90f).toInt()),
            onApplyRoom = { room ->
                _uiState.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun applyRoomLayoutShape(shape: RoomLayoutShape) {
        val oldRoom = _uiState.value.project.room
        val updatedRoom = oldRoom.applyLayoutShape(shape)
        if (oldRoom == updatedRoom) return

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = str(R.string.vm_cmd_shape_title_fmt, shape.titleAr),
            description = str(R.string.vm_cmd_shape_desc_fmt, shape.titleAr),
            onApplyRoom = { room ->
                _uiState.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    // Section 3: Manual MEP Utility Points (Plumbing, Gas, Ventilation, Electrical Sockets in 60cm zone)
    fun addWallUtilityPoint(
        wallId: String,
        type: UtilityPointType,
        offsetMm: Float,
        elevationMm: Float = type.defaultElevationMm,
        keepClearRadiusMm: Float = 150f,
        label: String = ""
    ) {
        val wall = _uiState.value.project.room.walls.find { it.id == wallId } ?: return
        // Enforce 60cm backsplash zone (850..1450mm) for electrical sockets if needed
        val finalElevationMm = if (type.isIn60cmBacksplashZone) {
            elevationMm.coerceIn(850f, 1450f)
        } else {
            elevationMm.coerceIn(50f, wall.heightMm - 50f)
        }
        val newUtility = WallUtilityPoint(
            id = "util_${UUID.randomUUID().toString().take(6)}",
            type = type,
            offsetFromWallStartMm = offsetMm.coerceIn(50f, (wall.lengthMm - 50f).coerceAtLeast(50f)),
            elevationFromFloorMm = finalElevationMm,
            label = label.ifBlank { type.titleAr }
        )
        val updatedWall = wall.copy(utilityPoints = wall.utilityPoints + newUtility)
        val cmd = ModifyWallCommand(
            oldWall = wall,
            newWall = updatedWall,
            customTitle = str(R.string.vm_cmd_add_service_fmt, type.titleAr),
            customDescription = str(R.string.vm_cmd_add_service_desc_fmt, wall.side.title, offsetMm.toInt(), finalElevationMm.toInt()),
            onApply = { w ->
                val newRoom = _uiState.value.project.room.updateWall(w)
                _uiState.update { it.copy(project = it.project.copy(room = newRoom)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun removeWallUtilityPoint(wallId: String, utilityId: String) {
        val wall = _uiState.value.project.room.walls.find { it.id == wallId } ?: return
        val removed = wall.utilityPoints.find { it.id == utilityId }
        val updatedWall = wall.copy(utilityPoints = wall.utilityPoints.filter { it.id != utilityId })
        val cmd = ModifyWallCommand(
            oldWall = wall,
            newWall = updatedWall,
            customTitle = str(R.string.vm_cmd_delete_service_fmt, removed?.label ?: ""),
            onApply = { w ->
                val newRoom = _uiState.value.project.room.updateWall(w)
                _uiState.update { it.copy(project = it.project.copy(room = newRoom)) }
            }
        )
        commandHistory.execute(cmd)
    }

    // ==========================================
    // 4. ELEMENT CRUD & CATALOG
    // ==========================================

    fun addElement(type: KitchenElementType, material: MaterialFinish? = null) {
        val room = _uiState.value.project.room
        val existingElements = _uiState.value.project.elements
        val defaultMat = material ?: KitchenElement.defaultMaterialForType(type)
        val defaultDims = type.defaultDimensions
        val activePreset = _uiState.value.activeMaterialPreset

        val isIsland = type.category == ElementCategory.ISLAND_AND_SURFACE
        val selectedAnchor = _uiState.value.singleSelectedElement

        val (candX, candZ, initialRot) = when {
            isIsland -> Triple(
                MathUtils.roundToMillimeter(room.widthMm * 0.5f),
                MathUtils.roundToMillimeter(room.depthMm * 0.58f),
                0f
            )
            selectedAnchor != null && kotlin.math.abs(selectedAnchor.position.y - type.defaultElevationY) < 400f -> {
                val anchorAabb = selectedAnchor.getAABB()
                Triple(
                    MathUtils.roundToMillimeter(anchorAabb.max.x + defaultDims.x * 0.5f),
                    MathUtils.roundToMillimeter(selectedAnchor.position.z),
                    selectedAnchor.rotationY
                )
            }
            else -> Triple(
                MathUtils.roundToMillimeter(room.widthMm * 0.5f),
                MathUtils.roundToMillimeter(defaultDims.z * 0.5f),
                0f
            )
        }

        val tempCandidate = KitchenElement(
            id = "elem_${UUID.randomUUID().toString().take(8)}",
            name = str(type.titleRes),
            type = type,
            position = Vector3(candX, type.defaultElevationY, candZ),
            rotationY = initialRot,
            dimensions = defaultDims,
            material = defaultMat,
            hasBackPanel = activePreset.hasBackPanel,
            backPanelMaterialType = activePreset.backPanelMaterialName,
            backGrooveInsetMm = activePreset.backGrooveInsetMm,
            topStretcherWidthMm = activePreset.topStretcherWidthMm,
            customBoardThicknessMm = activePreset.melamineThicknessMm,
            customAluminumProfileMm = activePreset.aluminumProfileSectionSizeMm
        )

        // Section 2: Automatic Elevation Formula for WALL_CABINET -> (Base Cabinet Height from floor + 60 cm [600 mm] clear gap)
        val autoElevResult = ElevationAndSafetyEngine.calculateAutomaticWallCabinetElevation(
            candidate = tempCandidate,
            existingElements = existingElements
        )

        val elevCandidate = tempCandidate.copy(
            position = autoElevResult.resolvedPosition,
            linkedBaseElementId = autoElevResult.linkedBaseElementId
        )

        // Strict Anti-Overlap: place new cabinet in nearest free flush slot so it NEVER overlaps existing cabinets
        val newElem = CollisionDetector.findNearestFreePosition(
            candidate = elevCandidate,
            existingElements = existingElements,
            room = room,
            toleranceMm = 1.0f
        )

        val cmd = AddElementCommand(
            element = newElem,
            onAdd = { elem ->
                val safeElem = CollisionDetector.findNearestFreePosition(
                    candidate = elem,
                    existingElements = _uiState.value.project.elements,
                    room = _uiState.value.project.room
                )
                val updated = _uiState.value.project.elements + safeElem
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = setOf(safeElem.id),
                        collisionResult = null,
                        safetyConstraintBanner = if (safeElem.position != elevCandidate.position) {
                            str(R.string.vm_auto_place_fmt, safeElem.name)
                        } else null
                    )
                }
            },
            onRemove = { id ->
                val updated = _uiState.value.project.elements.filter { it.id != id }
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = it.selectedElementIds - id
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    /**
     * Inserts a custom 360°-enclosed cabinet designed from Front & Side Photos in [PhotoCabinetDesignerDialog].
     */
    fun addPhotoDesignedCabinet(
        customName: String,
        baseType: KitchenElementType,
        dimensionsMm: Vector3,
        frontMaterial: MaterialFinish,
        sideMaterial: MaterialFinish,
        countertopMaterial: MaterialFinish?,
        hasBackPanel: Boolean,
        hasFullSidePanels: Boolean,
        boardThicknessMm: Float,
        divisionsCount: Int,
        frontPhotoUri: String?,
        sidePhotoUri: String?
    ) {
        val room = _uiState.value.project.room
        val existingElements = _uiState.value.project.elements
        val candX = MathUtils.roundToMillimeter(room.widthMm * 0.5f)
        val candZ = MathUtils.roundToMillimeter(dimensionsMm.z * 0.5f)

        val tempCandidate = KitchenElement(
            id = "elem_photo_${UUID.randomUUID().toString().take(8)}",
            name = customName.ifBlank { str(baseType.titleRes) },
            type = baseType,
            position = Vector3(candX, baseType.defaultElevationY, candZ),
            rotationY = 0f,
            dimensions = dimensionsMm,
            material = frontMaterial,
            countertopMaterial = countertopMaterial,
            hasBackPanel = hasBackPanel,
            hasFullSidePanels = hasFullSidePanels,
            customBoardThicknessMm = boardThicknessMm,
            sidePanelMaterial = sideMaterial,
            frontPhotoUri = frontPhotoUri,
            sidePhotoUri = sidePhotoUri,
            customDivisionsCount = divisionsCount
        )

        val autoElevResult = ElevationAndSafetyEngine.calculateAutomaticWallCabinetElevation(
            candidate = tempCandidate,
            existingElements = existingElements
        )
        val elevCandidate = tempCandidate.copy(
            position = autoElevResult.resolvedPosition,
            linkedBaseElementId = autoElevResult.linkedBaseElementId
        )
        val newElem = CollisionDetector.findNearestFreePosition(
            candidate = elevCandidate,
            existingElements = existingElements,
            room = room,
            toleranceMm = 1.0f
        )

        val cmd = AddElementCommand(
            element = newElem,
            onAdd = { elem ->
                val safeElem = CollisionDetector.findNearestFreePosition(
                    candidate = elem,
                    existingElements = _uiState.value.project.elements,
                    room = _uiState.value.project.room
                )
                val updated = _uiState.value.project.elements + safeElem
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = setOf(safeElem.id),
                        collisionResult = null
                    )
                }
            },
            onRemove = { id ->
                val updated = _uiState.value.project.elements.filter { it.id != id }
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = it.selectedElementIds - id
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    fun deleteSelectedElements() {
        val selected = _uiState.value.selectedElements
        if (selected.isEmpty()) return

        val cmd = DeleteElementsCommand(
            elements = selected,
            onRestore = { restored ->
                val updated = _uiState.value.project.elements + restored
                _uiState.update { it.copy(project = it.project.copy(elements = updated)) }
            },
            onDelete = { deletedIds ->
                val updated = _uiState.value.project.elements.filter { it.id !in deletedIds }
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = emptySet()
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    fun duplicateSelectedElements() {
        val selected = _uiState.value.selectedElements
        if (selected.isEmpty()) return

        selected.forEach { orig ->
            val (effW, _) = CollisionDetector.getEffectiveFootprint(orig)
            val rawDuplicated = orig.copy(
                id = "elem_${UUID.randomUUID().toString().take(8)}",
                name = str(R.string.vm_copy_suffix_fmt, orig.name),
                position = orig.position + Vector3(effW, 0f, 0f)
            )
            val duplicated = CollisionDetector.findNearestFreePosition(
                candidate = rawDuplicated,
                existingElements = _uiState.value.project.elements,
                room = _uiState.value.project.room
            )
            val cmd = AddElementCommand(
                element = duplicated,
                onAdd = { elem ->
                    val safeElem = CollisionDetector.findNearestFreePosition(
                        candidate = elem,
                        existingElements = _uiState.value.project.elements,
                        room = _uiState.value.project.room
                    )
                    val updated = _uiState.value.project.elements + safeElem
                    _uiState.update {
                        it.copy(
                            project = it.project.copy(elements = updated),
                            selectedElementIds = setOf(safeElem.id),
                            collisionResult = null
                        )
                    }
                },
                onRemove = { id ->
                    val updated = _uiState.value.project.elements.filter { it.id != id }
                    _uiState.update {
                        it.copy(
                            project = it.project.copy(elements = updated),
                            selectedElementIds = it.selectedElementIds - id
                        )
                    }
                }
            )
            commandHistory.execute(cmd)
        }
    }

    fun changeSelectedMaterial(material: MaterialFinish) = materialsController.changeSelectedMaterial(material)

    fun changeSelectedCountertop(material: MaterialFinish?) = materialsController.changeSelectedCountertop(material)

    // ==========================================
    // 5. LAYERS & VISIBILITY
    // ==========================================

    fun toggleLayerVisibility(layer: LayerType) {
        _uiState.update { state ->
            val newHidden = if (layer in state.hiddenLayers) {
                state.hiddenLayers - layer
            } else {
                state.hiddenLayers + layer
            }
            state.copy(hiddenLayers = newHidden)
        }
    }

    fun toggleLayerLock(layer: LayerType) {
        _uiState.update { state ->
            val newLocked = if (layer in state.lockedLayers) {
                state.lockedLayers - layer
            } else {
                state.lockedLayers + layer
            }
            state.copy(lockedLayers = newLocked)
        }
    }

    // ==========================================
    // 6. UI MODES & CAMERA
    // ==========================================

    // ==========================================
    // 6. UI MODES & CAMERA ENGINE
    // ==========================================


    fun setViewMode(mode: ViewMode) {
        _uiState.update { it.copy(viewMode = mode) }
    }

    fun setGizmoMode(mode: GizmoMode) {
        _uiState.update { it.copy(gizmoMode = mode) }
    }

    fun toggleSmartSnapping() {
        _uiState.update { it.copy(isSmartSnappingEnabled = !it.isSmartSnappingEnabled) }
    }

    fun toggleWallCreationMode() {
        _uiState.update {
            val next = !it.isWallCreationMode
            it.copy(
                isWallCreationMode = next,
                isFurniturePlacementMode = if (next) false else it.isFurniturePlacementMode
            )
        }
    }

    fun toggleFurniturePlacementMode() {
        _uiState.update {
            val next = !it.isFurniturePlacementMode
            it.copy(
                isFurniturePlacementMode = next,
                isWallCreationMode = if (next) false else it.isWallCreationMode
            )
        }
    }

    fun setActivePlacementType(type: KitchenElementType) {
        _uiState.update { it.copy(activePlacementType = type) }
    }

    fun setSelectedWallSide(side: WallSide) {
        _uiState.update { it.copy(selectedWallSide = side) }
    }

    fun setSnapThreshold(thresholdMm: Float) {
        _uiState.update { it.copy(snapThresholdMm = thresholdMm.coerceIn(1f, 300f)) }
    }

    fun toggleLiveDimensions() {
        _uiState.update { it.copy(showLiveDimensions = !it.showLiveDimensions) }
    }

    fun updateWallThickness(thicknessMm: Float) {
        val currentRoom = _uiState.value.project.room
        val clamped = thicknessMm.coerceIn(80f, 400f)
        if (currentRoom.wallThicknessMm == clamped) return
        val updatedWalls = currentRoom.walls.map { it.copy(thicknessMm = clamped) }
        val updatedRoom = currentRoom.copy(wallThicknessMm = clamped, walls = updatedWalls)

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = currentRoom,
            newRoom = updatedRoom,
            title = str(R.string.vm_cmd_wall_thick_title_fmt, clamped.toInt()),
            description = str(R.string.vm_cmd_wall_thick_desc_fmt, currentRoom.wallThicknessMm.toInt(), clamped.toInt()),
            onApplyRoom = { room ->
                _uiState.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun placeFurnitureAtCoordinate(
        xMm: Float,
        zMm: Float,
        explicitType: KitchenElementType? = null
    ) {
        val state = _uiState.value
        val type = explicitType ?: state.activePlacementType
        val room = state.project.room
        val defaultDims = type.defaultDimensions
        val activePreset = state.activeMaterialPreset
        val halfW = defaultDims.x * 0.5f
        val halfD = defaultDims.z * 0.5f

        val clampedX = xMm.coerceIn(halfW, (room.widthMm - halfW).coerceAtLeast(halfW))
        val clampedZ = zMm.coerceIn(halfD, (room.depthMm - halfD).coerceAtLeast(halfD))

        val tempCandidate = KitchenElement(
            id = "elem_${UUID.randomUUID().toString().take(8)}",
            name = str(type.titleRes),
            type = type,
            position = Vector3(
                x = MathUtils.roundToMillimeter(clampedX),
                y = type.defaultElevationY,
                z = MathUtils.roundToMillimeter(clampedZ)
            ),
            dimensions = defaultDims,
            material = KitchenElement.defaultMaterialForType(type),
            hasBackPanel = activePreset.hasBackPanel,
            backPanelMaterialType = activePreset.backPanelMaterialName,
            backGrooveInsetMm = activePreset.backGrooveInsetMm,
            topStretcherWidthMm = activePreset.topStretcherWidthMm,
            customBoardThicknessMm = activePreset.melamineThicknessMm,
            customAluminumProfileMm = activePreset.aluminumProfileSectionSizeMm
        )

        val autoElevResult = ElevationAndSafetyEngine.calculateAutomaticWallCabinetElevation(
            candidate = tempCandidate,
            existingElements = state.project.elements
        )
        val rawCandidate = tempCandidate.copy(
            position = autoElevResult.resolvedPosition,
            linkedBaseElementId = autoElevResult.linkedBaseElementId
        )

        var snapGuideLines: List<SnapGuideLine> = emptyList()
        val snappedElem = if (state.isSmartSnappingEnabled) {
            val snapRes = SmartSnapper.snap(
                target = rawCandidate,
                existingElements = state.project.elements,
                room = room,
                snapThresholdMm = state.snapThresholdMm,
                preventOverlap = true
            )
            snapGuideLines = snapRes.guideLines
            rawCandidate.copy(position = snapRes.position, rotationY = snapRes.rotationY)
        } else {
            rawCandidate
        }

        val elevConstraint = ElevationAndSafetyEngine.enforceWallCabinetLowerSafetyLimit(
            candidate = snappedElem,
            existingElements = state.project.elements,
            roomHeightMm = room.heightMm
        )
        val preResolvedElem = snappedElem.copy(
            position = elevConstraint.resolvedPosition,
            linkedBaseElementId = elevConstraint.linkedBaseElementId ?: snappedElem.linkedBaseElementId
        )

        // Check window safety zone (block solid upper cabinet over window; allow sink below window)
        val safetyCheck = ElevationAndSafetyEngine.evaluateWindowAndUtilitySafetyZones(
            candidate = preResolvedElem,
            room = room
        )
        if (safetyCheck.isBlockedByWindowSafetyZone) {
            _uiState.update {
                it.copy(
                    safetyConstraintBanner = safetyCheck.safetyNoticeAr
                        ?: str(R.string.vm_window_safety)
                )
            }
            return
        }

        // Strict Anti-Overlap: ensure placed cabinet never overlaps an existing cabinet
        val finalElem = CollisionDetector.findNearestFreePosition(
            candidate = preResolvedElem,
            existingElements = state.project.elements,
            room = room,
            toleranceMm = 1.0f
        )
        val wasRelocatedForOverlap = finalElem.position != preResolvedElem.position

        val placementColCheck = CollisionDetector.checkCollision(
            candidate = finalElem,
            existingElements = state.project.elements,
            room = room,
            includeErgonomicClearance = true
        )

        val previousSelection = state.selectedElementIds
        val cmd = PlaceFurniture2DCommand(
            element = finalElem,
            previousSelectedIds = previousSelection,
            onPlace = { elem ->
                val currentList = _uiState.value.project.elements.filter { it.id != elem.id }
                val safeElem = CollisionDetector.findNearestFreePosition(elem, currentList, _uiState.value.project.room)
                val updated = currentList + safeElem
                val bannerMsg = when {
                    wasRelocatedForOverlap -> str(R.string.vm_relocated_adjacent)
                    placementColCheck.hasCollision -> placementColCheck.message
                    else -> safetyCheck.safetyNoticeAr
                }
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = setOf(safeElem.id),
                        activeSnapGuideLines = snapGuideLines,
                        collisionResult = placementColCheck.takeIf { c -> c.hasCollision },
                        safetyConstraintBanner = bannerMsg
                    )
                }
            },
            onRevertPlacement = { id, prevSelection ->
                val updated = _uiState.value.project.elements.filter { it.id != id }
                val validSelection = prevSelection.intersect(updated.map { it.id }.toSet())
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = validSelection
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    /**
     * The eye the viewport is actually rendering right now (v1.12, P1-19):
     * in walk mode it is the walk position; in orbit modes it is the eye the
     * orbit formula derives from yaw/pitch/zoom/pan — NOT the stale
     * walkCameraPosition the tweens used to lerp from.
     */

    fun setCameraMode(mode: CameraMode) = cameraController.setCameraMode(mode)

    fun updateCameraOrbit(deltaYaw: Float, deltaPitch: Float, fromAutoRotate: Boolean = false) = cameraController.updateCameraOrbit(deltaYaw, deltaPitch, fromAutoRotate)

    fun updateCameraPan(deltaX: Float, deltaY: Float) = cameraController.updateCameraPan(deltaX, deltaY)

    fun resetCameraPan() = cameraController.resetCameraPan()

    /** v2.0 viewport fix — full camera reset to the default framing (see CameraController.resetCameraView). */
    fun resetCameraView() = cameraController.resetCameraView()

    /**
     * v2.0 viewport fix — restores ONE saved camera, once, sanitized.
     * Called once per project id from the project collector (see
     * cameraRestoredProjectId). The stored pose is hard-clamped and its
     * framing is checked against the real projector math
     * (CameraFraming.sanitizeCamera): a degenerate saved camera — the
     * reported zoom ~0.5 + pan at the clamp — falls back to the default
     * framing instead of stranding the kitchen small in a corner. A good
     * saved camera is kept untouched. The marker is set only after a
     * successful apply, so a failed read retries on the next emission.
     */
    private suspend fun restoreSavedCamera(projectId: String, room: RoomStructure) {
        val saved = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                repository.getSavedCameraState(projectId).firstOrNull()
            }
        } catch (e: Exception) {
            null
        } ?: return
        val mode = try { CameraMode.valueOf(saved.mode) } catch (e: Exception) { CameraMode.ORBIT }
        val clean = CameraFraming.sanitizeCamera(
            yawDeg = saved.yaw,
            pitchDeg = saved.pitch,
            zoom = saved.zoom,
            panX = saved.panX,
            panY = saved.panY,
            roomWidthMm = room.widthMm,
            roomDepthMm = room.depthMm,
            roomHeightMm = room.heightMm,
            checkFraming = mode != CameraMode.FIRST_PERSON_WALK
        )
        _uiState.update {
            it.copy(
                cameraMode = mode,
                cameraYaw = clean.yawDeg,
                cameraPitch = clean.pitchDeg,
                cameraZoom = clean.zoom,
                cameraPanX = clean.panX,
                cameraPanY = clean.panY,
                walkCameraPosition = Vector3(saved.walkPosX, saved.walkPosY, saved.walkPosZ),
                walkLookYaw = saved.walkLookYaw,
                walkLookPitch = saved.walkLookPitch
            )
        }
        cameraRestoredProjectId = projectId
    }

    /** v2.0 viewport fix — a brand-new project always opens on the default framing. */
    private fun resetCameraToDefaults() {
        _uiState.update {
            it.copy(
                cameraMode = CameraMode.ORBIT,
                cameraYaw = CameraFraming.DEFAULT_YAW_DEG,
                cameraPitch = CameraFraming.DEFAULT_PITCH_DEG,
                cameraZoom = CameraFraming.DEFAULT_ZOOM,
                cameraPanX = 0f,
                cameraPanY = 0f
            )
        }
    }

    fun updateCameraZoom(factor: Float, fromAutoRotate: Boolean = false) = cameraController.updateCameraZoom(factor, fromAutoRotate)

    // ==========================================
    // v1.5 — RADICAL movement fix. The #1 complaint in the v1.4 video:
    // every panel button jumped the camera instantly (±15° orbit, ×1.15
    // zoom) and walls popped in/out of the cutaway in one frame. Buttons
    // now tween like the presets do (320 ms, easeInOutCubic, shortest-path
    // yaw lerp); the drag gesture stays instant (continuous input must
    // never lag). Any button press also stops the turntable first.
    // ==========================================

    /**
     * v1.13 — waits for the next display vsync and returns its timestamp.
     * The tween loops below drive off real frame times instead of assuming
     * a fixed 16 ms frame, so glides stay smooth on 60/90/120 Hz screens.
     * Cancellation removes the pending callback.
     */

    /**
     * v1.13 — frame-synced pose tween: one state update per vsync, progress
     * from real frame timestamps. [applyPose] receives every interpolated
     * pose, including the final target pose at progress 1.0.
     */

    fun animateCameraDelta(deltaYaw: Float, deltaPitch: Float, zoomFactor: Float, durationMs: Long = 320L) = cameraController.animateCameraDelta(deltaYaw, deltaPitch, zoomFactor, durationMs)

    // ==========================================
    // v1.4 — Scale selected elements (was missing entirely:
    // rotate / delete / duplicate existed, enlarge / shrink did not).
    // Same undo pattern as rotateSelected: apply + commitTransformCommand.
    // ==========================================

    fun scaleSelectedElements(factor: Float) {
        val selected = _uiState.value.selectedElements
        if (selected.isEmpty()) return
        selected.forEach { elem ->
            val oldDims = elem.dimensions
            val newDims = ElementScalePolicy.scaledDimensions(oldDims, factor)
            if (newDims == oldDims) return@forEach
            applyElementTransform(elem.id, elem.position, elem.rotationY, newDims)
            commitTransformCommand(elem.id, elem.position, elem.rotationY, oldDims)
        }
    }

    /** Restore the selected elements to their type's default dimensions. */
    fun resetSelectedScale() {
        val selected = _uiState.value.selectedElements
        if (selected.isEmpty()) return
        selected.forEach { elem ->
            val defaultDims = elem.type.defaultDimensions
            if (elem.dimensions == defaultDims) return@forEach
            applyElementTransform(elem.id, elem.position, elem.rotationY, defaultDims)
            commitTransformCommand(elem.id, elem.position, elem.rotationY, elem.dimensions)
        }
    }

    // ==========================================
    // v1.4 — Turntable auto-rotate (global-apps style camera control).
    // A slow continuous orbit (~20°/s) for presenting the kitchen; any
    // manual orbit/zoom/preset cancels it so it never fights the user.
    // ==========================================

    fun toggleCameraAutoRotate() = cameraController.toggleCameraAutoRotate()

    fun stopCameraAutoRotate() = cameraController.stopCameraAutoRotate()

    // ==========================================
    // v1.4 — One-tap realistic view (daylight + ULTRA realism).
    // The live renderer already shades faces by sun direction; this preset
    // puts the sun at noon, maxes the realism settings that feed the
    // 4K exporter, and frames the room in the standard perspective.
    // ==========================================

    fun applyRealisticViewPreset() {
        cameraController.stopCameraAutoRotate()
        applyRealismSettings(
            RealismSettings(
                softShadows = true,
                softShadowRadius = 0.85f,
                ambientOcclusion = 0.85f,
                reflections = 0.90f,
                floorReflection = 0.85f,
                ledGlow = 0.90f,
                acesToneMapping = true,
                denoiser = true,
                glassRefraction = true,
                bloom = 0.80f,
                vignette = 0.30f,
                filmGrain = 0.05f,
                quality = RenderQuality.ULTRA
            )
        )
        updateLightingSimulation(
            sunAzimuthDeg = 15f,
            sunElevationDeg = 75f,
            artificialLightIntensity = 1.0f
        )
        // v1.5 — smooth glide to the standard perspective instead of an
        // instant jump (same complaint as the orbit buttons).
        cameraController.animateCameraToPreset(CameraNavigationPreset.PERSPECTIVE)
    }

    /**
     * Walkthrough movement: Forward/backward and strafe left/right.
     * Prevents penetration into walls and cabinets using sliding collision.
     */
    fun updateWalkMovement(forwardInput: Float, strafeInput: Float, deltaTimeSec: Float = 0.033f) = cameraController.updateWalkMovement(forwardInput, strafeInput, deltaTimeSec)

    /**
     * Look rotation during first-person walkthrough.
     */
    fun updateWalkLook(deltaYaw: Float, deltaPitch: Float) = cameraController.updateWalkLook(deltaYaw, deltaPitch)

    fun toggleWalkSprint() = cameraController.toggleWalkSprint()

    /**
     * Cinematic camera tweening to preset views using Cubic Ease-In-Out and shortest-path angular lerp.
     */
    fun animateCameraToPreset(preset: CameraNavigationPreset, durationMs: Long = 750L) = cameraController.animateCameraToPreset(preset, durationMs)

    fun applyCameraPreset(preset: CameraPreset) = cameraController.applyCameraPreset(preset)

    fun openDialog(dialog: ActiveDialog?) {
        // Phase C Slice 4 — the BOM is now a tab of the Materials hub:
        // regenerate it whenever the hub opens so the tab is always fresh.
        if (dialog is ActiveDialog.MaterialsHub) {
            val bom = repository.generateBillOfMaterials(
                project = _uiState.value.project,
                enabledAccessoryIds = _uiState.value.enabledAccessoryIds
            )
            _uiState.update { it.copy(activeDialog = dialog, billOfMaterials = bom) }
        } else {
            _uiState.update { it.copy(activeDialog = dialog) }
        }
    }

    fun loadTemplate(templateId: String) {
        viewModelScope.launch {
            // v1.14 — a template used to wipe the kitchen with no warning and
            // no way back (commandHistory.clear()). It is now an undoable
            // replacement, mirroring applyImportedProject (v1.12 P0-1): the
            // old room + elements become two undo commands, and the
            // confirmation dialog lives in KitchenStudioScreen.
            val oldProject = _uiState.value.project
            val oldSelection = _uiState.value.selectedElementIds
            val template = repository.getSampleTemplates().find { it.id == templateId } ?: return@launch
            val nonOverlappingElements = CollisionDetector.resolveAllSceneOverlaps(template.elements, template.room)
            val safeTemplate = template.copy(elements = nonOverlappingElements)
            repository.updateProject(safeTemplate)
            _uiState.update {
                it.copy(
                    project = safeTemplate,
                    selectedElementIds = emptySet(),
                    activeDialog = null
                )
            }
            if (oldProject.room != safeTemplate.room) {
                commandHistory.execute(
                    ModifyRoomLayoutCommand(
                        oldRoom = oldProject.room,
                        newRoom = safeTemplate.room,
                        title = str(R.string.vm_cmd_template_room_title),
                        description = str(R.string.vm_cmd_room_size_shape_fmt, safeTemplate.room.widthMm.toInt(), safeTemplate.room.depthMm.toInt(), safeTemplate.room.layoutShape.titleAr),
                        onApplyRoom = { room ->
                            _uiState.update { it.copy(project = it.project.copy(room = room)) }
                        }
                    )
                )
            }
            commandHistory.execute(
                BatchFloorPlanLayoutCommand(
                    beforeElements = oldProject.elements,
                    afterElements = safeTemplate.elements,
                    beforeSelection = oldSelection,
                    afterSelection = emptySet(),
                    title = str(R.string.vm_cmd_template_units_title_fmt, safeTemplate.elements.size),
                    description = str(R.string.vm_cmd_template_units_desc_fmt, oldProject.elements.size, safeTemplate.name),
                    category = CommandCategory.FLOORPLAN_TRANSFORM,
                    onApplyElements = { elems, sel ->
                        _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
                    }
                )
            )
        }
    }

    fun applySmartLayout(elements: List<KitchenElement>, shapeTitle: String) {
        // v1.16 — same undoable-replacement pattern as loadTemplate (v1.14):
        // the old elements become one undo command; the room never changes.
        // updateProject is suspend, so the whole body runs in viewModelScope
        // exactly like loadTemplate does.
        viewModelScope.launch {
            val oldProject = _uiState.value.project
            val oldSelection = _uiState.value.selectedElementIds
            val safeElements = CollisionDetector.resolveAllSceneOverlaps(elements, oldProject.room)
            repository.updateProject(oldProject.copy(elements = safeElements))
            _uiState.update {
                it.copy(
                    project = it.project.copy(elements = safeElements),
                    selectedElementIds = emptySet(),
                    activeDialog = null
                )
            }
            commandHistory.execute(
                BatchFloorPlanLayoutCommand(
                    beforeElements = oldProject.elements,
                    afterElements = safeElements,
                    beforeSelection = oldSelection,
                    afterSelection = emptySet(),
                    title = str(R.string.vm_cmd_smart_layout_title_fmt, shapeTitle, safeElements.size),
                    description = str(R.string.vm_cmd_smart_layout_desc_fmt, oldProject.elements.size, shapeTitle),
                    category = CommandCategory.FLOORPLAN_TRANSFORM,
                    onApplyElements = { elems, sel ->
                        _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
                    }
                )
            )
        }
    }

    fun applyCustomRoom(newRoom: RoomStructure) {
        val oldRoom = _uiState.value.project.room
        if (oldRoom == newRoom) return
        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = newRoom,
            title = str(R.string.vm_cmd_custom_room_title),
            description = str(R.string.vm_cmd_custom_room_desc_fmt, newRoom.widthMm.toInt(), newRoom.depthMm.toInt()),
            onApplyRoom = { room ->
                val updatedProject = _uiState.value.project.copy(room = room)
                _uiState.update { it.copy(project = updatedProject) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun addCustomImportedElement(element: KitchenElement) {
        val safeElement = CollisionDetector.findNearestFreePosition(
            candidate = element,
            existingElements = _uiState.value.project.elements,
            room = _uiState.value.project.room
        )
        val cmd = AddElementCommand(
            element = safeElement,
            onAdd = { elem ->
                val resolved = CollisionDetector.findNearestFreePosition(
                    candidate = elem,
                    existingElements = _uiState.value.project.elements,
                    room = _uiState.value.project.room
                )
                val updated = _uiState.value.project.elements + resolved
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = setOf(resolved.id)
                    )
                }
            },
            onRemove = { id ->
                val updated = _uiState.value.project.elements.filter { it.id != id }
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = updated),
                        selectedElementIds = it.selectedElementIds - id
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    fun getParametricCabinetsFromScene(): List<ParametricCabinet> {
        val preset = _uiState.value.activeMaterialPreset
        val candidates = _uiState.value.project.elements.filter {
            it.type.category == ElementCategory.BASE_CABINET ||
                    it.type.category == ElementCategory.TALL_UNIT ||
                    it.type.category == ElementCategory.WALL_CABINET
        }
        if (candidates.isEmpty()) {
            return listOf(
                ParametricCabinet(
                    id = "cab_def_1",
                    name = str(R.string.vm_default_cabinet_60),
                    widthMm = 600f,
                    heightMm = 850f,
                    depthMm = 600f,
                    panelThicknessMm = preset.melamineThicknessMm,
                    backPanelThicknessMm = preset.backPanelThicknessMm,
                    hasBackPanel = preset.hasBackPanel,
                    backPanelMaterialName = preset.backPanelMaterialName,
                    backGrooveInsetMm = preset.backGrooveInsetMm,
                    topStretcherWidthMm = preset.topStretcherWidthMm,
                    aluminumProfileSectionSizeMm = preset.aluminumProfileSectionSizeMm,
                    aluminumProfileThicknessMm = preset.aluminumProfileThicknessMm,
                    manualWidthDeductionMm = preset.customWidthDeductionMm,
                    aluminumWastePercentage = preset.aluminumWastePercentage
                )
            )
        }
        return candidates.map { elem ->
            // Slice 4: explicit type property, not a name check (see DxfExporter).
            val isDrawerUnit = elem.type.isDrawerUnit
            ParametricCabinet(
                id = elem.id,
                name = elem.name,
                widthMm = elem.dimensions.x,
                heightMm = elem.dimensions.y,
                depthMm = elem.dimensions.z,
                panelThicknessMm = elem.customBoardThicknessMm,
                backPanelThicknessMm = preset.backPanelThicknessMm,
                numberOfShelves = if (isDrawerUnit) 0 else 1,
                numberOfDrawers = if (isDrawerUnit) 3 else 0,
                doorStyle = DoorStyle.SLAB_MODERN,
                handleStyle = HandleStyle.BAR_PULL,
                hasBackPanel = elem.hasBackPanel,
                backPanelMaterialName = elem.backPanelMaterialType,
                backGrooveInsetMm = elem.backGrooveInsetMm,
                topStretcherWidthMm = elem.topStretcherWidthMm,
                aluminumProfileSectionSizeMm = elem.customAluminumProfileMm,
                aluminumProfileThicknessMm = preset.aluminumProfileThicknessMm,
                manualWidthDeductionMm = preset.customWidthDeductionMm,
                aluminumWastePercentage = preset.aluminumWastePercentage
            )
        }
    }

    fun applyParametricCabinet(cabinet: ParametricCabinet) {
        val elem = _uiState.value.project.elements.find { it.id == cabinet.id }
        if (elem != null) {
            val oldPos = elem.position
            val oldRot = elem.rotationY
            val oldDims = elem.dimensions
            val newDims = Vector3(cabinet.widthMm, cabinet.heightMm, cabinet.depthMm)

            // Update backing & material properties immediately (including 3D hollowing when hasBackPanel == false)
            val updatedElements = _uiState.value.project.elements.map {
                if (it.id == elem.id) {
                    it.copy(
                        hasBackPanel = cabinet.hasBackPanel,
                        backPanelMaterialType = cabinet.backPanelMaterialName,
                        backGrooveInsetMm = cabinet.backGrooveInsetMm,
                        topStretcherWidthMm = cabinet.topStretcherWidthMm,
                        customBoardThicknessMm = cabinet.panelThicknessMm,
                        customAluminumProfileMm = cabinet.aluminumProfileSectionSizeMm
                    )
                } else it
            }
            _uiState.update { it.copy(project = it.project.copy(elements = updatedElements)) }

            applyElementTransform(elem.id, oldPos, oldRot, newDims)
            commitTransformCommand(elem.id, oldPos, oldRot, oldDims)
        } else {
            val newElem = KitchenElement(
                id = "param_${UUID.randomUUID().toString().take(8)}",
                name = cabinet.name,
                type = if (cabinet.numberOfDrawers > 0) KitchenElementType.BASE_3_DRAWERS else KitchenElementType.BASE_SINGLE_DOOR,
                position = Vector3(2000f, 0f, 1500f),
                dimensions = Vector3(cabinet.widthMm, cabinet.heightMm, cabinet.depthMm),
                hasBackPanel = cabinet.hasBackPanel,
                backPanelMaterialType = cabinet.backPanelMaterialName,
                backGrooveInsetMm = cabinet.backGrooveInsetMm,
                topStretcherWidthMm = cabinet.topStretcherWidthMm,
                customBoardThicknessMm = cabinet.panelThicknessMm,
                customAluminumProfileMm = cabinet.aluminumProfileSectionSizeMm
            )
            addCustomImportedElement(newElem)
        }
    }

    // Section 1: Collapsible Sidebar & Floating Panels Toggles (لعدم تغطية التصميم)
    fun toggleCollapsibleSidebar() {
        _uiState.update { it.copy(isCollapsibleSidebarOpen = !it.isCollapsibleSidebarOpen) }
    }

    fun toggleControlPanelsCollapsed() {
        _uiState.update { it.copy(isControlPanelsCollapsed = !it.isControlPanelsCollapsed) }
    }

    fun toggleCleanCanvasMode() {
        _uiState.update {
            val nextClean = !it.isCleanCanvasMode
            it.copy(
                isCleanCanvasMode = nextClean,
                isCollapsibleSidebarOpen = if (nextClean) false else it.isCollapsibleSidebarOpen,
                isControlPanelsCollapsed = if (nextClean) true else it.isControlPanelsCollapsed
            )
        }
    }

    fun toggleTransformBarExpanded() {
        _uiState.update { it.copy(isTransformBarExpanded = !it.isTransformBarExpanded) }
    }

    fun addCustomCameraMaterial(finish: MaterialFinish) = materialsController.addCustomCameraMaterial(finish)

    fun cycleSelectedElementMaterial() = materialsController.cycleSelectedElementMaterial()

    /**
     * Applies both the 3D RoomStructure and any sketched 3D cabinets generated by the Sketch-to-3D engine.
     */
    fun applySketchScene(newRoom: RoomStructure, sketchedElements: List<KitchenElement>) {
        val currentProject = _uiState.value.project
        val rawUpdatedElements = if (sketchedElements.isNotEmpty()) {
            val nonSketched = currentProject.elements.filterNot { it.id.startsWith("sketch_") }
            nonSketched + sketchedElements
        } else {
            currentProject.elements
        }
        val updatedElements = CollisionDetector.resolveAllSceneOverlaps(rawUpdatedElements, newRoom)
        val updatedProject = currentProject.copy(
            room = newRoom,
            elements = updatedElements
        )
        val updatedReport = ErgonomicValidationEngine.validateProject(
            updatedProject, _uiState.value.kitchenRegion,
            resolve = { res, args -> str(res, *args) }
        )
        _uiState.update {
            it.copy(
                project = updatedProject,
                validationReport = updatedReport,
                selectedElementIds = sketchedElements.lastOrNull()?.let { el -> setOf(el.id) } ?: it.selectedElementIds
            )
        }
    }

    fun clearSafetyConstraintBanner() {
        _uiState.update { it.copy(safetyConstraintBanner = null) }
    }

    // Section 4: Interactive Cabinet Backing System (نعم يوجد ظهر / لا يوجد ظهر + تفريغ الـ 3D فوراً)
    fun toggleSelectedCabinetBackPanel(
        hasBackPanel: Boolean,
        backPanelMaterialType: String? = null,
        backGrooveInsetMm: Float? = null
    ) = materialsController.toggleSelectedCabinetBackPanel(hasBackPanel, backPanelMaterialType, backGrooveInsetMm)

    // Section 4: Manual Override UI & Custom Presets
    fun applyManualMaterialOverride(preset: CustomMaterialOverridePreset, applyToAllCabinets: Boolean = true) = materialsController.applyManualMaterialOverride(preset, applyToAllCabinets)

    fun saveCustomMaterialPreset(preset: CustomMaterialOverridePreset) = materialsController.saveCustomMaterialPreset(preset)

    // Section 6: Workshop Branding (Logo & Name for 2D Blueprint Export)
    fun updateWorkshopBranding(name: String, logoBitmap: android.graphics.Bitmap? = _uiState.value.workshopLogoBitmap) = settingsController.updateWorkshopBranding(name, logoBitmap)

    // Section 7: 1D Aluminum Bar Stock Nesting Optimizer State & Calculation
    fun updateStandardAluminumBarLength(lengthMm: Float) = settingsController.updateStandardAluminumBarLength(lengthMm)

    fun updateCustomAluminumCutInputs(cuts: List<CabinetryAluminumCutInput>) = settingsController.updateCustomAluminumCutInputs(cuts)

    fun calculateAluminumNestingCutList(
        config: AluminumNestingConfig = AluminumNestingConfig(
            primaryBarLengthMm = _uiState.value.standardAluminumBarLengthMm,
            availableStandardBarLengthsMm = _uiState.value.availableAluminumBarLengthsMm
        ),
        includeSceneCabinets: Boolean = true
    ): AluminumNestingResult {
        val sceneCuts = if (includeSceneCabinets) {
            AluminumBarNestingOptimizer.extractCabinetryCutInputs(getParametricCabinetsFromScene())
        } else {
            emptyList()
        }
        val allCuts = sceneCuts + _uiState.value.customAluminumCutInputs
        return AluminumBarNestingOptimizer.optimizeCutList(
            cutInputs = allCuts,
            config = config
        )
    }

    fun undo() {
        commandHistory.undo()
    }

    fun redo() {
        commandHistory.redo()
    }

    fun undoSteps(steps: Int) {
        commandHistory.undoSteps(steps)
    }

    fun redoSteps(steps: Int) {
        commandHistory.redoSteps(steps)
    }

    fun getBillOfMaterials(): BillOfMaterials {
        return repository.generateBillOfMaterials(
            project = _uiState.value.project,
            enabledAccessoryIds = _uiState.value.enabledAccessoryIds
        )
    }

    /**
     * Serializes the current 2D floor plan state and CNC cabinet cut lists (including active room topology,
     * openings, visible cabinets/appliances, MEP utility points, ergonomic work triangle, 2D nested melamine sheets,
     * router back grooves, 35mm hinge holes, and 1D aluminum profile bars) into a standard CAD/CNC ASCII DXF string.
     */
    fun serializeFloorPlanToDxf(
        options: com.example.core.export.DxfExporter.DxfExportOptions = com.example.core.export.DxfExporter.DxfExportOptions()
    ): String {
        val currentState = _uiState.value
        return com.example.core.export.DxfExporter.serializeFloorPlanWithMetadata(
            project = currentState.project,
            options = options,
            hiddenLayers = currentState.hiddenLayers,
            validationReport = currentState.validationReport,
            workshopName = currentState.workshopName,
            explicitCabinets = getParametricCabinetsFromScene(),
            materialPreset = currentState.activeMaterialPreset
        ).dxfContent
    }

    /**
     * Dedicated function to export BOTH the 2D room floorplan AND the cabinet CNC cut lists into DXF format
     * for professional CNC manufacturing software (AutoCAD, AlphaCAM, VCarve, Aspire, WoodWOP).
     */
    fun exportFloorPlanAndCutListsToDxf(
        options: com.example.core.export.DxfExporter.DxfExportOptions = com.example.core.export.DxfExporter.DxfExportOptions(
            includeCabinetCutList = true,
            includeCncNestedSheets = true,
            includeAluminumBarCutList = true,
            includeRouterGroovesAndDrilling = true,
            standardAluminumBarLengthMm = _uiState.value.standardAluminumBarLengthMm
        )
    ): String {
        val currentState = _uiState.value
        return com.example.core.export.DxfExporter.exportFloorPlanAndCutListsToDxf(
            project = currentState.project,
            cabinets = getParametricCabinetsFromScene(),
            materialPreset = currentState.activeMaterialPreset,
            options = options,
            hiddenLayers = currentState.hiddenLayers,
            validationReport = currentState.validationReport,
            workshopName = currentState.workshopName
        )
    }

    /**
     * Serializes the current 2D floor plan state and CNC cabinet cut lists into DXF and returns full CAD metadata
     * (entity counts per layer, bounding extents, and exported element/CNC totals).
     */
    fun serializeFloorPlanWithMetadata(
        options: com.example.core.export.DxfExporter.DxfExportOptions = com.example.core.export.DxfExporter.DxfExportOptions()
    ): com.example.core.export.DxfExporter.DxfSerializationResult {
        val currentState = _uiState.value
        return com.example.core.export.DxfExporter.serializeFloorPlanWithMetadata(
            project = currentState.project,
            options = options,
            hiddenLayers = currentState.hiddenLayers,
            validationReport = currentState.validationReport,
            workshopName = currentState.workshopName,
            explicitCabinets = getParametricCabinetsFromScene(),
            materialPreset = currentState.activeMaterialPreset
        )
    }

    /**
     * Exports the current 2D floor plan and CNC cabinet cut lists to a `.dxf` file on disk and returns the serialization metadata.
     */
    fun exportFloorPlanToDxfFile(
        outputFile: java.io.File,
        options: com.example.core.export.DxfExporter.DxfExportOptions = com.example.core.export.DxfExporter.DxfExportOptions()
    ): com.example.core.export.DxfExporter.DxfSerializationResult {
        val currentState = _uiState.value
        return com.example.core.export.DxfExporter.exportToFile(
            file = outputFile,
            project = currentState.project,
            options = options,
            hiddenLayers = currentState.hiddenLayers,
            validationReport = currentState.validationReport,
            workshopName = currentState.workshopName,
            explicitCabinets = getParametricCabinetsFromScene(),
            materialPreset = currentState.activeMaterialPreset
        )
    }

    /**
     * Serializes the current project, scene elements, catalog definitions, and CAM cut-lists/nesting into JSON format.
     */
    fun serializeProjectAndElementsToJson(
        options: com.example.core.export.JsonProjectExporter.JsonExportOptions = com.example.core.export.JsonProjectExporter.JsonExportOptions(
            standardAluminumBarLengthMm = _uiState.value.standardAluminumBarLengthMm
        )
    ): com.example.core.export.JsonProjectExporter.JsonSerializationResult {
        val currentState = _uiState.value
        val bom = repository.generateBillOfMaterials(currentState.project, currentState.enabledAccessoryIds)
        return com.example.core.export.JsonProjectExporter.serializeToJsonWithMetadata(
            project = currentState.project,
            options = options,
            cabinets = getParametricCabinetsFromScene(),
            bom = bom,
            materialPreset = currentState.activeMaterialPreset,
            workshopName = currentState.workshopName
        )
    }

    /**
     * Exports the current project, scene elements, and CAM cut-lists/nesting to a `.json` file on disk.
     */
    fun exportProjectAndElementsToJsonFile(
        outputFile: java.io.File,
        options: com.example.core.export.JsonProjectExporter.JsonExportOptions = com.example.core.export.JsonProjectExporter.JsonExportOptions(
            standardAluminumBarLengthMm = _uiState.value.standardAluminumBarLengthMm
        )
    ): com.example.core.export.JsonProjectExporter.JsonSerializationResult {
        val currentState = _uiState.value
        val bom = repository.generateBillOfMaterials(currentState.project, currentState.enabledAccessoryIds)
        return com.example.core.export.JsonProjectExporter.exportToFile(
            file = outputFile,
            project = currentState.project,
            options = options,
            cabinets = getParametricCabinetsFromScene(),
            bom = bom,
            materialPreset = currentState.activeMaterialPreset,
            workshopName = currentState.workshopName
        )
    }

    /**
     * Parses a JSON string (either full project JSON or elements list JSON) and applies it to the current scene
     * while resolving any cabinet overlap collisions.
     */
    fun importProjectOrElementsFromJson(jsonString: String): KitchenProject {
        val parsed = com.example.core.export.JsonProjectExporter.importProjectOrElementsFromJson(
            jsonString = jsonString,
            fallbackProject = _uiState.value.project
        )
        val nonOverlappingElements = CollisionDetector.resolveAllSceneOverlaps(parsed.elements, parsed.room)
        val safeProject = parsed.copy(elements = nonOverlappingElements)
        applyImportedProject(safeProject)
        return safeProject
    }

    fun applyImportedProject(importedProject: KitchenProject) {
        viewModelScope.launch {
            val nonOverlappingElements = CollisionDetector.resolveAllSceneOverlaps(importedProject.elements, importedProject.room)
            val safeProject = importedProject.copy(elements = nonOverlappingElements)
            // v1.12 (P0-1) — an import used to clear the whole undo history,
            // so Undo could never bring back the kitchen it replaced. The
            // replaced project is now two undoable commands (room + elements).
            val oldProject = _uiState.value.project
            val oldSelection = _uiState.value.selectedElementIds
            repository.updateProject(safeProject)
            val report = ErgonomicValidationEngine.validateProject(
                safeProject, _uiState.value.kitchenRegion,
                resolve = { res, args -> str(res, *args) }
            )
            _uiState.update {
                it.copy(
                    project = safeProject,
                    selectedElementIds = emptySet(),
                    validationReport = report
                )
            }
            if (oldProject.room != safeProject.room) {
                commandHistory.execute(
                    ModifyRoomLayoutCommand(
                        oldRoom = oldProject.room,
                        newRoom = safeProject.room,
                        title = str(R.string.vm_cmd_import_room_title),
                        description = str(R.string.vm_cmd_room_size_shape_fmt, safeProject.room.widthMm.toInt(), safeProject.room.depthMm.toInt(), safeProject.room.layoutShape.titleAr),
                        onApplyRoom = { room ->
                            _uiState.update { it.copy(project = it.project.copy(room = room)) }
                        }
                    )
                )
            }
            commandHistory.execute(
                BatchFloorPlanLayoutCommand(
                    beforeElements = oldProject.elements,
                    afterElements = safeProject.elements,
                    beforeSelection = oldSelection,
                    afterSelection = emptySet(),
                    title = str(R.string.vm_cmd_import_units_title_fmt, safeProject.elements.size),
                    description = str(R.string.vm_cmd_import_units_desc_fmt, oldProject.elements.size, safeProject.elements.size),
                    category = CommandCategory.FLOORPLAN_TRANSFORM,
                    onApplyElements = { elems, sel ->
                        _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
                    }
                )
            )
        }
    }

    fun toggleErgonomicOverlay(enabled: Boolean = !_uiState.value.showErgonomicOverlay) {
        _uiState.update { it.copy(showErgonomicOverlay = enabled) }
    }

    fun focusErgonomicIssue(issue: ErgonomicIssue) {
        val targetIds = issue.affectedElementIds.toSet()
        _uiState.update {
            it.copy(
                selectedElementIds = targetIds,
                isMultiSelectMode = targetIds.size > 1,
                activeDialog = null
            )
        }
    }

    /**
     * Automatically resolves an [ErgonomicIssue] by repositioning the affected cabinet/appliance
     * to satisfy NKBA ergonomic standards (e.g., Sink-to-Stove distance or Door Swing Clearance).
     */
    fun autoFixErgonomicIssue(issue: ErgonomicIssue) {
        val currentProject = _uiState.value.project
        val room = currentProject.room
        val elements = currentProject.elements.toMutableList()

        when (issue.code) {
            ErgonomicRuleCode.DOOR_SWING_ARC_COLLISION,
            ErgonomicRuleCode.DRAWER_PULL_OUT_BLOCKED -> {
                // v1.15 — no safe automatic fix: only the user knows which
                // side the door is hinged on, or where the blocking unit
                // should go. The issue stays actionable by moving a unit
                // by hand; the overlap guarantee below still runs.
            }

            ErgonomicRuleCode.SINK_TOO_FAR_FROM_STOVE,
            ErgonomicRuleCode.SINK_TOO_CLOSE_TO_STOVE -> {
                if (issue.affectedElementIds.size >= 2) {
                    val sinkId = issue.affectedElementIds[0]
                    val stoveId = issue.affectedElementIds[1]
                    val sink = elements.find { it.id == sinkId }
                    val stoveIdx = elements.indexOfFirst { it.id == stoveId }
                    if (sink != null && stoveIdx >= 0) {
                        val stove = elements[stoveIdx]
                        val dir = (stove.position - sink.position)
                        val horizLen = kotlin.math.hypot(dir.x, dir.z).coerceAtLeast(1f)
                        val targetDistMm = 1650f // Optimal 165cm center-to-center
                        val ux = if (horizLen > 10f) dir.x / horizLen else 1f
                        val uz = if (horizLen > 10f) dir.z / horizLen else 0f
                        val halfW = stove.dimensions.x * 0.5f
                        val halfD = stove.dimensions.z * 0.5f
                        val newX = (sink.position.x + ux * targetDistMm)
                            .coerceIn(halfW, room.widthMm - halfW)
                        val newZ = (sink.position.z + uz * targetDistMm)
                            .coerceIn(halfD, room.depthMm - halfD)
                        elements[stoveIdx] = stove.copy(
                            position = Vector3(newX, stove.position.y, newZ)
                        )
                    }
                }
            }

            ErgonomicRuleCode.INSUFFICIENT_DOOR_CLEARANCE,
            ErgonomicRuleCode.CORNER_DOOR_INTERFERENCE -> {
                val elemId = issue.affectedElementIds.firstOrNull()
                val idx = elements.indexOfFirst { it.id == elemId }
                if (idx >= 0) {
                    val elem = elements[idx]
                    val obb = elem.getOBB()
                    // Phase D Slice 4 — the auto-fix must clear the ACTIVE
                    // region's walkway minimum, not the legacy 850 mm.
                    val requiredMm = _uiState.value.kitchenRegion.minWalkwayMm
                    val deficitMm = (requiredMm - issue.measuredValueMm).coerceAtLeast(250f)
                    // Shift element backward opposite its front normal if room allows, or toward room center
                    val retreat = elem.position - (obb.axisZ * deficitMm)
                    val halfW = obb.toAABB().extents.x * 0.5f
                    val halfD = obb.toAABB().extents.z * 0.5f
                    val clampedX = retreat.x.coerceIn(halfW, room.widthMm - halfW)
                    val clampedZ = retreat.z.coerceIn(halfD, room.depthMm - halfD)
                    elements[idx] = elem.copy(
                        position = Vector3(clampedX, elem.position.y, clampedZ)
                    )
                }
            }

            ErgonomicRuleCode.DISHWASHER_FAR_FROM_SINK -> {
                if (issue.affectedElementIds.size >= 2) {
                    val dwId = issue.affectedElementIds[0]
                    val sinkId = issue.affectedElementIds[1]
                    val dwIdx = elements.indexOfFirst { it.id == dwId }
                    val sink = elements.find { it.id == sinkId }
                    if (dwIdx >= 0 && sink != null) {
                        val dw = elements[dwIdx]
                        val offset = (sink.dimensions.x + dw.dimensions.x) * 0.5f + 20f
                        val halfW = dw.dimensions.x * 0.5f
                        val newX = (sink.position.x + offset).coerceIn(halfW, room.widthMm - halfW)
                        elements[dwIdx] = dw.copy(
                            position = Vector3(newX, dw.position.y, sink.position.z),
                            rotationY = sink.rotationY
                        )
                    }
                }
            }

            ErgonomicRuleCode.HOOD_CLEARANCE_HEIGHT -> {
                val hoodId = issue.affectedElementIds.firstOrNull()
                val idx = elements.indexOfFirst { it.id == hoodId }
                if (idx >= 0) {
                    val hood = elements[idx]
                    elements[idx] = hood.copy(
                        position = Vector3(hood.position.x, 1600f, hood.position.z)
                    )
                }
            }

            ErgonomicRuleCode.ELEMENT_OVERLAP_COLLISION,
            ErgonomicRuleCode.WORK_TRIANGLE_PERIMETER,
            ErgonomicRuleCode.WORK_TRIANGLE_OBSTRUCTED -> {
                val resolvedAll = CollisionDetector.resolveAllSceneOverlaps(elements, room)
                elements.clear()
                elements.addAll(resolvedAll)
            }
        }

        // Guarantee no auto-fix action leaves any cabinet overlapping
        val nonOverlappingAfter = CollisionDetector.resolveAllSceneOverlaps(elements, room)
        val beforeElements = currentProject.elements
        val afterElements = nonOverlappingAfter.toList()
        if (beforeElements == afterElements) return

        val beforeSelection = _uiState.value.selectedElementIds
        val afterSelection = issue.affectedElementIds.toSet()

        val cmd = BatchFloorPlanLayoutCommand(
            beforeElements = beforeElements,
            afterElements = afterElements,
            beforeSelection = beforeSelection,
            afterSelection = afterSelection,
            title = str(R.string.vm_cmd_auto_fix_title_fmt, issue.code.name),
            description = issue.titleAr,
            category = CommandCategory.LAYOUT_MODIFICATION,
            onApplyElements = { elems, sel ->
                val updatedProject = _uiState.value.project.copy(elements = elems)
                val updatedReport = ErgonomicValidationEngine.validateProject(
                    updatedProject, _uiState.value.kitchenRegion,
                    resolve = { res, args -> str(res, *args) }
                )
                _uiState.update {
                    it.copy(
                        project = updatedProject,
                        validationReport = updatedReport,
                        selectedElementIds = sel
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    // ==========================================
    // AUTO-SAVE CONFIGURATION & RECOVERY
    // ==========================================

    fun setAutoSaveEnabled(enabled: Boolean) = settingsController.setAutoSaveEnabled(enabled)

    fun setAutoSaveIntervalSeconds(seconds: Int) = settingsController.setAutoSaveIntervalSeconds(seconds)

    fun triggerImmediateAutoSave() {
        viewModelScope.launch {
            autoSaveManager.saveNow(
                project = _uiState.value.project,
                cameraState = stateHolder.currentCameraState(),
                trigger = AutoSaveTrigger.MANUAL,
                createCheckpoint = true
            )
        }
    }

    fun triggerLifecycleAutoSave() {
        viewModelScope.launch {
            autoSaveManager.saveNow(
                project = _uiState.value.project,
                cameraState = stateHolder.currentCameraState(),
                trigger = AutoSaveTrigger.LIFECYCLE,
                createCheckpoint = true
            )
        }
    }

    fun restoreFromAutoSaveSnapshot(snapshot: AutoSaveSnapshotEntity) {
        viewModelScope.launch {
            val (restoredProject, restoredCam) = ProjectAutoSaveManager.deserializeSnapshot(snapshot)
            repository.updateProject(restoredProject)
            commandHistory.clear()
            val report = ErgonomicValidationEngine.validateProject(
                restoredProject, _uiState.value.kitchenRegion,
                resolve = { res, args -> str(res, *args) }
            )

            // v2.0 viewport fix — a snapshot can carry the same degenerate
            // camera as the stored row (zoom ~0.5 + pan at the clamp);
            // sanitize it before applying, same as the startup restore.
            val currentMode = _uiState.value.cameraMode
            val restoredMode = restoredCam?.let {
                try { CameraMode.valueOf(it.mode) } catch (e: Exception) { currentMode }
            } ?: currentMode
            val cleanCam = restoredCam?.let {
                CameraFraming.sanitizeCamera(
                    yawDeg = it.yaw,
                    pitchDeg = it.pitch,
                    zoom = it.zoom,
                    panX = it.panX,
                    panY = it.panY,
                    roomWidthMm = restoredProject.room.widthMm,
                    roomDepthMm = restoredProject.room.depthMm,
                    roomHeightMm = restoredProject.room.heightMm,
                    checkFraming = restoredMode != CameraMode.FIRST_PERSON_WALK
                )
            }

            _uiState.update { current ->
                current.copy(
                    project = restoredProject,
                    validationReport = report,
                    selectedElementIds = emptySet(),
                    cameraMode = restoredMode,
                    cameraYaw = cleanCam?.yawDeg ?: current.cameraYaw,
                    cameraPitch = cleanCam?.pitchDeg ?: current.cameraPitch,
                    cameraZoom = cleanCam?.zoom ?: current.cameraZoom,
                    cameraPanX = cleanCam?.panX ?: current.cameraPanX,
                    cameraPanY = cleanCam?.panY ?: current.cameraPanY,
                    walkCameraPosition = restoredCam?.let {
                        Vector3(it.walkPosX, it.walkPosY, it.walkPosZ)
                    } ?: current.walkCameraPosition,
                    walkLookYaw = restoredCam?.walkLookYaw ?: current.walkLookYaw,
                    walkLookPitch = restoredCam?.walkLookPitch ?: current.walkLookPitch,
                    activeDialog = null
                )
            }
        }
    }

    // ==========================================
    // OFFLINE ROOM PROJECT STORAGE & JSON BACKUP
    // ==========================================

    fun openProjectsManager() {
        // Phase C Slice 4 — projects live in the Projects hub (projects tab).
        _uiState.update { it.copy(activeDialog = ActiveDialog.ProjectsHub(ProjectsHubTab.PROJECTS)) }
    }

    fun saveCurrentProjectAs(name: String) {
        viewModelScope.launch {
            val saved = repository.saveProjectAs(name, _uiState.value.project)
            // v1.12 (P1-7) — saving a copy must NOT wipe the undo history:
            // the copy keeps the same element IDs, so the existing commands
            // still apply. Clearing is only correct for load/new/restore.
            _uiState.update { it.copy(project = saved) }
        }
    }

    fun loadSavedProject(projectId: String) {
        viewModelScope.launch {
            repository.loadProjectById(projectId)
            commandHistory.clear()
            _uiState.update { it.copy(selectedElementIds = emptySet(), activeDialog = null) }
        }
    }

    fun createNewBlankProject(name: String? = null) {
        viewModelScope.launch {
            val projectName = name?.takeIf { it.isNotBlank() } ?: str(R.string.vm_default_project_name)
            // Phase D Slice 4 — a new blank project adopts the active
            // region's countertop height (room size/walls/finishes kept).
            val created = repository.createNewProject(
                projectName,
                _uiState.value.kitchenRegion.applyToRoom(_uiState.value.project.room)
            )
            commandHistory.clear()
            _uiState.update { it.copy(project = created, selectedElementIds = emptySet(), activeDialog = null) }
            // v2.0 viewport fix — a new project opens on the default
            // framing, never on the previous project's camera.
            resetCameraToDefaults()
        }
    }

    fun deleteSavedProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProjectById(projectId)
        }
    }

    suspend fun getProjectJsonString(projectId: String? = null): String {
        val targetProject = if (projectId == null || projectId == _uiState.value.project.id) {
            _uiState.value.project
        } else {
            repository.getProjectById(projectId) ?: _uiState.value.project
        }
        val bom = repository.generateBillOfMaterials(targetProject)
        return com.example.core.export.JsonProjectExporter.serializeToJsonWithMetadata(
            project = targetProject,
            options = com.example.core.export.JsonProjectExporter.JsonExportOptions(
                exportMode = com.example.core.export.JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM,
                standardAluminumBarLengthMm = _uiState.value.standardAluminumBarLengthMm
            ),
            cabinets = getParametricCabinetsFromScene(),
            bom = bom,
            materialPreset = _uiState.value.activeMaterialPreset,
            workshopName = _uiState.value.workshopName
        ).jsonContent
    }

    fun exportAndShareProjectJson(
        context: android.content.Context,
        projectId: String? = null,
        // v1.12 (P1-8) — the old catch only printed the stack trace, so a
        // failed export looked like a successful one ("جاري تصدير…" and then
        // nothing). Callers now get the failure in Arabic to show the user.
        onFailure: ((String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            try {
                val targetProject = if (projectId == null || projectId == _uiState.value.project.id) {
                    _uiState.value.project
                } else {
                    repository.getProjectById(projectId) ?: _uiState.value.project
                }
                val cleanName = targetProject.name.replace(Regex("[^a-zA-Z0-9_\\-\\u0600-\\u06FF]"), "_")
                val fileName = "KitchenProject_${cleanName}_${System.currentTimeMillis()}.json"
                val exportDir = java.io.File(context.cacheDir, "project_exports").apply { mkdirs() }
                val file = java.io.File(exportDir, fileName)

                val bom = repository.generateBillOfMaterials(targetProject)
                com.example.core.export.JsonProjectExporter.exportToFile(
                    file = file,
                    project = targetProject,
                    options = com.example.core.export.JsonProjectExporter.JsonExportOptions(
                        exportMode = com.example.core.export.JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM,
                        standardAluminumBarLengthMm = _uiState.value.standardAluminumBarLengthMm
                    ),
                    cabinets = getParametricCabinetsFromScene(),
                    bom = bom,
                    materialPreset = _uiState.value.activeMaterialPreset,
                    workshopName = _uiState.value.workshopName
                )

                if (file.exists()) {
                    com.example.core.export.ShareExportHelper.shareFile(
                        context = context,
                        file = file,
                        mimeType = com.example.core.export.ShareExportHelper.MIME_JSON,
                        dialogTitle = str(R.string.vm_share_json_title)
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
                onFailure?.invoke(str(R.string.vm_export_json_failed))
            }
        }
    }

    // ==========================================
    // 10. AUTOMATIC CABINET FILLER & SPACER TOOL (1MM PRECISION)
    // ==========================================

    fun applyAutomaticWallFillers(config: AutomaticFillerEngine.FillerRequestConfig): AutomaticFillerEngine.FillerLayoutResult {
        val currentState = _uiState.value
        val beforeElements = currentState.project.elements
        val beforeSelection = currentState.selectedElementIds

        // Optionally update the room wall dimension first if the user requested syncing room length
        if (config.alsoUpdateRoomWallLength) {
            val room = currentState.project.room
            val newWidth = if (config.wallSide == WallSide.NORTH || config.wallSide == WallSide.SOUTH) {
                config.userWallLengthMm.coerceIn(1000f, 15000f)
            } else room.widthMm
            val newDepth = if (config.wallSide == WallSide.WEST || config.wallSide == WallSide.EAST) {
                config.userWallLengthMm.coerceIn(1000f, 15000f)
            } else room.depthMm
            if (newWidth != room.widthMm || newDepth != room.depthMm) {
                updateRoomDimensions(newWidth, newDepth, room.heightMm)
            }
        }

        val activeRoom = _uiState.value.project.room
        val result = AutomaticFillerEngine.computeFillerLayout(
            elements = beforeElements,
            room = activeRoom,
            config = config
        )

        val afterElements = result.updatedElements
        val afterSelection = if (result.addedFillers.isNotEmpty()) {
            result.addedFillers.map { it.id }.toSet()
        } else {
            beforeSelection
        }

        if (beforeElements != afterElements) {
            val cmd = BatchFloorPlanLayoutCommand(
                beforeElements = beforeElements,
                afterElements = afterElements,
                beforeSelection = beforeSelection,
                afterSelection = afterSelection,
                title = str(R.string.vm_filler_auto_title_fmt, config.wallSide.title),
                description = result.summaryAr,
                category = CommandCategory.LAYOUT_MODIFICATION,
                onApplyElements = { elems, sel ->
                    _uiState.update {
                        it.copy(
                            project = it.project.copy(elements = elems),
                            selectedElementIds = sel,
                            safetyConstraintBanner = result.summaryAr
                        )
                    }
                }
            )
            commandHistory.execute(cmd)
        } else {
            _uiState.update { it.copy(safetyConstraintBanner = result.summaryAr) }
        }

        return result
    }

    fun removeWallFillers(wallSide: WallSide) {
        val currentState = _uiState.value
        val room = currentState.project.room
        val beforeElements = currentState.project.elements
        val afterElements = beforeElements.filterNot { elem ->
            AutomaticFillerEngine.isFillerElement(elem) &&
                AutomaticFillerEngine.isElementOnWall(elem, wallSide, room)
        }
        val removedCount = beforeElements.size - afterElements.size
        if (removedCount <= 0) {
            _uiState.update {
                it.copy(safetyConstraintBanner = str(R.string.vm_filler_none_banner_fmt, wallSide.title))
            }
            return
        }

        val beforeSelection = currentState.selectedElementIds
        val validSelection = beforeSelection.intersect(afterElements.map { it.id }.toSet())

        val cmd = BatchFloorPlanLayoutCommand(
            beforeElements = beforeElements,
            afterElements = afterElements,
            beforeSelection = beforeSelection,
            afterSelection = validSelection,
            title = str(R.string.vm_filler_remove_title_fmt, wallSide.title),
            description = str(R.string.vm_filler_remove_desc_fmt, removedCount, wallSide.title),
            category = CommandCategory.ELEMENT_DELETION,
            onApplyElements = { elems, sel ->
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = elems),
                        selectedElementIds = sel,
                        safetyConstraintBanner = str(R.string.vm_filler_remove_desc_fmt, removedCount, wallSide.title)
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    // ==========================================
    // 11. METRIC / IMPERIAL UNIT SYSTEM SWITCHER
    // ==========================================

    fun toggleUnitSystem() = settingsController.toggleUnitSystem()

    // ==========================================
    // 12. SMART INTERNAL ACCESSORIES LIBRARY (AUTO-BOM LINK)
    // ==========================================

    fun toggleAccessoryEnabled(accessoryId: String) {
        _uiState.update { current ->
            val nextSet = if (accessoryId in current.enabledAccessoryIds) {
                current.enabledAccessoryIds - accessoryId
            } else {
                current.enabledAccessoryIds + accessoryId
            }
            val updatedBom = repository.generateBillOfMaterials(current.project, nextSet)
            current.copy(
                enabledAccessoryIds = nextSet,
                billOfMaterials = updatedBom
            )
        }
    }

    fun enableAllCompatibleAccessories() {
        _uiState.update { current ->
            val allIds = InternalAccessoryType.DEFAULT_ENABLED_IDS
            val updatedBom = repository.generateBillOfMaterials(current.project, allIds)
            current.copy(
                enabledAccessoryIds = allIds,
                billOfMaterials = updatedBom
            )
        }
    }

    // ==========================================
    // 13. AI KITCHEN DESIGNER (DIRECT REST APIS, v1.7 Gemini + v1.8 Groq)
    //    No Firebase: each provider uses the user's own free key,
    //    stored encrypted on-device via AiApiKeyStore.
    // ==========================================

    fun setAiProvider(provider: AiProvider) {
        _uiState.update { it.copy(aiProvider = provider, aiDesignState = AiDesignUiState.Idle) }
    }

    fun saveAiApiKey(provider: AiProvider, apiKey: String) {
        val saved = AiApiKeyStore.saveApiKey(getApplication(), provider, apiKey)
        _uiState.update {
            it.copy(
                hasGeminiApiKey = if (provider == AiProvider.GEMINI) saved else it.hasGeminiApiKey,
                hasGroqApiKey = if (provider == AiProvider.GROQ) saved else it.hasGroqApiKey,
                aiDesignState = if (saved) AiDesignUiState.Idle
                else AiDesignUiState.Error(str(R.string.vm_ai_key_save_failed))
            )
        }
    }

    fun clearAiApiKey(provider: AiProvider) {
        AiApiKeyStore.clearApiKey(getApplication(), provider)
        _uiState.update {
            it.copy(
                hasGeminiApiKey = if (provider == AiProvider.GEMINI) false else it.hasGeminiApiKey,
                hasGroqApiKey = if (provider == AiProvider.GROQ) false else it.hasGroqApiKey,
                aiDesignState = AiDesignUiState.Idle
            )
        }
    }

    fun generateGeminiKitchenDesign(
        roomWidthMm: Float,
        roomDepthMm: Float,
        roomHeightMm: Float,
        layoutShape: RoomLayoutShape,
        stylePreference: KitchenAiStylePreference,
        includeIsland: Boolean,
        customNotes: String
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(aiDesignState = AiDesignUiState.Loading) }
            val provider = _uiState.value.aiProvider
            val apiKey = AiApiKeyStore.loadApiKey(getApplication(), provider).orEmpty()
            val result = geminiKitchenDesignService.generateKitchenDesign(
                roomWidthMm = roomWidthMm,
                roomDepthMm = roomDepthMm,
                roomHeightMm = roomHeightMm,
                layoutShape = layoutShape,
                stylePreference = stylePreference,
                includeIsland = includeIsland,
                customNotes = customNotes,
                apiKey = apiKey,
                provider = provider
            )
            _uiState.update { it.copy(aiDesignState = result) }
        }
    }

    // ==========================================
    // 14. VR 360° GYROSCOPE WALKTHROUGH & 3D LIGHTING SIMULATION
    // ==========================================

    fun toggleVrGyroMode() = cameraController.toggleVrGyroMode()

    fun toggleVrStereoscopicSplit() = cameraController.toggleVrStereoscopicSplit()

    fun toggleVrAutoWalk() = cameraController.toggleVrAutoWalk()

    fun toggleVrCameraSensorMode() = cameraController.toggleVrCameraSensorMode()

    fun updateVrCameraSensitivity(sensitivity: Float) = cameraController.updateVrCameraSensitivity(sensitivity)

    fun updateVrCameraSubMode(subMode: VrCameraNavSubMode) = cameraController.updateVrCameraSubMode(subMode)

    fun updateStandardMaterialDimensionsConfig(config: StandardMaterialDimensionsConfig) = settingsController.updateStandardMaterialDimensionsConfig(config)

    fun saveCustomMelamineSheetSize(sheetSize: StandardMelamineSheetSize) = settingsController.saveCustomMelamineSheetSize(sheetSize)

    // v1.17 — growth tour stage: null restores the full kitchen.
    fun setGrowthStage(count: Int?) {
        _uiState.update { it.copy(growthShownCount = count) }
    }

    fun updateLightingSimulation(
        sunAzimuthDeg: Float = _uiState.value.sunAzimuthDeg,
        sunElevationDeg: Float = _uiState.value.sunElevationDeg,
        artificialLightIntensity: Float = _uiState.value.artificialLightIntensity,
        // Phase B Slice 5 — live-view sun lux (0 = night: the Filament
        // sun and its shadows switch off, LEDs only).
        sunIntensityLux: Float = _uiState.value.sunIntensityLux
    ) {
        _uiState.update {
            it.copy(
                sunAzimuthDeg = sunAzimuthDeg.coerceIn(-180f, 180f),
                sunElevationDeg = sunElevationDeg.coerceIn(5f, 88f),
                artificialLightIntensity = artificialLightIntensity.coerceIn(0f, 1.5f),
                sunIntensityLux = sunIntensityLux.coerceIn(0f, 150_000f)
            )
        }
    }

    // ==========================================
    // 15. AR LIVE MATERIAL SWAPPER WITH INSTANT JSON SYNC
    // ==========================================

    fun changeElementMaterialAndCountertop(
        elementId: String,
        cabinetMaterial: MaterialFinish?,
        countertopMaterial: MaterialFinish?
    ) = materialsController.changeElementMaterialAndCountertop(elementId, cabinetMaterial, countertopMaterial)

    // ==========================================
    // 16. FIRESTORE CLOUD SYNC FOR AUTHENTICATED GOOGLE USER
    // ==========================================

    // ==========================================
    // Guest Mode v1.3 — no account, local only.
    // Cloud sync stays off: currentUserUid is null for a guest, and
    // the cloud save/sync functions already return early on null uid.
    // ==========================================

    fun enterGuestMode(guestId: String?) {
        cloudDesignsJob?.cancel()
        cloudComponentsJob?.cancel()
        _uiState.update {
            it.copy(
                isGuestMode = true,
                guestId = guestId,
                currentUserUid = null,
                currentUserDisplayName = str(R.string.vm_guest_name),
                currentUserEmail = null,
                cloudDesigns = emptyList(),
                cloudComponents = emptyList(),
                cloudSyncStatusMessage = null
            )
        }
    }

    fun exitGuestMode() {
        _uiState.update {
            it.copy(
                isGuestMode = false,
                guestId = null,
                currentUserDisplayName = null
            )
        }
    }

    fun bindAuthenticatedUser(
        uid: String?,
        displayName: String?,
        email: String?
    ) {
        cloudDesignsJob?.cancel()
        cloudComponentsJob?.cancel()

        _uiState.update {
            it.copy(
                currentUserUid = uid,
                currentUserDisplayName = displayName,
                currentUserEmail = email,
                cloudDesigns = if (uid == null) emptyList() else it.cloudDesigns,
                cloudComponents = if (uid == null) emptyList() else it.cloudComponents,
                cloudSyncStatusMessage = null
            )
        }

        if (uid.isNullOrBlank()) return
        val repo = firestoreRepository ?: return

        cloudDesignsJob = viewModelScope.launch {
            try {
                repo.observeUserDesigns(uid).collect { list ->
                    _uiState.update { it.copy(cloudDesigns = list) }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(cloudSyncStatusMessage = str(R.string.vm_cloud_sync_warn_fmt, e.localizedMessage ?: str(R.string.vm_cloud_no_connection))) }
            }
        }

        cloudComponentsJob = viewModelScope.launch {
            try {
                repo.observeUserComponents(uid).collect { list ->
                    _uiState.update { it.copy(cloudComponents = list) }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun saveCurrentDesignToFirestore(customTitle: String? = null) {
        val uid = _uiState.value.currentUserUid
        if (uid.isNullOrBlank()) {
            _uiState.update { it.copy(cloudSyncStatusMessage = str(R.string.vm_cloud_signin_first)) }
            return
        }
        val repo = firestoreRepository ?: return
        val currentProj = _uiState.value.project
        val titleToSave = customTitle?.takeIf { it.isNotBlank() } ?: currentProj.name
        val sanitizedDesignId = currentProj.id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(96).ifEmpty {
            "design_${System.currentTimeMillis()}"
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isCloudSyncing = true, cloudSyncStatusMessage = str(R.string.vm_cloud_saving)) }
            try {
                val updatedProject = currentProj.copy(name = titleToSave)
                val costDist = _uiState.value.costDistribution
                val serializedJson = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    JsonProjectExporter.serializeToJsonWithMetadata(
                        project = updatedProject,
                        options = JsonProjectExporter.JsonExportOptions(
                            exportMode = JsonProjectExporter.JsonExportMode.FULL_PROJECT_AND_CAM,
                            includeCatalogDefinitions = false,
                            includeParametricCutList = false,
                            includeAluminumAndSheetNesting = false,
                            prettyPrint = false
                        )
                    ).jsonContent.take(450000)
                }

                val primaryMatId = updatedProject.elements.firstOrNull()?.material?.id ?: "oak"
                val countertopMatId = updatedProject.elements.firstNotNullOfOrNull { it.countertopMaterial?.id } ?: "carrara"

                val firestoreDesign = FirestoreKitchenDesign(
                    id = sanitizedDesignId,
                    userId = uid,
                    title = titleToSave.take(190),
                    roomWidthCm = (updatedProject.room.widthMm / 10.0).coerceIn(100.0, 5000.0),
                    roomDepthCm = (updatedProject.room.depthMm / 10.0).coerceIn(100.0, 5000.0),
                    roomHeightCm = (updatedProject.room.heightMm / 10.0).coerceIn(150.0, 1000.0),
                    elementCount = updatedProject.elements.size.coerceIn(0, 500),
                    totalCostUsd = costDist.totalCostUsd,
                    materialsCostUsd = costDist.materialsTotalUsd,
                    laborCostUsd = costDist.laborCostUsd,
                    accessoriesCostUsd = costDist.accessoriesCostUsd,
                    primaryMaterialId = primaryMatId,
                    countertopMaterialId = countertopMatId,
                    projectJson = serializedJson
                )

                val existing = repo.getKitchenDesign(uid, sanitizedDesignId)
                if (existing == null) {
                    repo.createKitchenDesign(uid, sanitizedDesignId, firestoreDesign)
                } else {
                    repo.updateKitchenDesign(
                        uid,
                        sanitizedDesignId,
                        mapOf(
                            "title" to firestoreDesign.title,
                            "roomWidthCm" to firestoreDesign.roomWidthCm,
                            "roomDepthCm" to firestoreDesign.roomDepthCm,
                            "roomHeightCm" to firestoreDesign.roomHeightCm,
                            "elementCount" to firestoreDesign.elementCount,
                            "totalCostUsd" to firestoreDesign.totalCostUsd,
                            "materialsCostUsd" to firestoreDesign.materialsCostUsd,
                            "laborCostUsd" to firestoreDesign.laborCostUsd,
                            "accessoriesCostUsd" to firestoreDesign.accessoriesCostUsd,
                            "primaryMaterialId" to firestoreDesign.primaryMaterialId,
                            "countertopMaterialId" to firestoreDesign.countertopMaterialId,
                            "projectJson" to firestoreDesign.projectJson
                        )
                    )
                }

                // Sync up to 12 kitchen components into /users/{userId}/kitchen_components
                updatedProject.elements.take(12).forEach { elem ->
                    val compId = "${sanitizedDesignId}_${elem.id}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(110)
                    val unitCost = costDist.unitCostsByElementId[elem.id]
                        ?: KitchenCostCalculator.calculateElementPriceUsd(elem)
                    val compDoc = FirestoreKitchenComponent(
                        id = compId,
                        userId = uid,
                        designId = sanitizedDesignId,
                        nameAr = elem.name.take(180).ifEmpty { elem.type.title },
                        category = elem.type.category.name,
                        typeName = elem.type.name,
                        widthCm = (elem.dimensions.x / 10.0).coerceIn(10.0, 1000.0),
                        depthCm = (elem.dimensions.z / 10.0).coerceIn(10.0, 1000.0),
                        heightCm = (elem.dimensions.y / 10.0).coerceIn(5.0, 600.0),
                        elevationCm = (elem.position.y / 10.0).coerceIn(0.0, 500.0),
                        posXCm = (elem.position.x / 10.0).coerceIn(-2000.0, 5000.0),
                        posYCm = (elem.position.z / 10.0).coerceIn(-2000.0, 5000.0),
                        rotationDeg = elem.rotationY.toDouble().coerceIn(-360.0, 360.0),
                        materialId = elem.material.id,
                        unitPriceUsd = unitCost
                    )
                    val existingComp = repo.getKitchenComponent(uid, compId)
                    if (existingComp == null) {
                        repo.createKitchenComponent(uid, compId, compDoc)
                    } else {
                        repo.updateKitchenComponent(
                            uid,
                            compId,
                            mapOf(
                                "designId" to compDoc.designId,
                                "nameAr" to compDoc.nameAr,
                                "category" to compDoc.category,
                                "typeName" to compDoc.typeName,
                                "widthCm" to compDoc.widthCm,
                                "depthCm" to compDoc.depthCm,
                                "heightCm" to compDoc.heightCm,
                                "elevationCm" to compDoc.elevationCm,
                                "posXCm" to compDoc.posXCm,
                                "posYCm" to compDoc.posYCm,
                                "rotationDeg" to compDoc.rotationDeg,
                                "materialId" to compDoc.materialId,
                                "unitPriceUsd" to compDoc.unitPriceUsd
                            )
                        )
                    }
                }

                _uiState.update {
                    it.copy(
                        project = updatedProject,
                        isCloudSyncing = false,
                        cloudSyncStatusMessage = str(R.string.vm_cloud_saved_fmt, updatedProject.name, updatedProject.elements.size)
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudSyncing = false,
                        cloudSyncStatusMessage = str(R.string.vm_cloud_save_failed_fmt, e.localizedMessage ?: str(R.string.vm_cloud_network_error))
                    )
                }
            }
        }
    }

    fun loadDesignFromFirestore(cloudDesign: FirestoreKitchenDesign) {
        viewModelScope.launch {
            try {
                val restored = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    JsonProjectExporter.importProjectOrElementsFromJson(
                        jsonString = cloudDesign.projectJson,
                        fallbackProject = _uiState.value.project.copy(
                            id = cloudDesign.id,
                            name = cloudDesign.title
                        )
                    )
                }
                _uiState.update {
                    it.copy(
                        project = restored,
                        selectedElementIds = emptySet(),
                        cloudSyncStatusMessage = str(R.string.vm_cloud_restored_fmt, cloudDesign.title)
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(cloudSyncStatusMessage = str(R.string.vm_cloud_read_failed_fmt, e.localizedMessage))
                }
            }
        }
    }

    fun deleteCloudDesignFromFirestore(designId: String) {
        val uid = _uiState.value.currentUserUid ?: return
        val repo = firestoreRepository ?: return
        viewModelScope.launch {
            try {
                repo.deleteKitchenDesign(uid, designId)
                _uiState.update {
                    it.copy(cloudSyncStatusMessage = str(R.string.vm_cloud_deleted))
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(cloudSyncStatusMessage = str(R.string.vm_cloud_delete_failed_fmt, e.localizedMessage))
                }
            }
        }
    }
}

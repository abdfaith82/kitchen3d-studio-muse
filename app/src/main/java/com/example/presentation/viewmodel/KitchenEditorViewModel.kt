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

enum class ViewMode(val title: String) {
    PERSPECTIVE_3D("3D مجسم"),
    FLOORPLAN_2D("2D مخطط CAD"),
    SPLIT_VIEW("شاشة منقسمة")
}

enum class CameraPreset(val title: String, val yaw: Float, val pitch: Float) {
    PERSPECTIVE("منظور عام", 35f, 30f),
    ISOMETRIC("آيزومتري 45°", 45f, 35f),
    TOP_DOWN("مسقط علوي", 0f, 89f),
    FRONT("واجهة أمامية", 0f, 5f)
}

enum class GizmoMode(val title: String) {
    TRANSLATE("تحريك (Position)"),
    ROTATE("تدوير (Rotation)"),
    DIMENSIONS("الأبعاد (Dimensions)")
}

sealed class ActiveDialog {
    data object Catalog : ActiveDialog()
    data object RoomSettings : ActiveDialog()
    data object Materials : ActiveDialog()
    data object Layers : ActiveDialog()
    data object BillOfMaterialsDialog : ActiveDialog()
    data object Templates : ActiveDialog()
    data object SketchCanvas : ActiveDialog()
    data object PerspectiveOverlay : ActiveDialog()
    data object ModelImporterDialog : ActiveDialog()
    data object ParametricCabinet : ActiveDialog()
    data object NestingOptimizer : ActiveDialog()
    data object RenderStudio : ActiveDialog()
    data object CinematicPro : ActiveDialog()
    data object GlobalStudio : ActiveDialog()
    data object GlobalOptions : ActiveDialog()
    data object ExportStudio : ActiveDialog()
    data object ErgonomicInspector : ActiveDialog()
    data object AutoSaveSettings : ActiveDialog()
    data object AluminumMelamineCalculator : ActiveDialog()
    data object AluminumBarNesting : ActiveDialog()
    data object ProjectsManager : ActiveDialog()
    data object CabinetFillerTool : ActiveDialog()
    data object SmartLayout : ActiveDialog()
    data object SmartTiling : ActiveDialog()
    data object GrowthTour : ActiveDialog()
    data object WaterElectric : ActiveDialog()
    data object CutList : ActiveDialog()
    data object GeminiAiDesigner : ActiveDialog()
    data object KitchenMedia : ActiveDialog()
    data object SmartAccessories : ActiveDialog()
    data object PhotoCabinetDesigner : ActiveDialog()
}

data class KitchenEditorUiState(
    val project: KitchenProject,
    val selectedElementIds: Set<String> = emptySet(),
    val isMultiSelectMode: Boolean = false,
    val isSmartSnappingEnabled: Boolean = true,
    val snapThresholdMm: Float = 80f,
    val activeSnapGuideLines: List<SnapGuideLine> = emptyList(),
    val collisionResult: CollisionResult? = null,
    val viewMode: ViewMode = ViewMode.PERSPECTIVE_3D,
    val cameraMode: CameraMode = CameraMode.ORBIT,
    val cameraYaw: Float = 35f,
    val cameraPitch: Float = 30f,
    val cameraZoom: Float = 1.0f,
    val cameraPanX: Float = 0f,
    val cameraPanY: Float = 0f,
    val walkCameraPosition: Vector3 = Vector3(2500f, 1600f, 2500f),
    val walkLookYaw: Float = 0f,
    val walkLookPitch: Float = 0f,
    val isWalkSprinting: Boolean = false,
    val walkCollisionFeedback: String? = null,
    val isCameraTweening: Boolean = false,
    val isCameraAutoRotate: Boolean = false,
    val activeCameraPreset: CameraNavigationPreset? = null,
    val activeDialog: ActiveDialog? = null,
    val undoRedoState: UndoRedoState = UndoRedoState(),
    val gizmoMode: GizmoMode = GizmoMode.TRANSLATE,
    val billOfMaterials: BillOfMaterials? = null,
    val hiddenLayers: Set<LayerType> = emptySet(),
    val lockedLayers: Set<LayerType> = emptySet(),
    val isWallCreationMode: Boolean = false,
    val isFurniturePlacementMode: Boolean = false,
    val activePlacementType: KitchenElementType = KitchenElementType.BASE_SINGLE_DOOR,
    val selectedWallSide: WallSide = WallSide.NORTH,
    val showLiveDimensions: Boolean = true,
    val showErgonomicOverlay: Boolean = true,
    val validationReport: ErgonomicValidationReport = ErgonomicValidationEngine.validateProject(project),
    val autoSaveState: AutoSaveUiState = AutoSaveUiState(),
    val isCollapsibleSidebarOpen: Boolean = false,
    val isControlPanelsCollapsed: Boolean = true,
    val isCleanCanvasMode: Boolean = false,
    val isTransformBarExpanded: Boolean = false,
    val customCameraMaterials: List<MaterialFinish> = emptyList(),
    val safetyConstraintBanner: String? = null,
    val savedMaterialPresets: List<CustomMaterialOverridePreset> = CustomMaterialOverridePreset.DEFAULT_PRESETS,
    val activeMaterialPreset: CustomMaterialOverridePreset = CustomMaterialOverridePreset.DEFAULT_PRESETS.first(),
    val workshopName: String = "ورشة التصميم الهندسي للمطابخ الذكية",
    val workshopLogoBitmap: android.graphics.Bitmap? = null,
    val standardAluminumBarLengthMm: Float = 6000f,
    val availableAluminumBarLengthsMm: List<Float> = listOf(6000f, 5800f, 6500f, 4500f),
    val customAluminumCutInputs: List<CabinetryAluminumCutInput> = emptyList(),
    val unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.METRIC,
    // Global Studio v2.0 — language / region / photorealism state.
    val appLanguage: AppLanguage = AppLanguage.ARABIC,
    val kitchenRegion: KitchenRegion = KitchenRegion.MENA_GULF,
    // Slice 6 (v2.0 Phase A) — currency persisted in DataStore alongside the
    // region; today it always equals the region's currency (no separate
    // currency picker exists), default AED = MENA_GULF's currency.
    val currencyCode: String = "AED",
    val realismSettings: RealismSettings = RealismSettings(),
    val appliedReferencePresetId: String? = null,
    // v1.12 — the last Cinematic Pro setup applied by the user, so Render
    // Studio can open with the same lens / exposure / grain / post values
    // instead of silently ignoring them (P1-4).
    val appliedCinematicSettings: CinematicRenderSettings? = null,
    val enabledAccessoryIds: Set<String> = InternalAccessoryType.DEFAULT_ENABLED_IDS,
    val aiDesignState: AiDesignUiState = AiDesignUiState.Idle,
    // v1.7/v1.8 — AI generation uses direct REST calls with free user keys
    // (AiApiKeyStore, AndroidKeyStore-encrypted). No Firebase involved.
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val hasGeminiApiKey: Boolean = false,
    val hasGroqApiKey: Boolean = false,
    val isVrGyroModeEnabled: Boolean = false,
    // v1.17 — growth tour: when non-null, the 3D viewport shows only the
    // first N elements in build order (transient presentation, never saved).
    val growthShownCount: Int? = null,
    val isVrStereoscopicSplit: Boolean = false,
    val isVrAutoWalkEnabled: Boolean = false,
    val isVrCameraSensorEnabled: Boolean = false,
    val vrCameraSensitivity: Float = 1.0f,
    val vrCameraSubMode: VrCameraNavSubMode = VrCameraNavSubMode.FULL_OPTICAL_PAN_TILT_WALK,
    val standardMaterialDimensionsConfig: StandardMaterialDimensionsConfig = StandardMaterialDimensionsConfig(),
    val savedMelamineSheetSizes: List<StandardMelamineSheetSize> = StandardMelamineSheetSize.DEFAULT_SIZES,
    val sunAzimuthDeg: Float = 42f,
    val sunElevationDeg: Float = 55f,
    val artificialLightIntensity: Float = 0.90f,
    val costDistribution: ProjectCostDistribution = KitchenCostCalculator.calculateProjectCostDistribution(project, 0.0),
    val cloudDesigns: List<FirestoreKitchenDesign> = emptyList(),
    val cloudComponents: List<FirestoreKitchenComponent> = emptyList(),
    val isCloudSyncing: Boolean = false,
    val cloudSyncStatusMessage: String? = null,
    val currentUserUid: String? = null,
    val currentUserDisplayName: String? = null,
    val currentUserEmail: String? = null,
    // Guest Mode v1.3 — enter with no account; local only, no cloud sync.
    val isGuestMode: Boolean = false,
    val guestId: String? = null
) {
    val singleSelectedElement: KitchenElement?
        get() = if (selectedElementIds.size == 1) {
            project.elements.find { it.id == selectedElementIds.first() }
        } else null

    val selectedElements: List<KitchenElement>
        get() = project.elements.filter { it.id in selectedElementIds }
}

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
    // change and restores from here on first composition; dismissing the
    // dialog clears it, so a fresh open starts empty.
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

    private val geminiKitchenDesignService = GeminiKitchenDesignService()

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
    // _uiState per pointer-move event; the project collector below hands each
    // new project to this debouncer instead of writing Room immediately.
    // One Job, rescheduled per event; persists after 400 ms of quiet, or
    // immediately on commitTransformCommand (drag-end / commit-on-release).
    // The whole settle block (validation + BOM + cost + Room write) runs in
    // settleProject, with the heavy compute on Dispatchers.Default.
    private val projectSettleDebouncer = ProjectSettleDebouncer(
        scope = viewModelScope,
        onSettled = { proj -> settleProject(proj) }
    )

    private val _uiState = MutableStateFlow(
        KitchenEditorUiState(
            project = KitchenProjectRepositoryImpl.createLShapedTemplate()
        )
    )
    val uiState: StateFlow<KitchenEditorUiState> = _uiState.asStateFlow()

    val savedProjects: StateFlow<List<com.example.data.local.entity.ProjectMetadataEntity>> = repository.getAllSavedProjects()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Slice 6 — true once a settings setter ran. The one-shot startup load
    // below must not overwrite a choice the user made before the first read
    // landed; the setters persist, so skipping the stale load is safe.
    private var settingsTouchedByUser = false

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
                        currencyCode = saved.currencyCode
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
                _uiState.update { it.copy(project = cleanProj) }
            }
        }
        viewModelScope.launch {
            repository.getSavedCameraState(_uiState.value.project.id).collect { savedCam ->
                if (savedCam != null) {
                    val mode = try { CameraMode.valueOf(savedCam.mode) } catch (e: Exception) { CameraMode.ORBIT }
                    _uiState.update {
                        it.copy(
                            cameraMode = mode,
                            cameraYaw = savedCam.yaw,
                            cameraPitch = savedCam.pitch,
                            cameraZoom = savedCam.zoom,
                            cameraPanX = savedCam.panX,
                            cameraPanY = savedCam.panY,
                            walkCameraPosition = Vector3(savedCam.walkPosX, savedCam.walkPosY, savedCam.walkPosZ),
                            walkLookYaw = savedCam.walkLookYaw,
                            walkLookPitch = savedCam.walkLookPitch
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            commandHistory.state.collect { historyState ->
                _uiState.update { it.copy(undoRedoState = historyState) }
            }
        }
        // Real-time ergonomic validation & periodic/debounced Room auto-save on any project change
        // Slice 5 — the old collector ran validation + BOM + cost + a full
        // Room rewrite on EVERY project emission, i.e. on every drag event.
        // Now it only hands the project to the settle debouncer: live drags
        // stay in-memory (60fps), and the settle block below runs once after
        // 400 ms of quiet, or immediately on drag-end via commitTransformCommand.
        viewModelScope.launch {
            _uiState
                .map { it.project }
                .distinctUntilChanged()
                .collect { proj ->
                    projectSettleDebouncer.onProjectChanged(proj)
                }
        }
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

    // Slice 5 — the settled-project block: runs ONCE per settle window (or on
    // drag-end flush), never per drag event. Ergonomic validation AND the
    // BOM/cost recompute both run on Dispatchers.Default so they can never
    // block a drag frame on Main; only the lightweight _uiState.update and the
    // single Room write happen back on the caller's (Main) context. Note the
    // _uiState.update here only touches validationReport/billOfMaterials/
    // costDistribution, so the `map { it.project }` collector above does not
    // re-fire on it.
    private suspend fun settleProject(proj: KitchenProject) {
        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            ErgonomicValidationEngine.validateProject(proj)
        }
        val (updatedBom, costDist) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val bom = repository.generateBillOfMaterials(proj, _uiState.value.enabledAccessoryIds)
            val cost = KitchenCostCalculator.calculateProjectCostDistribution(
                project = proj,
                accessoriesCostUsd = bom.accessoriesEstimatedCostUsd.toDouble()
            )
            bom to cost
        }
        _uiState.update {
            it.copy(
                validationReport = report,
                billOfMaterials = updatedBom,
                costDistribution = costDist
            )
        }
        repository.updateProject(proj)
        autoSaveManager.onProjectStateModified(proj, currentSavedCameraState())
    }

    private fun currentSavedCameraState(): SavedCameraState {
        val s = _uiState.value
        return SavedCameraState(
            mode = s.cameraMode.name,
            yaw = s.cameraYaw,
            pitch = s.cameraPitch,
            zoom = s.cameraZoom,
            panX = s.cameraPanX,
            panY = s.cameraPanY,
            walkEyeHeightMm = 1600f,
            walkPosX = s.walkCameraPosition.x,
            walkPosY = s.walkCameraPosition.y,
            walkPosZ = s.walkCameraPosition.z,
            walkLookYaw = s.walkLookYaw,
            walkLookPitch = s.walkLookPitch
        )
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
                    ?: "قيد حد الأمان السفلي: يُمنع نزول الخزانة العلوية لأقل من 60 سم فوق الخزانة السفلية (حرية كاملة للأعلى)"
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
                                labelMm = "🛡️ منع تداخل (0 mm)",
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
                ?: "قيد حد الأمان السفلي: يُمنع نزول الخزانة العلوية لأقل من 60 سم فوق الخزانة السفلية"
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
                            labelMm = "🛡️ منع تداخل (0 mm)",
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

    fun commitTransformCommand(elementId: String, oldPos: Vector3, oldRot: Float, oldDims: Vector3) {
        // Slice 5 — commit-on-release: this is the drag-end callback for every
        // drag path (Viewport2D onDragEnd/onDragCancel, Viewport3D pointer-up,
        // TransformControlsBar nudge). Flush any pending debounced Room write
        // IMMEDIATELY with the freshest project so no position is lost if the
        // app is backgrounded right after the drag. Placed before the
        // no-change early return: a drag that ends where it started still
        // flushes intermediate positions. Undo behavior is untouched below —
        // the 1.5 s nudge coalescing still merges one drag into ONE undo entry.
        projectSettleDebouncer.flushNow(_uiState.value.project)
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
                dynamicLinkMsg = "الارتباط الديناميكي: تم تحريك $shiftedCount خزانة علوية تلقائياً للحفاظ على مسافة الـ 60 سم الثابتة"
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
                elevConstraint.safetyMessageAr ?: "قيد حد الأمان السفلي: تم تثبيت الخزانة العلوية على مسافة 60 سم كحد أدنى فوق الخزانة السفلية"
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
        val groupName = customName ?: "مجموعة خزائن (${selectedIds.size})"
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
            title = "تعديل أبعاد الغرفة (${updatedRoom.widthMm.toInt()}×${updatedRoom.depthMm.toInt()} مم)",
            description = "العرض: ${updatedRoom.widthMm.toInt()} مم | العمق: ${updatedRoom.depthMm.toInt()} مم | الارتفاع: ${updatedRoom.heightMm.toInt()} مم",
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
            customTitle = "إضافة ${type.title} (${wall.side.title})",
            customDescription = "إزاحة: ${offsetMm.toInt()} مم | عرض: ${widthMm.toInt()} مم",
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
            customTitle = "حذف ${removedOpening?.type?.title ?: "فتحة"} (${wall.side.title})",
            onApply = { w ->
                val newRoom = _uiState.value.project.room.updateWall(w)
                _uiState.update { it.copy(project = it.project.copy(room = newRoom)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeFloorMaterial(material: MaterialFinish) {
        val oldRoom = _uiState.value.project.room
        if (oldRoom.floorMaterial == material) return
        val updatedRoom = oldRoom.copy(floorMaterial = material)

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = "تغيير خامة الأرضية (${material.name})",
            description = "تبديل أرضية الغرفة إلى ${material.name}",
            onApplyRoom = { room ->
                _uiState.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeWallFinish(material: MaterialFinish) {
        val oldRoom = _uiState.value.project.room
        if (oldRoom.wallFinish == material) return
        val updatedRoom = oldRoom.copy(wallFinish = material)

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = "تغيير خامة الجدران (${material.name})",
            description = "تبديل كسوة الجدران إلى ${material.name}",
            onApplyRoom = { room ->
                _uiState.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    // ==========================================
    // Cinematic Pro Studio — global styles, cinematic light, camera pose
    // (added for the Cinematic Pro dialog; each step reuses the existing
    // undoable commands / lighting simulation, so nothing else changes)
    // ==========================================

    /** Applies a world kitchen style: wall + floor (undoable, one tap). */
    fun applyGlobalKitchenStyle(style: GlobalKitchenStyle) {
        changeWallFinish(style.wallFinish)
        changeFloorMaterial(style.floorMaterial)
        // v2.0 fix: a style used to stop at wall/floor and leave cabinets as
        // a text suggestion. It now also recolours every element's cabinet
        // and countertop finishes (same direct update the material swapper
        // already uses; room/wall/floor stay undoable commands).
        applyFinishesToAllElements(style.cabinetFinish, style.countertopFinish)
    }

    // ==========================================
    // Global Studio v2.0 — language, region, units,
    // reference presets, photorealism
    // ==========================================

    fun setAppLanguage(language: AppLanguage) {
        settingsTouchedByUser = true
        _uiState.update { it.copy(appLanguage = language) }
        // Slice 6 — persist so the choice survives a restart.
        viewModelScope.launch { settingsRepository.setLanguage(language) }
    }

    /** Picking a region also adopts its default language + units; either can be overridden after. */
    fun setKitchenRegion(region: KitchenRegion) {
        settingsTouchedByUser = true
        _uiState.update {
            it.copy(
                kitchenRegion = region,
                appLanguage = region.defaultLanguage,
                unitSystem = region.defaultUnits,
                currencyCode = region.currencyCode
            )
        }
        // Slice 6 — persist region + its implied language/units/currency atomically.
        viewModelScope.launch { settingsRepository.setRegion(region) }
    }

    fun setUnitSystem(system: MeasurementUnitSystem) {
        settingsTouchedByUser = true
        _uiState.update { it.copy(unitSystem = system) }
        // Slice 6 — persist so the choice survives a restart.
        viewModelScope.launch { settingsRepository.setUnitSystem(system) }
    }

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
    fun applyCabinetFinishToAllElements(cabinetFinish: MaterialFinish) {
        val selectedIds = _uiState.value.selectedElementIds
        val before = _uiState.value.project.elements
        val after = before.map { elem -> elem.copy(material = cabinetFinish) }
        if (before == after) return
        val cmd = BatchFloorPlanLayoutCommand(
            beforeElements = before,
            afterElements = after,
            beforeSelection = selectedIds,
            afterSelection = selectedIds,
            title = "تطبيق لون الخزائن (${cabinetFinish.name})",
            description = "تحديث خامة ${after.size} عنصر إلى ${cabinetFinish.name}",
            category = CommandCategory.MATERIAL_FINISH,
            onApplyElements = { elems, sel ->
                _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun applyFinishesToAllElements(
        cabinetFinish: MaterialFinish,
        countertopFinish: MaterialFinish
    ) {
        val selectedIds = _uiState.value.selectedElementIds
        val before = _uiState.value.project.elements
        val after = before.map { elem ->
            elem.copy(
                material = cabinetFinish,
                countertopMaterial = if (elem.countertopMaterial != null) countertopFinish else null
            )
        }
        if (before == after) return
        val cmd = BatchFloorPlanLayoutCommand(
            beforeElements = before,
            afterElements = after,
            beforeSelection = selectedIds,
            afterSelection = selectedIds,
            title = "تغيير خامات الخزائن وأسطح العمل",
            description = "تحديث خامة ${after.size} عنصر إلى ${cabinetFinish.name}",
            category = CommandCategory.MATERIAL_FINISH,
            onApplyElements = { elems, sel ->
                _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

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
                safetyConstraintBanner = "تم تطبيق: ${preset.titleAr} — ${preset.dimensionsText(it.unitSystem)}"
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
            it.copy(
                cameraYaw = (((yawDegrees % 360f) + 360f) % 360f),
                cameraPitch = pitchDegrees.coerceIn(5f, 89.8f),
                cameraZoom = zoomFactor.coerceIn(0.35f, 4.0f),
                cameraPanX = panX ?: it.cameraPanX,
                cameraPanY = panY ?: it.cameraPanY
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
            title = "تعديل جدار (${targetWall?.side?.title ?: wallId})",
            description = "طول: ${lengthMm.toInt()} مم | زاوية: ${(cornerAngleDegrees ?: targetWall?.cornerAngleDegrees ?: 90f).toInt()}°",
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
            title = "تغيير شكل المخطط (${shape.titleAr})",
            description = "تحويل تخطيط الغرفة إلى ${shape.titleAr}",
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
            customTitle = "إضافة نقطة خدمة (${type.titleAr})",
            customDescription = "جدار ${wall.side.title} | إزاحة: ${offsetMm.toInt()} مم | ارتفاع: ${finalElevationMm.toInt()} مم",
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
            customTitle = "حذف نقطة خدمة (${removed?.label ?: ""})",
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
            name = type.title,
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
                            "🛡️ منع تداخل الخزائن: تم وضع «${safeElem.name}» تلقائياً في أقرب موضع متاح بدون تداخل"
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
            name = customName.ifBlank { baseType.title },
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
                name = "${orig.name} (نسخة)",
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

    fun changeSelectedMaterial(material: MaterialFinish) {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return

        val before = _uiState.value.project.elements
        val after = before.map {
            if (it.id in selectedIds) it.copy(material = material) else it
        }
        if (before == after) return

        val cmd = BatchFloorPlanLayoutCommand(
            beforeElements = before,
            afterElements = after,
            beforeSelection = selectedIds,
            afterSelection = selectedIds,
            title = "تغيير خامة الخزائن (${material.name})",
            description = "تحديث خامة ${selectedIds.size} عنصر إلى ${material.name}",
            category = CommandCategory.MATERIAL_FINISH,
            onApplyElements = { elems, sel ->
                _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeSelectedCountertop(material: MaterialFinish?) {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return

        val before = _uiState.value.project.elements
        val after = before.map {
            if (it.id in selectedIds) it.copy(countertopMaterial = material) else it
        }
        if (before == after) return

        val cmd = BatchFloorPlanLayoutCommand(
            beforeElements = before,
            afterElements = after,
            beforeSelection = selectedIds,
            afterSelection = selectedIds,
            title = "تغيير سطح الرخام (${material?.name ?: "بدون"})",
            description = "تحديث رخامة ${selectedIds.size} عنصر",
            category = CommandCategory.MATERIAL_FINISH,
            onApplyElements = { elems, sel ->
                _uiState.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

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

    private var cameraAnimationJob: Job? = null
    private var cameraAutoRotateJob: Job? = null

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
            title = "تعديل سماكة الجدران (${clamped.toInt()} مم)",
            description = "تغيير سماكة جدران الغرفة من ${currentRoom.wallThicknessMm.toInt()} إلى ${clamped.toInt()} مم",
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
            name = type.title,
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
                        ?: "منطقة أمان النافذة: يُمنع تركيب خزانة علوية مصمتة فوق الشباك (يُسمح بوضع المجلى أسفله)"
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
                    wasRelocatedForOverlap -> "🛡️ منع تداخل الخزائن: تم وضع الخزانة بمحاذاة الوحدة المجاورة تلقائياً (0 مم)"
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
    private fun currentRenderedEye(): Vector3 {
        val s = _uiState.value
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
                room = _uiState.value.project.room,
                elements = _uiState.value.project.elements
            )
            _uiState.update {
                it.copy(
                    cameraMode = mode,
                    walkCameraPosition = safeSpawn,
                    walkLookYaw = it.cameraYaw,
                    walkLookPitch = 0f,
                    walkCollisionFeedback = null
                )
            }
        } else {
            _uiState.update { it.copy(cameraMode = mode) }
        }
    }

    fun updateCameraOrbit(deltaYaw: Float, deltaPitch: Float, fromAutoRotate: Boolean = false) {
        // v1.6 — a drag arriving mid-tween used to be DROPPED for up to
        // 320 ms (the button tween blocked it, so the view felt dead right
        // after tapping a panel button). The user's finger now wins: a
        // manual orbit cancels the running tween and applies immediately.
        // The auto-rotate tick is the only caller that must not cancel a
        // tween (it is already stopped whenever a tween starts).
        if (_uiState.value.isCameraTweening) {
            if (fromAutoRotate) return
            cameraAnimationJob?.cancel()
            _uiState.update { it.copy(isCameraTweening = false) }
        }
        // v1.5 — any manual orbit (drag or panel) stops the turntable, so the
        // camera never fights the user's finger. The auto-rotate job itself
        // passes fromAutoRotate = true and is the only caller exempted.
        if (!fromAutoRotate) stopCameraAutoRotate()
        _uiState.update {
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
        if (_uiState.value.isCameraTweening) {
            cameraAnimationJob?.cancel()
            _uiState.update { it.copy(isCameraTweening = false) }
        }
        // v1.12 (P1-21) — a two-finger pan used to leave the turntable
        // spinning under the user's fingers.
        stopCameraAutoRotate()
        _uiState.update {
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
        _uiState.update { it.copy(cameraPanX = 0f, cameraPanY = 0f) }
    }

    fun updateCameraZoom(factor: Float, fromAutoRotate: Boolean = false) {
        // v1.6 — same as updateCameraOrbit: a pinch arriving mid-tween
        // cancels the tween instead of being dropped for 320 ms.
        if (_uiState.value.isCameraTweening) {
            if (fromAutoRotate) return
            cameraAnimationJob?.cancel()
            _uiState.update { it.copy(isCameraTweening = false) }
        }
        if (!fromAutoRotate) stopCameraAutoRotate()
        _uiState.update {
            val newZoom = (it.cameraZoom * factor).coerceIn(0.35f, 4.0f)
            it.copy(cameraZoom = newZoom)
        }
    }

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
    private suspend fun awaitNextFrame(): Long = suspendCancellableCoroutine { cont ->
        val callback = Choreographer.FrameCallback { frameTimeNanos ->
            if (cont.isActive) cont.resume(frameTimeNanos)
        }
        cont.invokeOnCancellation {
            Choreographer.getInstance().removeFrameCallback(callback)
        }
        Choreographer.getInstance().postFrameCallback(callback)
    }

    /**
     * v1.13 — frame-synced pose tween: one state update per vsync, progress
     * from real frame timestamps. [applyPose] receives every interpolated
     * pose, including the final target pose at progress 1.0.
     */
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
        val s = _uiState.value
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
        cameraAnimationJob = viewModelScope.launch {
            // v1.12 (P1-19) — seed the tween eye before the first frame so the
            // viewport (which uses it while tweening) never flashes a stale eye.
            _uiState.update { it.copy(isCameraTweening = true, walkCameraPosition = startPose.eyePosition) }
            try {
                // v1.13 — frame-synced: one update per vsync, progress from
                // real frame times (was: 20 fixed steps with delay(16ms)).
                runPoseTween(startPose, targetPose, durationMs) { interpolated ->
                    _uiState.update {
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
                _uiState.update {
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
                _uiState.update { it.copy(isCameraTweening = false) }
            }
        }
    }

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

    fun toggleCameraAutoRotate() {
        val turningOn = !_uiState.value.isCameraAutoRotate
        cameraAutoRotateJob?.cancel()
        cameraAutoRotateJob = null
        _uiState.update { it.copy(isCameraAutoRotate = turningOn) }
        if (!turningOn) return
        cameraAutoRotateJob = viewModelScope.launch {
            while (_uiState.value.isCameraAutoRotate) {
                // v1.5 — 8°/s instead of 20°/s: the old speed spun the room
                // too fast to follow (seen in the v1.4 video). fromAutoRotate
                // so the orbit does not cancel itself via updateCameraOrbit.
                updateCameraOrbit(0.4f, 0f, fromAutoRotate = true)
                delay(50)
            }
        }
    }

    fun stopCameraAutoRotate() {
        if (!_uiState.value.isCameraAutoRotate) return
        cameraAutoRotateJob?.cancel()
        cameraAutoRotateJob = null
        _uiState.update { it.copy(isCameraAutoRotate = false) }
    }

    // ==========================================
    // v1.4 — One-tap realistic view (daylight + ULTRA realism).
    // The live renderer already shades faces by sun direction; this preset
    // puts the sun at noon, maxes the realism settings that feed the
    // 4K exporter, and frames the room in the standard perspective.
    // ==========================================

    fun applyRealisticViewPreset() {
        stopCameraAutoRotate()
        applyRealismSettings(
            RealismSettings(
                softShadows = true,
                softShadowRadius = 0.85f,
                ambientOcclusion = 0.85f,
                contactShadows = true,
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
        animateCameraToPreset(CameraNavigationPreset.PERSPECTIVE)
    }

    /**
     * Walkthrough movement: Forward/backward and strafe left/right.
     * Prevents penetration into walls and cabinets using sliding collision.
     */
    fun updateWalkMovement(forwardInput: Float, strafeInput: Float, deltaTimeSec: Float = 0.033f) {
        if (_uiState.value.cameraMode != CameraMode.FIRST_PERSON_WALK) return

        val state = _uiState.value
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

        _uiState.update {
            it.copy(
                walkCameraPosition = collisionResult.resolvedPosition,
                walkCollisionFeedback = if (collisionResult.hasCollided) {
                    "تم منع اختراق: ${collisionResult.collidedObstacleName ?: "جدار"}"
                } else null
            )
        }
    }

    /**
     * Look rotation during first-person walkthrough.
     */
    fun updateWalkLook(deltaYaw: Float, deltaPitch: Float) {
        if (_uiState.value.cameraMode != CameraMode.FIRST_PERSON_WALK) return
        // v1.12 (P1-21) — looking around while walking stops the turntable.
        stopCameraAutoRotate()
        _uiState.update {
            val newYaw = (it.walkLookYaw + deltaYaw) % 360f
            val newPitch = (it.walkLookPitch - deltaPitch).coerceIn(-75f, 75f)
            it.copy(
                walkLookYaw = (newYaw + 360f) % 360f,
                walkLookPitch = newPitch
            )
        }
    }

    fun toggleWalkSprint() {
        _uiState.update { it.copy(isWalkSprinting = !it.isWalkSprinting) }
    }

    /**
     * Cinematic camera tweening to preset views using Cubic Ease-In-Out and shortest-path angular lerp.
     */
    fun animateCameraToPreset(preset: CameraNavigationPreset, durationMs: Long = 750L) {
        cameraAnimationJob?.cancel()
        // v1.12 (P1-21) — a preset glide is followed by the turntable resuming
        // on its own if it is not stopped here (the single choke point for
        // all preset taps).
        stopCameraAutoRotate()

        val room = _uiState.value.project.room
        val selected = _uiState.value.singleSelectedElement
        val currentPose = CameraPose(
            mode = _uiState.value.cameraMode,
            // v1.12 (P1-19) — start from the eye the viewport actually renders.
            eyePosition = currentRenderedEye(),
            yawDegrees = if (_uiState.value.cameraMode == CameraMode.FIRST_PERSON_WALK) _uiState.value.walkLookYaw else _uiState.value.cameraYaw,
            pitchDegrees = if (_uiState.value.cameraMode == CameraMode.FIRST_PERSON_WALK) _uiState.value.walkLookPitch else _uiState.value.cameraPitch,
            zoomFactor = _uiState.value.cameraZoom,
            panOffset = Vector3(_uiState.value.cameraPanX, _uiState.value.cameraPanY, 0f)
        )

        val targetPose = CameraTweenEngine.computePresetPose(preset, room, selected, currentPose)

        cameraAnimationJob = viewModelScope.launch {
            _uiState.update {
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
                    _uiState.update {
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

                _uiState.update {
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
                _uiState.update { it.copy(isCameraTweening = false) }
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

    fun openDialog(dialog: ActiveDialog?) {
        if (dialog == ActiveDialog.BillOfMaterialsDialog) {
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
                        title = "تطبيق نموذج جاهز (الغرفة)",
                        description = "${safeTemplate.room.widthMm.toInt()}×${safeTemplate.room.depthMm.toInt()} مم (${safeTemplate.room.layoutShape.titleAr})",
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
                    title = "تطبيق نموذج جاهز (${safeTemplate.elements.size} وحدة)",
                    description = "استبدال ${oldProject.elements.size} وحدة بنموذج «${safeTemplate.name}»",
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
                    title = "تخطيط ذكي ($shapeTitle — ${safeElements.size} وحدة)",
                    description = "استبدال ${oldProject.elements.size} وحدة بتخطيط ذكي «$shapeTitle»",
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
            title = "تطبيق مخطط غرفة مخصص",
            description = "${newRoom.widthMm.toInt()}×${newRoom.depthMm.toInt()} مم",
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
                    name = "خزانة قياسية 60 سم",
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
            val isDrawerUnit = elem.name.contains("أدراج") || elem.type == KitchenElementType.BASE_3_DRAWERS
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

    fun addCustomCameraMaterial(finish: MaterialFinish) {
        _uiState.update {
            it.copy(customCameraMaterials = listOf(finish) + it.customCameraMaterials)
        }
    }

    fun cycleSelectedElementMaterial() {
        val allFinishes = _uiState.value.customCameraMaterials + MaterialFinish.ALL_FINISHES
        val currentMat = _uiState.value.singleSelectedElement?.material ?: return
        val nextIdx = (allFinishes.indexOfFirst { it.id == currentMat.id } + 1) % allFinishes.size
        changeSelectedMaterial(allFinishes[nextIdx])
    }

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
        val updatedReport = ErgonomicValidationEngine.validateProject(updatedProject)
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
    ) {
        val selectedIds = _uiState.value.selectedElementIds
        val updatedElements = _uiState.value.project.elements.map { elem ->
            if (selectedIds.isEmpty() || elem.id in selectedIds) {
                elem.copy(
                    hasBackPanel = hasBackPanel,
                    backPanelMaterialType = backPanelMaterialType ?: elem.backPanelMaterialType,
                    backGrooveInsetMm = if (hasBackPanel) (backGrooveInsetMm ?: elem.backGrooveInsetMm) else 0f
                )
            } else elem
        }
        val updatedPreset = _uiState.value.activeMaterialPreset.copy(
            hasBackPanel = hasBackPanel,
            backPanelMaterialName = backPanelMaterialType ?: _uiState.value.activeMaterialPreset.backPanelMaterialName,
            backGrooveInsetMm = if (hasBackPanel) (backGrooveInsetMm ?: _uiState.value.activeMaterialPreset.backGrooveInsetMm) else 0f
        )
        _uiState.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                activeMaterialPreset = updatedPreset
            )
        }
    }

    // Section 4: Manual Override UI & Custom Presets
    fun applyManualMaterialOverride(preset: CustomMaterialOverridePreset, applyToAllCabinets: Boolean = true) {
        val updatedElements = if (applyToAllCabinets) {
            _uiState.value.project.elements.map { elem ->
                if (elem.type.category == ElementCategory.BASE_CABINET ||
                    elem.type.category == ElementCategory.WALL_CABINET ||
                    elem.type.category == ElementCategory.TALL_UNIT
                ) {
                    elem.copy(
                        hasBackPanel = preset.hasBackPanel,
                        backPanelMaterialType = preset.backPanelMaterialType,
                        backGrooveInsetMm = preset.backGrooveInsetMm,
                        topStretcherWidthMm = preset.topStretcherWidthMm,
                        customBoardThicknessMm = preset.melamineThicknessMm,
                        customAluminumProfileMm = preset.aluminumProfileWidthMm
                    )
                } else elem
            }
        } else {
            _uiState.value.project.elements
        }

        _uiState.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                activeMaterialPreset = preset
            )
        }
    }

    fun saveCustomMaterialPreset(preset: CustomMaterialOverridePreset) {
        _uiState.update { state ->
            val existingIdx = state.savedMaterialPresets.indexOfFirst { it.id == preset.id || it.name == preset.name }
            val updatedList = if (existingIdx >= 0) {
                state.savedMaterialPresets.toMutableList().apply { set(existingIdx, preset) }
            } else {
                state.savedMaterialPresets + preset
            }
            state.copy(
                savedMaterialPresets = updatedList,
                activeMaterialPreset = preset
            )
        }
        applyManualMaterialOverride(preset, applyToAllCabinets = true)
    }

    // Section 6: Workshop Branding (Logo & Name for 2D Blueprint Export)
    fun updateWorkshopBranding(name: String, logoBitmap: android.graphics.Bitmap? = _uiState.value.workshopLogoBitmap) {
        _uiState.update {
            it.copy(
                workshopName = name.ifBlank { "ورشة التصميم الهندسي للمطابخ الذكية" },
                workshopLogoBitmap = logoBitmap
            )
        }
    }

    // Section 7: 1D Aluminum Bar Stock Nesting Optimizer State & Calculation
    fun updateStandardAluminumBarLength(lengthMm: Float) {
        val clamped = lengthMm.coerceIn(500f, 12000f)
        _uiState.update { state ->
            val updatedList = if (state.availableAluminumBarLengthsMm.none { kotlin.math.abs(it - clamped) < 1f }) {
                (state.availableAluminumBarLengthsMm + clamped).sortedDescending()
            } else {
                state.availableAluminumBarLengthsMm
            }
            state.copy(
                standardAluminumBarLengthMm = clamped,
                availableAluminumBarLengthsMm = updatedList
            )
        }
    }

    fun updateCustomAluminumCutInputs(cuts: List<CabinetryAluminumCutInput>) {
        _uiState.update { it.copy(customAluminumCutInputs = cuts) }
    }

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
            val report = ErgonomicValidationEngine.validateProject(safeProject)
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
                        title = "استيراد مشروع (الغرفة)",
                        description = "${safeProject.room.widthMm.toInt()}×${safeProject.room.depthMm.toInt()} مم (${safeProject.room.layoutShape.titleAr})",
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
                    title = "استيراد مشروع (${safeProject.elements.size} وحدة)",
                    description = "استبدال ${oldProject.elements.size} وحدة بـ ${safeProject.elements.size} وحدة مستوردة",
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
                    val requiredMm = ErgonomicValidationEngine.MIN_ERGONOMIC_WALKWAY_MM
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
            title = "تصحيح هندسي تلقائي (${issue.code.name})",
            description = issue.titleAr,
            category = CommandCategory.LAYOUT_MODIFICATION,
            onApplyElements = { elems, sel ->
                val updatedProject = _uiState.value.project.copy(elements = elems)
                val updatedReport = ErgonomicValidationEngine.validateProject(updatedProject)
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

    fun setAutoSaveEnabled(enabled: Boolean) {
        autoSaveManager.setAutoSaveEnabled(enabled)
    }

    fun setAutoSaveIntervalSeconds(seconds: Int) {
        autoSaveManager.setAutoSaveIntervalSeconds(seconds)
    }

    fun triggerImmediateAutoSave() {
        viewModelScope.launch {
            autoSaveManager.saveNow(
                project = _uiState.value.project,
                cameraState = currentSavedCameraState(),
                trigger = AutoSaveTrigger.MANUAL,
                createCheckpoint = true
            )
        }
    }

    fun triggerLifecycleAutoSave() {
        viewModelScope.launch {
            autoSaveManager.saveNow(
                project = _uiState.value.project,
                cameraState = currentSavedCameraState(),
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
            val report = ErgonomicValidationEngine.validateProject(restoredProject)

            _uiState.update { current ->
                val mode = restoredCam?.let {
                    try { CameraMode.valueOf(it.mode) } catch (e: Exception) { current.cameraMode }
                } ?: current.cameraMode

                current.copy(
                    project = restoredProject,
                    validationReport = report,
                    selectedElementIds = emptySet(),
                    cameraMode = mode,
                    cameraYaw = restoredCam?.yaw ?: current.cameraYaw,
                    cameraPitch = restoredCam?.pitch ?: current.cameraPitch,
                    cameraZoom = restoredCam?.zoom ?: current.cameraZoom,
                    cameraPanX = restoredCam?.panX ?: current.cameraPanX,
                    cameraPanY = restoredCam?.panY ?: current.cameraPanY,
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
        _uiState.update { it.copy(activeDialog = ActiveDialog.ProjectsManager) }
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

    fun createNewBlankProject(name: String = "تصميم مطبخ جديد") {
        viewModelScope.launch {
            val created = repository.createNewProject(name, _uiState.value.project.room)
            commandHistory.clear()
            _uiState.update { it.copy(project = created, selectedElementIds = emptySet(), activeDialog = null) }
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
                        dialogTitle = "مشاركة ملف المشروع بصيغة JSON"
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
                onFailure?.invoke("تعذّر تصدير ملف JSON — تحقق من مساحة التخزين وحاول مجدداً.")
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
                title = "فيلر تلقائي 1 مم (${config.wallSide.title})",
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
                it.copy(safetyConstraintBanner = "لا توجد شرائح فيلر على ${wallSide.title} لإزالتها")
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
            title = "إزالة شرائح الفيلر (${wallSide.title})",
            description = "تمت إزالة $removedCount شريحة فيلر من ${wallSide.title}",
            category = CommandCategory.ELEMENT_DELETION,
            onApplyElements = { elems, sel ->
                _uiState.update {
                    it.copy(
                        project = it.project.copy(elements = elems),
                        selectedElementIds = sel,
                        safetyConstraintBanner = "تمت إزالة $removedCount شريحة فيلر من ${wallSide.title}"
                    )
                }
            }
        )
        commandHistory.execute(cmd)
    }

    // ==========================================
    // 11. METRIC / IMPERIAL UNIT SYSTEM SWITCHER
    // ==========================================

    fun toggleUnitSystem() {
        settingsTouchedByUser = true
        val next = if (_uiState.value.unitSystem == MeasurementUnitSystem.METRIC) {
            MeasurementUnitSystem.IMPERIAL
        } else {
            MeasurementUnitSystem.METRIC
        }
        _uiState.update { it.copy(unitSystem = next) }
        // Slice 6 — the top-bar toggle is a settings change too: persist it.
        viewModelScope.launch { settingsRepository.setUnitSystem(next) }
    }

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
                else AiDesignUiState.Error("تعذّر حفظ المفتاح على هذا الجهاز. حاول مجدداً.")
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

    fun toggleVrGyroMode() {
        val enabling = !_uiState.value.isVrGyroModeEnabled
        if (enabling && _uiState.value.cameraMode != CameraMode.FIRST_PERSON_WALK) {
            setCameraMode(CameraMode.FIRST_PERSON_WALK)
        }
        _uiState.update {
            it.copy(
                isVrGyroModeEnabled = enabling,
                isVrAutoWalkEnabled = if (!enabling) false else it.isVrAutoWalkEnabled,
                isVrStereoscopicSplit = if (!enabling) false else it.isVrStereoscopicSplit
            )
        }
    }

    fun toggleVrStereoscopicSplit() {
        val nextSplit = !_uiState.value.isVrStereoscopicSplit
        if (nextSplit && !_uiState.value.isVrGyroModeEnabled) {
            toggleVrGyroMode()
        }
        _uiState.update { it.copy(isVrStereoscopicSplit = nextSplit) }
    }

    fun toggleVrAutoWalk() {
        _uiState.update { it.copy(isVrAutoWalkEnabled = !it.isVrAutoWalkEnabled) }
    }

    fun toggleVrCameraSensorMode() {
        val enabling = !_uiState.value.isVrCameraSensorEnabled
        if (enabling && _uiState.value.cameraMode != CameraMode.FIRST_PERSON_WALK) {
            setCameraMode(CameraMode.FIRST_PERSON_WALK)
        }
        _uiState.update {
            it.copy(
                isVrCameraSensorEnabled = enabling,
                isVrGyroModeEnabled = if (enabling && it.vrCameraSubMode == VrCameraNavSubMode.OPTICAL_WALK_PLUS_GYRO_LOOK) true else it.isVrGyroModeEnabled
            )
        }
    }

    fun updateVrCameraSensitivity(sensitivity: Float) {
        _uiState.update { it.copy(vrCameraSensitivity = sensitivity.coerceIn(0.4f, 2.5f)) }
    }

    fun updateVrCameraSubMode(subMode: VrCameraNavSubMode) {
        _uiState.update {
            it.copy(
                vrCameraSubMode = subMode,
                isVrGyroModeEnabled = if (subMode == VrCameraNavSubMode.OPTICAL_WALK_PLUS_GYRO_LOOK && it.isVrCameraSensorEnabled) true else it.isVrGyroModeEnabled
            )
        }
    }

    fun updateStandardMaterialDimensionsConfig(config: StandardMaterialDimensionsConfig) {
        _uiState.update { state ->
            val clampedBarLen = config.aluminumStandardBarLengthMm.coerceIn(500f, 12000f)
            val updatedBarLengths = if (state.availableAluminumBarLengthsMm.none { kotlin.math.abs(it - clampedBarLen) < 1f }) {
                (state.availableAluminumBarLengthsMm + clampedBarLen).sortedDescending()
            } else {
                state.availableAluminumBarLengthsMm
            }
            state.copy(
                standardMaterialDimensionsConfig = config,
                standardAluminumBarLengthMm = clampedBarLen,
                availableAluminumBarLengthsMm = updatedBarLengths
            )
        }
    }

    fun saveCustomMelamineSheetSize(sheetSize: StandardMelamineSheetSize) {
        _uiState.update { state ->
            val exists = state.savedMelamineSheetSizes.any {
                kotlin.math.abs(it.lengthMm - sheetSize.lengthMm) < 2f &&
                    kotlin.math.abs(it.widthMm - sheetSize.widthMm) < 2f
            }
            if (exists) state
            else state.copy(savedMelamineSheetSizes = state.savedMelamineSheetSizes + sheetSize)
        }
    }

    // v1.17 — growth tour stage: null restores the full kitchen.
    fun setGrowthStage(count: Int?) {
        _uiState.update { it.copy(growthShownCount = count) }
    }

    fun updateLightingSimulation(
        sunAzimuthDeg: Float = _uiState.value.sunAzimuthDeg,
        sunElevationDeg: Float = _uiState.value.sunElevationDeg,
        artificialLightIntensity: Float = _uiState.value.artificialLightIntensity
    ) {
        _uiState.update {
            it.copy(
                sunAzimuthDeg = sunAzimuthDeg.coerceIn(-180f, 180f),
                sunElevationDeg = sunElevationDeg.coerceIn(5f, 88f),
                artificialLightIntensity = artificialLightIntensity.coerceIn(0f, 1.5f)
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
    ) {
        val updatedElements = _uiState.value.project.elements.map { elem ->
            if (elem.id == elementId) {
                elem.copy(
                    material = cabinetMaterial ?: elem.material,
                    countertopMaterial = countertopMaterial ?: elem.countertopMaterial
                )
            } else elem
        }
        _uiState.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                selectedElementIds = setOf(elementId)
            )
        }
    }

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
                currentUserDisplayName = "ضيف",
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
                _uiState.update { it.copy(cloudSyncStatusMessage = "تنبيه مزامنة السحابة: ${e.localizedMessage ?: "تعذر الاتصال"}") }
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
            _uiState.update { it.copy(cloudSyncStatusMessage = "يرجى تسجيل الدخول بحساب Google أولاً للمزامنة السحابية") }
            return
        }
        val repo = firestoreRepository ?: return
        val currentProj = _uiState.value.project
        val titleToSave = customTitle?.takeIf { it.isNotBlank() } ?: currentProj.name
        val sanitizedDesignId = currentProj.id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(96).ifEmpty {
            "design_${System.currentTimeMillis()}"
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isCloudSyncing = true, cloudSyncStatusMessage = "جاري حفظ التصميم ومكونات المطبخ في سحابة Firestore...") }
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
                        cloudSyncStatusMessage = "تم حفظ المطبخ '${updatedProject.name}' ومكوناته (${updatedProject.elements.size}) في Firestore بنجاح ✓"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudSyncing = false,
                        cloudSyncStatusMessage = "فشل الحفظ السحابي: ${e.localizedMessage ?: "خطأ في الشبكة"}"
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
                        cloudSyncStatusMessage = "تم استرجاع التصميم '${cloudDesign.title}' من حسابك السحابي بنجاح ✓"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(cloudSyncStatusMessage = "تعذر قراءة بيانات التصميم السحابي: ${e.localizedMessage}")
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
                    it.copy(cloudSyncStatusMessage = "تم حذف التصميم من السحابة بنجاح")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(cloudSyncStatusMessage = "تعذر حذف التصميم السحابي: ${e.localizedMessage}")
                }
            }
        }
    }
}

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
import com.example.core.filament.live.PhotorealQuality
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
import com.example.core.filament.SolarPosition
import com.example.core.filament.live.FilamentLiveSceneMapper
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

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

/**
 * Phase C Slice 4 — dialog consolidation (audit F18: 31 -> 17).
 *
 * Related dialogs merged into 9 tabbed hubs; each hub entry carries the tab
 * to open, so every old entry point still opens its dialog on the right tab.
 * The full legacy -> hub mapping lives in [DialogMergeMap] and is asserted
 * by DialogConsolidationTest. `Templates` is gone: it was a dead entry —
 * nothing ever opened it (the templates AlertDialog opens directly from
 * the bottom bar via `showTemplatesDialog` in KitchenStudioScreen).
 */
sealed class ActiveDialog {
    // Standalone dialogs (8)
    data object Catalog : ActiveDialog()
    data object RoomSettings : ActiveDialog()
    data object Materials : ActiveDialog()
    data object Layers : ActiveDialog()
    data object SketchCanvas : ActiveDialog()
    data object ExportStudio : ActiveDialog()
    data object ErgonomicInspector : ActiveDialog()
    data object GrowthTour : ActiveDialog()
    // Merged hubs (9): calculator + bar nesting + sheet nesting + cut list + BOM
    data class MaterialsHub(val tab: MaterialsHubTab = MaterialsHubTab.CALCULATOR) : ActiveDialog()
    // Render studio + cinematic pro
    data class RenderHub(val tab: RenderHubTab = RenderHubTab.RENDER_STUDIO) : ActiveDialog()
    // Global studio + global options
    data class GlobalHub(val tab: GlobalHubTab = GlobalHubTab.STUDIO) : ActiveDialog()
    // Projects manager + auto-save settings
    data class ProjectsHub(val tab: ProjectsHubTab = ProjectsHubTab.PROJECTS) : ActiveDialog()
    // Parametric cabinet + photo cabinet designer
    data class CabinetHub(val tab: CabinetHubTab = CabinetHubTab.PARAMETRIC) : ActiveDialog()
    // Smart layout + smart tiling + water & electric
    data class SmartHub(val tab: SmartHubTab = SmartHubTab.LAYOUT) : ActiveDialog()
    // Model importer + perspective (AR camera) overlay
    data class ImportHub(val tab: ImportHubTab = ImportHubTab.IMPORTER) : ActiveDialog()
    // Smart accessories + cabinet filler tool
    data class AccessoriesHub(val tab: AccessoriesHubTab = AccessoriesHubTab.ACCESSORIES) : ActiveDialog()
    // Gemini AI designer + kitchen media
    data class AiMediaHub(val tab: AiMediaHubTab = AiMediaHubTab.GEMINI) : ActiveDialog()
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
    // Phase B Slice 3 — Filament live view flag (persisted in DataStore,
    // default false = old Canvas view). Flipped by the "Filament" chip.
    val isFilamentLiveEnabled: Boolean = false,
    // Phase F Slice 1 — photoreal quality tier (persisted in DataStore,
    // default MEDIUM). Cycled by the quality chip in Viewport3D.
    val photorealQuality: PhotorealQuality = PhotorealQuality.MEDIUM,
    // Phase F Slice 4 — DOF user toggle (persisted in DataStore,
    // default true). Flipped by the DOF chip in Viewport3D; DOF is
    // really on only on HIGH with this true.
    val dofEnabled: Boolean = true,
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
    // Phase D Slice 3 — one-shot locale-switch request: raised only AFTER
    // the new language has been PERSISTED (never before), consumed by
    // MainActivity which clears it and recreates the Activity so resources
    // re-resolve in the new language. Null = no switch pending. The
    // ViewModel survives the recreate, so the current project (Room-backed
    // uiState.project) is untouched by the switch.
    val localeRecreateRequest: AppLanguage? = null,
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
    /**
     * Phase B Slice 5 — live-view sun intensity in lux. Day presets
     * and cinematic moods drive it; the night preset sets 0, which
     * switches the Filament sun (and its shadows) off entirely, so
     * only the LEDs remain. Kept in sync with
     * [FilamentLiveSceneMapper.SUN_INTENSITY_LUX].
     */
    val sunIntensityLux: Float = FilamentLiveSceneMapper.SUN_INTENSITY_LUX,
    /**
     * Phase B Slice 5 — sun location for the NOAA daylight model,
     * restored from persisted settings (Amman by default, the
     * region's reference city after a region pick).
     */
    val sunLatitudeDeg: Float = SolarPosition.DEFAULT_LATITUDE_DEG,
    val sunLongitudeDeg: Float = SolarPosition.DEFAULT_LONGITUDE_DEG,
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

/**
 * Phase E step 6 sub-slice 5 — first per-domain slice of the 121-field
 * [KitchenEditorUiState]: the camera domain. Camera-only consumers (the
 * navigation overlay, the cinematic camera tab, the options tab's auto-rotate
 * switch) receive this instead of the whole UiState, so they stop
 * recomposing when a project/selection/material field changes. The
 * [KitchenEditorViewModel.cameraState] flow emits a new instance only when
 * one of these 14 fields changes (StateFlow distinctUntilChanged on the
 * data-class equals), which is what makes the narrowing real rather than
 * cosmetic. VR toggle fields stay in the UiState — they are not camera pose.
 */
data class CameraState(
    val cameraMode: CameraMode,
    val cameraYaw: Float,
    val cameraPitch: Float,
    val cameraZoom: Float,
    val cameraPanX: Float,
    val cameraPanY: Float,
    val walkCameraPosition: Vector3,
    val walkLookYaw: Float,
    val walkLookPitch: Float,
    val isWalkSprinting: Boolean,
    val walkCollisionFeedback: String?,
    val isCameraTweening: Boolean,
    val isCameraAutoRotate: Boolean,
    val activeCameraPreset: CameraNavigationPreset?
)

/** Camera-domain projection of a [KitchenEditorUiState]. */
val KitchenEditorUiState.cameraState: CameraState
    get() = CameraState(
        cameraMode = cameraMode,
        cameraYaw = cameraYaw,
        cameraPitch = cameraPitch,
        cameraZoom = cameraZoom,
        cameraPanX = cameraPanX,
        cameraPanY = cameraPanY,
        walkCameraPosition = walkCameraPosition,
        walkLookYaw = walkLookYaw,
        walkLookPitch = walkLookPitch,
        isWalkSprinting = isWalkSprinting,
        walkCollisionFeedback = walkCollisionFeedback,
        isCameraTweening = isCameraTweening,
        isCameraAutoRotate = isCameraAutoRotate,
        activeCameraPreset = activeCameraPreset
    )

/**
 * Slice 8 (v2.0 Phase A) — ProjectStateHolder: owns the editor state.
 *
 * The ViewModel used to own the 82-field [KitchenEditorUiState], the
 * StateFlow, the drag-settle debouncer and the settled-project block
 * (validation + BOM + cost + Room write) in one 4,025-line file. The
 * holder now owns exactly that state machinery; the ViewModel keeps its
 * exact public API and delegates to it, and feature controllers
 * (Materials / Camera / GlobalSettings) mutate state through
 * [stateFlow]. Same package as the ViewModel, so the UiState types
 * keep their fully-qualified names and every caller compiles unchanged.
 *
 * The project-change collector (slice 5 debounce) starts in init: every
 * new project is handed to the settle debouncer, which persists after
 * 400 ms of quiet, or immediately via [flushSettleNow] on drag-end.
 */
class ProjectStateHolder(
    private val scope: CoroutineScope,
    private val repository: KitchenProjectRepository,
    private val autoSaveManager: ProjectAutoSaveManager,
    initialProject: KitchenProject = KitchenProjectRepositoryImpl.createLShapedTemplate(),
    // Optional locale-aware resolver for ergonomic issue text (Batch 11).
    // Null = Arabic fallback literals (initial state stays Arabic until the
    // first ViewModel re-validation or region-change refresh).
    val resolve: ((Int, Array<out Any>) -> String)? = null,
    // Phase E step 6 sub-slice 6 — clear-surviving scope for the onCleared
    // flush: viewModelScope is cancelled as part of ViewModel clearing, so a
    // flush launched in it from onCleared would die before the Room write.
    // This scope exists only to let that one flush land; it is cancelled
    // once the flush completes (see flushPendingOnCleared). Injectable so
    // tests can pass a TestScope sharing the virtual clock.
    private val flushScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    internal val stateFlow = MutableStateFlow(KitchenEditorUiState(project = initialProject))
    val state: StateFlow<KitchenEditorUiState> = stateFlow.asStateFlow()
    val value: KitchenEditorUiState get() = stateFlow.value
    fun update(transform: (KitchenEditorUiState) -> KitchenEditorUiState) {
        stateFlow.update(transform)
    }

    // Slice 5 (v2.0 Phase A) — drag settle debouncer: the live drag path
    // only updates in-memory state per pointer-move event; the project
    // collector below hands each new project to this debouncer instead of
    // writing Room immediately. One Job, rescheduled per event; persists
    // after 400 ms of quiet, or immediately on commitTransformCommand
    // (drag-end / commit-on-release) via flushSettleNow.
    private val projectSettleDebouncer = ProjectSettleDebouncer(
        scope = scope,
        onSettled = { proj -> settleProject(proj) },
        flushScope = flushScope
    )

    init {
        scope.launch {
            stateFlow
                .map { it.project }
                .distinctUntilChanged()
                .collect { proj -> projectSettleDebouncer.onProjectChanged(proj) }
        }
    }

    fun flushSettleNow(project: KitchenProject) {
        projectSettleDebouncer.flushNow(project)
    }

    /** True while a project change is waiting out its 400 ms settle window. */
    fun hasPendingSettle(): Boolean = projectSettleDebouncer.hasPendingProject()

    /**
     * Phase E step 6 sub-slice 6 — called from ViewModel.onCleared: if a
     * non-drag edit is still inside its 400 ms settle window when the editor
     * is torn down, persist it NOW instead of letting the pending write die
     * with the process. No-op when nothing is pending. The flush runs in
     * [flushScope] (NOT viewModelScope, which is cancelled right after
     * onCleared returns), carrying the freshest project from the state —
     * the same freshest-wins rule as the drag-end flush. The flush scope is
     * cancelled once the flush lands so no idle scope outlives the ViewModel.
     */
    fun flushPendingOnCleared() {
        if (!projectSettleDebouncer.hasPendingProject()) return
        val job = projectSettleDebouncer.flushNow(stateFlow.value.project) ?: return
        job.invokeOnCompletion { flushScope.coroutineContext[Job]?.cancel() }
    }

    internal fun currentCameraState(): SavedCameraState {
        val s = stateFlow.value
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

    // Slice 5 — the settled-project block: runs ONCE per settle window (or on
    // drag-end flush), never per drag event. Ergonomic validation AND the
    // BOM/cost recompute both run on Dispatchers.Default so they can never
    // block a drag frame on Main; only the lightweight stateFlow.update and the
    // single Room write happen back on the caller's (Main) context. Note the
    // stateFlow.update here only touches validationReport/billOfMaterials/
    // costDistribution, so the `map { it.project }` collector above does not
    // re-fire on it.
    /**
     * Phase D Slice 4 — re-run ergonomic validation of the current project
     * with [region]'s thresholds (walkway minimum) and publish the fresh
     * report, so a region pick never leaves stale validation results on
     * screen. Applies only while [region] is still the active region, so
     * a newer pick supersedes a slow validation instead of overwriting it.
     */
    fun refreshValidation(region: KitchenRegion) {
        scope.launch {
            val proj = stateFlow.value.project
            val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                ErgonomicValidationEngine.validateProject(proj, region, resolve)
            }
            if (stateFlow.value.kitchenRegion == region) {
                stateFlow.update { it.copy(validationReport = report) }
            }
        }
    }

    private suspend fun settleProject(proj: KitchenProject) {
        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            ErgonomicValidationEngine.validateProject(proj, stateFlow.value.kitchenRegion, resolve)
        }
        val (updatedBom, costDist) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val bom = repository.generateBillOfMaterials(proj, stateFlow.value.enabledAccessoryIds)
            val cost = KitchenCostCalculator.calculateProjectCostDistribution(
                project = proj,
                accessoriesCostUsd = bom.accessoriesEstimatedCostUsd.toDouble()
            )
            bom to cost
        }
        stateFlow.update {
            it.copy(
                validationReport = report,
                billOfMaterials = updatedBom,
                costDistribution = costDist
            )
        }
        repository.updateProject(proj)
        autoSaveManager.onProjectStateModified(proj, currentCameraState())
    }
}

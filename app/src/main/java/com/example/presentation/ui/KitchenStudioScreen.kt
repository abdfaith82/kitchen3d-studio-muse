package com.example.presentation.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.camera.CameraMode
import com.example.core.camera.CameraNavigationPreset
import com.example.core.i18n.RegionCurrency
import com.example.domain.model.ElementCategory
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.presentation.viewmodel.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KitchenStudioScreen(
    viewModel: KitchenEditorViewModel,
    onSignOut: (() -> Unit)? = null,
    onUpgradeToAccount: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val cameraState by viewModel.cameraState.collectAsState()
    // v2.0 Phase C Slice 5 (audit F15) — the sidebar is anchored at
    // Alignment.CenterStart (right in RTL, left in LTR); its slide offset
    // sign follows the layout direction so it always enters from its own side.
    val layoutDirection = LocalLayoutDirection.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.triggerLifecycleAutoSave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    var showTemplatesDialog by remember { mutableStateOf(false) }
    // v1.14 — the template waiting for confirmation (id + title).
    var pendingTemplate by remember { mutableStateOf<Pair<String, String>?>(null) }
    // v1.16 — the smart layout waiting for confirmation (config + elements).
    var pendingSmartLayout by remember {
        mutableStateOf<Pair<com.example.core.geometry.SmartLayoutEngine.SmartLayoutConfig, List<KitchenElement>>?>(null)
    }
    var exportStudioInitialTab by remember { mutableStateOf(ExportTab.PDF_BLUEPRINT) }

    // Phase C Slice 1 — single dispatcher for every top-bar action (see
    // TopBarActions.kt). Each branch performs exactly what the old
    // IconButton in the top bar did: same ViewModel call / same dialog.
    val handleTopBarAction: (String) -> Unit = { id ->
        when (id) {
            TopBarActionIds.UNDO -> viewModel.undo()
            TopBarActionIds.REDO -> viewModel.redo()
            TopBarActionIds.CLEAN_CANVAS -> viewModel.toggleCleanCanvasMode()
            TopBarActionIds.LIVE_COST_BADGE, TopBarActionIds.BILL_OF_MATERIALS -> viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.BILL_OF_MATERIALS))
            TopBarActionIds.PROJECTS_MANAGER -> viewModel.openProjectsManager()
            TopBarActionIds.UPGRADE_TO_ACCOUNT -> onUpgradeToAccount?.invoke()
            TopBarActionIds.SIGN_OUT -> onSignOut?.invoke()
            TopBarActionIds.TOGGLE_SIDEBAR -> viewModel.toggleCollapsibleSidebar()
            TopBarActionIds.GEMINI_AI_DESIGNER -> viewModel.openDialog(ActiveDialog.AiMediaHub(AiMediaHubTab.GEMINI))
            TopBarActionIds.SMART_ACCESSORIES -> viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.ACCESSORIES))
            TopBarActionIds.UNIT_SYSTEM_TOGGLE -> viewModel.toggleUnitSystem()
            TopBarActionIds.CABINET_FILLER -> viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER))
            TopBarActionIds.ALU_MELAMINE_CALCULATOR -> viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.CALCULATOR))
            TopBarActionIds.ALUMINUM_BAR_NESTING -> viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.BAR_NESTING))
            TopBarActionIds.VIEW_MODE_3D -> viewModel.setViewMode(ViewMode.PERSPECTIVE_3D)
            TopBarActionIds.VIEW_MODE_2D -> viewModel.setViewMode(ViewMode.FLOORPLAN_2D)
            TopBarActionIds.VIEW_MODE_SPLIT -> viewModel.setViewMode(ViewMode.SPLIT_VIEW)
            TopBarActionIds.SKETCH_CANVAS -> viewModel.openDialog(ActiveDialog.SketchCanvas)
            TopBarActionIds.PERSPECTIVE_OVERLAY -> viewModel.openDialog(ActiveDialog.ImportHub(ImportHubTab.PERSPECTIVE))
            TopBarActionIds.MODEL_IMPORTER -> viewModel.openDialog(ActiveDialog.ImportHub(ImportHubTab.IMPORTER))
            TopBarActionIds.PARAMETRIC_CABINET -> viewModel.openDialog(ActiveDialog.CabinetHub(CabinetHubTab.PARAMETRIC))
            TopBarActionIds.SMART_LAYOUT -> viewModel.openDialog(ActiveDialog.SmartHub(SmartHubTab.LAYOUT))
            TopBarActionIds.SMART_TILING -> viewModel.openDialog(ActiveDialog.SmartHub(SmartHubTab.TILING))
            TopBarActionIds.GROWTH_TOUR -> viewModel.openDialog(ActiveDialog.GrowthTour)
            TopBarActionIds.WATER_ELECTRIC -> viewModel.openDialog(ActiveDialog.SmartHub(SmartHubTab.WATER_ELECTRIC))
            TopBarActionIds.CUT_LIST -> viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.CUT_LIST))
            TopBarActionIds.NESTING_OPTIMIZER -> viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.NESTING_OPTIMIZER))
            TopBarActionIds.RENDER_STUDIO -> viewModel.openDialog(ActiveDialog.RenderHub(RenderHubTab.RENDER_STUDIO))
            TopBarActionIds.CINEMATIC_PRO -> viewModel.openDialog(ActiveDialog.RenderHub(RenderHubTab.CINEMATIC_PRO))
            TopBarActionIds.GLOBAL_STUDIO -> viewModel.openDialog(ActiveDialog.GlobalHub(GlobalHubTab.STUDIO))
            TopBarActionIds.GLOBAL_OPTIONS -> viewModel.openDialog(ActiveDialog.GlobalHub(GlobalHubTab.OPTIONS))
            TopBarActionIds.EXPORT_JSON -> {
                exportStudioInitialTab = ExportTab.JSON_DATA
                viewModel.openDialog(ActiveDialog.ExportStudio)
            }
            TopBarActionIds.EXPORT_STUDIO -> {
                exportStudioInitialTab = ExportTab.PDF_BLUEPRINT
                viewModel.openDialog(ActiveDialog.ExportStudio)
            }
        }
    }

    // External Menu Drag-and-Drop State (from Sidebar or Top Visual Bar directly into 3D/2D Workspace)
    var draggingCatalogType by remember { mutableStateOf<KitchenElementType?>(null) }
    var dragFingerRootOffset by remember { mutableStateOf<Offset?>(null) }
    var dragResolvedWorldCoord by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var workspaceRootOrigin by remember { mutableStateOf(Offset.Zero) }

    val handleStartExternalDrag: (KitchenElementType, Offset) -> Unit = { type, rootPt ->
        draggingCatalogType = type
        dragFingerRootOffset = rootPt
    }
    val handleUpdateExternalDrag: (Offset) -> Unit = { rootPt ->
        dragFingerRootOffset = rootPt
    }
    val handleEndExternalDrag: () -> Unit = {
        val droppedType = draggingCatalogType
        val droppedCoord = dragResolvedWorldCoord
        draggingCatalogType = null
        dragFingerRootOffset = null
        dragResolvedWorldCoord = null
        if (droppedType != null) {
            if (droppedCoord != null) {
                viewModel.placeFurnitureAtCoordinate(droppedCoord.first, droppedCoord.second, droppedType)
            } else {
                viewModel.addElement(droppedType)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppColors.BackgroundDeepest,
        topBar = {
            TopAppBar(
                title = {
                    Column(
                        modifier = Modifier
                            .clickable { viewModel.openProjectsManager() }
                            .semantics { role = Role.Button }
                            .padding(vertical = 4.dp)
                            .testTag("top_bar_project_title_btn")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Kitchen3D Studio",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = AppColors.AccentDark.copy(alpha = 0.25f)
                            ) {
                                Text(
                                    text = "100% Offline CAD",
                                    color = AppColors.Accent,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.FolderSpecial,
                                contentDescription = null,
                                tint = AppColors.Accent,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = state.project.name,
                                fontSize = 11.sp,
                                color = AppColors.TextSecondary
                            )
                            Icon(
                                Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = AppColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                },
                actions = {
                    // Phase C Slice 1 — top bar redesign (audit F1): at most 4 core
                    // controls in the bar + an overflow menu (⋮) holding every other
                    // action. The full action list lives in TopBarActions.kt and is
                    // guarded by TopBarActionsTest (old 34 == core 4 + menu 30).
                    val topBarActions = buildTopBarActions(
                        TopBarActionInput(
                            canUndo = state.undoRedoState.canUndo,
                            canRedo = state.undoRedoState.canRedo,
                            isCleanCanvasMode = state.isCleanCanvasMode,
                            isSidebarOpen = state.isCollapsibleSidebarOpen,
                            isMetric = state.unitSystem == com.example.core.units.MeasurementUnitSystem.METRIC,
                            viewMode = state.viewMode,
                            isGuestMode = state.isGuestMode,
                            hasSignOut = onSignOut != null,
                            hasUpgrade = onUpgradeToAccount != null
                        ),
                        onAction = handleTopBarAction
                    )

                    // Core: live total-cost badge (status control, kept in the bar;
                    // tap opens the bill of materials, as before).
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = AppColors.SuccessDeep,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Success),
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .clickable { handleTopBarAction(TopBarActionIds.LIVE_COST_BADGE) }
                            .semantics { role = Role.Button }
                            .testTag("top_bar_live_total_cost_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.PieChart,
                                contentDescription = stringResource(R.string.main_cost_distribution_desc),
                                tint = AppColors.SuccessLight,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = RegionCurrency.formatCost(state.costDistribution.totalCostUsd, state.kitchenRegion),
                                color = AppColors.SuccessLight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Core IconButtons: Undo, Redo, Clean Canvas (from the list).
                    for (descriptor in topBarActions) {
                        if (!descriptor.isCore || descriptor.id == TopBarActionIds.LIVE_COST_BADGE) continue
                        val coreLabelRes = descriptor.labelRes
                        val coreLabel = if (coreLabelRes != null) stringResource(coreLabelRes) else descriptor.labelText.orEmpty()
                        IconButton(
                            onClick = descriptor.onClick,
                            enabled = descriptor.enabled,
                            modifier = Modifier.testTag(descriptor.testTag)
                        ) {
                            Icon(
                                descriptor.icon,
                                contentDescription = coreLabel,
                                tint = descriptor.tint
                            )
                        }
                    }

                    // Overflow menu (⋮): every remaining action.
                    var overflowExpanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.testTag("top_bar_overflow_btn")
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.main_overflow_menu_desc),
                                tint = Color.White
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = AppColors.Background
                        ) {
                            for (descriptor in topBarActions) {
                                if (descriptor.isCore || !descriptor.visible) continue
                                val menuLabelRes = descriptor.labelRes
                                val menuLabel = if (menuLabelRes != null) stringResource(menuLabelRes) else descriptor.labelText.orEmpty()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = menuLabel,
                                            color = Color.White,
                                            fontSize = 13.sp
                                        )
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        descriptor.onClick()
                                    },
                                    leadingIcon = {
                                        Icon(descriptor.icon, contentDescription = null, tint = descriptor.tint)
                                    },
                                    trailingIcon = if (descriptor.selected) {
                                        {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                tint = AppColors.SuccessLight
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    enabled = descriptor.enabled,
                                    modifier = Modifier.testTag("top_bar_overflow_item_${descriptor.id}")
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AppColors.Background
                )
            )
        },
        bottomBar = {
            // Bottom Studio Bar
            Surface(
                color = AppColors.Background,
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BottomStudioAction(
                        icon = Icons.Default.AddBox,
                        label = stringResource(R.string.main_bottom_catalog),
                        tag = "btn_open_catalog",
                        onClick = { viewModel.openDialog(ActiveDialog.Catalog) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.PhotoCameraFront,
                        label = stringResource(R.string.main_bottom_cabinet_360),
                        tag = "btn_open_photo_cabinet_designer",
                        onClick = { viewModel.openDialog(ActiveDialog.CabinetHub(CabinetHubTab.PHOTO)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.AutoAwesome,
                        label = stringResource(R.string.main_bottom_gemini),
                        tag = "btn_open_gemini_ai_designer",
                        onClick = { viewModel.openDialog(ActiveDialog.AiMediaHub(AiMediaHubTab.GEMINI)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Movie,
                        label = stringResource(R.string.main_bottom_media),
                        tag = "btn_open_kitchen_media",
                        onClick = { viewModel.openDialog(ActiveDialog.AiMediaHub(AiMediaHubTab.MEDIA)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Build,
                        label = stringResource(R.string.main_bottom_accessories),
                        tag = "btn_open_smart_accessories",
                        onClick = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.ACCESSORIES)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.ViewColumn,
                        label = stringResource(R.string.main_bottom_filler),
                        tag = "btn_open_cabinet_filler",
                        onClick = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Calculate,
                        label = stringResource(R.string.main_bottom_aluminum),
                        tag = "btn_open_alu_melamine_calc",
                        onClick = { viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.CALCULATOR)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Straighten,
                        label = stringResource(R.string.main_bottom_bar_nesting),
                        tag = "btn_open_alu_bar_nesting",
                        onClick = { viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.BAR_NESTING)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Gesture,
                        label = stringResource(R.string.main_bottom_sketch),
                        tag = "btn_open_sketch",
                        onClick = { viewModel.openDialog(ActiveDialog.SketchCanvas) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.CameraEnhance,
                        label = stringResource(R.string.main_bottom_render),
                        tag = "btn_open_render_4k",
                        onClick = { viewModel.openDialog(ActiveDialog.RenderHub(RenderHubTab.RENDER_STUDIO)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.PhotoCamera,
                        label = stringResource(R.string.main_bottom_camera),
                        tag = "btn_open_ar_overlay",
                        onClick = { viewModel.openDialog(ActiveDialog.ImportHub(ImportHubTab.PERSPECTIVE)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Palette,
                        label = stringResource(R.string.main_bottom_materials),
                        tag = "btn_open_materials",
                        onClick = { viewModel.openDialog(ActiveDialog.Materials) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.FolderOpen,
                        label = stringResource(R.string.main_bottom_import),
                        tag = "btn_open_importer",
                        onClick = { viewModel.openDialog(ActiveDialog.ImportHub(ImportHubTab.IMPORTER)) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.MeetingRoom,
                        label = stringResource(R.string.main_bottom_room),
                        tag = "btn_open_room",
                        onClick = { viewModel.openDialog(ActiveDialog.RoomSettings) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.Layers,
                        label = stringResource(R.string.main_bottom_layers),
                        tag = "btn_open_layers",
                        onClick = { viewModel.openDialog(ActiveDialog.Layers) }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.DataObject,
                        label = stringResource(R.string.main_bottom_export_json),
                        tag = "btn_open_json_export",
                        onClick = {
                            exportStudioInitialTab = ExportTab.JSON_DATA
                            viewModel.openDialog(ActiveDialog.ExportStudio)
                        }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.FolderSpecial,
                        label = stringResource(R.string.main_bottom_projects),
                        tag = "btn_open_projects_manager",
                        onClick = { viewModel.openProjectsManager() }
                    )
                    BottomStudioAction(
                        icon = Icons.Default.DashboardCustomize,
                        label = stringResource(R.string.main_bottom_templates),
                        tag = "btn_open_templates",
                        onClick = { showTemplatesDialog = true }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .onGloballyPositioned { coords ->
                    workspaceRootOrigin = coords.positionInRoot()
                }
        ) {
            // Viewport Rendering Canvas (3D, 2D, or Split)
            when (state.viewMode) {
                ViewMode.PERSPECTIVE_3D -> {
                    Viewport3D(
                        state = state,
                        cameraState = cameraState,
                        onOrbit = { dyaw, dpitch -> viewModel.updateCameraOrbit(dyaw, dpitch) },
                        onZoom = { factor -> viewModel.updateCameraZoom(factor) },
                        onSelectElement = { id -> viewModel.selectElement(id) },
                        onMoveSelected = { dx, dy, dz -> viewModel.moveSelected(dx, dy, dz) },
                        onMoveElementToPosition = { id, targetPos ->
                            viewModel.moveElementToTargetPosition(id, targetPos)
                        },
                        onCommitTransform = { id, pos, rot, dims ->
                            viewModel.commitTransformCommand(id, pos, rot, dims)
                        },
                        onPlaceFurnitureAt = { xMm, zMm ->
                            viewModel.placeFurnitureAtCoordinate(xMm, zMm)
                        },
                        onResizeSelected = { id, newW, newH, newD ->
                            val elem = state.project.elements.find { it.id == id }
                            if (elem != null) {
                                viewModel.setExactNumericTransform(
                                    elementId = id,
                                    posX = elem.position.x,
                                    posY = elem.position.y,
                                    posZ = elem.position.z,
                                    rotY = elem.rotationY,
                                    dimW = newW,
                                    dimH = newH,
                                    dimD = newD
                                )
                            }
                        },
                        onPan = { dx, dy -> viewModel.updateCameraPan(dx, dy) },
                        onWalkMovement = { fwd, strafe -> viewModel.updateWalkMovement(fwd, strafe) },
                        onWalkLook = { dyaw, dpitch -> viewModel.updateWalkLook(dyaw, dpitch) },
                        onPresetSelected = { preset -> viewModel.animateCameraToPreset(preset) },
                        onToggleSprint = { viewModel.toggleWalkSprint() },
                        onExitWalk = { viewModel.setCameraMode(CameraMode.ORBIT) },
                        onResetPan = { viewModel.resetCameraPan() },
                        onOpenFillerTool = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER)) },
                        onOpenRenderStudio = { viewModel.openDialog(ActiveDialog.RenderHub(RenderHubTab.RENDER_STUDIO)) },
                        onToggleVrGyro = { viewModel.toggleVrGyroMode() },
                        onToggleVrSplit = { viewModel.toggleVrStereoscopicSplit() },
                        onToggleVrAutoWalk = { viewModel.toggleVrAutoWalk() },
                        onToggleVrCameraSensor = { viewModel.toggleVrCameraSensorMode() },
                        onUpdateVrCameraSensitivity = { sens -> viewModel.updateVrCameraSensitivity(sens) },
                        onUpdateVrCameraSubMode = { subMode -> viewModel.updateVrCameraSubMode(subMode) },
                        onUpdateLightingSimulation = { az, el, intensity, sunLux ->
                            viewModel.updateLightingSimulation(az, el, intensity, sunLux)
                        },
                        onChangeWallFinish = { mat -> viewModel.changeWallFinish(mat) },
                        onChangeFloorMaterial = { mat -> viewModel.changeFloorMaterial(mat) },
                        onApplyCabinetFinishToAll = { mat -> viewModel.applyCabinetFinishToAllElements(mat) },
                        filamentLiveEnabled = state.isFilamentLiveEnabled,
                        onToggleFilamentLive = { viewModel.setFilamentLiveEnabled(!state.isFilamentLiveEnabled) },
                        externalDragType = draggingCatalogType,
                        externalDragRootOffset = dragFingerRootOffset,
                        onExternalDragWorldUpdate = { xMm, zMm ->
                            dragResolvedWorldCoord = Pair(xMm, zMm)
                        }
                    )
                }
                ViewMode.FLOORPLAN_2D -> {
                    Viewport2D(
                        state = state,
                        onSelectElement = { id -> viewModel.selectElement(id) },
                        onClearSelection = { viewModel.clearSelection() },
                        onMoveSelected = { dx, dy, dz -> viewModel.moveSelected(dx, dy, dz) },
                        onMoveElementToPosition = { id, targetPos, stepMm ->
                            viewModel.moveElementToTargetPosition(id, targetPos, snapStepMm = stepMm)
                        },
                        onCommitTransform = { id, pos, rot, dims ->
                            viewModel.commitTransformCommand(id, pos, rot, dims)
                        },
                        onPlaceFurnitureAt = { xMm, zMm ->
                            viewModel.placeFurnitureAtCoordinate(xMm, zMm)
                        },
                        onResizeSelected = { id, newW, newH, newD ->
                            val elem = state.project.elements.find { it.id == id }
                            if (elem != null) {
                                viewModel.setExactNumericTransform(
                                    elementId = id,
                                    posX = elem.position.x,
                                    posY = elem.position.y,
                                    posZ = elem.position.z,
                                    rotY = elem.rotationY,
                                    dimW = newW,
                                    dimH = newH,
                                    dimD = newD
                                )
                            }
                        },
                        onUndo = { viewModel.undo() },
                        onRedo = { viewModel.redo() },
                        onUndoToStep = { steps -> viewModel.undoSteps(steps) },
                        onRedoToStep = { steps -> viewModel.redoSteps(steps) },
                        onRotateSelected = { delta -> viewModel.rotateSelected(delta) },
                        onDeleteSelected = { viewModel.deleteSelectedElements() },
                        onDuplicateSelected = { viewModel.duplicateSelectedElements() },
                        onAlignSelectedToWall = { side -> viewModel.alignSelectedFlushToWall(side) },
                        onApplyRoomLayoutShape = { shape -> viewModel.applyRoomLayoutShape(shape) },
                        onExportFloorPlanDxf = { viewModel.openDialog(ActiveDialog.ExportStudio) },
                        onOpenFillerTool = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER)) },
                        externalDragType = draggingCatalogType,
                        externalDragRootOffset = dragFingerRootOffset,
                        onExternalDragWorldUpdate = { xMm, zMm ->
                            dragResolvedWorldCoord = Pair(xMm, zMm)
                        }
                    )
                }
                ViewMode.SPLIT_VIEW -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Viewport3D(
                            state = state,
                            cameraState = cameraState,
                            onOrbit = { dyaw, dpitch -> viewModel.updateCameraOrbit(dyaw, dpitch) },
                            onZoom = { factor -> viewModel.updateCameraZoom(factor) },
                            onSelectElement = { id -> viewModel.selectElement(id) },
                            onMoveSelected = { dx, dy, dz -> viewModel.moveSelected(dx, dy, dz) },
                            onMoveElementToPosition = { id, targetPos ->
                                viewModel.moveElementToTargetPosition(id, targetPos)
                            },
                            onCommitTransform = { id, pos, rot, dims ->
                                viewModel.commitTransformCommand(id, pos, rot, dims)
                            },
                            onPlaceFurnitureAt = { xMm, zMm ->
                                viewModel.placeFurnitureAtCoordinate(xMm, zMm)
                            },
                            onResizeSelected = { id, newW, newH, newD ->
                                val elem = state.project.elements.find { it.id == id }
                                if (elem != null) {
                                    viewModel.setExactNumericTransform(
                                        elementId = id,
                                        posX = elem.position.x,
                                        posY = elem.position.y,
                                        posZ = elem.position.z,
                                        rotY = elem.rotationY,
                                        dimW = newW,
                                        dimH = newH,
                                        dimD = newD
                                    )
                                }
                            },
                            onPan = { dx, dy -> viewModel.updateCameraPan(dx, dy) },
                            onWalkMovement = { fwd, strafe -> viewModel.updateWalkMovement(fwd, strafe) },
                            onWalkLook = { dyaw, dpitch -> viewModel.updateWalkLook(dyaw, dpitch) },
                            onPresetSelected = { preset -> viewModel.animateCameraToPreset(preset) },
                            onToggleSprint = { viewModel.toggleWalkSprint() },
                            onExitWalk = { viewModel.setCameraMode(CameraMode.ORBIT) },
                            onResetPan = { viewModel.resetCameraPan() },
                            onOpenFillerTool = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER)) },
                            onOpenRenderStudio = { viewModel.openDialog(ActiveDialog.RenderHub(RenderHubTab.RENDER_STUDIO)) },
                            onToggleVrGyro = { viewModel.toggleVrGyroMode() },
                            onToggleVrSplit = { viewModel.toggleVrStereoscopicSplit() },
                            onToggleVrAutoWalk = { viewModel.toggleVrAutoWalk() },
                            onToggleVrCameraSensor = { viewModel.toggleVrCameraSensorMode() },
                            onUpdateVrCameraSensitivity = { sens -> viewModel.updateVrCameraSensitivity(sens) },
                            onUpdateVrCameraSubMode = { subMode -> viewModel.updateVrCameraSubMode(subMode) },
                            onUpdateLightingSimulation = { az, el, intensity, sunLux ->
                                viewModel.updateLightingSimulation(az, el, intensity, sunLux)
                            },
                            onChangeWallFinish = { mat -> viewModel.changeWallFinish(mat) },
                            onChangeFloorMaterial = { mat -> viewModel.changeFloorMaterial(mat) },
                            onApplyCabinetFinishToAll = { mat -> viewModel.applyCabinetFinishToAllElements(mat) },
                            filamentLiveEnabled = state.isFilamentLiveEnabled,
                            onToggleFilamentLive = { viewModel.setFilamentLiveEnabled(!state.isFilamentLiveEnabled) },
                            externalDragType = draggingCatalogType,
                            externalDragRootOffset = dragFingerRootOffset,
                            onExternalDragWorldUpdate = { xMm, zMm ->
                                dragResolvedWorldCoord = Pair(xMm, zMm)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        HorizontalDivider(color = AppColors.SurfaceVariant, thickness = 2.dp)
                        Viewport2D(
                            state = state,
                            onSelectElement = { id -> viewModel.selectElement(id) },
                            onMoveSelected = { dx, dy, dz -> viewModel.moveSelected(dx, dy, dz) },
                            onMoveElementToPosition = { id, targetPos, stepMm ->
                                viewModel.moveElementToTargetPosition(id, targetPos, snapStepMm = stepMm)
                            },
                            onCommitTransform = { id, pos, rot, dims ->
                                viewModel.commitTransformCommand(id, pos, rot, dims)
                            },
                            onPlaceFurnitureAt = { xMm, zMm ->
                                viewModel.placeFurnitureAtCoordinate(xMm, zMm)
                            },
                            onResizeSelected = { id, newW, newH, newD ->
                                val elem = state.project.elements.find { it.id == id }
                                if (elem != null) {
                                    viewModel.setExactNumericTransform(
                                        elementId = id,
                                        posX = elem.position.x,
                                        posY = elem.position.y,
                                        posZ = elem.position.z,
                                        rotY = elem.rotationY,
                                        dimW = newW,
                                        dimH = newH,
                                        dimD = newD
                                    )
                                }
                            },
                            onUndo = { viewModel.undo() },
                            onRedo = { viewModel.redo() },
                            onUndoToStep = { steps -> viewModel.undoSteps(steps) },
                            onRedoToStep = { steps -> viewModel.redoSteps(steps) },
                            onRotateSelected = { delta -> viewModel.rotateSelected(delta) },
                            onDeleteSelected = { viewModel.deleteSelectedElements() },
                            onDuplicateSelected = { viewModel.duplicateSelectedElements() },
                            onAlignSelectedToWall = { side -> viewModel.alignSelectedFlushToWall(side) },
                            onApplyRoomLayoutShape = { shape -> viewModel.applyRoomLayoutShape(shape) },
                            onExportFloorPlanDxf = { viewModel.openDialog(ActiveDialog.ExportStudio) },
                            onOpenFillerTool = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER)) },
                            externalDragType = draggingCatalogType,
                            externalDragRootOffset = dragFingerRootOffset,
                            onExternalDragWorldUpdate = { xMm, zMm ->
                                dragResolvedWorldCoord = Pair(xMm, zMm)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Section 1: Collapsible Slim Glassmorphic Sidebar (اللوحة الجانبية النحيفة القابلة للطي بضغطة زر واحدة)
            // v2.0 Phase C Slice 5 (audit F15) — slide from the panel's own side:
            // +it in RTL (panel is on the right), -it in LTR (panel is on the left).
            AnimatedVisibility(
                visible = state.isCollapsibleSidebarOpen,
                enter = slideInHorizontally(initialOffsetX = { sidebarSlideOffsetSign(layoutDirection) * it }),
                exit = slideOutHorizontally(targetOffsetX = { sidebarSlideOffsetSign(layoutDirection) * it }),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 8.dp, top = 76.dp, bottom = 76.dp)
            ) {
                CollapsibleSlimGlassSidebar(
                    state = state,
                    onQuickAddElement = { type -> viewModel.addElement(type) },
                    onUpdateSelectedDimensions = { id, newW, newH, newD ->
                        val elem = state.project.elements.find { it.id == id }
                        if (elem != null) {
                            viewModel.setExactNumericTransform(
                                elementId = id,
                                posX = elem.position.x,
                                posY = elem.position.y,
                                posZ = elem.position.z,
                                rotY = elem.rotationY,
                                dimW = newW,
                                dimH = newH,
                                dimD = newD
                            )
                        }
                    },
                    onToggleBackPanel = { enabled ->
                        viewModel.toggleSelectedCabinetBackPanel(enabled)
                    },
                    onHideSidebar = { viewModel.toggleCollapsibleSidebar() },
                    onStartExternalDrag = handleStartExternalDrag,
                    onUpdateExternalDrag = handleUpdateExternalDrag,
                    onEndExternalDrag = handleEndExternalDrag
                )
            }

            // Floating expand pill when sidebar is hidden (hidden in Clean Canvas mode)
            if (!state.isCollapsibleSidebarOpen && !state.isCleanCanvasMode) {
                Surface(
                    shape = RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp),
                    color = AppColors.Background.copy(alpha = 0.65f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clickable { viewModel.toggleCollapsibleSidebar() }
                        .semantics { role = Role.Button }
                        .testTag("expand_collapsible_sidebar_pill")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.main_show_sidebar_desc), tint = AppColors.Accent, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.main_dimensions), color = Color.White, fontSize = 11.sp)
                    }
                }
            }

            // Top Floating Toolbar (Collapsible by default so it NEVER covers the 3D/2D design)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FloatingEditorToolbar(
                    state = state,
                    onToggleWallCreation = { viewModel.toggleWallCreationMode() },
                    onToggleFurniturePlacement = { viewModel.toggleFurniturePlacementMode() },
                    onToggleDimensionSnapping = { viewModel.toggleSmartSnapping() },
                    onSelectPlacementType = { type -> viewModel.setActivePlacementType(type) },
                    onQuickAddFurniture = { type -> viewModel.addElement(type) },
                    onSelectWallSide = { side -> viewModel.setSelectedWallSide(side) },
                    onUpdateRoomDimensions = { w, d, h -> viewModel.updateRoomDimensions(w, d, h) },
                    onUpdateWallThickness = { thick -> viewModel.updateWallThickness(thick) },
                    onQuickAddOpening = { wallId, openingType ->
                        val wall = state.project.room.walls.find { it.id == wallId }
                        val defaultOffset = ((wall?.lengthMm ?: 3000f) * 0.4f).coerceAtLeast(300f)
                        val defaultWidth = if (openingType == com.example.domain.model.OpeningType.DOOR) 900f else 1200f
                        val defaultHeight = if (openingType == com.example.domain.model.OpeningType.DOOR) 2100f else 1100f
                        val defaultSill = if (openingType == com.example.domain.model.OpeningType.DOOR) 0f else 950f
                        viewModel.addWallOpening(wallId, openingType, defaultOffset, defaultWidth, defaultHeight, defaultSill)
                    },
                    onSetSnapThreshold = { threshold -> viewModel.setSnapThreshold(threshold) },
                    onOpenDialog = { dialog -> viewModel.openDialog(dialog) },
                    onToggleCollapsePanels = { viewModel.toggleControlPanelsCollapsed() },
                    onStartExternalDrag = handleStartExternalDrag,
                    onUpdateExternalDrag = handleUpdateExternalDrag,
                    onEndExternalDrag = handleEndExternalDrag
                )

                // Section 2 & 3 Safety Constraint / Red Collision & Ergonomic Clearance Banner
                val activeCollisionMsg = state.collisionResult?.takeIf { it.hasCollision }?.message
                val bannerMsg = activeCollisionMsg?.takeIf { it.isNotBlank() } ?: state.safetyConstraintBanner
                val isRedCollisionAlert = state.collisionResult?.hasCollision == true
                bannerMsg?.let { msg ->
                    if (!state.isCleanCanvasMode) {
                        Surface(
                            color = if (isRedCollisionAlert) AppColors.ErrorDeepest.copy(alpha = 0.92f) else AppColors.Background.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                width = if (isRedCollisionAlert) 1.5.dp else 1.dp,
                                color = if (isRedCollisionAlert) AppColors.Error else AppColors.Warning
                            ),
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 2.dp)
                                .testTag("safety_constraint_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (isRedCollisionAlert) Icons.Default.Warning else Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = if (isRedCollisionAlert) AppColors.Error else AppColors.WarningLight,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    msg,
                                    color = if (isRedCollisionAlert) AppColors.ErrorSoft else AppColors.WarningPale,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.main_dismiss_alert_desc),
                                    tint = AppColors.TextSecondary,
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable { viewModel.clearSafetyConstraintBanner() }
                                )
                            }
                        }
                    }
                }

                // Always show Auto-Save status badge in CAD planning sessions (and Ergonomic chip when panels expanded)
                AnimatedVisibility(
                    visible = !state.isCleanCanvasMode
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AutoSaveStatusBadge(
                                autoSaveState = state.autoSaveState,
                                onClick = { viewModel.openDialog(ActiveDialog.ProjectsHub(ProjectsHubTab.AUTO_SAVE)) }
                            )
                            ErgonomicStatusChip(
                                report = state.validationReport,
                                showOverlayOnCanvas = state.showErgonomicOverlay,
                                onClick = { viewModel.openDialog(ActiveDialog.ErgonomicInspector) }
                            )
                        }
                    }
                }
            }

            // v1.4 — Camera Control Panel (visible perspective control: orbit / tilt /
            // zoom / presets / reset / auto-rotate / realistic view). Top-start so it
            // never collides with the Viewport3D pills on the top-end side.
            if (state.viewMode == ViewMode.PERSPECTIVE_3D || state.viewMode == ViewMode.SPLIT_VIEW) {
                CameraControlPanel(
                    isAutoRotate = state.isCameraAutoRotate,
                    // v1.5 — panel buttons glide (320 ms ease) instead of
                    // jumping ±15° / ×1.15 in one frame (the v1.4 video).
                    // Drag on the viewport itself stays instant.
                    onOrbit = { dyaw, dpitch ->
                        viewModel.animateCameraDelta(dyaw, dpitch, 1f)
                    },
                    onZoom = { factor ->
                        viewModel.animateCameraDelta(0f, 0f, factor)
                    },
                    onPreset = { preset ->
                        viewModel.stopCameraAutoRotate()
                        viewModel.animateCameraToPreset(preset)
                    },
                    onResetCamera = {
                        viewModel.stopCameraAutoRotate()
                        viewModel.animateCameraToPreset(CameraNavigationPreset.PERSPECTIVE)
                    },
                    onToggleAutoRotate = { viewModel.toggleCameraAutoRotate() },
                    onRealisticView = { viewModel.applyRealisticViewPreset() },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 8.dp)
                )
            }

            // v1.4 — Clean Canvas exit pill: clean canvas used to hide every panel
            // with no visible way back, so users got stuck with no tools at all.
            if (state.isCleanCanvasMode) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AppColors.Background.copy(alpha = 0.88f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SuccessLight),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 10.dp)
                        .clickable { viewModel.toggleCleanCanvasMode() }
                        .semantics { role = Role.Button }
                        .testTag("exit_clean_canvas_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, tint = AppColors.SuccessLight, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.main_show_tools), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Bottom-aligned Transform Controls Bar (Compact quick-action bar when element is selected)
            // v1.4 fix: this bar used to disappear in Clean Canvas mode, so a selected
            // element showed only the tiny 3D gizmo and no way to scale / delete it
            // (seen in the user's video). The selection tool now ALWAYS shows when
            // something is selected — clean canvas hides the big panels, never the
            // tool for the selected element.
            AnimatedVisibility(
                visible = state.selectedElementIds.isNotEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                            .background(AppColors.Background.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { viewModel.duplicateSelectedElements() },
                            modifier = Modifier.size(30.dp).testTag("duplicate_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.main_duplicate_desc), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                        }
                        // v1.4 — Scale: enlarge / shrink the selected element (was missing entirely)
                        IconButton(
                            onClick = { viewModel.scaleSelectedElements(1f / 1.10f) },
                            modifier = Modifier.size(30.dp).testTag("quick_scale_down")
                        ) {
                            Icon(Icons.Default.ZoomOut, contentDescription = stringResource(R.string.main_zoom_out_desc), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { viewModel.scaleSelectedElements(1.10f) },
                            modifier = Modifier.size(30.dp).testTag("quick_scale_up")
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = stringResource(R.string.main_zoom_in_desc), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { viewModel.deleteSelectedElements() },
                            modifier = Modifier.size(30.dp).testTag("delete_button")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_delete), tint = AppColors.Error, modifier = Modifier.size(16.dp))
                        }
                        if (state.selectedElementIds.size >= 2) {
                            IconButton(
                                onClick = { viewModel.groupSelectedElements() },
                                modifier = Modifier.size(30.dp).testTag("group_button")
                            ) {
                                Icon(Icons.Default.GroupWork, contentDescription = stringResource(R.string.main_group_desc), tint = AppColors.Success, modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(
                            onClick = { viewModel.clearSelection() },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.main_clear_selection_desc), tint = Color.Gray, modifier = Modifier.size(16.dp))
                        }
                    }

                    TransformControlsBar(
                        selectedElement = state.singleSelectedElement,
                        isSmartSnappingEnabled = state.isSmartSnappingEnabled,
                        isTransformBarExpanded = state.isTransformBarExpanded,
                        onMove = { dx, dy, dz ->
                            val elem = state.singleSelectedElement
                            if (elem != null) {
                                val oldPos = elem.position
                                val oldRot = elem.rotationY
                                val oldDims = elem.dimensions
                                viewModel.moveSelected(dx, dy, dz)
                                viewModel.commitTransformCommand(elem.id, oldPos, oldRot, oldDims)
                            }
                        },
                        onRotate = { delta -> viewModel.rotateSelected(delta) },
                        onSetGizmoMode = { mode -> viewModel.setGizmoMode(mode) },
                        onAlignWall = { side -> viewModel.alignSelectedFlushToWall(side) },
                        onToggleSnap = { viewModel.toggleSmartSnapping() },
                        onOpenAluminumCalculator = { viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.CALCULATOR)) },
                        onOpenMaterials = { viewModel.openDialog(ActiveDialog.Materials) },
                        onOpenFillerTool = { viewModel.openDialog(ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER)) },
                        onToggleExpanded = { viewModel.toggleTransformBarExpanded() },
                        onScale = { factor -> viewModel.scaleSelectedElements(factor) },
                        onResetScale = { viewModel.resetSelectedScale() }
                    )
                }
            }

            // Floating Drag Preview Card under Finger when dragging an element from a menu into the Workspace
            val activeDragType = draggingCatalogType
            val activeFingerOffset = dragFingerRootOffset
            if (activeDragType != null && activeFingerOffset != null) {
                val localOffset = activeFingerOffset - workspaceRootOrigin
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AppColors.Background.copy(alpha = 0.90f),
                    border = androidx.compose.foundation.BorderStroke(2.dp, AppColors.Success),
                    tonalElevation = 12.dp,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (localOffset.x - 95f).roundToInt(),
                                y = (localOffset.y - 110f).roundToInt()
                            )
                        }
                        .testTag("floating_drag_ghost_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CabinetPreviewThumbnail(
                            type = activeDragType,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.Surface)
                        )
                        Column {
                            Text(
                                text = stringResource(activeDragType.titleRes),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val worldCoord = dragResolvedWorldCoord
                            Text(
                                text = if (worldCoord != null) {
                                    stringResource(R.string.main_drop_hint, worldCoord.first.roundToInt(), worldCoord.second.roundToInt())
                                } else {
                                    stringResource(R.string.main_drag_hint)
                                },
                                color = AppColors.SuccessLight,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    // Dialogs & Sheets — dispatched by ActiveDialogHost (same branches, same order).
    ActiveDialogHost(
        state = state,
        cameraState = cameraState,
        viewModel = viewModel,
        exportStudioInitialTab = exportStudioInitialTab,
        onExportStudioTabChange = { exportStudioInitialTab = it },
        onPendingSmartLayout = { pendingSmartLayout = it }
    )
    // Slice 7 — template titles resolved once so the dialog and the
    // confirm dialog below share the same resource strings.
    val templateRoyalTitle = stringResource(R.string.main_template_royal_title)
    val templateChampagneTitle = stringResource(R.string.main_template_champagne_title)
    val templateIslandTitle = stringResource(R.string.main_template_island_title)
    val templateUTitle = stringResource(R.string.main_template_u_title)
    val templateLinearTitle = stringResource(R.string.main_template_linear_title)

    // Templates Dialog
    if (showTemplatesDialog) {
        AlertDialog(
            onDismissRequest = { showTemplatesDialog = false },
            title = { Text(stringResource(R.string.main_templates_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TemplateItem(
                        title = templateRoyalTitle,
                        desc = stringResource(R.string.main_template_royal_desc),
                        onClick = {
                            pendingTemplate = "template_l_shape" to templateRoyalTitle
                        }
                    )
                    TemplateItem(
                        title = templateChampagneTitle,
                        desc = stringResource(R.string.main_template_champagne_desc),
                        onClick = {
                            pendingTemplate = "template_luxury_vitrine" to templateChampagneTitle
                        }
                    )
                    TemplateItem(
                        title = templateIslandTitle,
                        desc = stringResource(R.string.main_template_island_desc),
                        onClick = {
                            pendingTemplate = "template_island" to templateIslandTitle
                        }
                    )
                    TemplateItem(
                        title = templateUTitle,
                        desc = stringResource(R.string.main_template_u_desc),
                        onClick = {
                            pendingTemplate = "template_u_shape" to templateUTitle
                        }
                    )
                    TemplateItem(
                        title = templateLinearTitle,
                        desc = stringResource(R.string.main_template_linear_desc),
                        onClick = {
                            pendingTemplate = "template_linear" to templateLinearTitle
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTemplatesDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            containerColor = AppColors.Background,
            textContentColor = Color.White,
            titleContentColor = Color.White
        )
    }

    // v1.14 — applying a template replaces the whole kitchen, so confirm
    // first. (It is undoable afterwards via the Undo button as well.)
    if (pendingTemplate != null) {
        AlertDialog(
            onDismissRequest = { pendingTemplate = null },
            title = { Text(stringResource(R.string.main_apply_template_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(stringResource(R.string.main_apply_template_body, pendingTemplate!!.second))
            },
            confirmButton = {
                TextButton(onClick = {
                    val (templateId, _) = pendingTemplate!!
                    pendingTemplate = null
                    showTemplatesDialog = false
                    viewModel.loadTemplate(templateId)
                }) {
                    Text(stringResource(R.string.main_apply_template))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingTemplate = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            containerColor = AppColors.Background,
            textContentColor = Color.White,
            titleContentColor = Color.White
        )
    }

    // v1.16 — smart layout confirmation (mirrors the template one above):
    // applying replaces the whole kitchen (elements only — the room stays).
    if (pendingSmartLayout != null) {
        val (config, elements) = pendingSmartLayout!!
        AlertDialog(
            onDismissRequest = { pendingSmartLayout = null },
            title = { Text(stringResource(R.string.main_apply_layout_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(stringResource(R.string.main_apply_layout_body, config.shape.titleAr, elements.size))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSmartLayout = null
                    viewModel.applySmartLayout(elements, config.shape.titleAr)
                }) {
                    Text(stringResource(R.string.main_apply_layout))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSmartLayout = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            containerColor = AppColors.Background,
            textContentColor = Color.White,
            titleContentColor = Color.White
        )
    }
}

/**
 * Section 1: Slim Collapsible & Glassmorphic Side Panel (اللوحات الجانبية القابلة للطي + القوائم العائمة الشفافة)
 * Houses dimension controls, quick cabinet insertion, and instant back-panel 3D hollowing without blocking rear units.
 */
@Composable
private fun CollapsibleSlimGlassSidebar(
    state: KitchenEditorUiState,
    onQuickAddElement: (KitchenElementType) -> Unit,
    onUpdateSelectedDimensions: (String, Float, Float, Float) -> Unit,
    onToggleBackPanel: (Boolean) -> Unit,
    onHideSidebar: () -> Unit,
    onStartExternalDrag: ((KitchenElementType, Offset) -> Unit)? = null,
    onUpdateExternalDrag: ((Offset) -> Unit)? = null,
    onEndExternalDrag: (() -> Unit)? = null
) {
    val selected = state.singleSelectedElement
    var sidebarCategoryFilter by remember { mutableStateOf<ElementCategory?>(null) }
    val allCatalogTypes = remember { KitchenElementType.values().toList() }
    // Phase E step 6 sub-slice 4: a genuine derivedStateOf — reads the
    // snapshot state sidebarCategoryFilter and recomputes only when it
    // changes, instead of on every recomposition of this screen.
    val displayedTypes by remember {
        derivedStateOf {
            if (sidebarCategoryFilter == null) allCatalogTypes
            else allCatalogTypes.filter { it.category == sidebarCategoryFilter }
        }
    }

    val sidebarCategories: List<Pair<ElementCategory?, String>> = listOf(
        null to stringResource(R.string.main_category_all),
        ElementCategory.BASE_CABINET to stringResource(R.string.main_category_base),
        ElementCategory.WALL_CABINET to stringResource(R.string.main_category_wall),
        ElementCategory.TALL_UNIT to stringResource(R.string.main_category_tall),
        ElementCategory.APPLIANCE to stringResource(R.string.main_category_appliance),
        ElementCategory.ISLAND_AND_SURFACE to stringResource(R.string.main_category_island)
    )

    Surface(
        modifier = Modifier
            .width(214.dp)
            .fillMaxHeight()
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
            .testTag("collapsible_slim_sidebar"),
        shape = RoundedCornerShape(16.dp),
        color = AppColors.Background.copy(alpha = 0.68f), // Translucent Glassmorphic UI
        tonalElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.main_sidebar_title),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = onHideSidebar,
                    modifier = Modifier.size(22.dp).testTag("hide_sidebar_inside_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.main_hide_desc), tint = AppColors.Accent, modifier = Modifier.size(16.dp))
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f), modifier = Modifier.padding(vertical = 4.dp))

            if (selected != null) {
                Text(
                    text = stringResource(R.string.main_selected, selected.name),
                    color = AppColors.Accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.main_selected_dims, (selected.dimensions.x / 10f).toInt(), (selected.dimensions.y / 10f).toInt(), (selected.dimensions.z / 10f).toInt()),
                    color = Color.White,
                    fontSize = 10.sp
                )
                Text(
                    text = if (selected.type.category == ElementCategory.WALL_CABINET)
                        stringResource(R.string.main_bottom_height, (selected.position.y / 10f).toInt())
                    else stringResource(R.string.main_y_height, (selected.position.y / 10f).toInt()),
                    color = AppColors.SuccessLight,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.main_cabinet_back), color = AppColors.TextSecondary, fontSize = 10.sp)
                    Switch(
                        checked = selected.hasBackPanel,
                        onCheckedChange = { onToggleBackPanel(it) },
                        modifier = Modifier.testTag("sidebar_back_panel_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onUpdateSelectedDimensions(
                                selected.id,
                                selected.dimensions.x,
                                (selected.dimensions.y + 50f).coerceAtMost(2400f),
                                selected.dimensions.z
                            )
                        },
                        contentPadding = PaddingValues(2.dp),
                        modifier = Modifier.weight(1f).height(26.dp).testTag("sidebar_increase_height_btn")
                    ) {
                        Text(stringResource(R.string.main_increase_height), fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            onUpdateSelectedDimensions(
                                selected.id,
                                (selected.dimensions.x + 50f).coerceAtMost(1800f),
                                selected.dimensions.y,
                                selected.dimensions.z
                            )
                        },
                        contentPadding = PaddingValues(2.dp),
                        modifier = Modifier.weight(1f).height(26.dp)
                    ) {
                        Text(stringResource(R.string.main_increase_width), fontSize = 11.sp)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.14f), modifier = Modifier.padding(vertical = 4.dp))
            }

            Text(
                text = stringResource(R.string.main_drag_or_tap),
                color = AppColors.WarningLight,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))

            // Category Filter Chips inside Sidebar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                sidebarCategories.forEach { (cat, label) ->
                    val isSelectedCat = sidebarCategoryFilter == cat
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isSelectedCat) AppColors.AccentDark else AppColors.Surface,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isSelectedCat) AppColors.Accent else AppColors.SurfaceVariant
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { sidebarCategoryFilter = cat }
                    ) {
                        Text(
                            text = label,
                            color = if (isSelectedCat) Color.White else AppColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (isSelectedCat) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(displayedTypes, key = { it.code }) { type ->
                    var itemRootPos by remember { mutableStateOf(Offset.Zero) }
                    var activeFingerRoot by remember { mutableStateOf(Offset.Zero) }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AppColors.Surface.copy(alpha = 0.75f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                itemRootPos = coords.positionInRoot()
                            }
                            .clickable { onQuickAddElement(type) }
                            .pointerInput(type) {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        activeFingerRoot = itemRootPos + startOffset
                                        onStartExternalDrag?.invoke(type, activeFingerRoot)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        activeFingerRoot += dragAmount
                                        onUpdateExternalDrag?.invoke(activeFingerRoot)
                                    },
                                    onDragEnd = {
                                        onEndExternalDrag?.invoke()
                                    },
                                    onDragCancel = {
                                        onEndExternalDrag?.invoke()
                                    }
                                )
                            }
                            .testTag("sidebar_visual_item_${type.code}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Visual 3D Isometric + Elevation Shape of the Element
                            CabinetPreviewThumbnail(
                                type = type,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AppColors.Background)
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = stringResource(type.titleRes),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 12.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.main_catalog_dims, (type.defaultDimensions.x / 10f).toInt(), (type.defaultDimensions.z / 10f).toInt()),
                                        color = AppColors.Accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.main_drag),
                                        color = AppColors.Warning,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomStudioAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(tag)
    ) {
        Icon(icon, contentDescription = label, tint = AppColors.Accent, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, color = AppColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun TemplateItem(title: String, desc: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = AppColors.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = AppColors.Accent, fontSize = 13.sp)
            Text(desc, color = AppColors.TextSecondary, fontSize = 11.sp)
        }
    }
}

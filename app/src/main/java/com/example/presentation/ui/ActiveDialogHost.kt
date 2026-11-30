package com.example.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.core.geometry.GrowthTourEngine
import com.example.core.geometry.SmartLayoutEngine
import com.example.domain.model.KitchenElement
import com.example.presentation.viewmodel.ActiveDialog
import com.example.presentation.viewmodel.CabinetHubTab
import com.example.presentation.viewmodel.KitchenEditorUiState
import com.example.presentation.viewmodel.CameraState
import com.example.presentation.viewmodel.KitchenEditorViewModel
import com.example.presentation.viewmodel.MaterialsHubTab

/**
 * Slice 9 (v2.0 Phase A) — dialog registry, step 1: dispatch extraction.
 *
 * The giant `when (state.activeDialog)` that used to live inline in
 * [KitchenStudioScreen] now lives here, in [ActiveDialogHost], with the
 * same dialog content, params and dismissal behaviour. This is a pure
 * move: the registry is dispatch only — it must not change what any
 * dialog shows or does.
 *
 * Phase C Slice 4 — dialog consolidation (audit F18: 31 -> 17). Related
 * dialogs merged into 9 tabbed hubs (see DialogMergeMap in the viewmodel package); the
 * `Templates` entry is gone — it was a dead entry, nothing ever opened it
 * (the templates AlertDialog opens directly from the bottom bar via
 * `showTemplatesDialog` in KitchenStudioScreen). Every old entry point
 * still opens its dialog, now on the right hub tab.
 *
 * The two pieces of [KitchenStudioScreen]-local state the dispatch used
 * to mutate directly are handed in as callbacks so this host stays
 * stateless:
 * - [onExportStudioTabChange]: the Catalog sheet switches the Export
 *   Studio to its JSON tab before opening it.
 * - [onPendingSmartLayout]: the Smart Layout dialog stages its generated
 *   kitchen for the confirmation dialog (kept in KitchenStudioScreen).
 * (The old `onShowTemplatesDialog` callback is gone with the dead
 * `Templates` entry — Slice 4.)
 */
@Composable
fun ActiveDialogHost(
    state: KitchenEditorUiState,
    cameraState: CameraState,
    viewModel: KitchenEditorViewModel,
    exportStudioInitialTab: ExportTab,
    onExportStudioTabChange: (ExportTab) -> Unit,
    onPendingSmartLayout: (Pair<SmartLayoutEngine.SmartLayoutConfig, List<KitchenElement>>) -> Unit,
    // Phase D Slice 1 (audit F16) — element delete goes through the
    // KitchenStudioScreen confirmation dialog instead of deleting at once.
    // Defaults to the direct delete so other callers (tests) keep working.
    onRequestDeleteSelected: () -> Unit = { viewModel.deleteSelectedElements() }
) {
    // Dialogs & Sheets
    when (state.activeDialog) {
        // -- Catalog & materials -----------------------------------------------
        is ActiveDialog.Catalog -> {
            CatalogBottomSheet(
                region = state.kitchenRegion,
                onSelectType = { type -> viewModel.addElement(type) },
                onSelectForDragPlacement = { type ->
                    viewModel.setActivePlacementType(type)
                    if (!state.isFurniturePlacementMode) {
                        viewModel.toggleFurniturePlacementMode()
                    }
                },
                onExportJson = {
                    onExportStudioTabChange(ExportTab.JSON_DATA)
                    viewModel.openDialog(ActiveDialog.ExportStudio)
                },
                onOpenPhotoCabinetDesigner = {
                    viewModel.openDialog(ActiveDialog.CabinetHub(CabinetHubTab.PHOTO))
                },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.Materials -> {
            MaterialPickerSheet(
                customCameraMaterials = state.customCameraMaterials,
                onAddCustomCameraMaterial = { mat -> viewModel.addCustomCameraMaterial(mat) },
                onApplyCabinetMaterial = { mat -> viewModel.changeSelectedMaterial(mat) },
                onApplyCountertopMaterial = { mat -> viewModel.changeSelectedCountertop(mat) },
                onApplyFloorMaterial = { mat -> viewModel.changeFloorMaterial(mat) },
                onApplyWallFinish = { mat -> viewModel.changeWallFinish(mat) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Room, layers & templates ------------------------------------------
        is ActiveDialog.RoomSettings -> {
            RoomSettingsDialog(
                room = state.project.room,
                unitSystem = state.unitSystem,
                onUpdateDimensions = { w, d, h -> viewModel.updateRoomDimensions(w, d, h) },
                onAddOpening = { wallId, type, off, w, h, sill ->
                    viewModel.addWallOpening(wallId, type, off, w, h, sill)
                },
                onRemoveOpening = { wallId, opId ->
                    viewModel.removeWallOpening(wallId, opId)
                },
                onUpdateIndividualWall = { wallId, lenMm, hMm, angleDeg, enabled ->
                    viewModel.updateIndividualWall(wallId, lenMm, hMm, angleDeg, enabled)
                },
                onApplyRoomLayoutShape = { shape ->
                    viewModel.applyRoomLayoutShape(shape)
                },
                onAddUtilityPoint = { wallId, uType, offMm, elevMm, label ->
                    viewModel.addWallUtilityPoint(wallId, uType, offMm, elevMm, label = label)
                },
                onRemoveUtilityPoint = { wallId, uId ->
                    viewModel.removeWallUtilityPoint(wallId, uId)
                },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.Layers -> {
            LayersPanelDialog(
                elements = state.project.elements,
                groups = state.project.groups,
                selectedElementIds = state.selectedElementIds,
                hiddenLayers = state.hiddenLayers,
                lockedLayers = state.lockedLayers,
                onSelectElement = { id, toggle -> viewModel.selectElement(id, toggle) },
                onSelectAll = { viewModel.selectAll() },
                onClearSelection = { viewModel.clearSelection() },
                onToggleMultiSelect = { viewModel.toggleMultiSelectMode() },
                onGroupSelected = { viewModel.groupSelectedElements() },
                onUngroupSelected = { viewModel.ungroupSelected() },
                onToggleLayerVisibility = { layer -> viewModel.toggleLayerVisibility(layer) },
                onToggleLayerLock = { layer -> viewModel.toggleLayerLock(layer) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Sketch, export & validation ---------------------------------------
        is ActiveDialog.SketchCanvas -> {
            SketchCanvasDialog(
                onApplyGeneratedRoom = { newRoom -> viewModel.applyCustomRoom(newRoom) },
                onApplyGeneratedScene = { newRoom, sketchedElements ->
                    viewModel.applySketchScene(newRoom, sketchedElements)
                },
                onDismiss = { viewModel.openDialog(null) },
                viewModel = viewModel
            )
        }
        is ActiveDialog.ExportStudio -> {
            ExportStudioDialog(
                viewModel = viewModel,
                initialTab = exportStudioInitialTab,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.ErgonomicInspector -> {
            ErgonomicValidationDialog(
                report = state.validationReport,
                showClearanceOverlay = state.showErgonomicOverlay,
                onToggleClearanceOverlay = { enabled -> viewModel.toggleErgonomicOverlay(enabled) },
                onFocusIssueElements = { issue -> viewModel.focusErgonomicIssue(issue) },
                onAutoFixIssue = { issue -> viewModel.autoFixErgonomicIssue(issue) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // v1.17 — Growth Animation Tour: the dialog drives the transient
        // stage in the ViewModel; closing restores the full kitchen.
        is ActiveDialog.GrowthTour -> {
            GrowthTourDialog(
                orderedElements = GrowthTourEngine.buildOrder(
                    state.project.elements.filter { it.isVisible }
                ),
                onStageChange = { viewModel.setGrowthStage(it) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Hubs (Phase C Slice 4) --------------------------------------------
        // Materials & cutting: calculator + bar nesting + sheet nesting +
        // cut list + bill of materials.
        is ActiveDialog.MaterialsHub -> {
            val cabinets = remember(state.project.elements) {
                viewModel.getParametricCabinetsFromScene()
            }
            MaterialsHubDialog(
                initialTab = state.activeDialog.tab,
                selectedElement = state.singleSelectedElement,
                sceneCabinets = cabinets,
                initialMaterialDimensionsConfig = state.standardMaterialDimensionsConfig,
                initialSavedSheetSizes = state.savedMelamineSheetSizes,
                onUpdateMaterialDimensionsConfig = { config -> viewModel.updateStandardMaterialDimensionsConfig(config) },
                onSaveCustomSheetSize = { sheetSize -> viewModel.saveCustomMelamineSheetSize(sheetSize) },
                onCreateOrUpdateCabinetIn3D = { cab -> viewModel.applyParametricCabinet(cab) },
                savedPresets = state.savedMaterialPresets,
                activePreset = state.activeMaterialPreset,
                onApplyManualOverride = { preset -> viewModel.applyManualMaterialOverride(preset) },
                onSaveCustomPreset = { preset -> viewModel.saveCustomMaterialPreset(preset) },
                onToggleBackingAll = { hasBack, matType, groove ->
                    viewModel.toggleSelectedCabinetBackPanel(hasBack, matType, groove)
                },
                initialPrimaryBarLengthMm = state.standardAluminumBarLengthMm,
                initialAvailableBarLengthsMm = state.availableAluminumBarLengthsMm,
                initialCustomCuts = state.customAluminumCutInputs,
                onUpdateCustomCuts = { cuts -> viewModel.updateCustomAluminumCutInputs(cuts) },
                onUpdatePrimaryBarLengthMm = { lenMm -> viewModel.updateStandardAluminumBarLength(lenMm) },
                bom = state.billOfMaterials,
                unitSystem = state.unitSystem,
                region = state.kitchenRegion,
                onToggleUnitSystem = { viewModel.toggleUnitSystem() },
                onExportCncDxf = { viewModel.openDialog(ActiveDialog.ExportStudio) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Render: render studio + cinematic pro.
        is ActiveDialog.RenderHub -> {
            RenderHubDialog(
                initialTab = state.activeDialog.tab,
                state = state,
                cameraState = cameraState,
                viewModel = viewModel,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Global: global studio + global options.
        is ActiveDialog.GlobalHub -> {
            GlobalHubDialog(
                initialTab = state.activeDialog.tab,
                state = state,
                cameraState = cameraState,
                viewModel = viewModel,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Projects: projects manager + auto-save settings.
        is ActiveDialog.ProjectsHub -> {
            ProjectsHubDialog(
                initialTab = state.activeDialog.tab,
                viewModel = viewModel,
                autoSaveState = state.autoSaveState,
                onToggleEnabled = { enabled -> viewModel.setAutoSaveEnabled(enabled) },
                onSelectIntervalSeconds = { sec -> viewModel.setAutoSaveIntervalSeconds(sec) },
                onSaveCheckpointNow = { viewModel.triggerImmediateAutoSave() },
                onRestoreSnapshot = { snapshot -> viewModel.restoreFromAutoSaveSnapshot(snapshot) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Cabinet design: parametric cabinet + photo cabinet designer.
        is ActiveDialog.CabinetHub -> {
            CabinetHubDialog(
                initialTab = state.activeDialog.tab,
                initialElement = state.singleSelectedElement,
                unitSystem = state.unitSystem,
                onApplyCabinet = { cab -> viewModel.applyParametricCabinet(cab) },
                onCreateCustomCabinet = { customName, baseType, dimsMm, frontMat, sideMat, counterMat, hasBack, hasSides, boardThick, divs, frontUri, sideUri ->
                    viewModel.addPhotoDesignedCabinet(
                        customName = customName,
                        baseType = baseType,
                        dimensionsMm = dimsMm,
                        frontMaterial = frontMat,
                        sideMaterial = sideMat,
                        countertopMaterial = counterMat,
                        hasBackPanel = hasBack,
                        hasFullSidePanels = hasSides,
                        boardThicknessMm = boardThick,
                        divisionsCount = divs,
                        frontPhotoUri = frontUri,
                        sidePhotoUri = sideUri
                    )
                },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Smart tools: smart layout + smart tiling + water & electric.
        // v1.16 — Smart Layout Generator: the dialog previews the generated
        // kitchen; the actual replace waits for the confirmation below.
        is ActiveDialog.SmartHub -> {
            SmartHubDialog(
                initialTab = state.activeDialog.tab,
                room = state.project.room,
                elements = state.project.elements,
                onApplySmartLayout = { config, elements ->
                    viewModel.openDialog(null)
                    onPendingSmartLayout(config to elements)
                },
                onApplyFloorMaterial = { material ->
                    viewModel.changeFloorMaterial(material)
                    viewModel.openDialog(null)
                },
                onApplyPoints = { points ->
                    points.forEach { pt ->
                        viewModel.addWallUtilityPoint(pt.wallId, pt.type, pt.offsetMm, pt.elevationMm, label = pt.labelAr)
                    }
                },
                onRemovePoint = { wallId, utilityId ->
                    viewModel.removeWallUtilityPoint(wallId, utilityId)
                },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Import & AR camera: model importer + perspective overlay.
        is ActiveDialog.ImportHub -> {
            ImportHubDialog(
                initialTab = state.activeDialog.tab,
                state = state,
                onMoveElement = { id, newPos ->
                    viewModel.moveElementToTargetPosition(
                        elementId = id,
                        rawTargetPos = newPos,
                        useSnapping = true,
                        snapStepMm = 1.0f,
                        autoAlignRotation = true
                    )
                },
                // Phase E step 6 sub-slice 7 — overlay drag-end persistence.
                // Flush-only BY DESIGN (not commitTransformCommand): overlay
                // drags never created an undo entry, and adding one here
                // would silently change undo behaviour. The flush carries the
                // freshest project, so the dropped position is written at once.
                onDragEndCommit = { _, _ -> viewModel.flushPendingSettle() },
                onSelectElement = { id ->
                    if (id != null) viewModel.selectElement(id) else viewModel.clearSelection()
                },
                onAddElement = { type -> viewModel.addElement(type) },
                onLoadTemplate = { templateId -> viewModel.loadTemplate(templateId) },
                onRotateSelected = { delta -> viewModel.rotateSelected(delta) },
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
                onDeleteSelected = onRequestDeleteSelected,
                onCycleSelectedMaterial = { viewModel.cycleSelectedElementMaterial() },
                onApplyArMaterialSwap = { elementId, cabinetFinish, countertopFinish ->
                    viewModel.changeElementMaterialAndCountertop(
                        elementId = elementId,
                        cabinetMaterial = cabinetFinish,
                        countertopMaterial = countertopFinish
                    )
                },
                onImportOrUpdateJson = { jsonStr ->
                    viewModel.importProjectOrElementsFromJson(jsonStr).elements.size
                },
                onAddModelToScene = { elem -> viewModel.addCustomImportedElement(elem) },
                onImportJsonToScene = { jsonStr ->
                    viewModel.importProjectOrElementsFromJson(jsonStr).elements.size
                },
                onAddCustomCameraMaterial = { mat -> viewModel.addCustomCameraMaterial(mat) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // Accessories & filler: smart accessories + cabinet filler tool.
        is ActiveDialog.AccessoriesHub -> {
            AccessoriesHubDialog(
                initialTab = state.activeDialog.tab,
                state = state,
                elements = state.project.elements,
                enabledAccessoryIds = state.enabledAccessoryIds,
                onToggleAccessory = { id -> viewModel.toggleAccessoryEnabled(id) },
                onEnableAllCompatible = { viewModel.enableAllCompatibleAccessories() },
                onOpenBomDialog = { viewModel.openDialog(ActiveDialog.MaterialsHub(MaterialsHubTab.BILL_OF_MATERIALS)) },
                onApplyFillerConfig = { config -> viewModel.applyAutomaticWallFillers(config) },
                onRemoveWallFillers = { wallSide -> viewModel.removeWallFillers(wallSide) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // AI & media: Gemini AI designer + kitchen media.
        is ActiveDialog.AiMediaHub -> {
            AiMediaHubDialog(
                initialTab = state.activeDialog.tab,
                currentRoom = state.project.room,
                unitSystem = state.unitSystem,
                aiState = state.aiDesignState,
                aiProvider = state.aiProvider,
                hasGeminiApiKey = state.hasGeminiApiKey,
                hasGroqApiKey = state.hasGroqApiKey,
                onSelectProvider = { viewModel.setAiProvider(it) },
                onSaveApiKey = { provider, key -> viewModel.saveAiApiKey(provider, key) },
                onClearApiKey = { provider -> viewModel.clearAiApiKey(provider) },
                onGenerateDesign = { w, d, h, shape, style, island, notes ->
                    viewModel.generateGeminiKitchenDesign(
                        roomWidthMm = w,
                        roomDepthMm = d,
                        roomHeightMm = h,
                        layoutShape = shape,
                        stylePreference = style,
                        includeIsland = island,
                        customNotes = notes
                    )
                },
                onApplyGeneratedProject = { generatedProject ->
                    viewModel.applyImportedProject(generatedProject)
                },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        null -> {}
    }
}

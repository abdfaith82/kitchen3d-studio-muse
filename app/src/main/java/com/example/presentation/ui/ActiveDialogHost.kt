package com.example.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.core.geometry.GrowthTourEngine
import com.example.core.geometry.SmartLayoutEngine
import com.example.domain.model.KitchenElement
import com.example.presentation.viewmodel.ActiveDialog
import com.example.presentation.viewmodel.KitchenEditorUiState
import com.example.presentation.viewmodel.KitchenEditorViewModel

/**
 * Slice 9 (v2.0 Phase A) — dialog registry, step 1: dispatch extraction.
 *
 * The giant `when (state.activeDialog)` that used to live inline in
 * [KitchenStudioScreen] now lives here, in [ActiveDialogHost], with the
 * same 31 branches (30 dialogs + `null`) in the same order and with the
 * same dialog content, params and dismissal behaviour. This is a pure
 * move: the registry is dispatch only — it must not change what any
 * dialog shows or does.
 *
 * The three pieces of [KitchenStudioScreen]-local state the dispatch used
 * to mutate directly are handed in as callbacks so this host stays
 * stateless:
 * - [onExportStudioTabChange]: the Catalog sheet switches the Export
 *   Studio to its JSON tab before opening it.
 * - [onShowTemplatesDialog]: the Templates branch opens the legacy
 *   templates AlertDialog (kept in KitchenStudioScreen) and closes the
 *   active dialog.
 * - [onPendingSmartLayout]: the Smart Layout dialog stages its generated
 *   kitchen for the confirmation dialog (kept in KitchenStudioScreen).
 *
 * What this deliberately does NOT change (left for later slices): the
 * individual dialog branches still take the whole ViewModel / whole state
 * and still construct their dialogs inline; no dialog is removed,
 * reordered, or re-parameterised here.
 */
@Composable
fun ActiveDialogHost(
    state: KitchenEditorUiState,
    viewModel: KitchenEditorViewModel,
    exportStudioInitialTab: ExportTab,
    onExportStudioTabChange: (ExportTab) -> Unit,
    onShowTemplatesDialog: () -> Unit,
    onPendingSmartLayout: (Pair<SmartLayoutEngine.SmartLayoutConfig, List<KitchenElement>>) -> Unit
) {
    // Dialogs & Sheets
    when (state.activeDialog) {
        // -- Catalog & materials -----------------------------------------------
        is ActiveDialog.Catalog -> {
            CatalogBottomSheet(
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
                    viewModel.openDialog(ActiveDialog.PhotoCabinetDesigner)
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
        // -- Room, layers, costing & templates ---------------------------------
        is ActiveDialog.RoomSettings -> {
            RoomSettingsDialog(
                room = state.project.room,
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
                state = state,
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
        is ActiveDialog.BillOfMaterialsDialog -> {
            BillOfMaterialsDialog(
                bom = state.billOfMaterials,
                unitSystem = state.unitSystem,
                onToggleUnitSystem = { viewModel.toggleUnitSystem() },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.Templates -> {
            onShowTemplatesDialog()
            viewModel.openDialog(null)
        }
        // -- Sketch, perspective, import & parametric --------------------------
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
        is ActiveDialog.PerspectiveOverlay -> {
            PerspectiveOverlayDialog(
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
                onDeleteSelected = { viewModel.deleteSelectedElements() },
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
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.ModelImporterDialog -> {
            ModelImporterDialog(
                onAddModelToScene = { elem -> viewModel.addCustomImportedElement(elem) },
                onImportJsonToScene = { jsonStr ->
                    viewModel.importProjectOrElementsFromJson(jsonStr).elements.size
                },
                onAddCustomCameraMaterial = { mat -> viewModel.addCustomCameraMaterial(mat) },
                onOpenArCameraStudio = { viewModel.openDialog(ActiveDialog.PerspectiveOverlay) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.ParametricCabinet -> {
            ParametricCabinetDialog(
                initialElement = state.singleSelectedElement,
                onApplyCabinet = { cab -> viewModel.applyParametricCabinet(cab) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Calculators & nesting -----------------------------------------------
        is ActiveDialog.AluminumMelamineCalculator -> {
            AluminumMelamineCalculatorDialog(
                selectedElement = state.singleSelectedElement,
                sceneCabinets = viewModel.getParametricCabinetsFromScene(),
                initialMaterialDimensionsConfig = state.standardMaterialDimensionsConfig,
                initialSavedSheetSizes = state.savedMelamineSheetSizes,
                onUpdateMaterialDimensionsConfig = { config -> viewModel.updateStandardMaterialDimensionsConfig(config) },
                onSaveCustomSheetSize = { sheetSize -> viewModel.saveCustomMelamineSheetSize(sheetSize) },
                onCreateOrUpdateCabinetIn3D = { cab -> viewModel.applyParametricCabinet(cab) },
                onOpenFullNestingOptimizer = { viewModel.openDialog(ActiveDialog.NestingOptimizer) },
                onOpenAluminumBarNesting = { viewModel.openDialog(ActiveDialog.AluminumBarNesting) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.AluminumBarNesting -> {
            AluminumBarNestingDialog(
                sceneCabinets = viewModel.getParametricCabinetsFromScene(),
                initialPrimaryBarLengthMm = state.standardAluminumBarLengthMm,
                initialAvailableBarLengthsMm = state.availableAluminumBarLengthsMm,
                initialCustomCuts = state.customAluminumCutInputs,
                onUpdateCustomCuts = { cuts -> viewModel.updateCustomAluminumCutInputs(cuts) },
                onUpdatePrimaryBarLengthMm = { lenMm -> viewModel.updateStandardAluminumBarLength(lenMm) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.NestingOptimizer -> {
            NestingOptimizerDialog(
                cabinets = viewModel.getParametricCabinetsFromScene(),
                savedPresets = state.savedMaterialPresets,
                activePreset = state.activeMaterialPreset,
                onApplyManualOverride = { preset -> viewModel.applyManualMaterialOverride(preset) },
                onSaveCustomPreset = { preset -> viewModel.saveCustomMaterialPreset(preset) },
                onToggleBackingAll = { hasBack, matType, groove ->
                    viewModel.toggleSelectedCabinetBackPanel(hasBack, matType, groove)
                },
                onOpenAluminumBarNesting = { viewModel.openDialog(ActiveDialog.AluminumBarNesting) },
                onExportCncDxf = { viewModel.openDialog(ActiveDialog.ExportStudio) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Render, studio & export ---------------------------------------------
        is ActiveDialog.RenderStudio -> {
            RenderStudioDialog(
                state = state,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.CinematicPro -> {
            CinematicProDialog(
                state = state,
                viewModel = viewModel,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.GlobalStudio -> {
            GlobalStudioDialog(
                state = state,
                viewModel = viewModel,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.GlobalOptions -> {
            GlobalOptionsDialog(
                state = state,
                onDismiss = { viewModel.openDialog(null) },
                onSetViewMode = { mode -> viewModel.setViewMode(mode) },
                onToggleLiveDimensions = { viewModel.toggleLiveDimensions() },
                onToggleSmartSnapping = { viewModel.toggleSmartSnapping() },
                onSetUnitSystem = { system -> viewModel.setUnitSystem(system) },
                onSetCameraMode = { mode -> viewModel.setCameraMode(mode) },
                onToggleAutoRotate = { viewModel.toggleCameraAutoRotate() },
                onRealisticView = { viewModel.applyRealisticViewPreset() },
                onOpenDialog = { dialog -> viewModel.openDialog(dialog) }
            )
        }
        is ActiveDialog.ExportStudio -> {
            ExportStudioDialog(
                viewModel = viewModel,
                initialTab = exportStudioInitialTab,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Validation, auto-save & projects ------------------------------------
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
        is ActiveDialog.AutoSaveSettings -> {
            AutoSaveStatusDialog(
                autoSaveState = state.autoSaveState,
                onToggleEnabled = { enabled -> viewModel.setAutoSaveEnabled(enabled) },
                onSelectIntervalSeconds = { sec -> viewModel.setAutoSaveIntervalSeconds(sec) },
                onSaveCheckpointNow = { viewModel.triggerImmediateAutoSave() },
                onRestoreSnapshot = { snapshot -> viewModel.restoreFromAutoSaveSnapshot(snapshot) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.ProjectsManager -> {
            ProjectsManagerDialog(
                viewModel = viewModel,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- Smart tools ---------------------------------------------------------
        is ActiveDialog.CabinetFillerTool -> {
            CabinetFillerToolDialog(
                state = state,
                onApplyFillerConfig = { config -> viewModel.applyAutomaticWallFillers(config) },
                onRemoveWallFillers = { wallSide -> viewModel.removeWallFillers(wallSide) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // v1.16 — Smart Layout Generator: the dialog previews the generated
        // kitchen; the actual replace waits for the confirmation below.
        is ActiveDialog.SmartLayout -> {
            SmartLayoutDialog(
                room = state.project.room,
                onApply = { config, elements ->
                    viewModel.openDialog(null)
                    onPendingSmartLayout(config to elements)
                },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // v1.16 — Smart Tiling Calculator.
        is ActiveDialog.SmartTiling -> {
            SmartTilingDialog(
                room = state.project.room,
                elements = state.project.elements,
                onApplyFloorMaterial = { material ->
                    viewModel.changeFloorMaterial(material)
                    viewModel.openDialog(null)
                },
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
        // v1.18 — Water & Electric: auto sockets apply through the existing
        // undoable addWallUtilityPoint path; pipes are computed on the fly.
        is ActiveDialog.WaterElectric -> {
            WaterElectricDialog(
                room = state.project.room,
                elements = state.project.elements,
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
        // v1.18 — Simplified cut list, from the scene's parametric cabinets.
        is ActiveDialog.CutList -> {
            val cabinets = remember(state.project.elements) {
                viewModel.getParametricCabinetsFromScene()
            }
            CutListDialog(
                cabinets = cabinets,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        // -- AI & media ----------------------------------------------------------
        is ActiveDialog.GeminiAiDesigner -> {
            GeminiKitchenDesignDialog(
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
        is ActiveDialog.KitchenMedia -> {
            KitchenMediaDialog(
                currentRoom = state.project.room,
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.SmartAccessories -> {
            SmartAccessoriesDialog(
                elements = state.project.elements,
                enabledAccessoryIds = state.enabledAccessoryIds,
                onToggleAccessory = { id -> viewModel.toggleAccessoryEnabled(id) },
                onEnableAllCompatible = { viewModel.enableAllCompatibleAccessories() },
                onOpenBomDialog = { viewModel.openDialog(ActiveDialog.BillOfMaterialsDialog) },
                onDismiss = { viewModel.openDialog(null) }
            )
        }
        is ActiveDialog.PhotoCabinetDesigner -> {
            PhotoCabinetDesignerDialog(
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
        null -> {}
    }
}

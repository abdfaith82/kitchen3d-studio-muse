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
 * Slice 8 (v2.0 Phase A) — MaterialsController: every material / finish
 * mutation, as undoable commands through [commandHistory]. State is
 * mutated only via [ProjectStateHolder.stateFlow]; the ViewModel keeps
 * the same public function names and delegates here.
 */
class MaterialsController(
    private val holder: ProjectStateHolder,
    private val commandHistory: CommandHistory
) {
    fun changeFloorMaterial(material: MaterialFinish) {
        val oldRoom = holder.stateFlow.value.project.room
        if (oldRoom.floorMaterial == material) return
        val updatedRoom = oldRoom.copy(floorMaterial = material)

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = "تغيير خامة الأرضية (${material.name})",
            description = "تبديل أرضية الغرفة إلى ${material.name}",
            onApplyRoom = { room ->
                holder.stateFlow.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeWallFinish(material: MaterialFinish) {
        val oldRoom = holder.stateFlow.value.project.room
        if (oldRoom.wallFinish == material) return
        val updatedRoom = oldRoom.copy(wallFinish = material)

        val cmd = ModifyRoomLayoutCommand(
            oldRoom = oldRoom,
            newRoom = updatedRoom,
            title = "تغيير خامة الجدران (${material.name})",
            description = "تبديل كسوة الجدران إلى ${material.name}",
            onApplyRoom = { room ->
                holder.stateFlow.update { it.copy(project = it.project.copy(room = room)) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun applyGlobalKitchenStyle(style: GlobalKitchenStyle) {
        changeWallFinish(style.wallFinish)
        changeFloorMaterial(style.floorMaterial)
        // v2.0 fix: a style used to stop at wall/floor and leave cabinets as
        // a text suggestion. It now also recolours every element's cabinet
        // and countertop finishes (same direct update the material swapper
        // already uses; room/wall/floor stay undoable commands).
        applyFinishesToAllElements(style.cabinetFinish, style.countertopFinish)
    }

    fun applyCabinetFinishToAllElements(cabinetFinish: MaterialFinish) {
        val selectedIds = holder.stateFlow.value.selectedElementIds
        val before = holder.stateFlow.value.project.elements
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
                holder.stateFlow.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun applyFinishesToAllElements(
        cabinetFinish: MaterialFinish,
        countertopFinish: MaterialFinish
    ) {
        val selectedIds = holder.stateFlow.value.selectedElementIds
        val before = holder.stateFlow.value.project.elements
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
                holder.stateFlow.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeSelectedMaterial(material: MaterialFinish) {
        val selectedIds = holder.stateFlow.value.selectedElementIds
        if (selectedIds.isEmpty()) return

        val before = holder.stateFlow.value.project.elements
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
                holder.stateFlow.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun changeSelectedCountertop(material: MaterialFinish?) {
        val selectedIds = holder.stateFlow.value.selectedElementIds
        if (selectedIds.isEmpty()) return

        val before = holder.stateFlow.value.project.elements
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
                holder.stateFlow.update { it.copy(project = it.project.copy(elements = elems), selectedElementIds = sel) }
            }
        )
        commandHistory.execute(cmd)
    }

    fun cycleSelectedElementMaterial() {
        val allFinishes = holder.stateFlow.value.customCameraMaterials + MaterialFinish.ALL_FINISHES
        val currentMat = holder.stateFlow.value.singleSelectedElement?.material ?: return
        val nextIdx = (allFinishes.indexOfFirst { it.id == currentMat.id } + 1) % allFinishes.size
        changeSelectedMaterial(allFinishes[nextIdx])
    }

    fun addCustomCameraMaterial(finish: MaterialFinish) {
        holder.stateFlow.update {
            it.copy(customCameraMaterials = listOf(finish) + it.customCameraMaterials)
        }
    }

    fun toggleSelectedCabinetBackPanel(
        hasBackPanel: Boolean,
        backPanelMaterialType: String? = null,
        backGrooveInsetMm: Float? = null
    ) {
        val selectedIds = holder.stateFlow.value.selectedElementIds
        val updatedElements = holder.stateFlow.value.project.elements.map { elem ->
            if (selectedIds.isEmpty() || elem.id in selectedIds) {
                elem.copy(
                    hasBackPanel = hasBackPanel,
                    backPanelMaterialType = backPanelMaterialType ?: elem.backPanelMaterialType,
                    backGrooveInsetMm = if (hasBackPanel) (backGrooveInsetMm ?: elem.backGrooveInsetMm) else 0f
                )
            } else elem
        }
        val updatedPreset = holder.stateFlow.value.activeMaterialPreset.copy(
            hasBackPanel = hasBackPanel,
            backPanelMaterialName = backPanelMaterialType ?: holder.stateFlow.value.activeMaterialPreset.backPanelMaterialName,
            backGrooveInsetMm = if (hasBackPanel) (backGrooveInsetMm ?: holder.stateFlow.value.activeMaterialPreset.backGrooveInsetMm) else 0f
        )
        holder.stateFlow.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                activeMaterialPreset = updatedPreset
            )
        }
    }

    fun applyManualMaterialOverride(preset: CustomMaterialOverridePreset, applyToAllCabinets: Boolean = true) {
        val updatedElements = if (applyToAllCabinets) {
            holder.stateFlow.value.project.elements.map { elem ->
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
            holder.stateFlow.value.project.elements
        }

        holder.stateFlow.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                activeMaterialPreset = preset
            )
        }
    }

    fun saveCustomMaterialPreset(preset: CustomMaterialOverridePreset) {
        holder.stateFlow.update { state ->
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

    fun changeElementMaterialAndCountertop(
        elementId: String,
        cabinetMaterial: MaterialFinish?,
        countertopMaterial: MaterialFinish?
    ) {
        val updatedElements = holder.stateFlow.value.project.elements.map { elem ->
            if (elem.id == elementId) {
                elem.copy(
                    material = cabinetMaterial ?: elem.material,
                    countertopMaterial = countertopMaterial ?: elem.countertopMaterial
                )
            } else elem
        }
        holder.stateFlow.update {
            it.copy(
                project = it.project.copy(elements = updatedElements),
                selectedElementIds = setOf(elementId)
            )
        }
    }

}

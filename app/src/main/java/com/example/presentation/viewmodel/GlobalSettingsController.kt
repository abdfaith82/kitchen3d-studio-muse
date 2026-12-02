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
import com.example.core.media.BitmapSampling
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
 * Slice 8 (v2.0 Phase A) — GlobalSettingsController: language / region /
 * units (persisted via [SettingsRepository]), auto-save toggles and the
 * workshop / materials-board state. State is mutated only via
 * [ProjectStateHolder.stateFlow]; the ViewModel keeps the same public
 * function names and delegates here.
 */
class GlobalSettingsController(
    private val holder: ProjectStateHolder,
    private val settingsRepository: SettingsRepository,
    private val scope: CoroutineScope,
    private val autoSaveManager: ProjectAutoSaveManager,
    private val markSettingsTouched: () -> Unit
) {
    fun setAppLanguage(language: AppLanguage) {
        markSettingsTouched()
        holder.stateFlow.update { it.copy(appLanguage = language) }
        // Slice 6 — persist so the choice survives a restart.
        // Phase D Slice 3 — only AFTER the write lands, raise the one-shot
        // recreate request: MainActivity recreates the Activity and
        // attachBaseContext re-reads the persisted language, so the new
        // resources are guaranteed to be in effect. The guard keeps a
        // superseded pick (user tapped twice fast) from requesting a
        // recreate for the stale language.
        scope.launch {
            settingsRepository.setLanguage(language)
            if (holder.stateFlow.value.appLanguage == language) {
                holder.stateFlow.update { it.copy(localeRecreateRequest = language) }
            }
        }
    }

    /**
     * Phase D Slice 3 — MainActivity clears the one-shot recreate request
     * before calling `Activity.recreate()`, so the switch cannot loop.
     */
    fun consumeLocaleRecreateRequest() {
        holder.stateFlow.update { it.copy(localeRecreateRequest = null) }
    }

    fun setKitchenRegion(region: KitchenRegion) {
        markSettingsTouched()
        holder.stateFlow.update {
            it.copy(
                kitchenRegion = region,
                appLanguage = region.defaultLanguage,
                unitSystem = region.defaultUnits,
                currencyCode = region.currencyCode,
                // Phase B Slice 5 — the region's reference city moves the sun too.
                sunLatitudeDeg = region.latitudeDeg,
                sunLongitudeDeg = region.longitudeDeg
            )
        }
        // Phase D Slice 4 — a region pick re-runs validation with the new
        // region's thresholds (walkway minimum) instead of leaving the
        // previous region's report on screen.
        holder.refreshValidation(region)
        // Slice 6 — persist region + its implied language/units/currency atomically.
        // Phase D Slice 3 — a region pick also changes the language, so it
        // raises the same one-shot recreate request once the write lands
        // (same guard as setAppLanguage: skip if a newer pick superseded it).
        scope.launch {
            settingsRepository.setRegion(region)
            if (holder.stateFlow.value.appLanguage == region.defaultLanguage) {
                holder.stateFlow.update { it.copy(localeRecreateRequest = region.defaultLanguage) }
            }
        }
    }

    /**
     * Phase B Slice 5 — override the sun location (a manual lat/lon
     * entry UI calls this): state updates immediately and the values
     * persist, like the other Global Studio settings.
     */
    fun setSunLocation(latitudeDeg: Float, longitudeDeg: Float) {
        markSettingsTouched()
        holder.stateFlow.update {
            it.copy(
                sunLatitudeDeg = latitudeDeg.coerceIn(-90f, 90f),
                sunLongitudeDeg = longitudeDeg.coerceIn(-180f, 180f)
            )
        }
        scope.launch { settingsRepository.setLocation(latitudeDeg, longitudeDeg) }
    }

    fun setUnitSystem(system: MeasurementUnitSystem) {
        markSettingsTouched()
        holder.stateFlow.update { it.copy(unitSystem = system) }
        // Slice 6 — persist so the choice survives a restart.
        scope.launch { settingsRepository.setUnitSystem(system) }
    }

    fun toggleUnitSystem() {
        markSettingsTouched()
        val next = if (holder.stateFlow.value.unitSystem == MeasurementUnitSystem.METRIC) {
            MeasurementUnitSystem.IMPERIAL
        } else {
            MeasurementUnitSystem.METRIC
        }
        holder.stateFlow.update { it.copy(unitSystem = next) }
        // Slice 6 — the top-bar toggle is a settings change too: persist it.
        scope.launch { settingsRepository.setUnitSystem(next) }
    }

    fun setAutoSaveEnabled(enabled: Boolean) {
        autoSaveManager.setAutoSaveEnabled(enabled)
    }

    /**
     * Phase B Slice 3 — Filament live-view flag: update state immediately
     * and persist, like the other Global Studio settings. Turning it off
     * and on again retries Filament init after a failure.
     */
    fun setFilamentLiveEnabled(enabled: Boolean) {
        markSettingsTouched()
        holder.stateFlow.update { it.copy(isFilamentLiveEnabled = enabled) }
        scope.launch { settingsRepository.setFilamentLiveEnabled(enabled) }
    }

    /**
     * Phase F Slice 1 — photoreal quality tier: update state immediately
     * and persist, like the Filament flag. The Viewport3D quality chip
     * cycles LOW → MEDIUM → HIGH → LOW.
     */
    fun setPhotorealQuality(quality: PhotorealQuality) {
        markSettingsTouched()
        holder.stateFlow.update { it.copy(photorealQuality = quality) }
        scope.launch { settingsRepository.setPhotorealQuality(quality) }
    }

    fun cyclePhotorealQuality() {
        setPhotorealQuality(holder.stateFlow.value.photorealQuality.next())
    }

    /**
     * Phase F Slice 4 — DOF user toggle: update state immediately and
     * persist, like the quality tier. The DOF chip in Viewport3D flips
     * it; DOF is really on only on HIGH with this true.
     */
    fun setDofEnabled(enabled: Boolean) {
        markSettingsTouched()
        holder.stateFlow.update { it.copy(dofEnabled = enabled) }
        scope.launch { settingsRepository.setDofEnabled(enabled) }
    }

    fun toggleDofEnabled() {
        setDofEnabled(!holder.stateFlow.value.dofEnabled)
    }

    /**
     * Phase F Slice 4 — cinematic preset, one tap: HIGH tier (SSR +
     * bloom + MSAA + TAA + DOF-capable) with the DOF toggle on. The
     * "سينمائي" chip in Viewport3D calls this.
     */
    fun applyCinematicPreset() {
        setPhotorealQuality(PhotorealQuality.HIGH)
        setDofEnabled(true)
    }

    fun setAutoSaveIntervalSeconds(seconds: Int) {
        autoSaveManager.setAutoSaveIntervalSeconds(seconds)
    }

    fun updateWorkshopBranding(name: String, logoBitmap: android.graphics.Bitmap?) {
        // Phase E step 6 sub-slice 1: recycle the logo being replaced so a
        // new pick does not leave the old bitmap on the heap.
        val oldLogo = holder.stateFlow.value.workshopLogoBitmap
        holder.stateFlow.update {
            it.copy(
                workshopName = name.ifBlank { "ورشة التصميم الهندسي للمطابخ الذكية" },
                workshopLogoBitmap = logoBitmap
            )
        }
        if (oldLogo !== logoBitmap) BitmapSampling.recycleIfLive(oldLogo)
    }

    fun updateStandardAluminumBarLength(lengthMm: Float) {
        val clamped = lengthMm.coerceIn(500f, 12000f)
        holder.stateFlow.update { state ->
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
        holder.stateFlow.update { it.copy(customAluminumCutInputs = cuts) }
    }

    fun updateStandardMaterialDimensionsConfig(config: StandardMaterialDimensionsConfig) {
        holder.stateFlow.update { state ->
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
        holder.stateFlow.update { state ->
            val exists = state.savedMelamineSheetSizes.any {
                kotlin.math.abs(it.lengthMm - sheetSize.lengthMm) < 2f &&
                    kotlin.math.abs(it.widthMm - sheetSize.widthMm) < 2f
            }
            if (exists) state
            else state.copy(savedMelamineSheetSizes = state.savedMelamineSheetSizes + sheetSize)
        }
    }

}

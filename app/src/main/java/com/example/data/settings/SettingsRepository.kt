package com.example.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.i18n.AppLanguage
import com.example.core.i18n.KitchenRegion
import com.example.core.units.MeasurementUnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings"
)

/**
 * v2.0 Phase A slice 6 — persisted app settings (DataStore Preferences).
 *
 * Before this slice the Global Studio choices (language, units, region)
 * lived only in [com.example.presentation.viewmodel.KitchenEditorUiState]
 * and were lost on every restart; currency existed only as a field of
 * the selected [KitchenRegion]. Now the four values are stored in
 * `settings.preferences_pb` and restored on launch. Defaults are exactly
 * the old in-memory defaults (Arabic / metric / MENA_Gulf / AED) so an
 * existing user sees no change on first launch after the update.
 *
 * Mapping from stored strings to enums is pure Kotlin and never throws:
 * an unknown/corrupt value falls back to the default, never a crash.
 */
data class AppSettings(
    val languageCode: String = AppSettingsDefaults.LANGUAGE_CODE,
    val unitSystemName: String = AppSettingsDefaults.UNIT_SYSTEM_NAME,
    val regionName: String = AppSettingsDefaults.REGION_NAME,
    val currencyCode: String = AppSettingsDefaults.CURRENCY_CODE,
    // Phase B Slice 3 — Filament live view flag. Default false: a fresh
    // install keeps the old Canvas live view until the user opts in.
    val filamentLiveEnabled: Boolean = AppSettingsDefaults.FILAMENT_LIVE_ENABLED
) {
    /** Unknown codes fall back to Arabic — same as [AppLanguage.fromCode]. */
    val appLanguage: AppLanguage get() = AppLanguage.fromCode(languageCode)

    val unitSystem: MeasurementUnitSystem
        get() = try {
            MeasurementUnitSystem.valueOf(unitSystemName)
        } catch (_: IllegalArgumentException) {
            MeasurementUnitSystem.METRIC
        }

    val kitchenRegion: KitchenRegion
        get() = try {
            KitchenRegion.valueOf(regionName)
        } catch (_: IllegalArgumentException) {
            KitchenRegion.MENA_GULF
        }
}

object AppSettingsDefaults {
    const val LANGUAGE_CODE = "ar"
    const val UNIT_SYSTEM_NAME = "METRIC"
    const val REGION_NAME = "MENA_GULF"
    const val CURRENCY_CODE = "AED"
    const val FILAMENT_LIVE_ENABLED = false

    val DEFAULT = AppSettings()

    /** The settings a region pick implies (language + units + currency). */
    fun fromRegion(region: KitchenRegion): AppSettings = AppSettings(
        languageCode = region.defaultLanguage.code,
        unitSystemName = region.defaultUnits.name,
        regionName = region.name,
        currencyCode = region.currencyCode
    )
}

class SettingsRepository(
    private val dataStore: DataStore<Preferences>
) {
    /** Production constructor: DataStore backed by `settings.preferences_pb`. */
    constructor(context: Context) : this(context.settingsDataStore)

    companion object {
        val KEY_LANGUAGE = stringPreferencesKey("language_code")
        val KEY_UNITS = stringPreferencesKey("units")
        val KEY_REGION = stringPreferencesKey("region")
        val KEY_CURRENCY = stringPreferencesKey("currency_code")
        val KEY_FILAMENT_LIVE = booleanPreferencesKey("filament_live_enabled")
    }

    /** Current settings; emits the defaults when nothing is stored yet. */
    val settings: Flow<AppSettings> = dataStore.data
        .catch { e ->
            // A corrupt preferences file must never crash startup — fall back
            // to defaults (the file is rewritten on the next settings change).
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            AppSettings(
                languageCode = prefs[KEY_LANGUAGE] ?: AppSettingsDefaults.LANGUAGE_CODE,
                unitSystemName = prefs[KEY_UNITS] ?: AppSettingsDefaults.UNIT_SYSTEM_NAME,
                regionName = prefs[KEY_REGION] ?: AppSettingsDefaults.REGION_NAME,
                currencyCode = prefs[KEY_CURRENCY] ?: AppSettingsDefaults.CURRENCY_CODE,
                filamentLiveEnabled = prefs[KEY_FILAMENT_LIVE] ?: AppSettingsDefaults.FILAMENT_LIVE_ENABLED
            )
        }

    suspend fun setLanguage(language: AppLanguage) {
        setLanguageCode(language.code)
    }

    suspend fun setLanguageCode(code: String) {
        dataStore.edit { prefs -> prefs[KEY_LANGUAGE] = code }
    }

    suspend fun setUnitSystem(system: MeasurementUnitSystem) {
        dataStore.edit { prefs -> prefs[KEY_UNITS] = system.name }
    }

    /**
     * Picking a region adopts its default language + units + currency in a
     * single atomic edit — the same triple the ViewModel applies in memory.
     */
    suspend fun setRegion(region: KitchenRegion) {
        val implied = AppSettingsDefaults.fromRegion(region)
        dataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = implied.languageCode
            prefs[KEY_UNITS] = implied.unitSystemName
            prefs[KEY_REGION] = implied.regionName
            prefs[KEY_CURRENCY] = implied.currencyCode
        }
    }

    suspend fun setCurrencyCode(code: String) {
        dataStore.edit { prefs -> prefs[KEY_CURRENCY] = code }
    }

    /** Phase B Slice 3 — persist the Filament live-view flag. */
    suspend fun setFilamentLiveEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_FILAMENT_LIVE] = enabled }
    }

    suspend fun setSettings(settings: AppSettings) {
        dataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = settings.languageCode
            prefs[KEY_UNITS] = settings.unitSystemName
            prefs[KEY_REGION] = settings.regionName
            prefs[KEY_CURRENCY] = settings.currencyCode
            prefs[KEY_FILAMENT_LIVE] = settings.filamentLiveEnabled
        }
    }
}

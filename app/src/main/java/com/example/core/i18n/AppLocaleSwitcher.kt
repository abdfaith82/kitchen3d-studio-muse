package com.example.core.i18n

import android.content.Context
import android.content.res.Configuration
import com.example.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.Locale

/**
 * Phase D Slice 3 — runtime in-app locale switch (TRUE GLOBAL).
 *
 * Mechanism (chosen after checking what the project actually has):
 * - No `androidx.appcompat` dependency exists, so
 *   `AppCompatDelegate.setApplicationLocales()` is NOT available, and
 *   adding appcompat just for this would pull a new dependency tree
 *   into a 43 MB app for one call.
 * - `LocaleManager.setApplicationLocales()` is API 33+ only (minSdk 24),
 *   so it cannot be the mechanism for Abd's phones on its own.
 * - The dependency-free mechanism that works on API 24+: wrap the base
 *   context with a [Configuration] carrying the chosen [Locale]
 *   ([Configuration.setLocale] + [Configuration.setLayoutDirection] +
 *   [Context.createConfigurationContext]), applied in
 *   `MainActivity.attachBaseContext()` so resources resolve in the
 *   persisted language before the first UI is shown, and re-applied by
 *   `Activity.recreate()` when the user picks another language.
 *
 * Single source of truth: the DataStore language code
 * ([SettingsRepository], persisted by `setAppLanguage` since Phase A
 * slice 6). [readPersistedLanguage] is the synchronous read
 * `attachBaseContext` needs — one tiny local file read via `runBlocking`;
 * any failure falls back to Arabic, the stored default, never a crash.
 *
 * The ViewModel + Room project survive the switch by design: the
 * ViewModel is Activity-scoped (`by viewModels`), so `recreate()` (a
 * configuration-change recreation) retains its `ViewModelStore`, and the
 * current project lives in `uiState.project`, fed by the Room repository
 * Flow — nothing in the Activity holds project state. The recreate is
 * requested one-shot through `uiState.localeRecreateRequest`, raised
 * only AFTER the DataStore write lands, so the recreated Activity can
 * never read back the stale language; MainActivity clears the request
 * before calling `recreate()`, so it cannot loop.
 *
 * The 36-key [AppStrings] dictionary is NOT duplicated: the language
 * picker (Global Studio dialog) already drives `state.appLanguage`,
 * which the dictionary reads; this switcher drives the 485 Android
 * resource keys through the locale mechanism. Both follow the same
 * persisted language.
 *
 * Deliberately NOT done here: `android:localeConfig` / the Android 13
 * system per-app language entry. Wiring it would create a second source
 * of truth (system Settings vs DataStore) with no sync between them —
 * the system picker would appear broken whenever DataStore disagreed.
 * That sync is a follow-up, not this slice.
 */
object AppLocaleSwitcher {

    /** [Locale] for an [AppLanguage] — plain language tags (ar/en/fr/…). */
    fun localeFor(language: AppLanguage): Locale =
        Locale.forLanguageTag(language.code)

    /**
     * Wrap [base] so its resources resolve in [language], including RTL
     * layout direction for Arabic. Also sets [Locale.setDefault] so
     * `Locale.getDefault()`-based formatting follows the app language.
     */
    fun wrap(base: Context, language: AppLanguage): Context {
        val locale = localeFor(language)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    /** Language the [context]'s resources currently resolve in. */
    fun currentLanguageOf(context: Context): AppLanguage {
        val locale = context.resources.configuration.locales[0]
        return AppLanguage.fromLocaleTag(locale.toLanguageTag())
    }

    /**
     * Synchronously read the persisted language for `attachBaseContext`.
     * Uses the application context so the DataStore instance is the same
     * one the ViewModel's [SettingsRepository] uses (the
     * `preferencesDataStore` delegate caches per Context instance).
     * Falls back to Arabic — the stored default — on any failure.
     */
    fun readPersistedLanguage(context: Context): AppLanguage {
        return try {
            val code = runBlocking {
                SettingsRepository(context.applicationContext).settings.first().languageCode
            }
            AppLanguage.fromCode(code)
        } catch (_: Exception) {
            AppLanguage.ARABIC
        }
    }
}

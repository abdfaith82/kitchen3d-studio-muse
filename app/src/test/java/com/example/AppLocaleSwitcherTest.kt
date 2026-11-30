package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.i18n.AppLanguage
import com.example.core.i18n.AppLocaleSwitcher
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.data.settings.SettingsRepository
import com.example.presentation.viewmodel.KitchenEditorViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Phase D Slice 3 — runtime in-app locale switch.
 *
 * (a) The persisted language survives a restart: a fresh repository
 * opened over the same DataStore file (the new process) reads back the
 * language the old process wrote.
 * (b) The persisted language drives string resolution: a context wrapped
 * for a non-device language resolves the migrated resource keys from
 * that language's values-<locale>/strings.xml.
 *
 * `AppLocaleSwitcher.wrap` sets the JVM default locale, so the original
 * is restored after every test — other test classes must never see a
 * leaked default locale.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLocaleSwitcherTest {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val stores = mutableListOf<DataStore<Preferences>>()
    private val originalLocale = Locale.getDefault()

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        scope.cancel()
    }

    private fun newRepository(): SettingsRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(
            context.cacheDir,
            "test_settings_${UUID.randomUUID()}.preferences_pb"
        )
        val store = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file }
        )
        stores += store
        return SettingsRepository(store)
    }

    @Test
    fun `persisted language survives a simulated restart`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(
            context.cacheDir,
            "test_settings_restart_${UUID.randomUUID()}.preferences_pb"
        )
        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val store1 = PreferenceDataStoreFactory.create(
            scope = scope1,
            produceFile = { file }
        )
        val repo1 = SettingsRepository(store1)
        repo1.setLanguage(AppLanguage.TURKISH)
        assertEquals(AppLanguage.TURKISH, repo1.settings.first().appLanguage)

        // Simulate a process restart: the first DataStore goes away and a
        // fresh repository opens the same file. DataStore 1.3.0 allows a
        // second instance over the same file (see the TODO in
        // DataStoreImpl.kt); the write already landed, so the read is safe.
        scope1.cancel()
        val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store2 = PreferenceDataStoreFactory.create(
                scope = scope2,
                produceFile = { file }
            )
            val repo2 = SettingsRepository(store2)
            assertEquals(AppLanguage.TURKISH, repo2.settings.first().appLanguage)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun `startup read returns the persisted language`() = runBlocking {
        // The exact path MainActivity.attachBaseContext takes: a
        // SettingsRepository over the production DataStore, read back
        // synchronously through AppLocaleSwitcher.readPersistedLanguage.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        repo.setLanguage(AppLanguage.ITALIAN)
        assertEquals(AppLanguage.ITALIAN, AppLocaleSwitcher.readPersistedLanguage(context))
        repo.setLanguage(AppLanguage.ARABIC)
        assertEquals(AppLanguage.ARABIC, AppLocaleSwitcher.readPersistedLanguage(context))
    }

    @Test
    fun `persisted language drives string resolution`() {
        val base = ApplicationProvider.getApplicationContext<Context>()

        // French: the device locale under Robolectric is not French, yet
        // the French-wrapped context must resolve the French value of a
        // migrated key (export_tab_pdf_blueprint lives in all 8 locales).
        val french = AppLocaleSwitcher.wrap(base, AppLanguage.FRENCH)
        assertEquals(AppLanguage.FRENCH, AppLocaleSwitcher.currentLanguageOf(french))
        assertEquals("Plan 2D et PDF", french.getString(R.string.export_tab_pdf_blueprint))

        // Arabic resolves back to the default values/ strings.
        val arabic = AppLocaleSwitcher.wrap(base, AppLanguage.ARABIC)
        assertEquals(AppLanguage.ARABIC, AppLocaleSwitcher.currentLanguageOf(arabic))
        assertEquals("مخطط 2D و PDF", arabic.getString(R.string.export_tab_pdf_blueprint))

        // English resolves to values-en/.
        val english = AppLocaleSwitcher.wrap(base, AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, AppLocaleSwitcher.currentLanguageOf(english))
        assertEquals("2D plan and PDF", english.getString(R.string.export_tab_pdf_blueprint))
    }

    @Test
    fun `wrapped context carries the language layout direction`() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val arabic = AppLocaleSwitcher.wrap(base, AppLanguage.ARABIC)
        assertEquals(View.LAYOUT_DIRECTION_RTL, arabic.resources.configuration.layoutDirection)
        val french = AppLocaleSwitcher.wrap(base, AppLanguage.FRENCH)
        assertEquals(View.LAYOUT_DIRECTION_LTR, french.resources.configuration.layoutDirection)
    }

    @Test
    fun `setAppLanguage raises a one-shot recreate request after the write lands`() {
        val repo = newRepository()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = KitchenEditorViewModel(
            application = app,
            repository = KitchenProjectRepositoryImpl(dao = null),
            settingsRepository = repo
        )

        viewModel.setAppLanguage(AppLanguage.FRENCH)

        // The request is raised only after the DataStore write lands, in
        // viewModelScope (Dispatchers.Main, paused under Robolectric) —
        // pump the looper the same way SettingsRepositoryTest does.
        val deadline = System.currentTimeMillis() + 10_000L
        while (viewModel.uiState.value.localeRecreateRequest != AppLanguage.FRENCH &&
            System.currentTimeMillis() < deadline
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertEquals(AppLanguage.FRENCH, viewModel.uiState.value.localeRecreateRequest)
        assertEquals(AppLanguage.FRENCH, viewModel.uiState.value.appLanguage)
        assertTrue(System.currentTimeMillis() < deadline)

        // MainActivity consumes the request before recreating: it clears.
        viewModel.consumeLocaleRecreateRequest()
        assertNull(viewModel.uiState.value.localeRecreateRequest)
        // The language itself stays — only the one-shot request clears.
        assertEquals(AppLanguage.FRENCH, viewModel.uiState.value.appLanguage)
    }
}

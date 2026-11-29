package com.example

import android.content.Context
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.core.i18n.AppLanguage
import com.example.core.i18n.KitchenRegion
import com.example.core.units.MeasurementUnitSystem
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.data.settings.AppSettings
import com.example.data.settings.AppSettingsDefaults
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * v2.0 Phase A slice 6 — DataStore settings persistence.
 *
 * The repository is exercised against a real Preferences DataStore backed
 * by a unique temp file per test (Robolectric provides the Context, the
 * same way RoomDatabaseSchemaTest obtains one), so these are true
 * round-trip tests, not mocks of the mapping layer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsRepositoryTest {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val stores = mutableListOf<DataStore<Preferences>>()

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun newRepository(): SettingsRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(
            context.cacheDir,
            "test_settings_${UUID.randomUUID()}.preferences_pb"
        )
        val store = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file }
        )
        stores += store
        return SettingsRepository(store)
    }

    @Test
    fun `fresh store returns the old in-memory defaults`() = runBlocking {
        val repo = newRepository()
        val settings = repo.settings.first()

        assertEquals(AppSettingsDefaults.DEFAULT, settings)
        assertEquals(AppLanguage.ARABIC, settings.appLanguage)
        assertEquals(MeasurementUnitSystem.METRIC, settings.unitSystem)
        assertEquals(KitchenRegion.MENA_GULF, settings.kitchenRegion)
        assertEquals("AED", settings.currencyCode)
    }

    @Test
    fun `language units region and currency survive a write then read round-trip`() = runBlocking {
        val repo = newRepository()

        // A region pick adopts the region defaults in one atomic edit.
        repo.setRegion(KitchenRegion.NORTH_AMERICA)

        val settings = repo.settings.first()
        assertEquals("en", settings.languageCode)
        assertEquals(AppLanguage.ENGLISH, settings.appLanguage)
        assertEquals(MeasurementUnitSystem.IMPERIAL, settings.unitSystem)
        assertEquals(KitchenRegion.NORTH_AMERICA, settings.kitchenRegion)
        assertEquals("USD", settings.currencyCode)

        // Individual overrides after a region pick stick.
        repo.setLanguage(AppLanguage.FRENCH)
        repo.setUnitSystem(MeasurementUnitSystem.METRIC)
        val overridden = repo.settings.first()
        assertEquals(AppLanguage.FRENCH, overridden.appLanguage)
        assertEquals(MeasurementUnitSystem.METRIC, overridden.unitSystem)
        assertEquals(KitchenRegion.NORTH_AMERICA, overridden.kitchenRegion)
        assertEquals("USD", overridden.currencyCode)
    }

    @Test
    fun `region pick moves the sun location to the region reference city`() = runBlocking {
        val repo = newRepository()
        repo.setRegion(KitchenRegion.NORTH_AMERICA)
        val settings = repo.settings.first()
        assertEquals(40.71f, settings.latitudeDeg, 0.001f)
        assertEquals(-74.01f, settings.longitudeDeg, 0.001f)

        repo.setRegion(KitchenRegion.MENA_GULF)
        val mena = repo.settings.first()
        assertEquals(31.95f, mena.latitudeDeg, 0.001f)
        assertEquals(35.93f, mena.longitudeDeg, 0.001f)
    }

    @Test
    fun `manual sun location survives a write then read round-trip`() = runBlocking {
        val repo = newRepository()
        repo.setLocation(52.52f, 13.40f)
        val settings = repo.settings.first()
        assertEquals(52.52f, settings.latitudeDeg, 0.001f)
        assertEquals(13.40f, settings.longitudeDeg, 0.001f)
        // The region stays untouched by a manual location override.
        assertEquals(KitchenRegion.MENA_GULF, settings.kitchenRegion)
    }

    @Test
    fun `setSettings persists all four values atomically`() = runBlocking {
        val repo = newRepository()
        repo.setSettings(
            AppSettings(
                languageCode = "pt",
                unitSystemName = "IMPERIAL",
                regionName = "BRAZIL_LATAM",
                currencyCode = "BRL"
            )
        )
        val settings = repo.settings.first()
        assertEquals(AppLanguage.PORTUGUESE, settings.appLanguage)
        assertEquals(MeasurementUnitSystem.IMPERIAL, settings.unitSystem)
        assertEquals(KitchenRegion.BRAZIL_LATAM, settings.kitchenRegion)
        assertEquals("BRL", settings.currencyCode)
    }

    @Test
    fun `unknown stored codes fall back to defaults instead of crashing`() = runBlocking {
        val repo = newRepository()
        // Write garbage straight into the store, bypassing the typed setters.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "test_settings_garbage.preferences_pb")
        val rawStore = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file }
        )
        stores += rawStore
        rawStore.edit { prefs ->
            prefs[SettingsRepository.KEY_LANGUAGE] = "xx"
            prefs[SettingsRepository.KEY_UNITS] = "BOGUS"
            prefs[SettingsRepository.KEY_REGION] = "NOPE"
            prefs[SettingsRepository.KEY_CURRENCY] = "USD"
        }
        val settings = SettingsRepository(rawStore).settings.first()
        assertEquals(AppLanguage.ARABIC, settings.appLanguage)
        assertEquals(MeasurementUnitSystem.METRIC, settings.unitSystem)
        assertEquals(KitchenRegion.MENA_GULF, settings.kitchenRegion)
        // Currency is a free-form code: an unknown-but-wellformed value is kept.
        assertEquals("USD", settings.currencyCode)
    }

    @Test
    fun `region defaults map to the documented language units and currency`() {
        val mena = AppSettingsDefaults.fromRegion(KitchenRegion.MENA_GULF)
        assertEquals("ar", mena.languageCode)
        assertEquals("METRIC", mena.unitSystemName)
        assertEquals("AED", mena.currencyCode)

        val na = AppSettingsDefaults.fromRegion(KitchenRegion.NORTH_AMERICA)
        assertEquals("en", na.languageCode)
        assertEquals("IMPERIAL", na.unitSystemName)
        assertEquals("USD", na.currencyCode)
    }

    @Test
    fun `viewModel applies the persisted language on startup without user interaction`() {
        val repo = newRepository()
        runBlocking {
            repo.setLanguage(AppLanguage.FRENCH)
            repo.setUnitSystem(MeasurementUnitSystem.IMPERIAL)
        }

        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = KitchenEditorViewModel(
            application = app,
            repository = KitchenProjectRepositoryImpl(dao = null),
            settingsRepository = repo
        )

        // viewModelScope runs on Dispatchers.Main (Robolectric's paused
        // main looper) while the DataStore read runs on IO: pump the looper
        // until the startup load lands, with a hard deadline.
        val deadline = System.currentTimeMillis() + 10_000L
        while (viewModel.uiState.value.appLanguage != AppLanguage.FRENCH &&
            System.currentTimeMillis() < deadline
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertEquals(AppLanguage.FRENCH, viewModel.uiState.value.appLanguage)
        assertEquals(MeasurementUnitSystem.IMPERIAL, viewModel.uiState.value.unitSystem)
        assertTrue(System.currentTimeMillis() < deadline)
    }

    @Test
    fun `viewModel setters persist through to the store`() {
        val repo = newRepository()
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = KitchenEditorViewModel(
            application = app,
            repository = KitchenProjectRepositoryImpl(dao = null),
            settingsRepository = repo
        )

        viewModel.setAppLanguage(AppLanguage.GERMAN)
        viewModel.setKitchenRegion(KitchenRegion.EUROPE)
        viewModel.toggleUnitSystem()

        runBlocking {
            val deadline = System.currentTimeMillis() + 10_000L
            var settings = repo.settings.first()
            // Region pick resets language to English + metric; the toggle
            // then flips units to imperial. Wait for the async writes. The
            // setters launch in viewModelScope (Dispatchers.Main, paused
            // under Robolectric), so the main looper must be pumped here —
            // without idle() the writes never run and this times out.
            while (settings.unitSystem != MeasurementUnitSystem.IMPERIAL &&
                System.currentTimeMillis() < deadline
            ) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(50)
                settings = repo.settings.first()
            }
            assertEquals(KitchenRegion.EUROPE, settings.kitchenRegion)
            assertEquals(AppLanguage.ENGLISH, settings.appLanguage)
            assertEquals(MeasurementUnitSystem.IMPERIAL, settings.unitSystem)
            assertEquals("EUR", settings.currencyCode)
            assertTrue(System.currentTimeMillis() < deadline)
        }
    }
}

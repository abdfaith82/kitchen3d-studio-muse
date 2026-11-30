package com.example.di

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.data.local.KitchenDatabase
import com.example.data.local.autosave.ProjectAutoSaveManager
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.data.settings.SettingsRepository
import com.example.domain.repository.KitchenProjectRepository
import com.example.presentation.viewmodel.KitchenEditorViewModel
import kotlinx.coroutines.CoroutineScope

/**
 * Slice 9 (v2.0 Phase A) — manual dependency container.
 *
 * Plain Kotlin, no Hilt/Koin, no annotations, no codegen, no new
 * dependencies. This replaces the ad-hoc construction that used to live
 * in [KitchenEditorViewModel]'s default constructor parameters
 * (`KitchenProjectRepositoryImpl(dao = KitchenDatabase.getInstance(app)...)`
 * and `SettingsRepository(app)`): MainActivity now builds the ViewModel
 * from this container instead of relying on those defaults, so there is
 * exactly one place that knows how the app-level singletons are built.
 *
 * What it owns:
 * - [database]: the Room database singleton (via [KitchenDatabase.getInstance]).
 * - [repository]: the [KitchenProjectRepository] backed by that database's DAO.
 * - [settingsRepository]: the DataStore-backed [SettingsRepository].
 * - The auto-save manager: [ProjectAutoSaveManager] is ViewModel-scoped
 *   (it needs the ViewModel's `viewModelScope`), so the container owns a
 *   factory for it ([newAutoSaveManager]) rather than an instance — every
 *   manager it creates is wired to the same [repository] singleton.
 * - The ViewModel: [newEditorViewModel] / [editorViewModelFactory] build
 *   the editor ViewModel from the singletons above.
 *
 * Test seam: the constructor's `override*` parameters let a test supply
 * its own repository / settings (e.g. `KitchenProjectRepositoryImpl(dao =
 * null)` plus a temp-file DataStore, the same pattern
 * ViewModelSplitTest / SettingsRepositoryTest already use) without ever
 * touching the real database. Existing tests that construct the ViewModel
 * directly are untouched — the ViewModel's constructor and its defaults
 * are unchanged, so they keep passing as-is.
 */
class AppContainer(
    private val application: Application,
    overrideRepository: KitchenProjectRepository? = null,
    overrideSettingsRepository: SettingsRepository? = null
) {

    /** Room database singleton for the app. */
    val database: KitchenDatabase by lazy { KitchenDatabase.getInstance(application) }

    /** Project repository backed by [database]'s DAO (or the test override). */
    val repository: KitchenProjectRepository by lazy {
        overrideRepository ?: KitchenProjectRepositoryImpl(dao = database.kitchenProjectDao(), resolve = { res, args -> application.getString(res, *args) })
    }

    /** DataStore-backed global settings repository (or the test override). */
    val settingsRepository: SettingsRepository by lazy {
        overrideSettingsRepository ?: SettingsRepository(application)
    }

    /**
     * Creates a [ProjectAutoSaveManager] wired to this container's
     * [repository]. The manager itself stays ViewModel-scoped: callers pass
     * the scope it should live in (normally the ViewModel's viewModelScope).
     */
    fun newAutoSaveManager(scope: CoroutineScope): ProjectAutoSaveManager =
        ProjectAutoSaveManager(scope = scope, repository = repository)

    /** Builds the editor ViewModel from this container's singletons. */
    fun newEditorViewModel(): KitchenEditorViewModel =
        KitchenEditorViewModel(application, repository, settingsRepository)

    /** Factory for `by viewModels { ... }` in MainActivity. */
    fun editorViewModelFactory(): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(KitchenEditorViewModel::class.java)) {
                    return newEditorViewModel() as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
}

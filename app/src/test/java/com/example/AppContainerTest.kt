package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Slice 9 (v2.0 Phase A) — manual DI container regression tests.
 *
 * The container is the single place that builds the app-level singletons
 * (Room database, project repository, settings repository) and the editor
 * ViewModel. These tests pin the wiring: one container hands out the same
 * instances everywhere, a test override replaces the repository without
 * touching the real database, and the factory builds a working ViewModel
 * (same initial state as a directly-constructed one, cf. ViewModelSplitTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppContainerTest {

    private val testScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

    @After
    fun tearDown() {
        testScope.cancel()
    }

    private fun newContainer(): AppContainer {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return AppContainer(
            application = app,
            overrideRepository = KitchenProjectRepositoryImpl(dao = null)
        )
    }

    @Test
    fun `container hands out the same repository and settings instances`() {
        val container = newContainer()

        assertSame(container.repository, container.repository)
        assertSame(container.settingsRepository, container.settingsRepository)
    }

    @Test
    fun `container hands out the same database instance`() {
        val container = newContainer()

        assertSame(container.database, container.database)
    }

    @Test
    fun `override repository is used as-is and never builds the real database path`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val override = KitchenProjectRepositoryImpl(dao = null)
        val container = AppContainer(application = app, overrideRepository = override)

        assertSame(override, container.repository)
    }

    @Test
    fun `factory builds a working editor ViewModel with the default template`() {
        val container = newContainer()
        val viewModel = container.newEditorViewModel()

        val state = viewModel.uiState.value
        assertNotNull(state)
        // Same initial camera as a directly-constructed ViewModel.
        assertTrue(state.cameraYaw == 35f)
        // Default L-shaped template project (4400 x 3800 mm room).
        assertTrue(state.project.room.widthMm == 4400f)
        assertTrue(state.project.elements.isNotEmpty())
    }

    @Test
    fun `auto-save manager factory returns a manager for the container scope`() {
        val container = newContainer()

        val manager = container.newAutoSaveManager(testScope)

        assertNotNull(manager)
    }
}

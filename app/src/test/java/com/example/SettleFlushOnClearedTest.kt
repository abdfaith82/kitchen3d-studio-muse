package com.example

import com.example.core.math.Vector3
import com.example.core.persistence.ProjectSettleDebouncer
import com.example.data.local.autosave.ProjectAutoSaveManager
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomStructure
import com.example.domain.repository.BillOfMaterials
import com.example.domain.repository.KitchenProject
import com.example.domain.repository.KitchenProjectRepository
import com.example.presentation.viewmodel.ProjectStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Phase E step 6 sub-slice 6 — settle-window flush on clear.
 *
 * Proves at the holder level (virtual time, no Android framework) that a
 * non-drag edit is not lost if the editor is torn down inside the 400 ms
 * settle window:
 *  - a pending edit is persisted by [ProjectStateHolder.flushPendingOnCleared]
 *    even after the holder's main scope is cancelled (the ViewModel-clear
 *    simulation: viewModelScope dies with the ViewModel);
 *  - the flush carries the FRESHEST project, not a stale pending pose;
 *  - the flush is a no-op when nothing is pending (no duplicate write).
 * Plus a debouncer-level test that the flush launch itself survives its
 * main scope being cancelled — the mechanism the holder relies on.
 *
 * Note: the settle path hops to Dispatchers.Default (real threads) for
 * validation / BOM / cost, so the tests poll the fake repository with
 * [runCurrent] + short real sleeps instead of asserting immediately after
 * virtual-time advances.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettleFlushOnClearedTest {

    private fun projectAt(xMm: Float): KitchenProject {
        val elem = KitchenElement(
            id = "cab-1",
            name = "base",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(xMm, 0f, 300f)
        )
        return KitchenProject(
            id = "proj-1",
            name = "test",
            room = RoomStructure(),
            elements = listOf(elem),
            createdAt = 0L
        )
    }

    /** Records every Room write; updateProject runs on Dispatchers.Default. */
    private class FakeRepo(initial: KitchenProject) : KitchenProjectRepository {
        val updated: MutableList<KitchenProject> =
            Collections.synchronizedList(mutableListOf())
        private val initialProject = initial

        override fun getProject(): Flow<KitchenProject> = flowOf(initialProject)
        override suspend fun updateProject(project: KitchenProject) {
            updated.add(project)
        }
        override fun getSampleTemplates(): List<KitchenProject> = emptyList()
        override suspend fun loadTemplate(templateId: String) {}
        override fun generateBillOfMaterials(
            project: KitchenProject,
            enabledAccessoryIds: Set<String>
        ): BillOfMaterials = BillOfMaterials(
            projectName = project.name,
            items = emptyList(),
            totalCabinetsCount = 0,
            totalLinearMeters = 0f,
            countertopAreaSquareMeters = 0f,
            generatedDate = ""
        )
    }

    private fun TestScope.holderWith(
        repo: FakeRepo,
        holderScope: CoroutineScope,
        flushScope: CoroutineScope
    ): ProjectStateHolder {
        // The autosave engine's periodic loop + debounce live in backgroundScope:
        // fire-and-forget work that must not block test completion.
        val autoSave = ProjectAutoSaveManager(
            dao = null,
            scope = backgroundScope,
            repository = repo
        )
        return ProjectStateHolder(
            scope = holderScope,
            repository = repo,
            autoSaveManager = autoSave,
            initialProject = projectAt(100f),
            flushScope = flushScope
        )
    }

    /** Polls until the fake holds [expected] writes (or the bound is hit). */
    private fun TestScope.waitForWrites(repo: FakeRepo, expected: Int) {
        var tries = 0
        while (repo.updated.size < expected && tries < 300) {
            runCurrent()
            Thread.sleep(10)
            tries++
        }
    }

    @Test
    fun clearedFlushPersistsPendingEditAfterMainScopeCancelled() = runTest {
        val repo = FakeRepo(projectAt(100f))
        val holderScope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val flushScope = TestScope(testScheduler)
        val holder = holderWith(repo, holderScope, flushScope)

        // Let the initial project's settle land, then isolate the test edit.
        advanceTimeBy(500L)
        waitForWrites(repo, 1)
        assertEquals(1, repo.updated.size)
        repo.updated.clear()

        // A non-drag edit, 100 ms into its 400 ms settle window: still pending.
        holder.update { it.copy(project = projectAt(150f)) }
        runCurrent()
        assertTrue(holder.hasPendingSettle())
        assertTrue(repo.updated.isEmpty())

        // Simulate ViewModel clear: the main scope dies, then onCleared flushes.
        holderScope.cancel()
        holder.flushPendingOnCleared()
        waitForWrites(repo, 1)
        assertEquals(listOf(projectAt(150f)), repo.updated)

        // The cancelled timer must never fire a duplicate write.
        advanceTimeBy(2000L)
        waitForWrites(repo, 1)
        assertEquals(1, repo.updated.size)
        flushScope.cancel()
    }

    @Test
    fun clearedFlushCarriesFreshestProjectNotStalePending() = runTest {
        val repo = FakeRepo(projectAt(100f))
        val holderScope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val flushScope = TestScope(testScheduler)
        val holder = holderWith(repo, holderScope, flushScope)

        advanceTimeBy(500L)
        waitForWrites(repo, 1)
        repo.updated.clear()

        // Two quick edits: the collector delivers both, the pending one is 180.
        holder.update { it.copy(project = projectAt(150f)) }
        runCurrent()
        holder.update { it.copy(project = projectAt(180f)) }
        runCurrent()
        advanceTimeBy(100L)
        assertTrue(holder.hasPendingSettle())

        holderScope.cancel()
        holder.flushPendingOnCleared()
        waitForWrites(repo, 1)
        assertEquals(listOf(projectAt(180f)), repo.updated)
        flushScope.cancel()
    }

    @Test
    fun clearedFlushIsNoopWhenNothingPending() = runTest {
        val repo = FakeRepo(projectAt(100f))
        val holderScope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val flushScope = TestScope(testScheduler)
        val holder = holderWith(repo, holderScope, flushScope)

        advanceTimeBy(500L)
        waitForWrites(repo, 1)
        assertEquals(1, repo.updated.size)
        assertFalse(holder.hasPendingSettle())

        holderScope.cancel()
        holder.flushPendingOnCleared()
        advanceTimeBy(2000L)
        waitForWrites(repo, 1)
        assertEquals(1, repo.updated.size)
        flushScope.cancel()
    }

    @Test
    fun debouncerFlushSurvivesMainScopeCancellation() = runTest {
        val persisted = Collections.synchronizedList(mutableListOf<KitchenProject>())
        val workScope = TestScope(testScheduler) // stands in for viewModelScope
        val flushScope = TestScope(testScheduler) // clear-surviving scope
        val debouncer = ProjectSettleDebouncer(
            scope = workScope,
            flushScope = flushScope,
            onSettled = { persisted.add(it) }
        )

        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(100L)
        assertTrue(debouncer.hasPendingProject())

        // ViewModel cleared: the timer dies with its scope...
        workScope.cancel()
        // ...but the onCleared flush still dispatches in the surviving scope.
        debouncer.flushNow(projectAt(150f))
        runCurrent()
        assertEquals(listOf(projectAt(150f)), persisted)
        flushScope.cancel()
    }
}

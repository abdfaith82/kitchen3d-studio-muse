package com.example

import com.example.core.math.Vector3
import com.example.core.persistence.ProjectSettleDebouncer
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 5 (v2.0 Phase A) — drag debounce + commit-on-release.
 *
 * Proves at the logic level (virtual time, no Android framework) that the
 * settle debouncer the ViewModel now routes every project change through:
 *  - rapid successive move events produce ONE persisted write, carrying the
 *    LAST position, only after the settle window;
 *  - a drag-end flush persists IMMEDIATELY, without waiting for the window,
 *    and the cancelled timer never fires a duplicate write;
 *  - a drag that returns the element to its exact start pose never persists
 *    a stale intermediate pose (de-dup happens at dispatch, not on intake).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DragPersistDebouncerTest {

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

    @Test
    fun rapidMovesProduceSingleWriteWithLastPositionAfterSettle() = runTest {
        val persisted = mutableListOf<KitchenProject>()
        val debouncer = ProjectSettleDebouncer(
            scope = this,
            settleDelayMs = 400L,
            onSettled = { persisted.add(it) }
        )

        // 10 drag-move events, 50 ms apart — a ~500 ms drag at 20 Hz.
        repeat(10) { i ->
            debouncer.onProjectChanged(projectAt(100f + i * 10f))
            advanceTimeBy(50L)
        }
        // Still inside the settle window after the last event: nothing written.
        assertTrue(persisted.isEmpty())
        assertTrue(debouncer.hasPendingProject())

        advanceTimeBy(400L)
        runCurrent()
        assertEquals(1, persisted.size)
        assertEquals(projectAt(190f), persisted.single())
        assertFalse(debouncer.hasPendingProject())
    }

    @Test
    fun dragEndFlushPersistsImmediatelyWithoutWaiting() = runTest {
        val persisted = mutableListOf<KitchenProject>()
        val debouncer = ProjectSettleDebouncer(
            scope = this,
            settleDelayMs = 400L,
            onSettled = { persisted.add(it) }
        )

        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(100L) // well inside the 400 ms window: nothing yet
        assertTrue(persisted.isEmpty())

        // Pointer-up: commit-on-release flushes at once.
        debouncer.flushNow(projectAt(150f))
        runCurrent()
        assertEquals(listOf(projectAt(150f)), persisted)

        // The cancelled debounce timer must never fire a duplicate write.
        advanceTimeBy(1000L)
        runCurrent()
        assertEquals(1, persisted.size)
    }

    @Test
    fun flushWithLatestProjectPersistsFreshestState() = runTest {
        val persisted = mutableListOf<KitchenProject>()
        val debouncer = ProjectSettleDebouncer(
            scope = this,
            settleDelayMs = 400L,
            onSettled = { persisted.add(it) }
        )

        // Only the first move reached the debouncer; the collector may lag
        // one emission behind the drag-end callback, so flush carries the
        // freshest project explicitly — it must win over the pending one.
        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(50L)
        debouncer.flushNow(projectAt(180f))
        runCurrent()
        assertEquals(listOf(projectAt(180f)), persisted)

        advanceTimeBy(1000L)
        runCurrent()
        assertEquals(1, persisted.size)
    }

    @Test
    fun alreadyPersistedProjectIsNotWrittenAgain() = runTest {
        val persisted = mutableListOf<KitchenProject>()
        val debouncer = ProjectSettleDebouncer(
            scope = this,
            settleDelayMs = 400L,
            onSettled = { persisted.add(it) }
        )

        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(1, persisted.size)

        // Same project re-emitted (or flushed again): no duplicate Room write.
        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(500L)
        runCurrent()
        debouncer.flushNow(projectAt(100f))
        runCurrent()
        assertEquals(1, persisted.size)
    }

    @Test
    fun dragReturningToStartPoseNeverPersistsStaleIntermediatePose() = runTest {
        val persisted = mutableListOf<KitchenProject>()
        val debouncer = ProjectSettleDebouncer(
            scope = this,
            settleDelayMs = 400L,
            onSettled = { persisted.add(it) }
        )

        // Start pose persisted first.
        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(listOf(projectAt(100f)), persisted)

        // Drag out and back to the exact start pose, fast.
        debouncer.onProjectChanged(projectAt(160f))
        advanceTimeBy(50L)
        debouncer.onProjectChanged(projectAt(100f))
        advanceTimeBy(500L)
        runCurrent()

        // The DB already holds the start pose: the intermediate 160 mm pose
        // must NEVER be written, and the final pose needs no second write.
        assertEquals(listOf(projectAt(100f)), persisted)
    }

    @Test
    fun flushWithNothingPendingIsANoOp() = runTest {
        val persisted = mutableListOf<KitchenProject>()
        val debouncer = ProjectSettleDebouncer(
            scope = this,
            settleDelayMs = 400L,
            onSettled = { persisted.add(it) }
        )

        debouncer.flushNow()
        runCurrent()
        assertTrue(persisted.isEmpty())
        assertFalse(debouncer.hasPendingProject())
    }
}

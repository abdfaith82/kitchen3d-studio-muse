package com.example.core.persistence

import com.example.domain.repository.KitchenProject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Slice 5 (v2.0 Phase A) — debounced settle + commit-on-release for project persistence.
 *
 * Problem (audit): every drag event rewrote the whole Room DB (the ViewModel's
 * project collector called `repository.updateProject` — plus BOM/cost recompute —
 * on every pointer-move emission), so dragging was janky and did wasteful I/O.
 *
 * This helper owns ONLY the scheduling:
 *  - Live drag: the ViewModel keeps updating the in-memory `_uiState` on every
 *    move event; [onProjectChanged] just (re)schedules a settle — no Room write.
 *  - Debounce: a single [Job] is cancelled/rescheduled per event; the settle
 *    callback fires only after [settleDelayMs] of quiet (default 400 ms).
 *  - Commit-on-release: [flushNow] cancels the timer and persists immediately,
 *    so no position is lost if the app is backgrounded right after a drag.
 *    It takes the freshest project explicitly because the StateFlow collector
 *    may not have delivered the last move emission yet when drag-end fires.
 *
 * De-dup is done at DISPATCH time, deliberately not in [onProjectChanged]:
 * if a drag returns the element to its exact start pose, the intermediate
 * poses are still pending and must be superseded by the final pose — skipping
 * the final emission in [onProjectChanged] would leave a STALE pending write
 * behind. Dispatching only when the project differs from the last settled /
 * in-flight one gives exactly-one-write-per-distinct-project semantics.
 *
 * All calls are expected from the Main thread (ViewModel scope); the helper
 * keeps no thread-safety of its own. [onSettled] itself may switch dispatchers.
 */
class ProjectSettleDebouncer(
    private val scope: CoroutineScope,
    private val settleDelayMs: Long = DEFAULT_SETTLE_DELAY_MS,
    private val onSettled: suspend (KitchenProject) -> Unit,
    // Phase E step 6 sub-slice 6 — the flush launch runs here, not in `scope`:
    // a flush started from ViewModel.onCleared must survive viewModelScope
    // cancellation (the scope is cancelled as part of clearing, right after
    // onCleared returns, so a launch in it would die before the Room write
    // lands). Defaults to `scope`, so drag-end flushes and existing callers
    // and tests behave exactly as before.
    private val flushScope: CoroutineScope = scope
) {
    companion object {
        /** Settle window: drags pause longer than this only when the finger lifts. */
        const val DEFAULT_SETTLE_DELAY_MS = 400L
    }

    private var pendingProject: KitchenProject? = null
    private var settleJob: Job? = null
    private var lastSettledProject: KitchenProject? = null
    private var inFlightProject: KitchenProject? = null

    /**
     * A new project state arrived (e.g. one drag-move event). Reschedules the
     * settle — cancels any pending timer and starts a fresh [settleDelayMs]
     * window. Never writes synchronously.
     */
    fun onProjectChanged(project: KitchenProject) {
        pendingProject = project
        settleJob?.cancel()
        settleJob = scope.launch {
            delay(settleDelayMs)
            val toSettle = pendingProject
            pendingProject = null
            settleJob = null
            dispatch(toSettle)
        }
    }

    /**
     * Commit-on-release: persist right now instead of waiting out the window.
     * [latest] is the freshest project (the ViewModel's current state) — it
     * wins over [pendingProject] because the collector may lag one emission
     * behind the drag-end callback. No-op when there is nothing to persist.
     */
    /**
     * Returns the launched dispatch job, or null when there was nothing to
     * persist. Callers that need the write to outlive their own scope
     * (notably the onCleared flush) use the returned job to observe it.
     */
    fun flushNow(latest: KitchenProject? = null): Job? {
        val toSettle = latest ?: pendingProject ?: return null
        pendingProject = null
        settleJob?.cancel()
        settleJob = null
        return flushScope.launch { dispatch(toSettle) }
    }

    /** True while a project change is waiting out its settle window. */
    fun hasPendingProject(): Boolean = pendingProject != null

    private suspend fun dispatch(project: KitchenProject?) {
        if (project == null) return
        if (project == lastSettledProject || project == inFlightProject) return
        inFlightProject = project
        try {
            onSettled(project)
            lastSettledProject = project
        } finally {
            if (inFlightProject == project) inFlightProject = null
        }
    }
}

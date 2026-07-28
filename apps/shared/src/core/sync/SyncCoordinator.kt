package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.network.NetworkAvailability
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class SyncRuntimeState(
    val activeScope: OutboxScope? = null,
    val isRunning: Boolean = false,
    val pendingRequest: Boolean = false,
    val lastStartedAt: Long? = null,
    val lastFinishedAt: Long? = null,
    val lastSuccessfulAt: Long? = null,
    val lastResult: SyncRunResult? = null,
    val lastError: DataError? = null,
    val summary: OutboxSummary = OutboxSummary(),
    val runningBatchId: Long? = null,
    val lastCompletedBatchId: Long = 0,
) {
    val pendingCount: Long get() = summary.pending
    val runningCommandCount: Long get() = summary.running
    val retryCount: Long get() = summary.retrying
    val rejectedCount: Long get() = summary.rejected
    val conflictCount: Long get() = summary.conflicted
}

interface SyncRuntime {
    val runtimeState: StateFlow<SyncRuntimeState>

    fun requestSync()
}

/**
 * Application-scoped owner of Outbox synchronization.  A ViewModel may request a run, but it
 * never owns the worker or the retry lifecycle.
 */
class SyncCoordinator(
    private val engine: OutboxSyncEngine,
    private val repository: OutboxRepository,
    private val requestBus: SyncRequestBus,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
    private val clock: AppClock,
    private val pullEngine: SyncPullEngine? = null,
    private val networkMonitor: NetworkMonitor? = null,
    private val wakeupMonitor: SyncWakeupMonitor? = null,
    applicationScope: CoroutineScope? = null,
    autoStart: Boolean = true,
) : SyncRuntime, ScheduledSyncRunner {
    private val scope = applicationScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableRuntimeState = MutableStateFlow(SyncRuntimeState())
    private var contextJob: Job? = null
    private var networkJob: Job? = null
    private var wakeupJob: Job? = null
    private var nextBatchId: Long = 0
    private var started = false

    override val runtimeState: StateFlow<SyncRuntimeState> = mutableRuntimeState.asStateFlow()

    init {
        if (autoStart) start()
    }

    fun start() {
        if (started) return
        started = true

        contextJob = scope.launch {
            combine(
                tenantState.tenantId,
                sessionManager.session,
            ) { tenantId, session ->
                if (tenantId == null || !session.isAuthenticated) {
                    null
                } else {
                    session.user?.id?.let { userId -> OutboxScope(tenantId, userId) }
                }
            }
                .distinctUntilChanged()
                .collectLatest(::runScope)
        }
        networkJob = networkMonitor?.let { monitor ->
            scope.launch {
                monitor.availability
                    .distinctUntilChanged()
                    .drop(1)
                    .filter { it == NetworkAvailability.Available }
                    .collect { requestBus.requestSync() }
            }
        }
        wakeupJob = wakeupMonitor?.let { monitor ->
            scope.launch {
                monitor.notifications.collect { requestBus.requestSync() }
            }
        }
    }

    override fun requestSync() {
        requestBus.requestSync()
    }

    override suspend fun runScheduledSync(timeoutMillis: Long): ScheduledSyncOutcome {
        require(timeoutMillis > 0)
        start()
        val expectedScope = currentScope() ?: return ScheduledSyncOutcome.Skipped

        return withTimeoutOrNull(timeoutMillis) {
            val initial = runtimeState.first { state ->
                state.activeScope == expectedScope || currentScope() != expectedScope
            }
            if (initial.activeScope != expectedScope) return@withTimeoutOrNull ScheduledSyncOutcome.Skipped

            val targetBatchId = when {
                initial.isRunning -> requireNotNull(initial.runningBatchId)
                initial.pendingRequest -> initial.lastCompletedBatchId + 1
                else -> {
                    requestSync()
                    initial.lastCompletedBatchId + 1
                }
            }
            val completed = runtimeState.first { state ->
                state.activeScope != expectedScope || state.lastCompletedBatchId >= targetBatchId
            }
            if (completed.activeScope != expectedScope) {
                ScheduledSyncOutcome.Skipped
            } else {
                completed.lastError
                    ?.let(ScheduledSyncOutcome::Failed)
                    ?: ScheduledSyncOutcome.Completed(completed.lastResult)
            }
        } ?: ScheduledSyncOutcome.TimedOut
    }

    private suspend fun runScope(activeScope: OutboxScope?) {
        mutableRuntimeState.value = SyncRuntimeState(
            activeScope = activeScope,
            pendingRequest = activeScope != null,
        )
        if (activeScope == null) return

        coroutineScope {
            val triggers = Channel<Unit>(Channel.CONFLATED)
            launch {
                repository.observeSummary(activeScope).collect { summary ->
                    updateFor(activeScope) { it.copy(summary = summary) }
                }
            }
            launch {
                requestBus.requests
                    .onStart { emit(Unit) }
                    .collect {
                        updateFor(activeScope) { it.copy(pendingRequest = true) }
                        triggers.trySend(Unit)
                    }
            }

            for (ignored in triggers) {
                if (currentScope() != activeScope) continue
                updateFor(activeScope) { it.copy(pendingRequest = false) }
                runOnce(activeScope)
            }
        }
    }

    /** Runs one batch for the immutable scope captured by the active lifecycle collector. */
    private suspend fun runOnce(activeScope: OutboxScope) {
        val batchId = ++nextBatchId
        updateFor(activeScope) {
            it.copy(
                activeScope = activeScope,
                isRunning = true,
                runningBatchId = batchId,
                lastStartedAt = clock.nowMillis(),
                lastResult = null,
                lastError = null,
            )
        }

        try {
            val pushResult = engine.run(activeScope)
            val pullResult = pullEngine?.run(activeScope) ?: SyncPullResult()
            val result = pushResult.copy(
                pulledChanges = pullResult.appliedChanges,
                blockedPullResources = pullResult.blockedResources,
            )
            if (currentScope() != activeScope) return
            val finishedAt = clock.nowMillis()
            updateFor(activeScope) {
                it.copy(
                    isRunning = false,
                    runningBatchId = null,
                    lastCompletedBatchId = batchId,
                    lastFinishedAt = finishedAt,
                    lastSuccessfulAt = finishedAt,
                    lastResult = result,
                    lastError = null,
                )
            }
        } catch (cancellation: CancellationException) {
            updateFor(activeScope) { it.copy(isRunning = false, runningBatchId = null) }
            throw cancellation
        } catch (failure: Exception) {
            updateFor(activeScope) {
                it.copy(
                    isRunning = false,
                    runningBatchId = null,
                    lastCompletedBatchId = batchId,
                    lastFinishedAt = clock.nowMillis(),
                    lastResult = null,
                    lastError = failure.toDataError().withoutServerMessage(),
                )
            }
        }
    }

    /** Stop listeners when an embedding host tears down the application. */
    fun stop() {
        contextJob?.cancel()
        contextJob = null
        networkJob?.cancel()
        networkJob = null
        wakeupJob?.cancel()
        wakeupJob = null
        started = false
        mutableRuntimeState.value = SyncRuntimeState()
    }

    private fun currentScope(): OutboxScope? {
        val tenantId = tenantState.tenantId.value ?: return null
        val session = sessionManager.current()
        if (!session.isAuthenticated) return null
        val userId = session.user?.id ?: return null
        return OutboxScope(tenantId, userId)
    }

    private inline fun updateFor(
        activeScope: OutboxScope,
        transform: (SyncRuntimeState) -> SyncRuntimeState,
    ) {
        mutableRuntimeState.update { state ->
            if (state.activeScope == activeScope) transform(state) else state
        }
    }

    private fun DataError.withoutServerMessage(): DataError = when (this) {
        is DataError.Api -> copy(serverMessage = null)
        else -> this
    }
}

package im.hikaru.ruoyi.client.app.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import im.hikaru.ruoyi.client.core.sync.SyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.OutboxRepository
import im.hikaru.ruoyi.client.core.sync.SyncRuntime
import im.hikaru.ruoyi.client.core.sync.SyncIssueClassifier
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class AppSyncStatusViewModel(
    private val syncRuntime: SyncRuntime,
    conflictRepository: SyncConflictRepository,
    outboxRepository: OutboxRepository,
    issueClassifiers: List<SyncIssueClassifier>,
) : ViewModel() {
    private val issueClassifiers = issueClassifiers.also { classifiers ->
        require(classifiers.all { it.issueKey.isNotBlank() }) {
            "Sync issue classifier keys must not be blank"
        }
        require(classifiers.map(SyncIssueClassifier::issueKey).distinct().size == classifiers.size) {
            "Sync issue classifier keys must be unique"
        }
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    private val unresolvedConflicts = syncRuntime.runtimeState
        .map { it.activeScope }
        .distinctUntilChanged()
        .flatMapLatest { scope ->
            if (scope == null) flowOf(emptyList()) else conflictRepository.observeUnresolved(scope)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val rejectedCommands = syncRuntime.runtimeState
        .map { it.activeScope }
        .distinctUntilChanged()
        .flatMapLatest { scope ->
            if (scope == null) flowOf(emptyList()) else outboxRepository.observeRejected(scope)
        }

    val uiState: StateFlow<AppSyncStatusUiState> = combine(
        syncRuntime.runtimeState,
        unresolvedConflicts,
        rejectedCommands,
    ) { runtime, conflicts, rejected ->
        val conflictCount = maxOf(runtime.conflictCount, conflicts.size.toLong())
        val rejectedCount = maxOf(runtime.rejectedCount, rejected.size.toLong())
        val conflictGroups = conflicts.mapNotNull { conflict ->
            issueClassifiers.firstOrNull { it.matchesConflict(conflict) }?.issueKey
        }.groupingBy(String::toString).eachCount()
        val rejectedGroups = rejected.mapNotNull { command ->
            issueClassifiers.firstOrNull { it.matchesRejected(command) }?.issueKey
        }.groupingBy(String::toString).eachCount()
        val issueGroups = issueClassifiers.mapNotNull { classifier ->
            val conflictGroupCount = conflictGroups[classifier.issueKey]?.toLong() ?: 0
            val rejectedGroupCount = rejectedGroups[classifier.issueKey]?.toLong() ?: 0
            if (conflictGroupCount == 0L && rejectedGroupCount == 0L) {
                null
            } else {
                AppSyncIssueGroup(
                    issueKey = classifier.issueKey,
                    conflictCount = conflictGroupCount,
                    rejectedCount = rejectedGroupCount,
                )
            }
        }
        val classifiedConflictCount = issueGroups.sumOf(AppSyncIssueGroup::conflictCount)
        val classifiedRejectedCount = issueGroups.sumOf(AppSyncIssueGroup::rejectedCount)
        AppSyncStatusUiState(
            hasActiveScope = runtime.activeScope != null,
            isRunning = runtime.isRunning,
            pendingRequest = runtime.pendingRequest,
            pendingCount = runtime.pendingCount,
            retryCount = runtime.retryCount,
            rejectedCount = rejectedCount,
            conflictCount = conflictCount,
            issueGroups = issueGroups,
            otherConflictCount = (conflictCount - classifiedConflictCount).coerceAtLeast(0),
            otherRejectedCount = (rejectedCount - classifiedRejectedCount).coerceAtLeast(0),
            lastError = runtime.lastError,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppSyncStatusUiState(),
    )

    fun onAction(action: AppSyncStatusAction) {
        when (action) {
            AppSyncStatusAction.RequestSync -> syncRuntime.requestSync()
        }
    }
}

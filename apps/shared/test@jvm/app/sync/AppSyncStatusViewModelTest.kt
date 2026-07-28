package im.hikaru.ruoyi.client.app.sync

import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.OutboxSummary
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxRepository
import im.hikaru.ruoyi.client.core.sync.OutboxStatus
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.SyncConflictResolutionOutcome
import im.hikaru.ruoyi.client.core.sync.SyncRuntime
import im.hikaru.ruoyi.client.core.sync.SyncRuntimeState
import im.hikaru.ruoyi.client.core.sync.SyncIssueClassifier
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressSyncIssueClassifier
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileSyncIssueClassifier
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInSyncIssueClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppSyncStatusViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun mapsRuntimeSummaryAndKnownAddressConflicts() = runTest {
        val scope = OutboxScope(tenantId = 1, userId = 7)
        val runtime = FakeSyncRuntime(
            SyncRuntimeState(
                activeScope = scope,
                summary = OutboxSummary(
                    pending = 2,
                    retrying = 1,
                    rejected = 1,
                    conflicted = 3,
                ),
            ),
        )
        val conflicts = FakeSyncConflictRepository(
            listOf(
                conflict("address", "member-address", "update"),
                conflict("address-delete", "member-address", "delete"),
                conflict("profile", "member-profile", "update"),
                conflict("unknown", "catalog-item", "update"),
            ),
        )
        val rejected = FakeOutboxRepository(
            listOf(
                rejected("rejected-address", "member-address", "update"),
                rejected("rejected-address-create", "member-address", "create"),
                rejected("rejected-profile", "member-profile", "update"),
                rejected("rejected-sign-in", "member-sign-in", "create"),
                rejected("rejected-unknown", "catalog-item", "update"),
            ),
        )
        val viewModel = AppSyncStatusViewModel(runtime, conflicts, rejected, issueClassifiers())
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        advanceUntilIdle()

        assertEquals(listOf(scope), conflicts.observedScopes)
        assertEquals(2, viewModel.uiState.value.pendingCount)
        assertEquals(1, viewModel.uiState.value.retryCount)
        assertEquals(5, viewModel.uiState.value.rejectedCount)
        assertEquals(4, viewModel.uiState.value.conflictCount)
        val groups = viewModel.uiState.value.issueGroups.associateBy(AppSyncIssueGroup::issueKey)
        assertEquals(2, groups.getValue("member-address").conflictCount)
        assertEquals(2, groups.getValue("member-address").rejectedCount)
        assertEquals(1, groups.getValue("member-profile").conflictCount)
        assertEquals(1, groups.getValue("member-profile").rejectedCount)
        assertEquals(0, groups.getValue("member-sign-in").conflictCount)
        assertEquals(1, groups.getValue("member-sign-in").rejectedCount)
        assertEquals(1, viewModel.uiState.value.otherConflictCount)
        assertEquals(1, viewModel.uiState.value.otherRejectedCount)
        assertTrue(viewModel.uiState.value.isVisible)
    }

    @Test
    fun inactiveScopeClearsConflictTargetsAndHidesStatus() = runTest {
        val scope = OutboxScope(tenantId = 1, userId = 7)
        val runtime = FakeSyncRuntime(
            SyncRuntimeState(
                activeScope = scope,
                summary = OutboxSummary(conflicted = 1),
            ),
        )
        val conflicts = FakeSyncConflictRepository(
            listOf(conflict("address", "member-address", "update")),
        )
        val viewModel = AppSyncStatusViewModel(
            runtime,
            conflicts,
            FakeOutboxRepository(emptyList()),
            issueClassifiers(),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        runtime.state.value = SyncRuntimeState()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.hasActiveScope)
        assertTrue(viewModel.uiState.value.issueGroups.isEmpty())
        assertFalse(viewModel.uiState.value.isVisible)
    }

    @Test
    fun requestSyncActionUsesTheApplicationRuntime() {
        val runtime = FakeSyncRuntime(SyncRuntimeState())
        val viewModel = AppSyncStatusViewModel(
            runtime,
            FakeSyncConflictRepository(emptyList()),
            FakeOutboxRepository(emptyList()),
            issueClassifiers(),
        )

        viewModel.onAction(AppSyncStatusAction.RequestSync)

        assertEquals(1, runtime.requestCount)
    }

    @Test
    fun duplicateClassifierKeysFailFast() {
        val duplicate = MemberAddressSyncIssueClassifier()

        assertFailsWith<IllegalArgumentException> {
            AppSyncStatusViewModel(
                FakeSyncRuntime(SyncRuntimeState()),
                FakeSyncConflictRepository(emptyList()),
                FakeOutboxRepository(emptyList()),
                listOf(duplicate, MemberAddressSyncIssueClassifier()),
            )
        }
    }
}

private fun issueClassifiers(): List<SyncIssueClassifier> = listOf(
    MemberAddressSyncIssueClassifier(),
    MemberProfileSyncIssueClassifier(),
    MemberSignInSyncIssueClassifier(),
)

private class FakeOutboxRepository(
    initialRejected: List<OutboxCommand>,
) : OutboxRepository {
    private val rejected = MutableStateFlow(initialRejected)

    override fun observeSummary(scope: OutboxScope): Flow<OutboxSummary> =
        MutableStateFlow(OutboxSummary())

    override fun observeRejected(scope: OutboxScope): Flow<List<OutboxCommand>> = rejected

    override suspend fun readyCommands(scope: OutboxScope, limit: Int): List<OutboxCommand> = emptyList()

    override suspend fun claim(commandId: String): Boolean = false

    override suspend fun markRetry(command: OutboxCommand, error: String): Boolean = false

    override suspend fun markRejected(commandId: String, error: String): Boolean = false

    override suspend fun markConflict(
        command: OutboxCommand,
        serverVersion: Long?,
        serverPayload: String?,
        error: String,
    ): Boolean = false

    override suspend fun markCompleted(commandId: String, mutation: suspend () -> Unit): Boolean = false

    override suspend fun recoverStaleRunning(scope: OutboxScope, timeoutMillis: Long): Int = 0

    override suspend fun cleanupCompleted(retentionMillis: Long): Int = 0
}

private class FakeSyncRuntime(initialState: SyncRuntimeState) : SyncRuntime {
    val state = MutableStateFlow(initialState)
    var requestCount = 0
        private set

    override val runtimeState: StateFlow<SyncRuntimeState> = state

    override fun requestSync() {
        requestCount += 1
    }
}

private class FakeSyncConflictRepository(
    initialConflicts: List<SyncConflict>,
) : SyncConflictRepository {
    private val conflicts = MutableStateFlow(initialConflicts)
    val observedScopes = mutableListOf<OutboxScope>()

    override fun observeUnresolved(scope: OutboxScope): Flow<List<SyncConflict>> {
        observedScopes += scope
        return conflicts
    }

    override suspend fun keepLocal(
        scope: OutboxScope,
        commandId: String,
    ): SyncConflictResolutionOutcome = SyncConflictResolutionOutcome.NotFound

    override suspend fun useServer(
        scope: OutboxScope,
        commandId: String,
    ): SyncConflictResolutionOutcome = SyncConflictResolutionOutcome.NotFound
}

private fun conflict(
    commandId: String,
    aggregateType: String,
    operation: String,
) = SyncConflict(
    commandId = commandId,
    tenantId = 1,
    userId = 7,
    aggregateType = aggregateType,
    aggregateId = if (aggregateType == "member-address") "42" else "7",
    operation = operation,
    localPayload = "{}",
    baseVersion = 1,
    serverVersion = 2,
    serverPayload = "{}",
    reason = "VERSION_CONFLICT",
    createdAt = 1_000,
)

private fun rejected(
    commandId: String,
    aggregateType: String,
    operation: String,
) = OutboxCommand(
    commandId = commandId,
    tenantId = 1,
    userId = 7,
    aggregateType = aggregateType,
    aggregateId = if (aggregateType == "member-address") "42" else "7",
    operation = operation,
    payload = "{}",
    baseVersion = 1,
    status = OutboxStatus.Rejected,
    retryCount = 0,
    nextRetryAt = 0,
    lastError = "COMMAND_REJECTED",
    createdAt = 1_000,
    updatedAt = 2_000,
)

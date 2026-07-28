package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.network.NetworkAvailability
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokens
import im.hikaru.ruoyi.client.core.session.AppUser
import im.hikaru.ruoyi.contracts.sync.SyncChangeNotification
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SyncCoordinatorTest {
    @Test
    fun runsOnlyForAuthenticatedTenantScopeAndPublishesRoomSummary() = runBlocking {
        val repository = CountingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore())
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 10_000L },
            applicationScope = this,
        )

        try {
            yield()
            assertNull(coordinator.runtimeState.value.activeScope)
            assertEquals(0, repository.readyCalls)

            sessionManager.setSession(authenticatedSession(userId = 7L))
            val state = withTimeout(5_000) {
                coordinator.runtimeState.first {
                    it.activeScope == OutboxScope(1L, 7L) &&
                        it.lastSuccessfulAt != null &&
                        it.pendingCount == 2L
                }
            }

            assertEquals(1, repository.readyCalls)
            assertFalse(state.isRunning)
            assertNotNull(state.lastResult)
            assertEquals(10_000L, state.lastFinishedAt)
            assertEquals(10_000L, state.lastSuccessfulAt)
            assertEquals(2L, state.pendingCount)
            assertEquals(1L, state.runningCommandCount)
            assertEquals(3L, state.retryCount)
            assertEquals(0L, state.rejectedCount)
            assertEquals(4L, state.conflictCount)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun tenantChangeCancelsOldScopeBeforeRunningNewScope() = runBlocking {
        val repository = ScopeSwitchOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val tenantState = AppTenantState(initialTenantId = 1L)
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = tenantState,
            sessionManager = sessionManager,
            clock = AppClock { 20_000L },
            applicationScope = this,
        )

        try {
            assertEquals(
                OutboxScope(1L, 7L),
                withTimeout(5_000) { repository.firstScopeStarted.await() },
            )

            tenantState.selectTenant(2L)

            withTimeout(5_000) { repository.firstScopeCancelled.await() }
            val state = withTimeout(5_000) {
                coordinator.runtimeState.first {
                    it.activeScope == OutboxScope(2L, 7L) && it.lastSuccessfulAt != null
                }
            }

            assertEquals(OutboxScope(2L, 7L), state.activeScope)
            assertEquals(
                listOf(OutboxScope(1L, 7L), OutboxScope(2L, 7L)),
                repository.readyScopes,
            )
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun requestsDuringRunCollapseIntoOneFollowUpBatch() = runBlocking {
        val repository = CoalescingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 30_000L },
            applicationScope = this,
        )

        try {
            withTimeout(5_000) { repository.firstRunStarted.await() }
            repeat(5) { coordinator.requestSync() }
            repository.releaseFirstRun.complete(Unit)

            withTimeout(5_000) {
                while (repository.readyCalls < 2) yield()
            }
            delay(100)

            assertEquals(2, repository.readyCalls)
            assertFalse(coordinator.runtimeState.value.pendingRequest)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun networkRecoveryRequestsAnotherSyncBatch() = runBlocking {
        val repository = CountingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val networkMonitor = FakeNetworkMonitor(NetworkAvailability.Unknown)
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 40_000L },
            networkMonitor = networkMonitor,
            applicationScope = this,
        )

        try {
            withTimeout(5_000) {
                while (repository.readyCalls < 1) yield()
            }

            networkMonitor.state.value = NetworkAvailability.Unavailable
            yield()
            networkMonitor.state.value = NetworkAvailability.Available

            withTimeout(5_000) {
                while (repository.readyCalls < 2) yield()
            }
            assertEquals(2, repository.readyCalls)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun websocketChangeNotificationRequestsAnotherSyncBatch() = runBlocking {
        val repository = CountingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val wakeupMonitor = FakeSyncWakeupMonitor()
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 45_000L },
            wakeupMonitor = wakeupMonitor,
            applicationScope = this,
        )

        try {
            withTimeout(5_000) {
                while (repository.readyCalls < 1) yield()
            }

            wakeupMonitor.events.emit(SyncChangeNotification("member-address", 42L))

            withTimeout(5_000) {
                while (repository.readyCalls < 2) yield()
            }
            assertEquals(2, repository.readyCalls)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun scheduledRunWaitsForTheInitialAuthenticatedBatch() = runBlocking {
        val repository = CountingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 50_000L },
            applicationScope = this,
        )

        try {
            val outcome = coordinator.runScheduledSync()

            assertIs<ScheduledSyncOutcome.Completed>(outcome)
            assertEquals(1, repository.readyCalls)
            assertTrue(coordinator.runtimeState.value.lastCompletedBatchId > 0)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun scheduledRunRequestsAndWaitsForANewBatchWhenIdle() = runBlocking {
        val repository = CountingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 60_000L },
            applicationScope = this,
        )

        try {
            withTimeout(5_000) {
                coordinator.runtimeState.first { it.lastCompletedBatchId > 0 }
            }

            val outcome = coordinator.runScheduledSync()

            assertIs<ScheduledSyncOutcome.Completed>(outcome)
            assertEquals(2, repository.readyCalls)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun scheduledRunReportsRetryableFailureWithoutLeakingAnException() = runBlocking {
        val repository = FailingOutboxRepository()
        val sessionManager = AppSessionManager(InMemorySessionStore()).also {
            it.setSession(authenticatedSession(userId = 7L))
        }
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = sessionManager,
            clock = AppClock { 70_000L },
            applicationScope = this,
        )

        try {
            val outcome = assertIs<ScheduledSyncOutcome.Failed>(coordinator.runScheduledSync())

            assertEquals(DataError.Remote.NO_INTERNET, outcome.error)
            assertTrue(outcome.shouldRetry)
            assertFalse(ScheduledSyncOutcome.Failed(DataError.Remote.UNAUTHORIZED).shouldRetry)
        } finally {
            coordinator.stop()
        }
    }

    @Test
    fun scheduledRunSkipsWithoutAnAuthenticatedScope() = runBlocking {
        val repository = CountingOutboxRepository()
        val coordinator = SyncCoordinator(
            engine = OutboxSyncEngine(repository, emptyList()),
            repository = repository,
            requestBus = SyncRequestBus(),
            tenantState = AppTenantState(initialTenantId = 1L),
            sessionManager = AppSessionManager(InMemorySessionStore()),
            clock = AppClock { 80_000L },
            applicationScope = this,
        )

        try {
            assertEquals(ScheduledSyncOutcome.Skipped, coordinator.runScheduledSync())
            assertEquals(0, repository.readyCalls)
        } finally {
            coordinator.stop()
        }
    }
}

private fun authenticatedSession(userId: Long) = AppSession(
    tokens = AppTokens("access"),
    user = AppUser(userId),
)

private class CountingOutboxRepository : StubOutboxRepository() {
    var readyCalls: Int = 0

    override fun observeSummary(scope: OutboxScope): Flow<OutboxSummary> = flowOf(
        OutboxSummary(
            pending = 2,
            running = 1,
            retrying = 3,
            conflicted = 4,
        ),
    )

    override suspend fun readyCommands(scope: OutboxScope, limit: Int): List<OutboxCommand> {
        readyCalls += 1
        return emptyList()
    }
}

private class ScopeSwitchOutboxRepository : StubOutboxRepository() {
    val firstScopeStarted = CompletableDeferred<OutboxScope>()
    val firstScopeCancelled = CompletableDeferred<Unit>()
    val readyScopes = mutableListOf<OutboxScope>()

    override suspend fun readyCommands(scope: OutboxScope, limit: Int): List<OutboxCommand> {
        readyScopes += scope
        if (scope.tenantId == 1L) {
            firstScopeStarted.complete(scope)
            try {
                awaitCancellation()
            } finally {
                firstScopeCancelled.complete(Unit)
            }
        }
        return emptyList()
    }
}

private class CoalescingOutboxRepository : StubOutboxRepository() {
    val firstRunStarted = CompletableDeferred<Unit>()
    val releaseFirstRun = CompletableDeferred<Unit>()
    var readyCalls: Int = 0

    override suspend fun readyCommands(scope: OutboxScope, limit: Int): List<OutboxCommand> {
        readyCalls += 1
        if (readyCalls == 1) {
            firstRunStarted.complete(Unit)
            releaseFirstRun.await()
        }
        return emptyList()
    }
}

private class FailingOutboxRepository : StubOutboxRepository() {
    override suspend fun recoverStaleRunning(scope: OutboxScope, timeoutMillis: Long): Int {
        throw DataException(DataError.Remote.NO_INTERNET)
    }
}

private class FakeSyncWakeupMonitor : SyncWakeupMonitor {
    val events = MutableSharedFlow<SyncChangeNotification>(replay = 1)
    override val notifications: Flow<SyncChangeNotification> = events
}

private abstract class StubOutboxRepository : OutboxRepository {
    override fun observeSummary(scope: OutboxScope): Flow<OutboxSummary> = flowOf(OutboxSummary())

    override fun observeRejected(scope: OutboxScope): Flow<List<OutboxCommand>> = flowOf(emptyList())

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

private class InMemorySessionStore : AppSessionStore {
    private var session: AppSession? = null

    override fun read(): AppSession? = session

    override fun write(session: AppSession) {
        this.session = session
    }

    override fun clear() {
        session = null
    }
}

private class FakeNetworkMonitor(
    initialAvailability: NetworkAvailability,
) : NetworkMonitor {
    val state = MutableStateFlow(initialAvailability)

    override val availability: Flow<NetworkAvailability> = state
}

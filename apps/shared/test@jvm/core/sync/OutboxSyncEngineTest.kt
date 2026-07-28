package im.hikaru.ruoyi.client.core.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test
import kotlin.test.assertEquals

class OutboxSyncEngineTest {
    @Test
    fun completedHandlerAdvancesCommandAndRunSummary() = kotlinx.coroutines.runBlocking {
        val command = command("member-profile", "update")
        val repository = FakeOutboxRepository(command)
        var receiptApplied = false
        val engine = OutboxSyncEngine(
            repository = repository,
            handlers = listOf(
                object : OutboxCommandHandler {
                    override fun supports(command: OutboxCommand): Boolean =
                        command.aggregateType == "member-profile"

                    override suspend fun push(command: OutboxCommand): OutboxPushResult =
                        OutboxPushResult.Completed(serverVersion = 2)

                    override suspend fun applyCompleted(
                        command: OutboxCommand,
                        result: OutboxPushResult.Completed,
                    ) {
                        assertEquals(2, result.serverVersion)
                        receiptApplied = true
                    }
                },
            ),
        )

        val result = engine.run(OutboxScope(1L, 7L))

        assertEquals(1, result.inspected)
        assertEquals(1, result.completed)
        assertEquals(1, repository.completed)
        assertEquals(true, receiptApplied)
        assertEquals(0, result.retried)
    }

    @Test
    fun failedReceiptMutationReturnsRunningCommandToRetry() = kotlinx.coroutines.runBlocking {
        val command = command("member-profile", "update")
        val repository = FakeOutboxRepository(command)
        val engine = OutboxSyncEngine(
            repository = repository,
            handlers = listOf(
                object : OutboxCommandHandler {
                    override fun supports(command: OutboxCommand): Boolean = true

                    override suspend fun push(command: OutboxCommand): OutboxPushResult =
                        OutboxPushResult.Completed(serverVersion = 2)

                    override suspend fun applyCompleted(
                        command: OutboxCommand,
                        result: OutboxPushResult.Completed,
                    ) {
                        error("local receipt write failed")
                    }
                },
            ),
        )

        val result = engine.run(OutboxScope(1L, 7L))

        assertEquals(0, result.completed)
        assertEquals(1, result.retried)
        assertEquals(1, repository.retried)
    }

    @Test
    fun missingHandlerLeavesCommandRetryable() = kotlinx.coroutines.runBlocking {
        val command = command("member-address", "update")
        val repository = FakeOutboxRepository(command)
        val result = OutboxSyncEngine(repository, emptyList()).run(OutboxScope(1L, 7L))

        assertEquals(1, result.retried)
        assertEquals(1, repository.retried)
        assertEquals(0, repository.rejected)
    }

    @Test
    fun handlerExceptionPersistsTypedDiagnosticInsteadOfRawMessage() = kotlinx.coroutines.runBlocking {
        val command = command("member-profile", "update")
        val repository = FakeOutboxRepository(command)
        val engine = OutboxSyncEngine(
            repository = repository,
            handlers = listOf(
                object : OutboxCommandHandler {
                    override fun supports(command: OutboxCommand): Boolean = true

                    override suspend fun push(command: OutboxCommand): OutboxPushResult =
                        error("sensitive internal detail")
                },
            ),
        )

        val result = engine.run(OutboxScope(1L, 7L))

        assertEquals(1, result.retried)
        assertEquals("remote.UNKNOWN", repository.lastRetryError)
    }

    private fun command(aggregateType: String, operation: String): OutboxCommand = OutboxCommand(
        commandId = "command-1",
        tenantId = 1L,
        userId = 7L,
        aggregateType = aggregateType,
        aggregateId = "42",
        operation = operation,
        payload = "{}",
        baseVersion = null,
        status = OutboxStatus.Pending,
        retryCount = 0,
        nextRetryAt = 0L,
        lastError = null,
        createdAt = 0L,
        updatedAt = 0L,
    )
}

private class FakeOutboxRepository(
    private val command: OutboxCommand,
) : OutboxRepository {
    override fun observeRejected(scope: OutboxScope): Flow<List<OutboxCommand>> = flowOf(emptyList())
    var completed = 0
    var retried = 0
    var rejected = 0
    var lastRetryError: String? = null

    override fun observeSummary(scope: OutboxScope): Flow<OutboxSummary> = flowOf()

    override suspend fun readyCommands(scope: OutboxScope, limit: Int): List<OutboxCommand> = listOf(command)

    override suspend fun claim(commandId: String): Boolean = true

    override suspend fun markRetry(command: OutboxCommand, error: String): Boolean {
        retried += 1
        lastRetryError = error
        return true
    }

    override suspend fun markRejected(commandId: String, error: String): Boolean {
        rejected += 1
        return true
    }

    override suspend fun markConflict(
        command: OutboxCommand,
        serverVersion: Long?,
        serverPayload: String?,
        error: String,
    ): Boolean = true

    override suspend fun markCompleted(commandId: String, mutation: suspend () -> Unit): Boolean {
        mutation()
        completed += 1
        return true
    }

    override suspend fun recoverStaleRunning(scope: OutboxScope, timeoutMillis: Long): Int = 0

    override suspend fun cleanupCompleted(retentionMillis: Long): Int = 0
}

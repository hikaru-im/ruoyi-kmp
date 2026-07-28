package im.hikaru.ruoyi.client.core.sync

import androidx.room3.withWriteTransaction
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.core.sync.local.SyncConflictDao
import im.hikaru.ruoyi.client.core.sync.local.SyncConflictEntity
import im.hikaru.ruoyi.client.core.sync.local.toDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface OutboxRepository {
    fun observeSummary(scope: OutboxScope): Flow<OutboxSummary>

    fun observeRejected(scope: OutboxScope): Flow<List<OutboxCommand>>

    suspend fun readyCommands(scope: OutboxScope, limit: Int = 20): List<OutboxCommand>

    suspend fun claim(commandId: String): Boolean

    suspend fun markRetry(command: OutboxCommand, error: String): Boolean

    suspend fun markRejected(commandId: String, error: String): Boolean

    suspend fun markConflict(
        command: OutboxCommand,
        serverVersion: Long?,
        serverPayload: String?,
        error: String,
    ): Boolean

    suspend fun markCompleted(
        commandId: String,
        mutation: suspend () -> Unit = {},
    ): Boolean

    suspend fun recoverStaleRunning(scope: OutboxScope, timeoutMillis: Long = 15 * 60_000): Int

    suspend fun cleanupCompleted(retentionMillis: Long = 24 * 60 * 60_000): Int
}

class RoomOutboxRepository(
    private val database: AppDatabase,
    private val dao: OutboxCommandDao,
    private val conflictDao: SyncConflictDao,
    private val clock: AppClock,
    private val backoff: ExponentialBackoff,
) : OutboxRepository {
    override fun observeSummary(scope: OutboxScope): Flow<OutboxSummary> =
        dao.observeStatusCounts(scope.tenantId, scope.userId).map { counts ->
            val values = counts.associate { OutboxStatus.fromStorage(it.status) to it.count }
            OutboxSummary(
                pending = values[OutboxStatus.Pending] ?: 0,
                running = values[OutboxStatus.Running] ?: 0,
                retrying = values[OutboxStatus.Retry] ?: 0,
                rejected = values[OutboxStatus.Rejected] ?: 0,
                conflicted = values[OutboxStatus.Conflict] ?: 0,
            )
        }

    override fun observeRejected(scope: OutboxScope): Flow<List<OutboxCommand>> =
        dao.observeRejected(scope.tenantId, scope.userId)
            .map { commands -> commands.map { it.toDomain() } }

    override suspend fun readyCommands(scope: OutboxScope, limit: Int): List<OutboxCommand> = dao
        .findReady(
            tenantId = scope.tenantId,
            userId = scope.userId,
            now = clock.nowMillis(),
            limit = limit.coerceIn(1, 100),
        )
        .map { it.toDomain() }

    override suspend fun claim(commandId: String): Boolean = dao.claim(commandId, clock.nowMillis()) == 1

    override suspend fun markRetry(command: OutboxCommand, error: String): Boolean {
        val now = clock.nowMillis()
        val nextRetryCount = command.retryCount + 1
        return dao.markRetry(
            commandId = command.commandId,
            retryCount = nextRetryCount,
            nextRetryAt = now + backoff.delayMillis(command.retryCount),
            lastError = error,
            updatedAt = now,
        ) == 1
    }

    override suspend fun markRejected(commandId: String, error: String): Boolean =
        dao.markTerminal(commandId, OutboxStatus.Rejected.storageValue, error, clock.nowMillis()) == 1

    override suspend fun markConflict(
        command: OutboxCommand,
        serverVersion: Long?,
        serverPayload: String?,
        error: String,
    ): Boolean = database.withWriteTransaction {
        val now = clock.nowMillis()
        if (dao.markTerminal(command.commandId, OutboxStatus.Conflict.storageValue, error, now) != 1) {
            return@withWriteTransaction false
        }
        conflictDao.insert(
            SyncConflictEntity(
                commandId = command.commandId,
                tenantId = command.tenantId,
                userId = command.userId,
                aggregateType = command.aggregateType,
                aggregateId = command.aggregateId,
                operation = command.operation,
                localPayload = command.payload,
                baseVersion = command.baseVersion,
                serverVersion = serverVersion,
                serverPayload = serverPayload,
                reason = error,
                createdAt = now,
                resolution = null,
                resolvedAt = null,
                replacementCommandId = null,
            ),
        )
        true
    }

    override suspend fun markCompleted(
        commandId: String,
        mutation: suspend () -> Unit,
    ): Boolean = database.withWriteTransaction {
        if (dao.markCompleted(commandId, clock.nowMillis()) != 1) {
            return@withWriteTransaction false
        }
        mutation()
        true
    }

    override suspend fun recoverStaleRunning(scope: OutboxScope, timeoutMillis: Long): Int {
        require(timeoutMillis > 0)
        val now = clock.nowMillis()
        return dao.recoverStaleRunning(
            tenantId = scope.tenantId,
            userId = scope.userId,
            staleBefore = now - timeoutMillis,
            now = now,
        )
    }

    override suspend fun cleanupCompleted(retentionMillis: Long): Int {
        require(retentionMillis >= 0)
        return dao.deleteCompletedBefore(clock.nowMillis() - retentionMillis)
    }
}

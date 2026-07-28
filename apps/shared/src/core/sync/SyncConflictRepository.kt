package im.hikaru.ruoyi.client.core.sync

import androidx.room3.withWriteTransaction
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.core.sync.local.SyncConflictDao
import im.hikaru.ruoyi.client.core.sync.local.toDomain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface SyncConflictRepository {
    fun observeUnresolved(scope: OutboxScope): Flow<List<SyncConflict>>

    suspend fun keepLocal(scope: OutboxScope, commandId: String): SyncConflictResolutionOutcome

    suspend fun useServer(scope: OutboxScope, commandId: String): SyncConflictResolutionOutcome
}

class RoomSyncConflictRepository(
    private val database: AppDatabase,
    private val conflictDao: SyncConflictDao,
    private val outboxDao: OutboxCommandDao,
    private val commandFactory: OutboxCommandFactory,
    private val scheduler: SyncScheduler,
    private val clock: AppClock,
    private val handlers: List<SyncConflictHandler>,
) : SyncConflictRepository {
    override fun observeUnresolved(scope: OutboxScope): Flow<List<SyncConflict>> =
        conflictDao.observeUnresolved(scope.tenantId, scope.userId)
            .map { conflicts -> conflicts.map { it.toDomain() } }

    override suspend fun keepLocal(
        scope: OutboxScope,
        commandId: String,
    ): SyncConflictResolutionOutcome = resolve(scope, commandId, SyncConflictResolution.KeepLocal)

    override suspend fun useServer(
        scope: OutboxScope,
        commandId: String,
    ): SyncConflictResolutionOutcome = resolve(scope, commandId, SyncConflictResolution.UseServer)

    private suspend fun resolve(
        scope: OutboxScope,
        commandId: String,
        resolution: SyncConflictResolution,
    ): SyncConflictResolutionOutcome {
        try {
            val outcome = database.withWriteTransaction {
                val conflict = conflictDao.getUnresolved(scope.tenantId, scope.userId, commandId)
                    ?.toDomain()
                    ?: return@withWriteTransaction SyncConflictResolutionOutcome.NotFound
                val handler = handlers.firstOrNull { it.supports(conflict) }
                    ?: return@withWriteTransaction SyncConflictResolutionOutcome.Failed(
                        DataError.Validation(ValidationReason.INVALID_ARGUMENT),
                    )

                val replacementCommandId = when (resolution) {
                    SyncConflictResolution.KeepLocal -> {
                        val serverVersion = conflict.serverVersion
                            ?: return@withWriteTransaction SyncConflictResolutionOutcome.Failed(
                                DataError.Validation(ValidationReason.INVALID_RESPONSE),
                            )
                        handler.applyLocal(conflict)
                        commandFactory.create(
                            scope = scope,
                            command = NewOutboxCommand(
                                aggregateType = conflict.aggregateType,
                                aggregateId = conflict.aggregateId,
                                operation = conflict.operation,
                                payload = conflict.localPayload,
                                baseVersion = serverVersion,
                            ),
                        ).also { outboxDao.insert(it) }.commandId
                    }

                    SyncConflictResolution.UseServer -> {
                        handler.applyServer(conflict)
                        null
                    }
                }

                val now = clock.nowMillis()
                check(outboxDao.markConflictResolved(commandId, now) == 1) {
                    "The conflicted outbox command is no longer resolvable"
                }
                check(conflictDao.markResolved(
                    tenantId = scope.tenantId,
                    userId = scope.userId,
                    commandId = commandId,
                    resolution = resolution.storageValue,
                    resolvedAt = now,
                    replacementCommandId = replacementCommandId,
                ) == 1) { "The conflict was resolved concurrently" }

                SyncConflictResolutionOutcome.Resolved(replacementCommandId)
            }
            if (outcome is SyncConflictResolutionOutcome.Resolved && outcome.replacementCommandId != null) {
                scheduler.requestSync()
            }
            return outcome
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return SyncConflictResolutionOutcome.Failed(failure.toDataError())
        }
    }
}

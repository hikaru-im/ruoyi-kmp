package im.hikaru.ruoyi.client.core.sync

import androidx.room3.withWriteTransaction
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao

class LocalWriteTransaction(
    private val database: AppDatabase,
    private val outboxDao: OutboxCommandDao,
    private val commandFactory: OutboxCommandFactory,
    private val syncScheduler: SyncScheduler,
) {
    suspend fun <T> commit(
        scope: OutboxScope,
        command: NewOutboxCommand,
        mutation: suspend (commandId: String) -> T,
    ): T {
        val result = database.withWriteTransaction {
            val entity = commandFactory.create(scope, command)
            val value = mutation(entity.commandId)
            outboxDao.insert(entity)
            value
        }
        syncScheduler.requestSync()
        return result
    }

    suspend fun <T> commitPrepared(
        scope: OutboxScope,
        prepare: suspend () -> NewOutboxCommand,
        mutation: suspend (commandId: String, command: NewOutboxCommand) -> T,
    ): T {
        val result = database.withWriteTransaction {
            val command = prepare()
            val entity = commandFactory.create(scope, command)
            val value = mutation(entity.commandId, command)
            outboxDao.insert(entity)
            value
        }
        syncScheduler.requestSync()
        return result
    }

    suspend fun <T> commitLatest(
        scope: OutboxScope,
        command: NewOutboxCommand,
        allowOperationReplacement: Boolean = false,
        mutation: suspend (commandId: String) -> T,
    ): T {
        val result = database.withWriteTransaction {
            val active = command.aggregateId?.let { aggregateId ->
                outboxDao.findActiveForAggregate(
                    scope.tenantId,
                    scope.userId,
                    command.aggregateType,
                    aggregateId,
                )
            }
            if (active == null) {
                val entity = commandFactory.create(scope, command)
                val value = mutation(entity.commandId)
                outboxDao.insert(entity)
                value
            } else {
                if (
                    active.status != OutboxStatus.Pending.storageValue ||
                    (active.operation != command.operation && !allowOperationReplacement) ||
                    active.baseVersion != command.baseVersion
                ) {
                    throw DataException(
                        DataError.Remote.CONFLICT,
                        "A command is already in flight for this aggregate",
                    )
                }
                val value = mutation(active.commandId)
                val replaced = if (active.operation == command.operation) {
                    outboxDao.replacePendingPayload(active.commandId, command.payload)
                } else {
                    outboxDao.replacePendingOperation(active.commandId, command.operation, command.payload)
                }
                check(replaced == 1) {
                    "The pending command was claimed while its local mutation was being replaced"
                }
                value
            }
        }
        syncScheduler.requestSync()
        return result
    }
}

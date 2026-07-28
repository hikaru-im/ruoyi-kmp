package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.diagnosticCode
import im.hikaru.ruoyi.client.core.error.toDataError
import kotlinx.coroutines.CancellationException

interface OutboxCommandHandler {
    fun supports(command: OutboxCommand): Boolean

    suspend fun push(command: OutboxCommand): OutboxPushResult

    suspend fun applyCompleted(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
    ) = Unit
}

sealed interface OutboxPushResult {
    data class Completed(
        val aggregateId: String? = null,
        val serverVersion: Long? = null,
        val serverPayload: String? = null,
    ) : OutboxPushResult
    data class Retryable(
        val error: DataError,
        val detail: String? = null,
    ) : OutboxPushResult {
        val diagnosticMessage: String get() = detail ?: error.diagnosticCode()
    }

    data class Rejected(
        val error: DataError,
        val detail: String? = null,
    ) : OutboxPushResult {
        val diagnosticMessage: String get() = detail ?: error.diagnosticCode()
    }

    data class Conflict(
        val error: DataError,
        val detail: String? = null,
        val serverVersion: Long? = null,
        val serverPayload: String? = null,
    ) : OutboxPushResult {
        val diagnosticMessage: String get() = detail ?: error.diagnosticCode()
    }
}

data class SyncRunResult(
    val inspected: Int = 0,
    val completed: Int = 0,
    val retried: Int = 0,
    val rejected: Int = 0,
    val conflicted: Int = 0,
    val pulledChanges: Int = 0,
    val blockedPullResources: Int = 0,
)

class OutboxSyncEngine(
    private val repository: OutboxRepository,
    private val handlers: List<OutboxCommandHandler>,
) {
    suspend fun run(
        scope: OutboxScope,
        batchSize: Int = 20,
    ): SyncRunResult {
        repository.recoverStaleRunning(scope)
        val commands = repository.readyCommands(scope, batchSize)
        var result = SyncRunResult(inspected = commands.size)

        for (command in commands) {
            if (!repository.claim(command.commandId)) continue
            val handler = handlers.firstOrNull { it.supports(command) }
            if (handler == null) {
                repository.markRetry(command, "No outbox handler is registered for ${command.aggregateType}")
                result = result.copy(retried = result.retried + 1)
                continue
            }

            val pushResult = try {
                handler.push(command)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                OutboxPushResult.Retryable(failure.toDataError())
            }
            result = when (pushResult) {
                is OutboxPushResult.Completed -> {
                    try {
                        if (repository.markCompleted(command.commandId) {
                            handler.applyCompleted(command, pushResult)
                        }) {
                            result.copy(completed = result.completed + 1)
                        } else {
                            result
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (failure: Exception) {
                        repository.markRetry(command, failure.toDataError().diagnosticCode())
                        result.copy(retried = result.retried + 1)
                    }
                }

                is OutboxPushResult.Retryable -> {
                    repository.markRetry(command, pushResult.diagnosticMessage)
                    result.copy(retried = result.retried + 1)
                }

                is OutboxPushResult.Rejected -> {
                    repository.markRejected(command.commandId, pushResult.diagnosticMessage)
                    result.copy(rejected = result.rejected + 1)
                }

                is OutboxPushResult.Conflict -> {
                    repository.markConflict(
                        command = command,
                        serverVersion = pushResult.serverVersion,
                        serverPayload = pushResult.serverPayload,
                        error = pushResult.diagnosticMessage,
                    )
                    result.copy(conflicted = result.conflicted + 1)
                }
            }
        }
        return result
    }
}

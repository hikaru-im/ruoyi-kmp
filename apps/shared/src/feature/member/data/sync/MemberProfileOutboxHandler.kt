package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxCommandHandler
import im.hikaru.ruoyi.client.core.sync.OutboxPushResult
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncCommand
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class MemberProfileOutboxHandler(
    private val remote: SyncRemoteGateway,
    private val profileDao: MemberProfileDao,
) : OutboxCommandHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override fun supports(command: OutboxCommand): Boolean =
        command.aggregateType == AGGREGATE_TYPE && command.operation == OPERATION_UPDATE

    override suspend fun push(command: OutboxCommand): OutboxPushResult {
        val aggregateId = command.aggregateId?.toLongOrNull()
            ?.takeIf { it == command.userId }
            ?: return OutboxPushResult.Rejected(
                DataError.Validation(ValidationReason.INVALID_ARGUMENT),
                "INVALID_AGGREGATE_ID",
            )
        val payload = runCatching { json.parseToJsonElement(command.payload).jsonObject }
            .getOrElse {
                return OutboxPushResult.Rejected(
                    DataError.Validation(ValidationReason.INVALID_ARGUMENT),
                    "INVALID_PAYLOAD",
                )
            }
        val response = remote.submit(
            SyncCommandBatchRequest(
                commands = listOf(
                    SyncCommand(
                        commandId = command.commandId,
                        aggregateType = command.aggregateType,
                        aggregateId = aggregateId.toString(),
                        operation = command.operation,
                        payload = payload,
                        baseVersion = command.baseVersion,
                    ),
                ),
            ),
        )
        val result = response.results.singleOrNull()
            ?.takeIf { it.commandId == command.commandId }
            ?: return invalidReceipt()
        return when (result.outcome) {
            SyncCommandOutcome.APPLIED -> {
                if (result.aggregateId != command.aggregateId || result.serverVersion?.let { it > 0 } != true) {
                    invalidReceipt()
                } else {
                    OutboxPushResult.Completed(
                        aggregateId = result.aggregateId,
                        serverVersion = result.serverVersion,
                        serverPayload = result.serverPayload?.toString(),
                    )
                }
            }
            SyncCommandOutcome.CONFLICT -> OutboxPushResult.Conflict(
                error = DataError.Remote.CONFLICT,
                detail = result.errorCode ?: "VERSION_CONFLICT",
                serverVersion = result.serverVersion,
                serverPayload = result.serverPayload?.toString(),
            )
            SyncCommandOutcome.REJECTED -> {
                // ✅ 特殊处理：SYNC_NOT_ALLOWED 表示操作不在服务端白名单
                // 这是框架配置错误，不是用户错误
                when (result.errorCode) {
                    "SYNC_NOT_ALLOWED" -> OutboxPushResult.Rejected(
                        error = DataError.Local.UNKNOWN,
                        detail = "SYNC_NOT_ALLOWED: ${command.aggregateType}/${command.operation} not in server whitelist",
                    )
                    else -> OutboxPushResult.Rejected(
                        error = DataError.Remote.BAD_REQUEST,
                        detail = result.errorCode ?: "COMMAND_REJECTED",
                    )
                }
            }
        }
    }

    override suspend fun applyCompleted(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
    ) {
        check(result.aggregateId == command.aggregateId)
        val current = checkNotNull(profileDao.get(command.tenantId, command.userId)) {
            "The local profile for a completed update no longer exists"
        }
        profileDao.upsert(current.copy(profileVersion = checkNotNull(result.serverVersion)))
    }

    private fun invalidReceipt(): OutboxPushResult.Retryable = OutboxPushResult.Retryable(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "INVALID_SYNC_RECEIPT",
    )

    private companion object {
        const val AGGREGATE_TYPE = MemberProfileSyncContract.RESOURCE
        const val OPERATION_UPDATE = MemberProfileSyncContract.UPDATE
    }
}

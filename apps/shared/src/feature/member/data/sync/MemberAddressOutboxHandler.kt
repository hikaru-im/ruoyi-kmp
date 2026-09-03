package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxCommandHandler
import im.hikaru.ruoyi.client.core.sync.OutboxPushResult
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncCommand
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class MemberAddressOutboxHandler(
    private val remote: SyncRemoteGateway,
    private val addressDao: MemberAddressDao,
) : OutboxCommandHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override fun supports(command: OutboxCommand): Boolean =
        command.aggregateType == AGGREGATE_TYPE && command.operation in SUPPORTED_OPERATIONS

    override suspend fun push(command: OutboxCommand): OutboxPushResult {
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
                        aggregateId = command.aggregateId,
                        operation = command.operation,
                        payload = payload,
                        baseVersion = command.baseVersion,
                    ),
                ),
            ),
        )
        val result = response.results.singleOrNull()
            ?.takeIf { it.commandId == command.commandId }
            ?: return OutboxPushResult.Retryable(
                DataError.Validation(ValidationReason.INVALID_RESPONSE),
                "INVALID_SYNC_RECEIPT",
            )
        return when (result.outcome) {
            SyncCommandOutcome.APPLIED -> {
                val aggregateId = result.aggregateId?.takeIf { receiptId ->
                    val parsed = receiptId.toLongOrNull() ?: return@takeIf false
                    when (command.operation) {
                        OPERATION_CREATE -> command.aggregateId?.toLongOrNull()?.let { it < 0 } == true && parsed > 0
                        OPERATION_DELETE,
                        OPERATION_UPDATE,
                        -> receiptId == command.aggregateId && parsed > 0
                        else -> false
                    }
                }
                    ?: return OutboxPushResult.Retryable(
                        DataError.Validation(ValidationReason.INVALID_RESPONSE),
                        "INVALID_SYNC_RECEIPT",
                    )
                val serverVersion = result.serverVersion?.takeIf { it > 0 }
                    ?: return OutboxPushResult.Retryable(
                        DataError.Validation(ValidationReason.INVALID_RESPONSE),
                        "INVALID_SYNC_RECEIPT",
                    )
                OutboxPushResult.Completed(
                    aggregateId = aggregateId,
                    serverVersion = serverVersion,
                    serverPayload = result.serverPayload?.toString(),
                )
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
                        DataError.Local.UNKNOWN,
                        "SYNC_NOT_ALLOWED: ${command.aggregateType}/${command.operation} not in server whitelist",
                    )
                    else -> OutboxPushResult.Rejected(
                        DataError.Remote.BAD_REQUEST,
                        result.errorCode ?: "COMMAND_REJECTED",
                    )
                }
            }
        }
    }

    override suspend fun applyCompleted(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
    ) {
        val serverVersion = checkNotNull(result.serverVersion)
        when (command.operation) {
            OPERATION_CREATE -> applyCreateReceipt(command, result, serverVersion)
            OPERATION_DELETE -> applyDeleteReceipt(command, result)
            OPERATION_UPDATE -> applyUpdateReceipt(command, result, serverVersion)
            else -> error("Unsupported member address completion operation: ${command.operation}")
        }
    }

    private suspend fun applyCreateReceipt(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
        serverVersion: Long,
    ) {
        val temporaryId = checkNotNull(command.aggregateId?.toLongOrNull()).also { check(it < 0) }
        val serverId = checkNotNull(result.aggregateId?.toLongOrNull()).also { check(it > 0) }
        val temporary = addressDao.get(command.tenantId, command.userId, temporaryId)
        val server = addressDao.get(command.tenantId, command.userId, serverId)
        check(temporary != null || server != null) {
            "Neither the temporary nor server address exists while applying a create receipt"
        }
        if (temporary != null) {
            addressDao.delete(command.tenantId, command.userId, temporaryId)
            addressDao.upsert(temporary.copy(addressId = serverId, version = serverVersion))
        } else if (server != null && server.version != serverVersion) {
            addressDao.upsert(server.copy(version = serverVersion))
        }
    }

    private suspend fun applyUpdateReceipt(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
        serverVersion: Long,
    ) {
        val addressId = checkNotNull(command.aggregateId?.toLongOrNull())
        check(result.aggregateId == command.aggregateId)
        val current = checkNotNull(addressDao.get(command.tenantId, command.userId, addressId)) {
            "The local address for a completed update no longer exists"
        }
        addressDao.upsert(current.copy(version = serverVersion))
    }

    private suspend fun applyDeleteReceipt(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
    ) {
        val addressId = checkNotNull(command.aggregateId?.toLongOrNull())
        check(result.aggregateId == command.aggregateId)
        addressDao.delete(command.tenantId, command.userId, addressId)
    }

    private companion object {
        const val AGGREGATE_TYPE = MemberAddressSyncContract.RESOURCE
        const val OPERATION_CREATE = MemberAddressSyncContract.CREATE
        const val OPERATION_DELETE = MemberAddressSyncContract.DELETE
        const val OPERATION_UPDATE = MemberAddressSyncContract.UPDATE
        val SUPPORTED_OPERATIONS = MemberAddressSyncContract.OPERATIONS
    }
}

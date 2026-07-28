package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxCommandHandler
import im.hikaru.ruoyi.client.core.sync.OutboxPushResult
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.contracts.sync.SyncCommand
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandOutcome
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

class MemberSignInOutboxHandler(
    private val remote: SyncRemoteGateway,
) : OutboxCommandHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override fun supports(command: OutboxCommand): Boolean =
        command.aggregateType == MEMBER_SIGN_IN_RESOURCE && command.operation == MEMBER_SIGN_IN_CREATE

    override suspend fun push(command: OutboxCommand): OutboxPushResult {
        val aggregateId = command.aggregateId?.toLongOrNull()
            ?.takeIf { it == command.userId }
            ?: return rejected("INVALID_AGGREGATE_ID")
        if (command.baseVersion != null) return rejected("BASE_VERSION_NOT_ALLOWED")
        val payload = runCatching {
            json.decodeFromString(MemberSignInCommandPayload.serializer(), command.payload)
        }.getOrNull()?.takeIf { runCatching { LocalDate.parse(it.requestedDate) }.isSuccess }
            ?: return rejected("INVALID_PAYLOAD")

        val response = remote.submit(
            SyncCommandBatchRequest(
                commands = listOf(
                    SyncCommand(
                        commandId = command.commandId,
                        aggregateType = command.aggregateType,
                        aggregateId = aggregateId.toString(),
                        operation = command.operation,
                        payload = json.encodeToJsonElement(payload).jsonObject,
                        baseVersion = null,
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
                    )
                }
            }
            SyncCommandOutcome.REJECTED -> rejected(result.errorCode ?: "COMMAND_REJECTED")
            SyncCommandOutcome.CONFLICT -> rejected("UNEXPECTED_CONFLICT")
        }
    }

    private fun rejected(detail: String): OutboxPushResult.Rejected = OutboxPushResult.Rejected(
        error = DataError.Remote.BAD_REQUEST,
        detail = detail,
    )

    private fun invalidReceipt(): OutboxPushResult.Retryable = OutboxPushResult.Retryable(
        error = DataError.Validation(ValidationReason.INVALID_RESPONSE),
        detail = "INVALID_SYNC_RECEIPT",
    )
}

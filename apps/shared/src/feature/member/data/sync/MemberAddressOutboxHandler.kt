package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.sync.AbstractOutboxHandler
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxPushResult
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncCommandResult

class MemberAddressOutboxHandler(
    remote: SyncRemoteGateway,
    private val addressDao: MemberAddressDao,
) : AbstractOutboxHandler(remote) {

    override val aggregateType: String = MemberAddressSyncContract.RESOURCE
    override val supportedOperations: Set<String> = MemberAddressSyncContract.OPERATIONS

    override fun handleApplied(
        command: OutboxCommand,
        result: SyncCommandResult,
    ): OutboxPushResult {
        val aggregateId = result.aggregateId?.takeIf { receiptId ->
            val parsed = receiptId.toLongOrNull() ?: return@takeIf false
            when (command.operation) {
                MemberAddressSyncContract.CREATE -> {
                    command.aggregateId?.toLongOrNull()?.let { it < 0 } == true && parsed > 0
                }
                MemberAddressSyncContract.DELETE,
                MemberAddressSyncContract.UPDATE,
                -> receiptId == command.aggregateId && parsed > 0
                else -> false
            }
        } ?: return invalidReceipt()

        val serverVersion = result.serverVersion?.takeIf { it > 0 } ?: return invalidReceipt()

        return OutboxPushResult.Completed(
            aggregateId = aggregateId,
            serverVersion = serverVersion,
            serverPayload = result.serverPayload?.toString(),
        )
    }

    override suspend fun applyCompleted(
        command: OutboxCommand,
        result: OutboxPushResult.Completed,
    ) {
        val serverVersion = checkNotNull(result.serverVersion)
        when (command.operation) {
            MemberAddressSyncContract.CREATE -> applyCreateReceipt(command, result, serverVersion)
            MemberAddressSyncContract.DELETE -> applyDeleteReceipt(command, result)
            MemberAddressSyncContract.UPDATE -> applyUpdateReceipt(command, result, serverVersion)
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
}

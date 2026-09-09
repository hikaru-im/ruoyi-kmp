package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.sync.AbstractOutboxHandler
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxPushResult
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncCommandResult

class MemberProfileOutboxHandler(
    remote: SyncRemoteGateway,
    private val profileDao: MemberProfileDao,
) : AbstractOutboxHandler(remote) {

    override val aggregateType: String = MemberProfileSyncContract.RESOURCE
    override val supportedOperations: Set<String> = setOf(MemberProfileSyncContract.UPDATE)

    override fun validateCommand(command: OutboxCommand): Boolean {
        val aggregateId = command.aggregateId?.toLongOrNull()
            ?.takeIf { it == command.userId }
            ?: return false
        return true
    }

    override fun handleApplied(
        command: OutboxCommand,
        result: SyncCommandResult,
    ): OutboxPushResult {
        if (result.aggregateId != command.aggregateId || result.serverVersion?.let { it > 0 } != true) {
            return invalidReceipt()
        }
        return OutboxPushResult.Completed(
            aggregateId = result.aggregateId,
            serverVersion = result.serverVersion,
            serverPayload = result.serverPayload?.toString(),
        )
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
}

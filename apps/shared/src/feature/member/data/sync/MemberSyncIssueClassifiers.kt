package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncIssueClassifier
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract

class MemberAddressSyncIssueClassifier : SyncIssueClassifier {
    override val issueKey: String = MEMBER_ADDRESS_ISSUE_KEY

    override fun matchesConflict(conflict: SyncConflict): Boolean =
        conflict.aggregateType == issueKey &&
            conflict.operation in MEMBER_ADDRESS_CONFLICT_OPERATIONS &&
            conflict.aggregateId?.toLongOrNull() != null

    override fun matchesRejected(command: OutboxCommand): Boolean =
        command.aggregateType == issueKey &&
            command.operation in MemberAddressSyncContract.OPERATIONS &&
            command.aggregateId?.toLongOrNull() != null
}

class MemberProfileSyncIssueClassifier : SyncIssueClassifier {
    override val issueKey: String = MEMBER_PROFILE_ISSUE_KEY

    override fun matchesConflict(conflict: SyncConflict): Boolean =
        conflict.aggregateType == issueKey &&
            conflict.operation == MemberProfileSyncContract.UPDATE &&
            conflict.aggregateId?.toLongOrNull() == conflict.userId

    override fun matchesRejected(command: OutboxCommand): Boolean =
        command.aggregateType == issueKey &&
            command.operation == MemberProfileSyncContract.UPDATE &&
            command.aggregateId?.toLongOrNull() == command.userId
}

class MemberSignInSyncIssueClassifier : SyncIssueClassifier {
    override val issueKey: String = MEMBER_SIGN_IN_RESOURCE

    override fun matchesConflict(conflict: SyncConflict): Boolean = false

    override fun matchesRejected(command: OutboxCommand): Boolean =
        command.aggregateType == issueKey &&
            command.operation == MEMBER_SIGN_IN_CREATE &&
            command.aggregateId?.toLongOrNull() == command.userId
}

internal const val MEMBER_ADDRESS_ISSUE_KEY = MemberAddressSyncContract.RESOURCE
internal const val MEMBER_PROFILE_ISSUE_KEY = MemberProfileSyncContract.RESOURCE

private val MEMBER_ADDRESS_CONFLICT_OPERATIONS = setOf(
    MemberAddressSyncContract.UPDATE,
    MemberAddressSyncContract.DELETE,
)

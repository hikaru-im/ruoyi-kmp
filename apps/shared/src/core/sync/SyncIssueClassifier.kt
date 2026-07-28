package im.hikaru.ruoyi.client.core.sync

/** Maps persisted sync terminal states to a stable business issue key. */
interface SyncIssueClassifier {
    val issueKey: String

    fun matchesConflict(conflict: SyncConflict): Boolean

    fun matchesRejected(command: OutboxCommand): Boolean
}

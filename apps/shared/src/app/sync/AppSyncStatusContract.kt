package im.hikaru.ruoyi.client.app.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSyncContract

data class AppSyncStatusUiState(
    val hasActiveScope: Boolean = false,
    val isRunning: Boolean = false,
    val pendingRequest: Boolean = false,
    val pendingCount: Long = 0,
    val retryCount: Long = 0,
    val rejectedCount: Long = 0,
    val conflictCount: Long = 0,
    val issueGroups: List<AppSyncIssueGroup> = emptyList(),
    val otherConflictCount: Long = 0,
    val otherRejectedCount: Long = 0,
    val lastError: DataError? = null,
) {
    val issueCount: Long get() = rejectedCount + conflictCount

    val isVisible: Boolean
        get() = hasActiveScope && (
            isRunning ||
                pendingRequest ||
                pendingCount > 0 ||
                retryCount > 0 ||
                issueCount > 0 ||
                lastError != null
            )
}

data class AppSyncIssueGroup(
    val issueKey: String,
    val conflictCount: Long = 0,
    val rejectedCount: Long = 0,
) {
    val issueCount: Long get() = conflictCount + rejectedCount
}

enum class AppSyncStatusAction {
    RequestSync,
}

internal const val MEMBER_ADDRESS_SYNC_ISSUE_KEY = MemberAddressSyncContract.RESOURCE
internal const val MEMBER_PROFILE_SYNC_ISSUE_KEY = MemberProfileSyncContract.RESOURCE
internal const val MEMBER_SIGN_IN_SYNC_ISSUE_KEY = MemberSignInSyncContract.RESOURCE

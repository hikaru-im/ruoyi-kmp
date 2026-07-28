package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.contracts.app.member.MemberSignInSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSummaryResponse
import kotlinx.serialization.Serializable

@Serializable
internal data class MemberSignInCommandPayload(
    val requestedDate: String,
)

@Serializable
internal data class MemberSignInChangePayload(
    val record: MemberSignInChangeRecord,
    val summary: MemberSignInSummaryResponse,
)

@Serializable
internal data class MemberSignInChangeRecord(
    val id: Long? = null,
    val day: Int? = null,
    val point: Int? = null,
    val experience: Int? = null,
    val createTime: String? = null,
)

internal const val MEMBER_SIGN_IN_RESOURCE = MemberSignInSyncContract.RESOURCE
internal const val MEMBER_SIGN_IN_CREATE = MemberSignInSyncContract.CREATE

package im.hikaru.ruoyi.client.feature.member.domain

data class MemberProfile(
    val userId: Long,
    val nickname: String?,
    val avatar: String?,
    val profileVersion: Long = 1,
    val mobile: String?,
    val email: String?,
    val sex: Int?,
    val point: Int,
    val experience: Int,
    val brokerageEnabled: Boolean,
    val level: MemberProfileLevel?,
)

data class MemberProfileUpdate(
    val nickname: String?,
    val avatar: String?,
    val email: String?,
    val sex: Int?,
)

data class MemberProfileConflict(
    val commandId: String,
    val localProfile: MemberProfileUpdate?,
    val serverProfile: MemberProfileUpdate?,
    val serverVersion: Long?,
)

data class MemberProfileRejectedUpdate(
    val commandId: String,
    val localProfile: MemberProfileUpdate?,
    val reasonCode: String,
)

enum class MemberProfileConflictResolution {
    KeepLocal,
    UseServer,
}

data class MemberProfileLevel(
    val id: Long?,
    val name: String?,
    val level: Int?,
    val icon: String?,
)

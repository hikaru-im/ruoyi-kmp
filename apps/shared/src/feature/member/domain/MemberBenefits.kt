package im.hikaru.ruoyi.client.feature.member.domain

data class MemberExperienceRecord(
    val key: String,
    val title: String?,
    val experience: Int,
    val description: String?,
    val createTime: String?,
)

data class MemberPointRecord(
    val id: Long,
    val title: String?,
    val description: String?,
    val point: Int,
    val createTime: String?,
)

data class MemberSignInConfig(
    val day: Int,
    val point: Int,
)

data class MemberSignInSummary(
    val totalDay: Int,
    val continuousDay: Int,
    val todaySignIn: Boolean,
)

data class MemberSignInRecord(
    val key: String,
    val day: Int,
    val point: Int,
    val experience: Int,
    val createTime: String?,
)

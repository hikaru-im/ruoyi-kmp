package im.hikaru.ruoyi.client.feature.member.domain

data class MemberLevel(
    val level: Int,
    val name: String,
    val experience: Int,
    val discountPercent: Int,
    val icon: String?,
    val backgroundUrl: String?,
)

package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfile
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileLevel

@Entity(
    tableName = "member_profiles",
    primaryKeys = ["tenant_id", "user_id"],
)
data class MemberProfileEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    val nickname: String?,
    val avatar: String?,
    @ColumnInfo(name = "profile_version") val profileVersion: Long = 1,
    val mobile: String?,
    val email: String?,
    val sex: Int?,
    val point: Int,
    val experience: Int,
    @ColumnInfo(name = "brokerage_enabled") val brokerageEnabled: Boolean,
    @ColumnInfo(name = "level_id") val levelId: Long?,
    @ColumnInfo(name = "level_name") val levelName: String?,
    @ColumnInfo(name = "level_value") val levelValue: Int?,
    @ColumnInfo(name = "level_icon") val levelIcon: String?,
)

fun MemberProfileEntity.toDomain(): MemberProfile = MemberProfile(
    userId = userId,
    nickname = nickname,
    avatar = avatar,
    profileVersion = profileVersion,
    mobile = mobile,
    email = email,
    sex = sex,
    point = point,
    experience = experience,
    brokerageEnabled = brokerageEnabled,
    level = if (levelId == null && levelName == null && levelValue == null && levelIcon == null) {
        null
    } else {
        MemberProfileLevel(
            id = levelId,
            name = levelName,
            level = levelValue,
            icon = levelIcon,
        )
    },
)

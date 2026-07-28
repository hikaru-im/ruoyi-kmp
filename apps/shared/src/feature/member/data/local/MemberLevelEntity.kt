package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.Entity
import androidx.room3.ColumnInfo
import im.hikaru.ruoyi.client.feature.member.domain.MemberLevel

@Entity(
    tableName = "member_levels",
    primaryKeys = ["tenant_id", "level"],
)
data class MemberLevelEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    val level: Int,
    val name: String,
    val experience: Int,
    val discountPercent: Int,
    val icon: String?,
    val backgroundUrl: String?,
)

fun MemberLevelEntity.toDomain(): MemberLevel = MemberLevel(
    level = level,
    name = name,
    experience = experience,
    discountPercent = discountPercent,
    icon = icon,
    backgroundUrl = backgroundUrl,
)

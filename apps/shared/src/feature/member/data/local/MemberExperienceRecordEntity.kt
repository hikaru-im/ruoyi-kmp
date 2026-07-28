package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRecord
import im.hikaru.ruoyi.contracts.app.member.MemberExperienceRecordResponse

@Entity(
    tableName = "member_experience_records",
    primaryKeys = ["tenant_id", "user_id", "record_key"],
)
data class MemberExperienceRecordEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "record_key") val recordKey: String,
    val title: String?,
    val experience: Int,
    val description: String?,
    @ColumnInfo(name = "create_time") val createTime: String?,
)

fun MemberExperienceRecordEntity.toDomain(): MemberExperienceRecord = MemberExperienceRecord(
    key = recordKey,
    title = title,
    experience = experience,
    description = description,
    createTime = createTime,
)

fun MemberExperienceRecordResponse.toEntity(
    tenantId: Long,
    userId: Long,
): MemberExperienceRecordEntity {
    val localCreateTime = createTime.toLocalDateTimeText()
    return MemberExperienceRecordEntity(
        tenantId = tenantId,
        userId = userId,
        recordKey = listOf(
            localCreateTime.orEmpty(),
            title.orEmpty(),
            experience ?: 0,
            description.orEmpty(),
        ).joinToString("|"),
        title = title,
        experience = experience ?: 0,
        description = description,
        createTime = localCreateTime,
    )
}

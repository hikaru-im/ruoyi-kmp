package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.contracts.app.member.MemberPointRecordResponse

@Entity(
    tableName = "member_point_records",
    primaryKeys = ["tenant_id", "user_id", "record_id"],
)
data class MemberPointRecordEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "record_id") val recordId: Long,
    val title: String?,
    val description: String?,
    val point: Int,
    @ColumnInfo(name = "create_time") val createTime: String?,
)

fun MemberPointRecordEntity.toDomain(): MemberPointRecord = MemberPointRecord(
    id = recordId,
    title = title,
    description = description,
    point = point,
    createTime = createTime,
)

fun MemberPointRecordResponse.toEntity(
    tenantId: Long,
    userId: Long,
): MemberPointRecordEntity? = id?.let { recordId ->
    MemberPointRecordEntity(
        tenantId = tenantId,
        userId = userId,
        recordId = recordId,
        title = title,
        description = description,
        point = point ?: 0,
        createTime = createTime.toLocalDateTimeText(),
    )
}

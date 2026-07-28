package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInSummary
import im.hikaru.ruoyi.contracts.app.member.MemberSignInConfigResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSignInRecordResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSummaryResponse

@Entity(
    tableName = "member_sign_in_configs",
    primaryKeys = ["tenant_id", "day"],
)
data class MemberSignInConfigEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    val day: Int,
    val point: Int,
)

fun MemberSignInConfigEntity.toDomain(): MemberSignInConfig = MemberSignInConfig(day = day, point = point)

fun MemberSignInConfigResponse.toEntity(tenantId: Long): MemberSignInConfigEntity? = day?.let {
    MemberSignInConfigEntity(tenantId = tenantId, day = it, point = point ?: 0)
}

@Entity(
    tableName = "member_sign_in_records",
    primaryKeys = ["tenant_id", "user_id", "record_key"],
)
data class MemberSignInRecordEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "record_key") val recordKey: String,
    val day: Int,
    val point: Int,
    val experience: Int,
    @ColumnInfo(name = "create_time") val createTime: String?,
)

fun MemberSignInRecordEntity.toDomain(): MemberSignInRecord = MemberSignInRecord(
    key = recordKey,
    day = day,
    point = point,
    experience = experience,
    createTime = createTime,
)

fun MemberSignInRecordResponse.toEntity(
    tenantId: Long,
    userId: Long,
): MemberSignInRecordEntity = memberSignInRecordEntity(
    tenantId = tenantId,
    userId = userId,
    id = id,
    day = day,
    point = point,
    experience = experience,
    createTime = createTime.toLocalDateTimeText(),
)

internal fun memberSignInRecordEntity(
    tenantId: Long,
    userId: Long,
    id: Long?,
    day: Int?,
    point: Int?,
    experience: Int?,
    createTime: String?,
): MemberSignInRecordEntity = MemberSignInRecordEntity(
    tenantId = tenantId,
    userId = userId,
    recordKey = id?.toString() ?: listOf(
        createTime.orEmpty(),
        day ?: 0,
        point ?: 0,
        experience ?: 0,
    ).joinToString("|"),
    day = day ?: 0,
    point = point ?: 0,
    experience = experience ?: 0,
    createTime = createTime,
)

@Entity(
    tableName = "member_sign_in_summaries",
    primaryKeys = ["tenant_id", "user_id"],
)
data class MemberSignInSummaryEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "total_day") val totalDay: Int,
    @ColumnInfo(name = "continuous_day") val continuousDay: Int,
    @ColumnInfo(name = "today_sign_in") val todaySignIn: Boolean,
)

fun MemberSignInSummaryEntity.toDomain(): MemberSignInSummary = MemberSignInSummary(
    totalDay = totalDay,
    continuousDay = continuousDay,
    todaySignIn = todaySignIn,
)

fun MemberSignInSummaryResponse.toEntity(
    tenantId: Long,
    userId: Long,
): MemberSignInSummaryEntity = MemberSignInSummaryEntity(
    tenantId = tenantId,
    userId = userId,
    totalDay = totalDay ?: 0,
    continuousDay = continuousDay ?: 0,
    todaySignIn = todaySignIn ?: false,
)

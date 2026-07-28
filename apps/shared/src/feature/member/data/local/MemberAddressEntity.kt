package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress

@Entity(
    tableName = "member_addresses",
    primaryKeys = ["tenant_id", "user_id", "address_id"],
)
data class MemberAddressEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "address_id") val addressId: Long,
    val name: String?,
    val mobile: String?,
    @ColumnInfo(name = "area_id") val areaId: Long?,
    @ColumnInfo(name = "area_name") val areaName: String?,
    @ColumnInfo(name = "detail_address") val detailAddress: String?,
    @ColumnInfo(name = "default_status") val defaultStatus: Boolean,
    val version: Long = 1,
    val deleted: Boolean = false,
)

fun MemberAddressEntity.toDomain(): MemberAddress = MemberAddress(
    id = addressId,
    name = name,
    mobile = mobile,
    areaId = areaId,
    areaName = areaName,
    detailAddress = detailAddress,
    defaultStatus = defaultStatus,
    version = version,
)

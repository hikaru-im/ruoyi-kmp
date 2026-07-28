package im.hikaru.ruoyi.client.feature.member.domain

data class MemberAddress(
    val id: Long,
    val name: String?,
    val mobile: String?,
    val areaId: Long?,
    val areaName: String?,
    val detailAddress: String?,
    val defaultStatus: Boolean,
    val version: Long = 1,
)

data class NewMemberAddress(
    val name: String,
    val mobile: String,
    val areaId: Long,
    val areaName: String?,
    val detailAddress: String,
    val defaultStatus: Boolean,
)

data class MemberAddressConflict(
    val commandId: String,
    val addressId: Long?,
    val localAddress: MemberAddress?,
    val serverAddress: MemberAddress?,
    val serverVersion: Long?,
    val operation: MemberAddressConflictOperation = MemberAddressConflictOperation.Update,
)

enum class MemberAddressConflictOperation {
    Update,
    Delete,
}

data class MemberAddressRejectedUpdate(
    val commandId: String,
    val addressId: Long?,
    val localAddress: MemberAddress?,
    val reasonCode: String,
    val operation: MemberAddressRejectedOperation = MemberAddressRejectedOperation.Update,
)

enum class MemberAddressRejectedOperation {
    Create,
    Update,
    Delete,
}

enum class MemberAddressConflictResolution {
    KeepLocal,
    UseServer,
}

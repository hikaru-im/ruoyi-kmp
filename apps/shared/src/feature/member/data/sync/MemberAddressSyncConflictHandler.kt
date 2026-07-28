package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictHandler
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberAddressUpdateRequest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class MemberAddressSyncConflictHandler(
    private val dao: MemberAddressDao,
) : SyncConflictHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override fun supports(conflict: SyncConflict): Boolean =
        conflict.aggregateType == AGGREGATE_TYPE && conflict.operation in SUPPORTED_OPERATIONS

    override suspend fun applyLocal(conflict: SyncConflict) {
        when (conflict.operation) {
            OPERATION_DELETE -> applyLocalDelete(conflict)
            OPERATION_UPDATE -> applyLocalUpdate(conflict)
            else -> invalidConflict()
        }
    }

    private suspend fun applyLocalUpdate(conflict: SyncConflict) {
        val aggregateId = conflict.aggregateId?.toLongOrNull() ?: invalidConflict()
        val serverVersion = conflict.serverVersion ?: invalidConflict()
        val payload = decode<MemberAddressUpdateRequest>(conflict.localPayload)
        if (payload.id != aggregateId) invalidConflict()

        val current = dao.get(conflict.tenantId, conflict.userId, aggregateId)
        if (payload.defaultStatus) {
            dao.clearOtherDefaults(conflict.tenantId, conflict.userId, aggregateId)
        }
        dao.upsert(
            MemberAddressEntity(
                tenantId = conflict.tenantId,
                userId = conflict.userId,
                addressId = aggregateId,
                name = payload.name,
                mobile = payload.mobile,
                areaId = payload.areaId,
                areaName = current?.areaName,
                detailAddress = payload.detailAddress,
                defaultStatus = payload.defaultStatus,
                version = serverVersion,
                deleted = false,
            ),
        )
    }

    private suspend fun applyLocalDelete(conflict: SyncConflict) {
        val aggregateId = conflict.aggregateId?.toLongOrNull() ?: invalidConflict()
        val serverVersion = conflict.serverVersion ?: invalidConflict()
        val current = dao.getIncludingDeleted(conflict.tenantId, conflict.userId, aggregateId)
            ?: invalidConflict()
        dao.upsert(
            current.copy(
                defaultStatus = false,
                version = serverVersion,
                deleted = true,
            ),
        )
    }

    override suspend fun applyServer(conflict: SyncConflict) {
        val aggregateId = conflict.aggregateId?.toLongOrNull() ?: invalidConflict()
        val payload = conflict.serverPayload?.let { decode<MemberAddressResponse>(it) }
            ?: invalidConflict()
        val payloadId = payload.id ?: invalidConflict()
        val payloadVersion = payload.version ?: invalidConflict()
        if (payloadId != aggregateId || conflict.serverVersion != payloadVersion) invalidConflict()

        val current = dao.getIncludingDeleted(conflict.tenantId, conflict.userId, aggregateId)
        if (current != null && current.version > payloadVersion) return
        if (payload.defaultStatus == true) {
            dao.clearOtherDefaults(conflict.tenantId, conflict.userId, aggregateId)
        }
        dao.upsert(
            MemberAddressEntity(
                tenantId = conflict.tenantId,
                userId = conflict.userId,
                addressId = aggregateId,
                name = payload.name,
                mobile = payload.mobile,
                areaId = payload.areaId,
                areaName = payload.areaName ?: current?.areaName,
                detailAddress = payload.detailAddress,
                defaultStatus = payload.defaultStatus ?: false,
                version = payloadVersion,
                deleted = false,
            ),
        )
    }

    private inline fun <reified T> decode(payload: String): T = try {
        json.decodeFromString(payload)
    } catch (failure: SerializationException) {
        throw DataException(
            DataError.Validation(ValidationReason.INVALID_RESPONSE),
            "Persisted sync conflict payload is invalid",
            failure,
        )
    }

    private fun invalidConflict(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Persisted sync conflict is incomplete",
    )

    private companion object {
        const val AGGREGATE_TYPE = MemberAddressSyncContract.RESOURCE
        const val OPERATION_DELETE = MemberAddressSyncContract.DELETE
        const val OPERATION_UPDATE = MemberAddressSyncContract.UPDATE
        val SUPPORTED_OPERATIONS = setOf(OPERATION_DELETE, OPERATION_UPDATE)
    }
}

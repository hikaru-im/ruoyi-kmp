package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.PreparedSyncReset
import im.hikaru.ruoyi.client.core.sync.SyncPullHandler
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteGateway
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangeOperation
import kotlinx.serialization.json.Json

class MemberAddressSyncPullHandler(
    private val addressDao: MemberAddressDao,
    private val outboxDao: OutboxCommandDao,
    private val remote: MemberAddressRemoteGateway,
) : SyncPullHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override val resource: String = RESOURCE

    override suspend fun apply(scope: OutboxScope, change: SyncChange): Boolean {
        if (outboxDao.countActiveForAggregate(
                tenantId = scope.tenantId,
                userId = scope.userId,
                aggregateType = RESOURCE,
                aggregateId = change.aggregateId,
            ) > 0
        ) {
            return false
        }

        val addressId = change.aggregateId.toLongOrNull() ?: invalidChange()
        val current = addressDao.get(scope.tenantId, scope.userId, addressId)
        if (current != null && current.version > change.aggregateVersion) return true

        when (change.operation) {
            SyncChangeOperation.UPSERT -> {
                val response = runCatching {
                    json.decodeFromJsonElement(MemberAddressResponse.serializer(), change.payload)
                }.getOrElse { invalidChange() }
                val version = response.version ?: invalidChange()
                if (response.id != addressId || version != change.aggregateVersion) invalidChange()
                addressDao.upsert(
                    MemberAddressEntity(
                        tenantId = scope.tenantId,
                        userId = scope.userId,
                        addressId = addressId,
                        name = response.name,
                        mobile = response.mobile,
                        areaId = response.areaId,
                        areaName = response.areaName,
                        detailAddress = response.detailAddress,
                        defaultStatus = response.defaultStatus ?: false,
                        version = version,
                    ),
                )
            }
            SyncChangeOperation.DELETE -> addressDao.delete(scope.tenantId, scope.userId, addressId)
        }
        return true
    }

    override suspend fun prepareReset(scope: OutboxScope): PreparedSyncReset {
        if (hasActiveCommands(scope)) return PreparedSyncReset { false }
        val items = remote.list().map { response ->
            val addressId = response.id ?: invalidSnapshot()
            val version = response.version ?: invalidSnapshot()
            MemberAddressEntity(
                tenantId = scope.tenantId,
                userId = scope.userId,
                addressId = addressId,
                name = response.name,
                mobile = response.mobile,
                areaId = response.areaId,
                areaName = response.areaName,
                detailAddress = response.detailAddress,
                defaultStatus = response.defaultStatus ?: false,
                version = version,
            )
        }
        if (items.map(MemberAddressEntity::addressId).distinct().size != items.size ||
            items.count(MemberAddressEntity::defaultStatus) > 1
        ) {
            invalidSnapshot()
        }
        return PreparedSyncReset {
            if (hasActiveCommands(scope)) {
                false
            } else {
                addressDao.deleteAll(scope.tenantId, scope.userId)
                addressDao.upsertAll(items)
                true
            }
        }
    }

    private suspend fun hasActiveCommands(scope: OutboxScope): Boolean =
        outboxDao.countActiveForType(
            tenantId = scope.tenantId,
            userId = scope.userId,
            aggregateType = RESOURCE,
        ) > 0

    private fun invalidChange(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member address change",
    )

    private fun invalidSnapshot(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member address snapshot",
    )

    private companion object {
        const val RESOURCE = MemberAddressSyncContract.RESOURCE
    }
}

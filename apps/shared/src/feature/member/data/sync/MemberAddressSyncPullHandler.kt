package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.sync.AbstractSyncPullHandler
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteGateway
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncChange

class MemberAddressSyncPullHandler(
    private val addressDao: MemberAddressDao,
    outboxDao: OutboxCommandDao,
    private val remote: MemberAddressRemoteGateway,
) : AbstractSyncPullHandler(outboxDao) {

    override val resource: String = MemberAddressSyncContract.RESOURCE

    override suspend fun fetchCurrent(scope: OutboxScope, change: SyncChange): MemberAddressEntity? {
        val addressId = change.aggregateId.toLongOrNull() ?: invalidChange()
        return addressDao.get(scope.tenantId, scope.userId, addressId)
    }

    override fun shouldSkipDueToVersion(current: Any, changeVersion: Long): Boolean {
        require(current is MemberAddressEntity)
        return current.version > changeVersion
    }

    override suspend fun applyUpsert(scope: OutboxScope, change: SyncChange, current: Any?): Boolean {
        val response = runCatching {
            json.decodeFromJsonElement(MemberAddressResponse.serializer(), change.payload)
        }.getOrElse { invalidChange() }
        val addressId = response.id ?: invalidChange()
        val version = response.version ?: invalidChange()
        if (addressId != change.aggregateId.toLongOrNull() || version != change.aggregateVersion) {
            invalidChange()
        }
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
        return true
    }

    override suspend fun applyDelete(scope: OutboxScope, change: SyncChange): Boolean {
        val addressId = change.aggregateId.toLongOrNull() ?: invalidChange()
        addressDao.delete(scope.tenantId, scope.userId, addressId)
        return true
    }

    override suspend fun fetchSnapshot(scope: OutboxScope): List<MemberAddressEntity> {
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
        return items
    }

    override suspend fun applySnapshot(scope: OutboxScope, snapshot: Any) {
        require(snapshot is List<*>)
        @Suppress("UNCHECKED_CAST")
        val items = snapshot as List<MemberAddressEntity>
        addressDao.deleteAll(scope.tenantId, scope.userId)
        addressDao.upsertAll(items)
    }
}

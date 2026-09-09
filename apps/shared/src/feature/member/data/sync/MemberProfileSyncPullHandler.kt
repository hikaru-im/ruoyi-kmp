package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.sync.AbstractSyncPullHandler
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteGateway
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncChange

class MemberProfileSyncPullHandler(
    private val profileDao: MemberProfileDao,
    outboxDao: OutboxCommandDao,
    private val remote: MemberProfileRemoteGateway,
) : AbstractSyncPullHandler(outboxDao) {

    override val resource: String = MemberProfileSyncContract.RESOURCE

    override suspend fun fetchCurrent(scope: OutboxScope, change: SyncChange): MemberProfileEntity? {
        val userId = change.aggregateId.toLongOrNull()
            ?.takeIf { it == scope.userId }
            ?: invalidChange()
        return profileDao.get(scope.tenantId, userId)
    }

    override fun shouldSkipDueToVersion(current: Any, changeVersion: Long): Boolean {
        require(current is MemberProfileEntity)
        return current.profileVersion > changeVersion
    }

    override suspend fun applyUpsert(scope: OutboxScope, change: SyncChange, current: Any?): Boolean {
        val response = runCatching {
            json.decodeFromJsonElement(MemberProfileResponse.serializer(), change.payload)
        }.getOrElse { invalidChange() }
        val version = response.profileVersion ?: invalidChange()
        if (response.id != scope.userId || version != change.aggregateVersion) invalidChange()
        profileDao.upsert(response.toEntity(scope, current as? MemberProfileEntity, version))
        return true
    }

    override suspend fun applyDelete(scope: OutboxScope, change: SyncChange): Boolean {
        val userId = change.aggregateId.toLongOrNull() ?: invalidChange()
        profileDao.delete(scope.tenantId, userId)
        return true
    }

    override suspend fun fetchSnapshot(scope: OutboxScope): MemberProfileEntity {
        val response = remote.fetchProfile()
        val userId = response.id?.takeIf { it == scope.userId } ?: invalidSnapshot()
        val version = response.profileVersion?.takeIf { it > 0 } ?: invalidSnapshot()
        return response.toEntity(scope, current = null, version = version).copy(userId = userId)
    }

    override suspend fun applySnapshot(scope: OutboxScope, snapshot: Any) {
        require(snapshot is MemberProfileEntity)
        profileDao.upsert(snapshot)
    }

    private fun MemberProfileResponse.toEntity(
        scope: OutboxScope,
        current: MemberProfileEntity?,
        version: Long,
    ): MemberProfileEntity = MemberProfileEntity(
        tenantId = scope.tenantId,
        userId = scope.userId,
        nickname = nickname,
        avatar = avatar,
        profileVersion = version,
        mobile = current?.mobile ?: mobile,
        email = email,
        sex = sex,
        point = current?.point ?: point ?: 0,
        experience = current?.experience ?: experience ?: 0,
        brokerageEnabled = current?.brokerageEnabled ?: brokerageEnabled ?: false,
        levelId = current?.levelId ?: level?.id,
        levelName = current?.levelName ?: level?.name,
        levelValue = current?.levelValue ?: level?.level,
        levelIcon = current?.levelIcon ?: level?.icon,
    )
}

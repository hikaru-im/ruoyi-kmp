package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.PreparedSyncReset
import im.hikaru.ruoyi.client.core.sync.SyncPullHandler
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteGateway
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangeOperation
import kotlinx.serialization.json.Json

class MemberProfileSyncPullHandler(
    private val profileDao: MemberProfileDao,
    private val outboxDao: OutboxCommandDao,
    private val remote: MemberProfileRemoteGateway,
) : SyncPullHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override val resource: String = RESOURCE

    override suspend fun apply(scope: OutboxScope, change: SyncChange): Boolean {
        val userId = change.aggregateId.toLongOrNull()
            ?.takeIf { it == scope.userId }
            ?: invalidChange()
        if (outboxDao.countActiveForAggregate(
                tenantId = scope.tenantId,
                userId = scope.userId,
                aggregateType = RESOURCE,
                aggregateId = change.aggregateId,
            ) > 0
        ) {
            return false
        }

        val current = profileDao.get(scope.tenantId, userId)
        if (current != null && current.profileVersion > change.aggregateVersion) return true
        when (change.operation) {
            SyncChangeOperation.UPSERT -> {
                val response = runCatching {
                    json.decodeFromJsonElement(MemberProfileResponse.serializer(), change.payload)
                }.getOrElse { invalidChange() }
                val version = response.profileVersion ?: invalidChange()
                if (response.id != userId || version != change.aggregateVersion) invalidChange()
                profileDao.upsert(response.toEntity(scope, current, version))
            }
            SyncChangeOperation.DELETE -> profileDao.delete(scope.tenantId, userId)
        }
        return true
    }

    override suspend fun prepareReset(scope: OutboxScope): PreparedSyncReset {
        if (hasActiveCommands(scope)) return PreparedSyncReset { false }
        val response = remote.fetchProfile()
        val userId = response.id?.takeIf { it == scope.userId } ?: invalidSnapshot()
        val version = response.profileVersion?.takeIf { it > 0 } ?: invalidSnapshot()
        val snapshot = response.toEntity(scope, current = null, version = version)
        return PreparedSyncReset {
            if (hasActiveCommands(scope)) {
                false
            } else {
                profileDao.upsert(snapshot.copy(userId = userId))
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

    private fun invalidChange(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member profile change",
    )

    private fun invalidSnapshot(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member profile snapshot",
    )

    private companion object {
        const val RESOURCE = MemberProfileSyncContract.RESOURCE
    }
}

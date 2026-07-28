package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictHandler
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberProfileUpdateRequest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class MemberProfileSyncConflictHandler(
    private val dao: MemberProfileDao,
) : SyncConflictHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override fun supports(conflict: SyncConflict): Boolean =
        conflict.aggregateType == AGGREGATE_TYPE && conflict.operation == OPERATION_UPDATE

    override suspend fun applyLocal(conflict: SyncConflict) {
        val userId = conflict.aggregateId?.toLongOrNull()
            ?.takeIf { it == conflict.userId }
            ?: invalidConflict()
        val serverVersion = conflict.serverVersion ?: invalidConflict()
        val payload = decode<MemberProfileUpdateRequest>(conflict.localPayload)
        val current = dao.get(conflict.tenantId, userId) ?: invalidConflict()
        dao.upsert(
            current.copy(
                nickname = payload.nickname,
                avatar = payload.avatar,
                email = payload.email,
                sex = payload.sex,
                profileVersion = serverVersion,
            ),
        )
    }

    override suspend fun applyServer(conflict: SyncConflict) {
        val userId = conflict.aggregateId?.toLongOrNull()
            ?.takeIf { it == conflict.userId }
            ?: invalidConflict()
        val payload = conflict.serverPayload?.let { decode<MemberProfileResponse>(it) }
            ?: invalidConflict()
        val serverVersion = payload.profileVersion ?: invalidConflict()
        if (payload.id != userId || conflict.serverVersion != serverVersion) invalidConflict()

        val current = dao.get(conflict.tenantId, userId) ?: invalidConflict()
        if (current.profileVersion > serverVersion) return
        dao.upsert(
            current.copy(
                nickname = payload.nickname,
                avatar = payload.avatar,
                email = payload.email,
                sex = payload.sex,
                profileVersion = serverVersion,
            ),
        )
    }

    private inline fun <reified T> decode(payload: String): T = try {
        json.decodeFromString(payload)
    } catch (failure: SerializationException) {
        throw DataException(
            DataError.Validation(ValidationReason.INVALID_RESPONSE),
            "Persisted profile conflict payload is invalid",
            failure,
        )
    }

    private fun invalidConflict(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Persisted profile conflict is incomplete",
    )

    private companion object {
        const val AGGREGATE_TYPE = MemberProfileSyncContract.RESOURCE
        const val OPERATION_UPDATE = MemberProfileSyncContract.UPDATE
    }
}

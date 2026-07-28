package im.hikaru.ruoyi.client.feature.member.data.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.PreparedSyncReset
import im.hikaru.ruoyi.client.core.sync.SyncPullHandler
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryDao
import im.hikaru.ruoyi.client.feature.member.data.local.memberSignInRecordEntity
import im.hikaru.ruoyi.client.feature.member.data.local.toEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSignInRemoteGateway
import im.hikaru.ruoyi.contracts.app.member.MemberSignInRecordResponse
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangeOperation
import kotlinx.serialization.json.Json

class MemberSignInSyncPullHandler(
    private val recordDao: MemberSignInRecordDao,
    private val summaryDao: MemberSignInSummaryDao,
    private val outboxDao: OutboxCommandDao,
    private val remote: MemberSignInRemoteGateway,
) : SyncPullHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override val resource: String = MEMBER_SIGN_IN_RESOURCE

    override suspend fun apply(scope: OutboxScope, change: SyncChange): Boolean {
        val userId = change.aggregateId.toLongOrNull()
            ?.takeIf { it == scope.userId }
            ?: invalidChange()
        if (hasActiveCommands(scope)) return false
        if (change.operation != SyncChangeOperation.UPSERT) invalidChange()
        val payload = runCatching {
            json.decodeFromJsonElement(MemberSignInChangePayload.serializer(), change.payload)
        }.getOrElse { invalidChange() }
        val record = payload.record.validated(change.aggregateVersion)
        recordDao.upsertAll(listOf(record.toEntity(scope.tenantId, userId)))
        summaryDao.upsert(payload.summary.toEntity(scope.tenantId, userId))
        return true
    }

    override suspend fun prepareReset(scope: OutboxScope): PreparedSyncReset {
        if (hasActiveCommands(scope)) return PreparedSyncReset { false }
        val summary = remote.signInSummary().toEntity(scope.tenantId, scope.userId)
        val records = fetchAllRecords().map { response ->
            response.validated(response.id).toEntity(scope.tenantId, scope.userId)
        }
        return PreparedSyncReset {
            if (hasActiveCommands(scope)) {
                false
            } else {
                recordDao.replaceAll(scope.tenantId, scope.userId, records)
                summaryDao.upsert(summary)
                true
            }
        }
    }

    private suspend fun fetchAllRecords(): List<MemberSignInRecordResponse> {
        val records = mutableListOf<MemberSignInRecordResponse>()
        var pageNo = 1
        var expectedTotal: Long? = null
        do {
            val page = remote.signInRecordPage(pageNo, SNAPSHOT_PAGE_SIZE)
            val total = page.total ?: invalidSnapshot()
            if (total < 0 || total > MAX_SNAPSHOT_RECORDS) invalidSnapshot()
            if (expectedTotal != null && expectedTotal != total) invalidSnapshot()
            expectedTotal = total
            records += page.list
            if (records.size.toLong() > total || page.list.isEmpty() && records.size.toLong() < total) {
                invalidSnapshot()
            }
            pageNo += 1
        } while (records.size.toLong() < requireNotNull(expectedTotal))
        if (records.mapNotNull { it.id }.toSet().size != records.size) invalidSnapshot()
        return records
    }

    private suspend fun hasActiveCommands(scope: OutboxScope): Boolean =
        outboxDao.countActiveForType(scope.tenantId, scope.userId, MEMBER_SIGN_IN_RESOURCE) > 0

    private fun MemberSignInRecordResponse.validated(expectedId: Long?): MemberSignInRecordResponse {
        val id = id?.takeIf { it > 0 } ?: invalidChange()
        if (expectedId == null || id != expectedId || day == null || point == null || experience == null || createTime == null) {
            invalidChange()
        }
        return this
    }

    private fun MemberSignInChangeRecord.validated(expectedId: Long?): MemberSignInChangeRecord {
        val id = id?.takeIf { it > 0 } ?: invalidChange()
        if (expectedId == null || id != expectedId || day == null || point == null || experience == null || createTime == null) {
            invalidChange()
        }
        return this
    }

    private fun MemberSignInChangeRecord.toEntity(tenantId: Long, userId: Long) = memberSignInRecordEntity(
        tenantId = tenantId,
        userId = userId,
        id = id,
        day = day,
        point = point,
        experience = experience,
        createTime = createTime,
    )

    private fun invalidChange(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member sign-in change",
    )

    private fun invalidSnapshot(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member sign-in snapshot",
    )

    private companion object {
        const val SNAPSHOT_PAGE_SIZE = 200
        const val MAX_SNAPSHOT_RECORDS = 100_000L
    }
}

package im.hikaru.ruoyi.client.core.sync

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSignInRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInChangePayload
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInChangeRecord
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInCommandPayload
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInOutboxHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInSyncPullHandler
import im.hikaru.ruoyi.contracts.app.member.MemberSignInConfigResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSignInRecordPage
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSummaryResponse
import im.hikaru.ruoyi.contracts.common.PageResponse
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangeOperation
import im.hikaru.ruoyi.contracts.sync.SyncChangesResponse
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchResponse
import im.hikaru.ruoyi.contracts.sync.SyncCommandOutcome
import im.hikaru.ruoyi.contracts.sync.SyncCommandResult
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MemberSignInSyncClientTest {
    @Test
    fun appliedReceiptCompletesThePersistedCommand() = withDatabase { database ->
        database.outboxCommandDao().insert(pendingCommand())
        val remote = SignInSyncRemote()

        val result = outboxEngine(database, remote).run(OutboxScope(1, 7))

        assertEquals(1, result.completed)
        assertEquals(
            OutboxStatus.Completed.storageValue,
            database.outboxCommandDao().get("sign-in-command")?.status,
        )
        assertEquals("2026-07-27", remote.lastRequest?.commands?.single()?.payload?.get("requestedDate")?.jsonPrimitive?.content)
    }

    @Test
    fun deterministicRejectionRemainsVisibleInTheOutbox() = withDatabase { database ->
        database.outboxCommandDao().insert(pendingCommand())
        val remote = SignInSyncRemote().apply {
            outcome = SyncCommandOutcome.REJECTED
            errorCode = "SIGN_IN_DATE_NOT_CURRENT"
        }

        val result = outboxEngine(database, remote).run(OutboxScope(1, 7))

        assertEquals(1, result.rejected)
        val command = requireNotNull(database.outboxCommandDao().get("sign-in-command"))
        assertEquals(OutboxStatus.Rejected.storageValue, command.status)
        assertEquals("SIGN_IN_DATE_NOT_CURRENT", command.lastError)
    }

    @Test
    fun pullAppliesRecordSummaryAndCursorInOneTransaction() = withDatabase { database ->
        val remote = SignInSyncRemote().apply {
            changes = listOf(signInChange(cursor = 5, recordId = 41))
        }

        val result = pullEngine(database, remote).run(OutboxScope(1, 7))

        val record = requireNotNull(database.memberSignInRecordDao().get(1, 7, "41"))
        assertEquals(2, record.day)
        assertEquals(20, record.point)
        val summary = requireNotNull(database.memberSignInSummaryDao().get(1, 7))
        assertEquals(4, summary.totalDay)
        assertEquals(true, summary.todaySignIn)
        assertEquals(5, database.syncCursorDao().get(1, 7, "member-sign-in"))
        assertEquals(1, result.appliedChanges)
    }

    @Test
    fun pullStopsBeforeAChangeWhileSignInCommandIsActive() = withDatabase { database ->
        database.outboxCommandDao().insert(pendingCommand())
        val remote = SignInSyncRemote().apply {
            changes = listOf(signInChange(cursor = 5, recordId = 41))
        }

        val result = pullEngine(database, remote).run(OutboxScope(1, 7))

        assertNull(database.memberSignInRecordDao().get(1, 7, "41"))
        assertNull(database.syncCursorDao().get(1, 7, "member-sign-in"))
        assertEquals(1, result.blockedResources)
    }

    private fun outboxEngine(database: AppDatabase, remote: SyncRemoteGateway): OutboxSyncEngine =
        OutboxSyncEngine(
            repository = RoomOutboxRepository(
                database = database,
                dao = database.outboxCommandDao(),
                conflictDao = database.syncConflictDao(),
                clock = AppClock { 1_000 },
                backoff = ExponentialBackoff(),
            ),
            handlers = listOf(MemberSignInOutboxHandler(remote)),
        )

    private fun pullEngine(database: AppDatabase, remote: SignInSyncRemote): SyncPullEngine =
        SyncPullEngine(
            database = database,
            cursorDao = database.syncCursorDao(),
            remote = remote,
            handlers = listOf(
                MemberSignInSyncPullHandler(
                    database.memberSignInRecordDao(),
                    database.memberSignInSummaryDao(),
                    database.outboxCommandDao(),
                    remote,
                ),
            ),
        )

    private fun pendingCommand(): OutboxCommandEntity = OutboxCommandEntity(
        commandId = "sign-in-command",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-sign-in",
        aggregateId = "7",
        operation = "create",
        payload = Json.encodeToString(MemberSignInCommandPayload("2026-07-27")),
        baseVersion = null,
        status = OutboxStatus.Pending.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun signInChange(cursor: Long, recordId: Long): SyncChange = SyncChange(
        cursor = cursor,
        resource = "member-sign-in",
        aggregateId = "7",
        operation = SyncChangeOperation.UPSERT,
        aggregateVersion = recordId,
        payload = Json.encodeToJsonElement(
            MemberSignInChangePayload(
                record = MemberSignInChangeRecord(
                    id = recordId,
                    day = 2,
                    point = 20,
                    experience = 5,
                    createTime = "2026-07-27T08:00:00",
                ),
                summary = MemberSignInSummaryResponse(
                    totalDay = 4,
                    continuousDay = 2,
                    todaySignIn = true,
                ),
            ),
        ).jsonObject,
    )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-sign-in-sync-client-test")
        val database = buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(directory.resolve("test.db").toString()),
            BundledSQLiteDriver(),
            Dispatchers.IO,
        )
        try {
            block(database)
        } finally {
            database.close()
            directory.toFile().deleteRecursively()
        }
    }
}

private class SignInSyncRemote : SyncRemoteGateway, MemberSignInRemoteGateway {
    var outcome: SyncCommandOutcome = SyncCommandOutcome.APPLIED
    var errorCode: String? = null
    var changes: List<SyncChange> = emptyList()
    var lastRequest: SyncCommandBatchRequest? = null

    override suspend fun submit(request: SyncCommandBatchRequest): SyncCommandBatchResponse {
        lastRequest = request
        val command = request.commands.single()
        return SyncCommandBatchResponse(
            results = listOf(
                SyncCommandResult(
                    commandId = command.commandId,
                    outcome = outcome,
                    replayed = false,
                    aggregateId = command.aggregateId,
                    serverVersion = if (outcome == SyncCommandOutcome.APPLIED) 41 else null,
                    errorCode = errorCode,
                ),
            ),
        )
    }

    override suspend fun changes(resource: String, cursor: Long, limit: Int): SyncChangesResponse {
        val page = changes.filter { it.cursor > cursor }.take(limit)
        return SyncChangesResponse(
            items = page,
            nextCursor = page.lastOrNull()?.cursor ?: cursor,
            hasMore = changes.count { it.cursor > cursor } > page.size,
        )
    }

    override suspend fun signInConfigs(): List<MemberSignInConfigResponse> = emptyList()

    override suspend fun signInSummary(): MemberSignInSummaryResponse = MemberSignInSummaryResponse()

    override suspend fun signInRecordPage(pageNo: Int, pageSize: Int): MemberSignInRecordPage =
        PageResponse(total = 0, list = emptyList())
}

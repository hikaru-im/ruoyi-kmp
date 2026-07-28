package im.hikaru.ruoyi.client.core.sync

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileOutboxHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileSyncConflictHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileSyncPullHandler
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberProfileUpdateRequest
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class MemberProfileSyncClientTest {
    @Test
    fun appliedReceiptUpdatesProfileVersionAndCompletesCommandAtomically() = withDatabase { database ->
        database.memberProfileDao().upsert(profile("Local", 1))
        database.outboxCommandDao().insert(pendingCommand())
        val remote = ProfileSyncRemote().apply { serverVersion = 2 }

        val result = engine(database, remote).run(OutboxScope(1, 7))

        assertEquals(1, result.completed)
        assertEquals("Local", database.memberProfileDao().get(1, 7)?.nickname)
        assertEquals(2, database.memberProfileDao().get(1, 7)?.profileVersion)
        assertEquals(
            OutboxStatus.Completed.storageValue,
            database.outboxCommandDao().get("profile-command")?.status,
        )
    }

    @Test
    fun useServerResolvesConflictWithoutOverwritingNonProfileFields() = withDatabase { database ->
        database.memberProfileDao().upsert(profile("Local", 1))
        persistConflict(database)
        val repository = conflictRepository(database, ProfileSyncScheduler())

        val outcome = repository.useServer(OutboxScope(1, 7), "profile-command")

        assertIs<SyncConflictResolutionOutcome.Resolved>(outcome)
        val saved = requireNotNull(database.memberProfileDao().get(1, 7))
        assertEquals("Server", saved.nickname)
        assertEquals("13800000000", saved.mobile)
        assertEquals(10, saved.point)
        assertEquals(2, saved.profileVersion)
        assertEquals(
            OutboxStatus.Resolved.storageValue,
            database.outboxCommandDao().get("profile-command")?.status,
        )
        assertNull(database.outboxCommandDao().get("profile-replacement"))
    }

    @Test
    fun keepLocalRebasesPayloadAndQueuesAReplacementCommand() = withDatabase { database ->
        database.memberProfileDao().upsert(profile("Local", 1))
        persistConflict(database)
        val scheduler = ProfileSyncScheduler()
        val repository = conflictRepository(database, scheduler)

        val outcome = repository.keepLocal(OutboxScope(1, 7), "profile-command")

        val resolved = assertIs<SyncConflictResolutionOutcome.Resolved>(outcome)
        assertEquals("profile-replacement", resolved.replacementCommandId)
        val replacement = requireNotNull(database.outboxCommandDao().get("profile-replacement"))
        assertEquals(2, replacement.baseVersion)
        assertEquals(OutboxStatus.Pending.storageValue, replacement.status)
        assertEquals("Local", database.memberProfileDao().get(1, 7)?.nickname)
        assertEquals(2, database.memberProfileDao().get(1, 7)?.profileVersion)
        assertEquals(1, scheduler.requests)
    }

    @Test
    fun pullAppliesEditableProjectionAndPreservesAccountProjection() = withDatabase { database ->
        database.memberProfileDao().upsert(profile("Old", 1))
        val remote = ProfileSyncRemote().apply {
            changes = listOf(profileChange(cursor = 5, nickname = "Server", version = 2))
        }

        val result = pullEngine(database, remote).run(OutboxScope(1, 7))

        val saved = requireNotNull(database.memberProfileDao().get(1, 7))
        assertEquals("Server", saved.nickname)
        assertEquals("13800000000", saved.mobile)
        assertEquals(10, saved.point)
        assertEquals(2, saved.profileVersion)
        assertEquals(5, database.syncCursorDao().get(1, 7, "member-profile"))
        assertEquals(1, result.appliedChanges)
    }

    @Test
    fun pullStopsBeforeProfileWithAnActiveCommand() = withDatabase { database ->
        database.memberProfileDao().upsert(profile("Local", 1))
        database.outboxCommandDao().insert(pendingCommand())
        val remote = ProfileSyncRemote().apply {
            changes = listOf(profileChange(cursor = 5, nickname = "Server", version = 2))
        }

        val result = pullEngine(database, remote).run(OutboxScope(1, 7))

        assertEquals("Local", database.memberProfileDao().get(1, 7)?.nickname)
        assertEquals(1, database.memberProfileDao().get(1, 7)?.profileVersion)
        assertNull(database.syncCursorDao().get(1, 7, "member-profile"))
        assertEquals(1, result.blockedResources)
    }

    private suspend fun persistConflict(database: AppDatabase) {
        database.outboxCommandDao().insert(pendingCommand())
        val remote = ProfileSyncRemote().apply {
            outcome = SyncCommandOutcome.CONFLICT
            serverVersion = 2
            serverPayload = Json.encodeToJsonElement(profileResponse("Server", 2)).jsonObject
        }

        val result = engine(database, remote).run(OutboxScope(1, 7))

        assertEquals(1, result.conflicted)
    }

    private fun engine(database: AppDatabase, remote: SyncRemoteGateway): OutboxSyncEngine =
        OutboxSyncEngine(
            repository = RoomOutboxRepository(
                database = database,
                dao = database.outboxCommandDao(),
                conflictDao = database.syncConflictDao(),
                clock = AppClock { 1_000 },
                backoff = ExponentialBackoff(),
            ),
            handlers = listOf(MemberProfileOutboxHandler(remote, database.memberProfileDao())),
        )

    private fun conflictRepository(
        database: AppDatabase,
        scheduler: SyncScheduler,
    ): SyncConflictRepository = RoomSyncConflictRepository(
        database = database,
        conflictDao = database.syncConflictDao(),
        outboxDao = database.outboxCommandDao(),
        commandFactory = OutboxCommandFactory(
            clock = AppClock { 2_000 },
            commandIdGenerator = CommandIdGenerator { "profile-replacement" },
        ),
        scheduler = scheduler,
        clock = AppClock { 2_000 },
        handlers = listOf(MemberProfileSyncConflictHandler(database.memberProfileDao())),
    )

    private fun pullEngine(database: AppDatabase, remote: ProfileSyncRemote): SyncPullEngine =
        SyncPullEngine(
            database = database,
            cursorDao = database.syncCursorDao(),
            remote = remote,
            handlers = listOf(
                MemberProfileSyncPullHandler(
                    database.memberProfileDao(),
                    database.outboxCommandDao(),
                    remote,
                ),
            ),
        )

    private fun pendingCommand(): OutboxCommandEntity = OutboxCommandEntity(
        commandId = "profile-command",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-profile",
        aggregateId = "7",
        operation = "update",
        payload = Json.encodeToString(
            MemberProfileUpdateRequest("Local", null, "local@example.com", 1),
        ),
        baseVersion = 1,
        status = OutboxStatus.Pending.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun profile(nickname: String, version: Long): MemberProfileEntity = MemberProfileEntity(
        tenantId = 1,
        userId = 7,
        nickname = nickname,
        avatar = null,
        profileVersion = version,
        mobile = "13800000000",
        email = "local@example.com",
        sex = 1,
        point = 10,
        experience = 20,
        brokerageEnabled = false,
        levelId = null,
        levelName = null,
        levelValue = null,
        levelIcon = null,
    )

    private fun profileResponse(nickname: String, version: Long): MemberProfileResponse =
        MemberProfileResponse(
            id = 7,
            nickname = nickname,
            avatar = null,
            profileVersion = version,
            email = "server@example.com",
            sex = 2,
        )

    private fun profileChange(cursor: Long, nickname: String, version: Long): SyncChange = SyncChange(
        cursor = cursor,
        resource = "member-profile",
        aggregateId = "7",
        operation = SyncChangeOperation.UPSERT,
        aggregateVersion = version,
        payload = Json.encodeToJsonElement(profileResponse(nickname, version)).jsonObject,
    )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-profile-sync-client-test")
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

private class ProfileSyncRemote : SyncRemoteGateway, MemberProfileRemoteGateway {
    var outcome: SyncCommandOutcome = SyncCommandOutcome.APPLIED
    var serverVersion: Long? = 2
    var serverPayload: kotlinx.serialization.json.JsonObject? = null
    var changes: List<SyncChange> = emptyList()

    override suspend fun submit(request: SyncCommandBatchRequest): SyncCommandBatchResponse {
        val command = request.commands.single()
        return SyncCommandBatchResponse(
            results = listOf(
                SyncCommandResult(
                    commandId = command.commandId,
                    outcome = outcome,
                    replayed = false,
                    aggregateId = command.aggregateId,
                    serverVersion = serverVersion,
                    serverPayload = serverPayload,
                    errorCode = if (outcome == SyncCommandOutcome.CONFLICT) "VERSION_CONFLICT" else null,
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

    override suspend fun fetchProfile(): MemberProfileResponse = MemberProfileResponse(
        id = 7,
        nickname = "Snapshot",
        profileVersion = 3,
    )
}

private class ProfileSyncScheduler : SyncScheduler {
    var requests: Int = 0
        private set

    override fun requestSync() {
        requests += 1
    }
}

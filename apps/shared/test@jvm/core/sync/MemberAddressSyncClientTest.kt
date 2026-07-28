package im.hikaru.ruoyi.client.core.sync

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressOutboxHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressSyncConflictHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressSyncPullHandler
import im.hikaru.ruoyi.contracts.app.member.MemberAddressCreateRequest
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressUpdateRequest
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangeOperation
import im.hikaru.ruoyi.contracts.sync.SyncChangesResponse
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchResponse
import im.hikaru.ruoyi.contracts.sync.SyncCommandOutcome
import im.hikaru.ruoyi.contracts.sync.SyncCommandResult
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemberAddressSyncClientTest {
    @Test
    fun keepLocalOnDeleteConflictKeepsTombstoneAndQueuesNewBaseVersion() = withDatabase { database ->
        persistDeleteConflict(database)
        val resolver = conflictRepository(database, ConflictCountingSyncScheduler())

        val outcome = resolver.keepLocal(OutboxScope(1, 7), "command-1")

        val resolved = assertIs<SyncConflictResolutionOutcome.Resolved>(outcome)
        assertEquals("replacement-1", resolved.replacementCommandId)
        val tombstone = requireNotNull(database.memberAddressDao().getIncludingDeleted(1, 7, 42))
        assertTrue(tombstone.deleted)
        assertEquals(4, tombstone.version)
        val replacement = requireNotNull(database.outboxCommandDao().get("replacement-1"))
        assertEquals("delete", replacement.operation)
        assertEquals(4, replacement.baseVersion)
        assertEquals(OutboxStatus.Resolved.storageValue, database.outboxCommandDao().get("command-1")?.status)
    }

    @Test
    fun useServerOnDeleteConflictRestoresVisibleServerAddress() = withDatabase { database ->
        persistDeleteConflict(database)
        val resolver = conflictRepository(database, ConflictCountingSyncScheduler())

        val outcome = resolver.useServer(OutboxScope(1, 7), "command-1")

        assertIs<SyncConflictResolutionOutcome.Resolved>(outcome)
        val restored = requireNotNull(database.memberAddressDao().get(1, 7, 42))
        assertEquals("Server", restored.name)
        assertEquals(4, restored.version)
        assertEquals(false, restored.deleted)
        assertEquals(OutboxStatus.Resolved.storageValue, database.outboxCommandDao().get("command-1")?.status)
    }

    @Test
    fun deleteReceiptPhysicallyRemovesTombstoneAndCompletesCommand() = withDatabase { database ->
        database.memberAddressDao().upsert(
            addressEntity(name = "Deleted", version = 3).copy(deleted = true),
        )
        database.outboxCommandDao().insert(
            pendingCommandEntity().copy(
                operation = "delete",
                payload = "{}",
                baseVersion = 3,
            ),
        )
        val remote = FakeSyncRemoteGateway().apply {
            resultAggregateId = "42"
            serverVersion = 4
        }
        val repository = RoomOutboxRepository(
            database = database,
            dao = database.outboxCommandDao(),
            conflictDao = database.syncConflictDao(),
            clock = AppClock { 1_000 },
            backoff = ExponentialBackoff(),
        )

        val result = OutboxSyncEngine(
            repository,
            listOf(MemberAddressOutboxHandler(remote, database.memberAddressDao())),
        ).run(OutboxScope(1, 7))

        assertEquals(1, result.completed)
        assertNull(database.memberAddressDao().getIncludingDeleted(1, 7, 42))
        assertEquals(OutboxStatus.Completed.storageValue, database.outboxCommandDao().get("command-1")?.status)
    }

    @Test
    fun createReceiptReplacesTemporaryAddressAndCompletesCommandAtomically() = withDatabase { database ->
        database.memberAddressDao().upsert(
            addressEntity(name = "Local", version = 0).copy(addressId = -1),
        )
        database.outboxCommandDao().insert(
            pendingCommandEntity().copy(
                aggregateId = "-1",
                operation = "create",
                payload = Json.encodeToString(
                    MemberAddressCreateRequest(
                        name = "Local",
                        mobile = "13800000000",
                        areaId = 100,
                        detailAddress = "Local street",
                        defaultStatus = false,
                    ),
                ),
                baseVersion = null,
            ),
        )
        val remote = FakeSyncRemoteGateway().apply {
            resultAggregateId = "84"
            serverVersion = 1
        }
        val repository = RoomOutboxRepository(
            database = database,
            dao = database.outboxCommandDao(),
            conflictDao = database.syncConflictDao(),
            clock = AppClock { 1_000 },
            backoff = ExponentialBackoff(),
        )

        val result = OutboxSyncEngine(
            repository,
            listOf(MemberAddressOutboxHandler(remote, database.memberAddressDao())),
        ).run(OutboxScope(1, 7))

        assertEquals(1, result.completed)
        assertNull(database.memberAddressDao().get(1, 7, -1))
        val serverAddress = requireNotNull(database.memberAddressDao().get(1, 7, 84))
        assertEquals("Local", serverAddress.name)
        assertEquals(1, serverAddress.version)
        assertEquals(OutboxStatus.Completed.storageValue, database.outboxCommandDao().get("command-1")?.status)
    }

    @Test
    fun outboxHandlerMapsDeterministicServerOutcomes() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway()
        val handler = MemberAddressOutboxHandler(remote, database.memberAddressDao())

        remote.commandOutcome = SyncCommandOutcome.APPLIED
        assertIs<OutboxPushResult.Completed>(handler.push(command()))

        remote.commandOutcome = SyncCommandOutcome.CONFLICT
        assertIs<OutboxPushResult.Conflict>(handler.push(command()))

        remote.commandOutcome = SyncCommandOutcome.REJECTED
        assertIs<OutboxPushResult.Rejected>(handler.push(command()))
        assertEquals("command-1", remote.lastRequest?.commands?.single()?.commandId)
    }

    @Test
    fun conflictReceiptIsPersistedWithBothVersions() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway()
        persistAddressConflict(database, remote)

        val conflict = requireNotNull(database.syncConflictDao().get("command-1"))
        val serverPayload = Json.parseToJsonElement(requireNotNull(conflict.serverPayload)).jsonObject
        assertEquals(1, conflict.baseVersion)
        assertEquals(2, conflict.serverVersion)
        assertEquals("Local", Json.parseToJsonElement(conflict.localPayload).jsonObject["name"]?.toString()?.trim('"'))
        assertEquals("Server", serverPayload["name"]?.toString()?.trim('"'))
        assertEquals(OutboxStatus.Conflict.storageValue, database.outboxCommandDao().get("command-1")?.status)
    }

    @Test
    fun keepLocalReappliesTheLocalSnapshotWithANewCommandId() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway()
        persistAddressConflict(database, remote)
        database.memberAddressDao().upsert(addressEntity(name = "Server", version = 2))
        val scheduler = ConflictCountingSyncScheduler()
        val resolver = conflictRepository(database, scheduler)

        val outcome = resolver.keepLocal(OutboxScope(1, 7), "command-1")

        val resolved = assertIs<SyncConflictResolutionOutcome.Resolved>(outcome)
        assertEquals("replacement-1", resolved.replacementCommandId)
        val replacement = requireNotNull(database.outboxCommandDao().get("replacement-1"))
        assertEquals(OutboxStatus.Pending.storageValue, replacement.status)
        assertEquals(2, replacement.baseVersion)
        assertEquals("Local", database.memberAddressDao().get(1, 7, 42)?.name)
        assertEquals(2, database.memberAddressDao().get(1, 7, 42)?.version)
        assertEquals(OutboxStatus.Resolved.storageValue, database.outboxCommandDao().get("command-1")?.status)
        assertEquals(
            SyncConflictResolution.KeepLocal.storageValue,
            database.syncConflictDao().get("command-1")?.resolution,
        )
        assertEquals(1, scheduler.requests)
    }

    @Test
    fun useServerAppliesTheConflictSnapshotWithoutCreatingACommand() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway()
        persistAddressConflict(database, remote)
        database.memberAddressDao().upsert(addressEntity(name = "Local", version = 1))
        val scheduler = ConflictCountingSyncScheduler()
        val resolver = conflictRepository(database, scheduler)

        val outcome = resolver.useServer(OutboxScope(1, 7), "command-1")

        assertIs<SyncConflictResolutionOutcome.Resolved>(outcome)
        assertEquals("Server", database.memberAddressDao().get(1, 7, 42)?.name)
        assertEquals(2, database.memberAddressDao().get(1, 7, 42)?.version)
        assertEquals(OutboxStatus.Resolved.storageValue, database.outboxCommandDao().get("command-1")?.status)
        assertEquals(
            SyncConflictResolution.UseServer.storageValue,
            database.syncConflictDao().get("command-1")?.resolution,
        )
        assertNull(database.outboxCommandDao().get("replacement-1"))
        assertEquals(0, scheduler.requests)
    }

    @Test
    fun invalidServerSnapshotRollsBackConflictResolution() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway()
        persistAddressConflict(database, remote, includeServerPayload = false)
        val scheduler = ConflictCountingSyncScheduler()
        val resolver = conflictRepository(database, scheduler)

        val outcome = resolver.useServer(OutboxScope(1, 7), "command-1")

        val failed = assertIs<SyncConflictResolutionOutcome.Failed>(outcome)
        assertEquals(DataError.Validation(ValidationReason.INVALID_RESPONSE), failed.error)
        assertEquals(OutboxStatus.Conflict.storageValue, database.outboxCommandDao().get("command-1")?.status)
        assertNull(database.syncConflictDao().get("command-1")?.resolvedAt)
        assertEquals("Local", database.memberAddressDao().get(1, 7, 42)?.name)
        assertEquals(0, scheduler.requests)
    }

    @Test
    fun pullAppliesAddressAndCursorInOneDatabaseTransaction() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway().apply {
            changes = listOf(change(cursor = 5, version = 2, name = "Server"))
        }
        val engine = pullEngine(database, remote)
        val scope = OutboxScope(1L, 7L)

        val result = engine.run(scope)

        val address = database.memberAddressDao().observeAll(1L, 7L).first().single()
        assertEquals("Server", address.name)
        assertEquals(2, address.version)
        assertEquals(5, database.syncCursorDao().get(1L, 7L, "member-address"))
        assertEquals(1, result.appliedChanges)
        assertEquals(0, result.blockedResources)
    }

    @Test
    fun pullKeepsCursorBeforeAnAggregateWithAnActiveOutboxCommand() = withDatabase { database ->
        database.outboxCommandDao().insert(
            im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity(
                commandId = "pending-1",
                tenantId = 1,
                userId = 7,
                aggregateType = "member-address",
                aggregateId = "42",
                operation = "update",
                payload = "{}",
                baseVersion = 1,
                status = OutboxStatus.Pending.storageValue,
                retryCount = 0,
                nextRetryAt = 0,
                lastError = null,
                createdAt = 0,
                updatedAt = 0,
            ),
        )
        val remote = FakeSyncRemoteGateway().apply {
            changes = listOf(change(cursor = 5, version = 2, name = "Server"))
        }

        val result = pullEngine(database, remote).run(OutboxScope(1L, 7L))

        assertEquals(0, result.appliedChanges)
        assertEquals(1, result.blockedResources)
        assertNull(database.syncCursorDao().get(1L, 7L, "member-address"))
        assertTrue(database.memberAddressDao().observeAll(1L, 7L).first().isEmpty())
    }

    @Test
    fun invalidChangeRollsBackAddressAndCursor() = withDatabase { database ->
        val remote = FakeSyncRemoteGateway().apply {
            changes = listOf(
                change(cursor = 5, version = 2, name = "Valid"),
                change(cursor = 6, version = 3, name = "Invalid").copy(
                    payload = Json.encodeToJsonElement(MemberAddressResponse(id = 999, version = 3)).jsonObject,
                ),
            )
        }

        assertFailsWith<Exception> {
            pullEngine(database, remote).run(OutboxScope(1L, 7L))
        }

        assertNull(database.syncCursorDao().get(1L, 7L, "member-address"))
        assertTrue(database.memberAddressDao().observeAll(1L, 7L).first().isEmpty())
    }

    @Test
    fun expiredCursorRebuildsAddressSnapshotAndCursorAtomically() = withDatabase { database ->
        database.memberAddressDao().upsert(
            MemberAddressEntity(
                tenantId = 1,
                userId = 7,
                addressId = 99,
                name = "Stale",
                mobile = "13800000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Old street",
                defaultStatus = false,
                version = 1,
            ),
        )
        val syncRemote = FakeSyncRemoteGateway().apply {
            resetRequiredAt = 0
            resetCursor = 20
        }
        val addressRemote = FakeMemberAddressRemoteGateway(
            addresses = listOf(addressResponse(id = 42, name = "Snapshot", version = 7)),
        )

        val result = pullEngine(database, syncRemote, addressRemote).run(OutboxScope(1L, 7L))

        val saved = database.memberAddressDao().getAll(1, 7)
        assertEquals(listOf(42L), saved.map(MemberAddressEntity::addressId))
        assertEquals("Snapshot", saved.single().name)
        assertEquals(7, saved.single().version)
        assertEquals(20, database.syncCursorDao().get(1, 7, "member-address"))
        assertEquals(1, result.rebuiltResources)
        assertEquals(0, result.blockedResources)
        assertEquals(listOf(0L, 20L), syncRemote.requestedCursors)
        assertEquals(1, addressRemote.listCalls)
    }

    @Test
    fun expiredCursorDoesNotRebuildWhileResourceHasAnActiveCommand() = withDatabase { database ->
        database.memberAddressDao().upsert(
            MemberAddressEntity(
                tenantId = 1,
                userId = 7,
                addressId = 42,
                name = "Pending local edit",
                mobile = "13800000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Local street",
                defaultStatus = false,
                version = 1,
            ),
        )
        database.outboxCommandDao().insert(
            im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity(
                commandId = "pending-reset",
                tenantId = 1,
                userId = 7,
                aggregateType = "member-address",
                aggregateId = "42",
                operation = "update",
                payload = "{}",
                baseVersion = 1,
                status = OutboxStatus.Retry.storageValue,
                retryCount = 1,
                nextRetryAt = 10_000,
                lastError = "NETWORK_UNAVAILABLE",
                createdAt = 0,
                updatedAt = 0,
            ),
        )
        val syncRemote = FakeSyncRemoteGateway().apply {
            resetRequiredAt = 0
            resetCursor = 20
        }
        val addressRemote = FakeMemberAddressRemoteGateway(
            addresses = listOf(addressResponse(id = 42, name = "Server", version = 2)),
        )

        val result = pullEngine(database, syncRemote, addressRemote).run(OutboxScope(1L, 7L))

        assertEquals("Pending local edit", database.memberAddressDao().get(1, 7, 42)?.name)
        assertNull(database.syncCursorDao().get(1, 7, "member-address"))
        assertEquals(0, result.rebuiltResources)
        assertEquals(1, result.blockedResources)
        assertEquals(0, addressRemote.listCalls)
    }

    @Test
    fun failedSnapshotReplacementRollsBackBusinessRowsAndResetCursor() = withDatabase { database ->
        database.memberAddressDao().upsert(
            MemberAddressEntity(
                tenantId = 1,
                userId = 7,
                addressId = 99,
                name = "Original",
                mobile = "13800000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Original street",
                defaultStatus = false,
                version = 1,
            ),
        )
        val syncRemote = FakeSyncRemoteGateway().apply {
            resetRequiredAt = 0
            resetCursor = 20
        }
        val failingHandler = object : SyncPullHandler {
            override val resource: String = "member-address"

            override suspend fun apply(scope: OutboxScope, change: SyncChange): Boolean = true

            override suspend fun prepareReset(scope: OutboxScope): PreparedSyncReset = PreparedSyncReset {
                database.memberAddressDao().deleteAll(scope.tenantId, scope.userId)
                error("snapshot write failed")
            }
        }
        val engine = SyncPullEngine(
            database = database,
            cursorDao = database.syncCursorDao(),
            remote = syncRemote,
            handlers = listOf(failingHandler),
        )

        assertFailsWith<IllegalStateException> {
            engine.run(OutboxScope(1L, 7L))
        }

        assertEquals("Original", database.memberAddressDao().get(1, 7, 99)?.name)
        assertNull(database.syncCursorDao().get(1, 7, "member-address"))
    }

    private fun pullEngine(
        database: AppDatabase,
        remote: SyncRemoteGateway,
        addressRemote: MemberAddressRemoteGateway = FakeMemberAddressRemoteGateway(),
    ): SyncPullEngine = SyncPullEngine(
        database = database,
        cursorDao = database.syncCursorDao(),
        remote = remote,
        handlers = listOf(
            MemberAddressSyncPullHandler(
                database.memberAddressDao(),
                database.outboxCommandDao(),
                addressRemote,
            ),
        ),
    )

    private fun command(): OutboxCommand = OutboxCommand(
        commandId = "command-1",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-address",
        aggregateId = "42",
        operation = "update",
        payload = Json.encodeToString(addressUpdateRequest("Local")),
        baseVersion = 1,
        status = OutboxStatus.Running,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    private suspend fun persistAddressConflict(
        database: AppDatabase,
        remote: FakeSyncRemoteGateway,
        includeServerPayload: Boolean = true,
    ) {
        remote.commandOutcome = SyncCommandOutcome.CONFLICT
        remote.serverVersion = 2
        remote.serverPayload = if (includeServerPayload) {
            Json.encodeToJsonElement(addressResponse(42, "Server", 2)).jsonObject
        } else {
            null
        }
        database.memberAddressDao().upsert(addressEntity(name = "Local", version = 1))
        database.outboxCommandDao().insert(pendingCommandEntity())
        val repository = RoomOutboxRepository(
            database = database,
            dao = database.outboxCommandDao(),
            conflictDao = database.syncConflictDao(),
            clock = AppClock { 1_000 },
            backoff = ExponentialBackoff(),
        )

        val result = OutboxSyncEngine(
            repository,
            listOf(MemberAddressOutboxHandler(remote, database.memberAddressDao())),
        )
            .run(OutboxScope(1, 7))

        assertEquals(1, result.conflicted)
    }

    private suspend fun persistDeleteConflict(database: AppDatabase) {
        database.memberAddressDao().upsert(
            addressEntity(name = "Local", version = 3).copy(deleted = true),
        )
        database.outboxCommandDao().insert(
            pendingCommandEntity().copy(
                operation = "delete",
                payload = "{}",
                baseVersion = 3,
            ),
        )
        val remote = FakeSyncRemoteGateway().apply {
            commandOutcome = SyncCommandOutcome.CONFLICT
            serverVersion = 4
            serverPayload = Json.encodeToJsonElement(addressResponse(42, "Server", 4)).jsonObject
        }
        val repository = RoomOutboxRepository(
            database = database,
            dao = database.outboxCommandDao(),
            conflictDao = database.syncConflictDao(),
            clock = AppClock { 1_000 },
            backoff = ExponentialBackoff(),
        )

        val result = OutboxSyncEngine(
            repository,
            listOf(MemberAddressOutboxHandler(remote, database.memberAddressDao())),
        ).run(OutboxScope(1, 7))

        assertEquals(1, result.conflicted)
    }

    private fun conflictRepository(
        database: AppDatabase,
        scheduler: SyncScheduler,
    ): SyncConflictRepository = RoomSyncConflictRepository(
        database = database,
        conflictDao = database.syncConflictDao(),
        outboxDao = database.outboxCommandDao(),
        commandFactory = OutboxCommandFactory(
            clock = AppClock { 2_000 },
            commandIdGenerator = CommandIdGenerator { "replacement-1" },
        ),
        scheduler = scheduler,
        clock = AppClock { 2_000 },
        handlers = listOf(MemberAddressSyncConflictHandler(database.memberAddressDao())),
    )

    private fun pendingCommandEntity(): OutboxCommandEntity = OutboxCommandEntity(
        commandId = "command-1",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-address",
        aggregateId = "42",
        operation = "update",
        payload = Json.encodeToString(addressUpdateRequest("Local")),
        baseVersion = 1,
        status = OutboxStatus.Pending.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun addressUpdateRequest(name: String): MemberAddressUpdateRequest = MemberAddressUpdateRequest(
        id = 42,
        name = name,
        mobile = "13800000000",
        areaId = 100,
        detailAddress = "Local street",
        defaultStatus = false,
    )

    private fun addressEntity(name: String, version: Long): MemberAddressEntity = MemberAddressEntity(
        tenantId = 1,
        userId = 7,
        addressId = 42,
        name = name,
        mobile = "13800000000",
        areaId = 100,
        areaName = "Area",
        detailAddress = "$name street",
        defaultStatus = false,
        version = version,
    )

    private fun change(cursor: Long, version: Long, name: String): SyncChange = SyncChange(
        cursor = cursor,
        resource = "member-address",
        aggregateId = "42",
        operation = SyncChangeOperation.UPSERT,
        aggregateVersion = version,
        payload = Json.encodeToJsonElement(
            MemberAddressResponse(
                id = 42,
                name = name,
                mobile = "13800000000",
                areaId = 100,
                detailAddress = "Street 1",
                defaultStatus = false,
                version = version,
            ),
        ).jsonObject,
    )

    private fun addressResponse(id: Long, name: String, version: Long): MemberAddressResponse =
        MemberAddressResponse(
            id = id,
            name = name,
            mobile = "13800000000",
            areaId = 100,
            areaName = "Area",
            detailAddress = "Street 1",
            defaultStatus = false,
            version = version,
        )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-sync-client-test")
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

private class FakeSyncRemoteGateway : SyncRemoteGateway {
    var commandOutcome: SyncCommandOutcome = SyncCommandOutcome.APPLIED
    var resultAggregateId: String? = null
    var serverVersion: Long? = 2
    var serverPayload: kotlinx.serialization.json.JsonObject? = null
    var lastRequest: SyncCommandBatchRequest? = null
    var changes: List<SyncChange> = emptyList()
    var resetRequiredAt: Long? = null
    var resetCursor: Long = 0
    val requestedCursors = mutableListOf<Long>()

    override suspend fun submit(request: SyncCommandBatchRequest): SyncCommandBatchResponse {
        lastRequest = request
        val command = request.commands.single()
        return SyncCommandBatchResponse(
            listOf(
                SyncCommandResult(
                    commandId = command.commandId,
                    outcome = commandOutcome,
                    replayed = false,
                    aggregateId = resultAggregateId ?: command.aggregateId,
                    serverVersion = serverVersion,
                    serverPayload = serverPayload,
                    errorCode = when (commandOutcome) {
                        SyncCommandOutcome.APPLIED -> null
                        SyncCommandOutcome.CONFLICT -> "VERSION_CONFLICT"
                        SyncCommandOutcome.REJECTED -> "INVALID_PAYLOAD"
                    },
                ),
            ),
        )
    }

    override suspend fun changes(resource: String, cursor: Long, limit: Int): SyncChangesResponse {
        requestedCursors += cursor
        if (resetRequiredAt == cursor) {
            return SyncChangesResponse(
                items = emptyList(),
                nextCursor = resetCursor,
                hasMore = false,
                resetRequired = true,
                resetCursor = resetCursor,
            )
        }
        val page = changes.filter { it.cursor > cursor }.take(limit)
        return SyncChangesResponse(
            items = page,
            nextCursor = page.lastOrNull()?.cursor ?: cursor,
            hasMore = changes.count { it.cursor > cursor } > page.size,
        )
    }
}

private class ConflictCountingSyncScheduler : SyncScheduler {
    var requests: Int = 0
        private set

    override fun requestSync() {
        requests += 1
    }
}

private class FakeMemberAddressRemoteGateway(
    private val addresses: List<MemberAddressResponse> = emptyList(),
) : MemberAddressRemoteGateway {
    var listCalls: Int = 0
        private set

    override suspend fun list(): List<MemberAddressResponse> {
        listCalls += 1
        return addresses
    }

    override suspend fun get(id: Long): MemberAddressResponse = error("Not used")

    override suspend fun getDefault(): MemberAddressResponse = error("Not used")

    override suspend fun create(request: MemberAddressCreateRequest): Long = error("Not used")

    override suspend fun update(request: MemberAddressUpdateRequest): Boolean = error("Not used")

    override suspend fun delete(id: Long): Boolean = error("Not used")
}

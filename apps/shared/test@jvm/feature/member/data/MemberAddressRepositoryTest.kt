package im.hikaru.ruoyi.client.feature.member.data

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokens
import im.hikaru.ruoyi.client.core.session.AppUser
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.CommandIdGenerator
import im.hikaru.ruoyi.client.core.sync.LocalWriteTransaction
import im.hikaru.ruoyi.client.core.sync.OutboxCommandFactory
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.OutboxStatus
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.SyncConflictResolutionOutcome
import im.hikaru.ruoyi.client.core.sync.SyncScheduler
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteGateway
import im.hikaru.ruoyi.client.feature.member.domain.AddressRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.AddressWriteOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.NewMemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedOperation
import im.hikaru.ruoyi.contracts.app.member.MemberAddressCreateRequest
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressUpdateRequest
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemberAddressRepositoryTest {
    @Test
    fun rejectedCreateCanBeEditedOrDiscardedFromItsPersistedPayload() = withDatabase { database ->
        database.memberAddressDao().upsert(address(-1, "Rejected create", version = 0))
        database.outboxCommandDao().insert(
            rejectedCommand("rejected-create", "-1", "Rejected create", 0).copy(
                operation = "create",
                payload = Json.encodeToString(
                    MemberAddressCreateRequest(
                        name = "Rejected create",
                        mobile = "13800000000",
                        areaId = 100,
                        detailAddress = "Rejected street",
                        defaultStatus = false,
                    ),
                ),
                baseVersion = null,
            ),
        )
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))

        val rejected = repository.observeRejectedUpdates().first().single()

        assertEquals(MemberAddressRejectedOperation.Create, rejected.operation)
        assertEquals("Rejected create", rejected.localAddress?.name)
        val outcome = repository.discardRejectedUpdate("rejected-create")
        assertEquals(AddressRejectedResolutionOutcome.Resolved, outcome)
        assertNull(database.memberAddressDao().getIncludingDeleted(1, 7, -1))
        assertEquals(
            OutboxStatus.Resolved.storageValue,
            database.outboxCommandDao().get("rejected-create")?.status,
        )
    }

    @Test
    fun queueDeleteHidesAddressAndWritesVersionedDeleteCommand() = withDatabase { database ->
        database.memberAddressDao().upsert(address(42, "Delete me", defaultStatus = true, version = 3))
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))

        val outcome = repository.queueDelete(42)

        assertEquals(AddressWriteOutcome.Queued, outcome)
        assertTrue(repository.observeAddresses().first().isEmpty())
        val tombstone = requireNotNull(database.memberAddressDao().getIncludingDeleted(1, 7, 42))
        assertTrue(tombstone.deleted)
        assertFalse(tombstone.defaultStatus)
        val command = requireNotNull(database.outboxCommandDao().get("generated-command"))
        assertEquals("delete", command.operation)
        assertEquals(3, command.baseVersion)
        assertEquals("{}", command.payload)
    }

    @Test
    fun queueDeleteSupersedesAPendingUpdateWithoutChangingCommandIdentity() = withDatabase { database ->
        database.memberAddressDao().upsert(address(42, "Original", version = 3))
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))
        repository.queueUpdate(
            MemberAddress(
                id = 42,
                name = "Edited",
                mobile = "13900000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Edited street",
                defaultStatus = false,
                version = 3,
            ),
        )

        val outcome = repository.queueDelete(42)

        assertEquals(AddressWriteOutcome.Queued, outcome)
        val commands = database.outboxCommandDao().findReady(1, 7, 10_000, 10)
        assertEquals(1, commands.size)
        assertEquals("generated-command", commands.single().commandId)
        assertEquals("delete", commands.single().operation)
        assertEquals(3, commands.single().baseVersion)
        assertTrue(requireNotNull(database.memberAddressDao().getIncludingDeleted(1, 7, 42)).deleted)
    }

    @Test
    fun deletingAnUnclaimedTemporaryAddressCancelsItsCreateCommand() = withDatabase { database ->
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))
        repository.queueCreate(
            NewMemberAddress(
                name = "Temporary",
                mobile = "13800000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Temporary street",
                defaultStatus = false,
            ),
        )

        val outcome = repository.queueDelete(-1)

        assertEquals(AddressWriteOutcome.Queued, outcome)
        assertNull(database.memberAddressDao().getIncludingDeleted(1, 7, -1))
        assertEquals(
            OutboxStatus.Resolved.storageValue,
            database.outboxCommandDao().get("generated-command")?.status,
        )
        assertTrue(database.outboxCommandDao().findReady(1, 7, 10_000, 10).isEmpty())
    }

    @Test
    fun queueCreateWritesATemporaryAddressAndCreateCommandAtomically() = withDatabase { database ->
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))

        val outcome = repository.queueCreate(
            NewMemberAddress(
                name = "New address",
                mobile = "13900000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "New street",
                defaultStatus = true,
            ),
        )

        assertEquals(AddressWriteOutcome.Queued, outcome)
        val temporary = requireNotNull(database.memberAddressDao().get(1, 7, -1))
        assertEquals("New address", temporary.name)
        assertEquals(0, temporary.version)
        val command = requireNotNull(database.outboxCommandDao().get("generated-command"))
        assertEquals("-1", command.aggregateId)
        assertEquals("create", command.operation)
        assertNull(command.baseVersion)
        assertEquals(
            "New address",
            Json.decodeFromString<MemberAddressCreateRequest>(command.payload).name,
        )
    }

    @Test
    fun editingATemporaryAddressCoalescesIntoItsCreatePayload() = withDatabase { database ->
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))
        repository.queueCreate(
            NewMemberAddress(
                name = "First",
                mobile = "13800000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "First street",
                defaultStatus = false,
            ),
        )

        val outcome = repository.queueUpdate(
            MemberAddress(
                id = -1,
                name = "Latest",
                mobile = "13900000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Latest street",
                defaultStatus = true,
                version = 0,
            ),
        )

        assertEquals(AddressWriteOutcome.Queued, outcome)
        val command = requireNotNull(database.outboxCommandDao().get("generated-command"))
        assertEquals("create", command.operation)
        assertNull(command.baseVersion)
        assertEquals("Latest", Json.decodeFromString<MemberAddressCreateRequest>(command.payload).name)
        assertEquals("Latest", database.memberAddressDao().get(1, 7, -1)?.name)
    }

    @Test
    fun queueUpdateWritesTheOptimisticAddressAndOutboxCommand() = withDatabase { database ->
        database.memberAddressDao().upsert(address(42, "Original", version = 3))
        val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))

        val outcome = repository.queueUpdate(
            MemberAddress(
                id = 42,
                name = "Updated",
                mobile = "13900000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Updated street",
                defaultStatus = true,
                version = 3,
            ),
        )

        assertEquals(AddressWriteOutcome.Queued, outcome)
        assertEquals("Updated", database.memberAddressDao().get(1, 7, 42)?.name)
        val command = requireNotNull(database.outboxCommandDao().get("generated-command"))
        assertEquals(3, command.baseVersion)
        assertEquals("Updated", Json.decodeFromString<MemberAddressUpdateRequest>(command.payload).name)
    }

    @Test
    fun conflictsAreMappedIntoTheMemberDomainForTheCurrentScope() = withDatabase { database ->
        val conflicts = FakeSyncConflictRepository(
            listOf(
                SyncConflict(
                    commandId = "conflict-1",
                    tenantId = 1,
                    userId = 7,
                    aggregateType = "member-address",
                    aggregateId = "42",
                    operation = "update",
                    localPayload = Json.encodeToString(
                        MemberAddressUpdateRequest(
                            id = 42,
                            name = "Local",
                            mobile = "13800000000",
                            areaId = 100,
                            detailAddress = "Local street",
                            defaultStatus = false,
                        ),
                    ),
                    baseVersion = 1,
                    serverVersion = 2,
                    serverPayload = Json.encodeToString(response(42, "Server", version = 2)),
                    reason = "VERSION_CONFLICT",
                    createdAt = 10,
                ),
            ),
        )

        val conflict = repository(
            database,
            FakeMemberAddressRemoteGateway(emptyList()),
            conflicts,
        ).observeConflicts().first().single()

        assertEquals("conflict-1", conflict.commandId)
        assertEquals("Local", conflict.localAddress?.name)
        assertEquals(1, conflict.localAddress?.version)
        assertEquals("Server", conflict.serverAddress?.name)
        assertEquals(2, conflict.serverAddress?.version)
    }

    @Test
    fun conflictResolutionUsesTheAuthenticatedTenantAndUserScope() = withDatabase { database ->
        val conflicts = FakeSyncConflictRepository().apply {
            keepLocalOutcome = SyncConflictResolutionOutcome.Resolved("replacement-1")
        }
        val repository = repository(
            database,
            FakeMemberAddressRemoteGateway(emptyList()),
            conflicts,
        )

        val outcome = repository.resolveConflict(
            "conflict-1",
            MemberAddressConflictResolution.KeepLocal,
        )

        assertEquals(AddressConflictResolutionOutcome.Resolved, outcome)
        assertEquals(OutboxScope(1, 7), conflicts.lastScope)
        assertEquals("conflict-1", conflicts.lastCommandId)
    }

    @Test
    fun rejectedAddressUpdateIsMappedFromThePersistedCommand() = withDatabase { database ->
        database.outboxCommandDao().insert(rejectedCommand("rejected-42", "42", "Rejected"))

        val rejected = repository(
            database,
            FakeMemberAddressRemoteGateway(emptyList()),
        ).observeRejectedUpdates().first().single()

        assertEquals("rejected-42", rejected.commandId)
        assertEquals(42, rejected.addressId)
        assertEquals("Rejected", rejected.localAddress?.name)
        assertEquals("COMMAND_REJECTED", rejected.reasonCode)
    }

    @Test
    fun editingARejectedUpdateCreatesANewCommandAndResolvesTheOldOneAtomically() =
        withDatabase { database ->
            database.memberAddressDao().upsert(address(42, "Rejected", version = 3))
            database.outboxCommandDao().insert(rejectedCommand("rejected-42", "42", "Rejected", 3))
            val repository = repository(database, FakeMemberAddressRemoteGateway(emptyList()))

            val outcome = repository.queueUpdate(
                MemberAddress(
                    id = 42,
                    name = "Corrected",
                    mobile = "13900000000",
                    areaId = 100,
                    areaName = "Area",
                    detailAddress = "Corrected street",
                    defaultStatus = false,
                    version = 3,
                ),
            )

            assertEquals(AddressWriteOutcome.Queued, outcome)
            assertEquals(OutboxStatus.Resolved.storageValue, database.outboxCommandDao().get("rejected-42")?.status)
            val replacement = requireNotNull(database.outboxCommandDao().get("generated-command"))
            assertEquals(OutboxStatus.Pending.storageValue, replacement.status)
            assertEquals(3, replacement.baseVersion)
            assertEquals(
                "Corrected",
                Json.decodeFromString<MemberAddressUpdateRequest>(replacement.payload).name,
            )
        }

    @Test
    fun discardingARejectedUpdateRestoresServerSnapshotAndResolvesTheCommand() =
        withDatabase { database ->
            database.memberAddressDao().upsert(address(42, "Rejected", defaultStatus = true, version = 3))
            database.outboxCommandDao().insert(rejectedCommand("rejected-42", "42", "Rejected", 3))
            val remote = FakeMemberAddressRemoteGateway(
                listOf(
                    response(42, "Server", defaultStatus = false, version = 4),
                    response(43, "Server default", defaultStatus = true, version = 2),
                ),
            )

            val outcome = repository(database, remote).discardRejectedUpdate("rejected-42")

            assertEquals(AddressRejectedResolutionOutcome.Resolved, outcome)
            val saved = database.memberAddressDao().getAll(1, 7).associateBy(MemberAddressEntity::addressId)
            assertEquals("Server", saved.getValue(42).name)
            assertEquals(4, saved.getValue(42).version)
            assertFalse(saved.getValue(42).defaultStatus)
            assertTrue(saved.getValue(43).defaultStatus)
            assertEquals(OutboxStatus.Resolved.storageValue, database.outboxCommandDao().get("rejected-42")?.status)
        }

    @Test
    fun refreshPreservesPendingLocalEditAndItsDefaultSelection() = withDatabase { database ->
        database.memberAddressDao().upsertAll(
            listOf(
                address(id = 42, name = "Local edit", defaultStatus = true, version = 1),
                address(id = 99, name = "Stale", defaultStatus = false, version = 1),
            ),
        )
        database.outboxCommandDao().insert(activeCommand(aggregateId = "42"))
        val remote = FakeMemberAddressRemoteGateway(
            listOf(
                response(id = 42, name = "Server value", defaultStatus = false, version = 2),
                response(id = 43, name = "Server default", defaultStatus = true, version = 3),
            ),
        )

        val outcome = repository(database, remote).refreshIfStale(force = true)

        assertEquals(AddressRefreshOutcome.Updated, outcome)
        val saved = database.memberAddressDao().getAll(1, 7).associateBy(MemberAddressEntity::addressId)
        assertEquals("Local edit", saved.getValue(42).name)
        assertEquals(1, saved.getValue(42).version)
        assertTrue(saved.getValue(42).defaultStatus)
        assertEquals("Server default", saved.getValue(43).name)
        assertFalse(saved.getValue(43).defaultStatus)
        assertNull(saved[99])
    }

    @Test
    fun refreshDoesNotResurrectAnAddressWithAPendingDelete() = withDatabase { database ->
        database.memberAddressDao().upsert(address(42, "Local", version = 3))
        val remote = FakeMemberAddressRemoteGateway(
            listOf(response(42, "Server", version = 3)),
        )
        val repository = repository(database, remote)
        repository.queueDelete(42)

        val outcome = repository.refreshIfStale(force = true)

        assertEquals(AddressRefreshOutcome.Updated, outcome)
        assertTrue(repository.observeAddresses().first().isEmpty())
        assertTrue(requireNotNull(database.memberAddressDao().getIncludingDeleted(1, 7, 42)).deleted)
    }

    @Test
    fun refreshKeepsPendingAggregateWhenItIsMissingFromServerSnapshot() = withDatabase { database ->
        database.memberAddressDao().upsert(address(id = 42, name = "Local edit", version = 4))
        database.outboxCommandDao().insert(activeCommand(aggregateId = "42", baseVersion = 4))
        val remote = FakeMemberAddressRemoteGateway(
            listOf(response(id = 43, name = "Remote only", version = 1)),
        )

        val outcome = repository(database, remote).refreshIfStale(force = true)

        assertEquals(AddressRefreshOutcome.Updated, outcome)
        val saved = database.memberAddressDao().getAll(1, 7).associateBy(MemberAddressEntity::addressId)
        assertEquals("Local edit", saved.getValue(42).name)
        assertEquals(4, saved.getValue(42).version)
        assertEquals("Remote only", saved.getValue(43).name)
    }

    @Test
    fun refreshReplacesRowsWithoutActiveOutboxCommands() = withDatabase { database ->
        database.memberAddressDao().upsertAll(
            listOf(
                address(id = 42, name = "Old", version = 1),
                address(id = 99, name = "Removed", version = 1),
            ),
        )
        val remote = FakeMemberAddressRemoteGateway(
            listOf(response(id = 42, name = "Current", version = 2)),
        )

        val outcome = repository(database, remote).refreshIfStale(force = true)

        assertEquals(AddressRefreshOutcome.Updated, outcome)
        val saved = database.memberAddressDao().getAll(1, 7)
        assertEquals(1, saved.size)
        assertEquals("Current", saved.single().name)
        assertEquals(2, saved.single().version)
    }

    private fun repository(
        database: AppDatabase,
        remote: MemberAddressRemoteGateway,
        conflictRepository: SyncConflictRepository = FakeSyncConflictRepository(),
    ): MemberAddressRepositoryImpl {
        val sessionManager = AppSessionManager(TestSessionStore()).also { manager ->
            manager.setSession(
                AppSession(
                    tokens = AppTokens(accessToken = "access"),
                    user = AppUser(id = 7),
                ),
            )
        }
        val localWriteTransaction = LocalWriteTransaction(
            database = database,
            outboxDao = database.outboxCommandDao(),
            commandFactory = OutboxCommandFactory(
                clock = AppClock { 10_000 },
                commandIdGenerator = CommandIdGenerator { "generated-command" },
            ),
            syncScheduler = SyncScheduler {},
        )
        return MemberAddressRepositoryImpl(
            dao = database.memberAddressDao(),
            remote = remote,
            tenantState = AppTenantState(initialTenantId = 1),
            sessionManager = sessionManager,
            localWriteTransaction = localWriteTransaction,
            database = database,
            outboxDao = database.outboxCommandDao(),
            conflictRepository = conflictRepository,
            clock = AppClock { 10_000 },
        )
    }

    private fun address(
        id: Long,
        name: String,
        defaultStatus: Boolean = false,
        version: Long,
    ): MemberAddressEntity = MemberAddressEntity(
        tenantId = 1,
        userId = 7,
        addressId = id,
        name = name,
        mobile = "13800000000",
        areaId = 100,
        areaName = "Area",
        detailAddress = "Street 1",
        defaultStatus = defaultStatus,
        version = version,
    )

    private fun response(
        id: Long,
        name: String,
        defaultStatus: Boolean = false,
        version: Long,
    ): MemberAddressResponse = MemberAddressResponse(
        id = id,
        name = name,
        mobile = "13800000000",
        areaId = 100,
        areaName = "Area",
        detailAddress = "Street 1",
        defaultStatus = defaultStatus,
        version = version,
    )

    private fun activeCommand(
        aggregateId: String,
        baseVersion: Long = 1,
    ): OutboxCommandEntity = OutboxCommandEntity(
        commandId = "pending-$aggregateId",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-address",
        aggregateId = aggregateId,
        operation = "update",
        payload = "{}",
        baseVersion = baseVersion,
        status = OutboxStatus.Pending.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun rejectedCommand(
        commandId: String,
        aggregateId: String,
        name: String,
        baseVersion: Long = 1,
    ): OutboxCommandEntity = OutboxCommandEntity(
        commandId = commandId,
        tenantId = 1,
        userId = 7,
        aggregateType = "member-address",
        aggregateId = aggregateId,
        operation = "update",
        payload = Json.encodeToString(
            MemberAddressUpdateRequest(
                id = aggregateId.toLong(),
                name = name,
                mobile = "13800000000",
                areaId = 100,
                detailAddress = "Rejected street",
                defaultStatus = true,
            ),
        ),
        baseVersion = baseVersion,
        status = OutboxStatus.Rejected.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = "COMMAND_REJECTED",
        createdAt = 1,
        updatedAt = 2,
    )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-address-refresh-test")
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

private class FakeSyncConflictRepository(
    initialConflicts: List<SyncConflict> = emptyList(),
) : SyncConflictRepository {
    private val conflicts = MutableStateFlow(initialConflicts)
    var keepLocalOutcome: SyncConflictResolutionOutcome = SyncConflictResolutionOutcome.NotFound
    var useServerOutcome: SyncConflictResolutionOutcome = SyncConflictResolutionOutcome.NotFound
    var lastScope: OutboxScope? = null
        private set
    var lastCommandId: String? = null
        private set

    override fun observeUnresolved(scope: OutboxScope): Flow<List<SyncConflict>> = conflicts

    override suspend fun keepLocal(
        scope: OutboxScope,
        commandId: String,
    ): SyncConflictResolutionOutcome {
        lastScope = scope
        lastCommandId = commandId
        return keepLocalOutcome
    }

    override suspend fun useServer(
        scope: OutboxScope,
        commandId: String,
    ): SyncConflictResolutionOutcome {
        lastScope = scope
        lastCommandId = commandId
        return useServerOutcome
    }
}

private class FakeMemberAddressRemoteGateway(
    private val addresses: List<MemberAddressResponse>,
) : MemberAddressRemoteGateway {
    override suspend fun list(): List<MemberAddressResponse> = addresses

    override suspend fun get(id: Long): MemberAddressResponse = error("Not used")

    override suspend fun getDefault(): MemberAddressResponse = error("Not used")

    override suspend fun create(request: MemberAddressCreateRequest): Long = error("Not used")

    override suspend fun update(request: MemberAddressUpdateRequest): Boolean = error("Not used")

    override suspend fun delete(id: Long): Boolean = error("Not used")
}

private class TestSessionStore : AppSessionStore {
    private var value: AppSession? = null

    override fun read(): AppSession? = value

    override fun write(session: AppSession) {
        value = session
    }

    override fun clear() {
        value = null
    }
}

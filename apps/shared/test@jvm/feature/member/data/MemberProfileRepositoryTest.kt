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
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteGateway
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileUpdate
import im.hikaru.ruoyi.client.feature.member.domain.ProfileConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileWriteOutcome
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberProfileUpdateRequest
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

class MemberProfileRepositoryTest {
    @Test
    fun queueUpdateWritesOptimisticProfileAndVersionedCommandAtomically() = withDatabase { database ->
        database.memberProfileDao().upsert(profileEntity("Original", version = 3))
        val repository = repository(database, ProfileRemote(profileResponse("Server", 4)))

        val outcome = repository.queueUpdate(
            MemberProfileUpdate(
                nickname = "Local",
                avatar = null,
                email = "local@example.com",
                sex = 2,
            ),
        )

        assertEquals(ProfileWriteOutcome.Queued, outcome)
        val saved = requireNotNull(database.memberProfileDao().get(1, 7))
        assertEquals("Local", saved.nickname)
        assertEquals(3, saved.profileVersion)
        val command = requireNotNull(database.outboxCommandDao().get("profile-command"))
        assertEquals("member-profile", command.aggregateType)
        assertEquals("7", command.aggregateId)
        assertEquals("update", command.operation)
        assertEquals(3, command.baseVersion)
        assertEquals(
            "Local",
            Json.decodeFromString<MemberProfileUpdateRequest>(command.payload).nickname,
        )
    }

    @Test
    fun repeatedPendingEditCoalescesIntoTheOriginalCommand() = withDatabase { database ->
        database.memberProfileDao().upsert(profileEntity("Original", version = 3))
        val repository = repository(database, ProfileRemote(profileResponse("Server", 4)))

        repository.queueUpdate(MemberProfileUpdate("First", null, null, 1))
        val outcome = repository.queueUpdate(MemberProfileUpdate("Latest", null, null, 2))

        assertEquals(ProfileWriteOutcome.Queued, outcome)
        val ready = database.outboxCommandDao().findReady(1, 7, 10_000, 10)
        assertEquals(1, ready.size)
        assertEquals("profile-command", ready.single().commandId)
        assertEquals(3, ready.single().baseVersion)
        assertEquals(
            "Latest",
            Json.decodeFromString<MemberProfileUpdateRequest>(ready.single().payload).nickname,
        )
    }

    @Test
    fun refreshProtectsPendingEditableFieldsButUpdatesTheRestOfTheProjection() = withDatabase { database ->
        database.memberProfileDao().upsert(profileEntity("Local", version = 3))
        database.outboxCommandDao().insert(activeCommand())
        val remote = ProfileRemote(
            profileResponse("Server", 4).copy(
                mobile = "13900000000",
                point = 99,
                experience = 88,
            ),
        )

        val outcome = repository(database, remote).refreshIfStale(force = true)

        assertEquals(ProfileRefreshOutcome.Updated, outcome)
        val saved = requireNotNull(database.memberProfileDao().get(1, 7))
        assertEquals("Local", saved.nickname)
        assertEquals("local@example.com", saved.email)
        assertEquals(3, saved.profileVersion)
        assertEquals("13900000000", saved.mobile)
        assertEquals(99, saved.point)
        assertEquals(88, saved.experience)
    }

    @Test
    fun rejectedUpdateCanBeDiscardedByRestoringTheServerSnapshot() = withDatabase { database ->
        database.memberProfileDao().upsert(profileEntity("Rejected", version = 3))
        database.outboxCommandDao().insert(rejectedCommand())
        val repository = repository(database, ProfileRemote(profileResponse("Server", 4)))

        val rejected = repository.observeRejectedUpdates().first().single()
        val outcome = repository.discardRejectedUpdate("rejected-profile")

        assertEquals("Rejected", rejected.localProfile?.nickname)
        assertEquals(ProfileRejectedResolutionOutcome.Resolved, outcome)
        assertEquals("Server", database.memberProfileDao().get(1, 7)?.nickname)
        assertEquals(4, database.memberProfileDao().get(1, 7)?.profileVersion)
        assertEquals(
            OutboxStatus.Resolved.storageValue,
            database.outboxCommandDao().get("rejected-profile")?.status,
        )
    }

    @Test
    fun conflictSnapshotsAndResolutionUseTheCurrentAuthenticatedScope() = withDatabase { database ->
        val conflicts = ProfileConflictRepository(
            listOf(
                SyncConflict(
                    commandId = "conflict-profile",
                    tenantId = 1,
                    userId = 7,
                    aggregateType = "member-profile",
                    aggregateId = "7",
                    operation = "update",
                    localPayload = Json.encodeToString(
                        MemberProfileUpdateRequest("Local", null, "local@example.com", 1),
                    ),
                    baseVersion = 3,
                    serverVersion = 4,
                    serverPayload = Json.encodeToString(profileResponse("Server", 4)),
                    reason = "VERSION_CONFLICT",
                    createdAt = 10,
                ),
            ),
        ).apply {
            keepLocalOutcome = SyncConflictResolutionOutcome.Resolved("replacement-profile")
        }
        val repository = repository(
            database,
            ProfileRemote(profileResponse("Server", 4)),
            conflicts,
        )

        val conflict = repository.observeConflicts().first().single()
        val outcome = repository.resolveConflict(
            "conflict-profile",
            MemberProfileConflictResolution.KeepLocal,
        )

        assertEquals("Local", conflict.localProfile?.nickname)
        assertEquals("Server", conflict.serverProfile?.nickname)
        assertEquals(4, conflict.serverVersion)
        assertEquals(ProfileConflictResolutionOutcome.Resolved, outcome)
        assertEquals(OutboxScope(1, 7), conflicts.lastScope)
        assertEquals("conflict-profile", conflicts.lastCommandId)
    }

    private fun repository(
        database: AppDatabase,
        remote: MemberProfileRemoteGateway,
        conflicts: SyncConflictRepository = ProfileConflictRepository(),
    ): MemberProfileRepositoryImpl {
        val sessionManager = AppSessionManager(ProfileSessionStore()).also { manager ->
            manager.setSession(
                AppSession(
                    tokens = AppTokens(accessToken = "access"),
                    user = AppUser(id = 7, nickname = "Original", mobile = "13800000000"),
                ),
            )
        }
        return MemberProfileRepositoryImpl(
            dao = database.memberProfileDao(),
            remote = remote,
            tenantState = AppTenantState(initialTenantId = 1),
            sessionManager = sessionManager,
            localWriteTransaction = LocalWriteTransaction(
                database = database,
                outboxDao = database.outboxCommandDao(),
                commandFactory = OutboxCommandFactory(
                    clock = AppClock { 10_000 },
                    commandIdGenerator = CommandIdGenerator { "profile-command" },
                ),
                syncScheduler = SyncScheduler {},
            ),
            database = database,
            outboxDao = database.outboxCommandDao(),
            conflictRepository = conflicts,
            clock = AppClock { 10_000 },
        )
    }

    private fun profileEntity(nickname: String, version: Long): MemberProfileEntity =
        MemberProfileEntity(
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
            mobile = "13800000000",
            email = "server@example.com",
            sex = 2,
            point = 10,
            experience = 20,
            brokerageEnabled = false,
        )

    private fun activeCommand(): OutboxCommandEntity = OutboxCommandEntity(
        commandId = "pending-profile",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-profile",
        aggregateId = "7",
        operation = "update",
        payload = Json.encodeToString(MemberProfileUpdateRequest("Local", null, "local@example.com", 1)),
        baseVersion = 3,
        status = OutboxStatus.Pending.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun rejectedCommand(): OutboxCommandEntity = activeCommand().copy(
        commandId = "rejected-profile",
        payload = Json.encodeToString(
            MemberProfileUpdateRequest("Rejected", null, "local@example.com", 1),
        ),
        status = OutboxStatus.Rejected.storageValue,
        lastError = "EMAIL_ALREADY_USED",
    )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-profile-repository-test")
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

private class ProfileRemote(
    private val profile: MemberProfileResponse,
) : MemberProfileRemoteGateway {
    override suspend fun fetchProfile(): MemberProfileResponse = profile
}

private class ProfileConflictRepository(
    initial: List<SyncConflict> = emptyList(),
) : SyncConflictRepository {
    private val conflicts = MutableStateFlow(initial)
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

private class ProfileSessionStore : AppSessionStore {
    private var value: AppSession? = null

    override fun read(): AppSession? = value

    override fun write(session: AppSession) {
        value = session
    }

    override fun clear() {
        value = null
    }
}

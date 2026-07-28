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
import im.hikaru.ruoyi.client.core.sync.OutboxStatus
import im.hikaru.ruoyi.client.core.sync.SyncScheduler
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSignInRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInCommandPayload
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInDismissOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInWriteOutcome
import im.hikaru.ruoyi.contracts.app.member.MemberSignInConfigResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSignInRecordPage
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSummaryResponse
import im.hikaru.ruoyi.contracts.common.PageResponse
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class MemberSignInRepositoryTest {
    @Test
    fun queueSignInPersistsTheBusinessDateBeforeRequestingSync() = withDatabase { database ->
        val scheduler = SignInScheduler()
        val repository = repository(database, scheduler)

        val outcome = repository.queueSignIn()

        assertEquals(MemberSignInWriteOutcome.Queued, outcome)
        val command = requireNotNull(database.outboxCommandDao().get("sign-in-command"))
        assertEquals("member-sign-in", command.aggregateType)
        assertEquals("7", command.aggregateId)
        assertEquals("create", command.operation)
        assertEquals(null, command.baseVersion)
        assertEquals(
            "2026-07-27",
            Json.decodeFromString<MemberSignInCommandPayload>(command.payload).requestedDate,
        )
        assertEquals(1, scheduler.requests)
    }

    @Test
    fun repeatedTapKeepsOneActiveCommand() = withDatabase { database ->
        val repository = repository(database)

        val first = repository.queueSignIn()
        val second = repository.queueSignIn()

        assertEquals(MemberSignInWriteOutcome.Queued, first)
        assertEquals(MemberSignInWriteOutcome.AlreadyPending, second)
        assertEquals(1, database.outboxCommandDao().findReady(1, 7, Long.MAX_VALUE, 10).size)
    }

    @Test
    fun localConfirmedSummaryPreventsAnotherCommand() = withDatabase { database ->
        database.memberSignInSummaryDao().upsert(
            MemberSignInSummaryEntity(1, 7, totalDay = 4, continuousDay = 2, todaySignIn = true),
        )
        val repository = repository(database)

        val outcome = repository.queueSignIn()

        assertEquals(MemberSignInWriteOutcome.AlreadySigned, outcome)
        assertEquals(0, database.outboxCommandDao().findReady(1, 7, Long.MAX_VALUE, 10).size)
    }

    @Test
    fun rejectedCrossDayCommandCanBeObservedAndDismissed() = withDatabase { database ->
        database.outboxCommandDao().insert(rejectedCommand())
        val repository = repository(database)

        val state = repository.observeCommandState().first { it.rejected != null }
        val outcome = repository.dismissRejected("rejected-sign-in")

        assertEquals(false, state.pending)
        assertEquals("2026-07-26", state.rejected?.requestedDate)
        assertEquals("SIGN_IN_DATE_NOT_CURRENT", state.rejected?.reason)
        assertEquals(MemberSignInDismissOutcome.Resolved, outcome)
        assertEquals(
            OutboxStatus.Resolved.storageValue,
            database.outboxCommandDao().get("rejected-sign-in")?.status,
        )
    }

    private fun repository(
        database: AppDatabase,
        scheduler: SignInScheduler = SignInScheduler(),
    ): MemberSignInRepositoryImpl {
        val sessionManager = AppSessionManager(SignInSessionStore()).also { manager ->
            manager.setSession(
                AppSession(
                    tokens = AppTokens(accessToken = "access"),
                    user = AppUser(id = 7, nickname = "Alice"),
                ),
            )
        }
        val clock = AppClock {
            ZonedDateTime.of(2026, 7, 27, 8, 0, 0, 0, ZoneId.of("Asia/Shanghai"))
                .toInstant()
                .toEpochMilli()
        }
        return MemberSignInRepositoryImpl(
            configDao = database.memberSignInConfigDao(),
            recordDao = database.memberSignInRecordDao(),
            summaryDao = database.memberSignInSummaryDao(),
            remote = SignInRemote(),
            tenantState = AppTenantState(initialTenantId = 1),
            sessionManager = sessionManager,
            localWriteTransaction = LocalWriteTransaction(
                database = database,
                outboxDao = database.outboxCommandDao(),
                commandFactory = OutboxCommandFactory(
                    clock = clock,
                    commandIdGenerator = CommandIdGenerator { "sign-in-command" },
                ),
                syncScheduler = scheduler,
            ),
            outboxDao = database.outboxCommandDao(),
            clock = clock,
        )
    }

    private fun rejectedCommand(): OutboxCommandEntity = OutboxCommandEntity(
        commandId = "rejected-sign-in",
        tenantId = 1,
        userId = 7,
        aggregateType = "member-sign-in",
        aggregateId = "7",
        operation = "create",
        payload = Json.encodeToString(MemberSignInCommandPayload("2026-07-26")),
        baseVersion = null,
        status = OutboxStatus.Rejected.storageValue,
        retryCount = 0,
        nextRetryAt = 0,
        lastError = "SIGN_IN_DATE_NOT_CURRENT",
        createdAt = 0,
        updatedAt = 0,
    )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-sign-in-repository-test")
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

private class SignInRemote : MemberSignInRemoteGateway {
    override suspend fun signInConfigs(): List<MemberSignInConfigResponse> = emptyList()

    override suspend fun signInSummary(): MemberSignInSummaryResponse = MemberSignInSummaryResponse()

    override suspend fun signInRecordPage(pageNo: Int, pageSize: Int): MemberSignInRecordPage =
        PageResponse(total = 0, list = emptyList())
}

private class SignInScheduler : SyncScheduler {
    var requests: Int = 0
        private set

    override fun requestSync() {
        requests += 1
    }
}

private class SignInSessionStore : AppSessionStore {
    private var value: AppSession? = null

    override fun read(): AppSession? = value

    override fun write(session: AppSession) {
        value = session
    }

    override fun clear() {
        value = null
    }
}

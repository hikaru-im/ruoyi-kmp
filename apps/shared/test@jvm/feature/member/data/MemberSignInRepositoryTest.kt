package im.hikaru.ruoyi.client.feature.member.data

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokens
import im.hikaru.ruoyi.client.core.session.AppUser
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSignInRemoteGateway
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInWriteOutcome
import im.hikaru.ruoyi.contracts.app.member.MemberSignInConfigResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSignInRecordPage
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSummaryResponse
import im.hikaru.ruoyi.contracts.common.PageResponse
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class MemberSignInRepositoryTest {
    @Test
    fun signInCallsServerAndCachesConfirmedSummary() = withDatabase { database ->
        val remote = SignInRemote(
            createResponse = MemberSignInSummaryResponse(
                totalDay = 5,
                continuousDay = 3,
                todaySignIn = true,
            ),
        )
        val repository = repository(database, remote)

        val outcome = repository.signIn()

        val success = assertIs<MemberSignInWriteOutcome.Success>(outcome)
        assertEquals(5, success.summary.totalDay)
        assertEquals(3, success.summary.continuousDay)
        assertEquals(true, success.summary.todaySignIn)
        assertEquals(1, remote.createCalls)
        assertEquals(
            MemberSignInSummaryEntity(1, 7, totalDay = 5, continuousDay = 3, todaySignIn = true),
            database.memberSignInSummaryDao().get(1, 7),
        )
    }

    @Test
    fun localConfirmedSummaryAvoidsAnotherServerRequest() = withDatabase { database ->
        database.memberSignInSummaryDao().upsert(
            MemberSignInSummaryEntity(1, 7, totalDay = 4, continuousDay = 2, todaySignIn = true),
        )
        val remote = SignInRemote()
        val repository = repository(database, remote)

        val outcome = repository.signIn()

        assertEquals(MemberSignInWriteOutcome.AlreadySigned, outcome)
        assertEquals(0, remote.createCalls)
    }

    @Test
    fun serverConflictMeansAlreadySigned() = withDatabase { database ->
        val remote = SignInRemote(createFailure = DataException(DataError.Remote.CONFLICT))
        val repository = repository(database, remote)

        val outcome = repository.signIn()

        assertEquals(MemberSignInWriteOutcome.AlreadySigned, outcome)
        assertEquals(1, remote.createCalls)
    }

    @Test
    fun otherServerFailuresAreExposedToTheCaller() = withDatabase { database ->
        val remote = SignInRemote(createFailure = DataException(DataError.Remote.NO_INTERNET))
        val repository = repository(database, remote)

        val outcome = repository.signIn()

        val failed = assertIs<MemberSignInWriteOutcome.Failed>(outcome)
        assertEquals(DataError.Remote.NO_INTERNET, failed.error)
        assertEquals(1, remote.createCalls)
    }

    private fun repository(
        database: AppDatabase,
        remote: MemberSignInRemoteGateway,
    ): MemberSignInRepositoryImpl {
        val sessionManager = AppSessionManager(SignInSessionStore()).also { manager ->
            manager.setSession(
                AppSession(
                    tokens = AppTokens(accessToken = "access"),
                    user = AppUser(id = 7, nickname = "Alice"),
                ),
            )
        }
        return MemberSignInRepositoryImpl(
            configDao = database.memberSignInConfigDao(),
            recordDao = database.memberSignInRecordDao(),
            summaryDao = database.memberSignInSummaryDao(),
            remote = remote,
            tenantState = AppTenantState(initialTenantId = 1),
            sessionManager = sessionManager,
        )
    }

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

private class SignInRemote(
    private val createResponse: MemberSignInSummaryResponse = MemberSignInSummaryResponse(),
    private val createFailure: Exception? = null,
) : MemberSignInRemoteGateway {
    var createCalls: Int = 0
        private set

    override suspend fun signInConfigs(): List<MemberSignInConfigResponse> = emptyList()

    override suspend fun signInSummary(): MemberSignInSummaryResponse = MemberSignInSummaryResponse()

    override suspend fun signInRecordPage(pageNo: Int, pageSize: Int): MemberSignInRecordPage =
        PageResponse(total = 0, list = emptyList())

    override suspend fun createSignIn(): MemberSignInSummaryResponse {
        createCalls += 1
        createFailure?.let { throw it }
        return createResponse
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

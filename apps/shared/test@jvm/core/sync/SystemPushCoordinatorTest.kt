package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokens
import im.hikaru.ruoyi.client.core.session.AppUser
import im.hikaru.ruoyi.client.core.sync.remote.SyncPushRegistrationGateway
import im.hikaru.ruoyi.contracts.sync.SYNC_CHANGE_NOTIFICATION_TYPE
import im.hikaru.ruoyi.contracts.sync.SyncPushDeviceRequest
import im.hikaru.ruoyi.contracts.sync.SyncPushPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SystemPushCoordinatorTest {
    @Test
    fun `device token is registered only for an authenticated scope and follows account changes`() = runTest {
        val gateway = RecordingPushRegistrationGateway()
        val tenantState = AppTenantState(initialTenantId = 1L)
        val sessionManager = AppSessionManager(MemorySessionStore())
        val coordinator = SystemPushCoordinator(
            registrationGateway = gateway,
            tenantState = tenantState,
            sessionManager = sessionManager,
            wakeup = SystemPushWakeup {},
            applicationScope = backgroundScope,
        )

        coordinator.start()
        coordinator.updateDeviceToken(SyncPushPlatform.ANDROID, "device-token")
        runCurrent()
        assertTrue(gateway.registered.isEmpty())

        sessionManager.setSession(authenticatedSession(userId = 7L))
        runCurrent()
        assertEquals(1, gateway.registered.size)
        assertEquals(SyncPushPlatform.ANDROID, gateway.registered.single().platform)

        tenantState.selectTenant(2L)
        runCurrent()
        assertEquals(2, gateway.registered.size)

        sessionManager.setSession(authenticatedSession(userId = 8L))
        runCurrent()
        assertEquals(3, gateway.registered.size)
        coordinator.stop()
    }

    @Test
    fun `registration retries with bounded exponential backoff`() = runTest {
        val gateway = RecordingPushRegistrationGateway(failuresBeforeSuccess = 7)
        val retryDelays = mutableListOf<Long>()
        val sessionManager = AppSessionManager(MemorySessionStore()).apply {
            setSession(authenticatedSession(userId = 7L))
        }
        val coordinator = SystemPushCoordinator(
            registrationGateway = gateway,
            tenantState = AppTenantState(1L),
            sessionManager = sessionManager,
            wakeup = SystemPushWakeup {},
            applicationScope = backgroundScope,
            waitBeforeRegistrationRetry = { retryDelays += it },
        )

        coordinator.start()
        coordinator.updateDeviceToken(SyncPushPlatform.ANDROID, "device-token")
        runCurrent()

        assertEquals(8, gateway.registrationAttempts)
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), retryDelays)
        assertEquals(listOf("device-token"), gateway.registered.map { it.token })
        coordinator.stop()
    }

    @Test
    fun `only a valid sync change hint wakes synchronization`() = runTest {
        var wakeups = 0
        val coordinator = SystemPushCoordinator(
            registrationGateway = RecordingPushRegistrationGateway(),
            tenantState = AppTenantState(1L),
            sessionManager = AppSessionManager(MemorySessionStore()),
            wakeup = SystemPushWakeup { wakeups += 1 },
            applicationScope = backgroundScope,
        )

        assertTrue(
            coordinator.handleNotification(
                type = SYNC_CHANGE_NOTIFICATION_TYPE,
                resource = "member-profile",
                cursor = "12",
            ),
        )
        assertEquals(1, wakeups)
        assertFalse(coordinator.handleNotification("other", "member-profile", "12"))
        assertFalse(coordinator.handleNotification(SYNC_CHANGE_NOTIFICATION_TYPE, "", "12"))
        assertFalse(coordinator.handleNotification(SYNC_CHANGE_NOTIFICATION_TYPE, "member-profile", "-1"))
        assertFalse(coordinator.handleNotification(SYNC_CHANGE_NOTIFICATION_TYPE, "member-profile", "bad"))
        assertEquals(1, wakeups)
    }

    @Test
    fun `unregister removes the current token through the authenticated API`() = runTest {
        val gateway = RecordingPushRegistrationGateway()
        val coordinator = SystemPushCoordinator(
            registrationGateway = gateway,
            tenantState = AppTenantState(1L),
            sessionManager = AppSessionManager(MemorySessionStore()),
            wakeup = SystemPushWakeup {},
            applicationScope = backgroundScope,
        )
        coordinator.updateDeviceToken(SyncPushPlatform.IOS, "ios-token")

        coordinator.unregisterCurrentDevice()

        assertEquals(listOf("ios-token"), gateway.unregistered)
    }
}

private class RecordingPushRegistrationGateway(
    private var failuresBeforeSuccess: Int = 0,
) : SyncPushRegistrationGateway {
    val registered = mutableListOf<SyncPushDeviceRequest>()
    val unregistered = mutableListOf<String>()
    var registrationAttempts: Int = 0
        private set

    override suspend fun register(request: SyncPushDeviceRequest) {
        registrationAttempts += 1
        if (failuresBeforeSuccess > 0) {
            failuresBeforeSuccess -= 1
            error("temporary registration failure")
        }
        registered += request
    }

    override suspend fun unregister(token: String) {
        unregistered += token
    }
}

private class MemorySessionStore : AppSessionStore {
    private var value: AppSession? = null

    override fun read(): AppSession? = value

    override fun write(session: AppSession) {
        value = session
    }

    override fun clear() {
        value = null
    }
}

private fun authenticatedSession(userId: Long) = AppSession(
    tokens = AppTokens(accessToken = "access-$userId"),
    user = AppUser(id = userId),
)

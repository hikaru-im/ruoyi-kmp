package im.hikaru.ruoyi.client.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.network.createApiHttpClient
import im.hikaru.ruoyi.client.core.network.IosNetworkMonitor
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import im.hikaru.ruoyi.client.core.network.RAW_HTTP_CLIENT
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTenantStore
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.SyncScheduler
import im.hikaru.ruoyi.client.core.sync.SystemPushCoordinator
import im.hikaru.ruoyi.client.core.sync.SystemPushWakeup
import im.hikaru.ruoyi.client.core.session.IosAppSessionStore
import im.hikaru.ruoyi.client.core.session.IosAppTenantStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

private const val IOS_LOCAL_API_BASE_URL = "http://127.0.0.1:48080"
private const val IOS_LOCAL_TENANT_ID = 1L

@OptIn(ExperimentalForeignApi::class)
private fun iosPlatformModule(): Module = module {
    single<CoroutineScope>(APPLICATION_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<AppClock> {
        AppClock { (NSDate().timeIntervalSince1970 * 1_000.0).toLong() }
    }
    single<NetworkMonitor> { IosNetworkMonitor() }
    single<SystemPushWakeup> {
        val scheduler = get<SyncScheduler>()
        SystemPushWakeup(scheduler::requestSync)
    }
    single<AppSessionStore> { IosAppSessionStore() }
    single<AppTenantStore> { IosAppTenantStore() }
    single<AppDatabase> {
        buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(databasePath()),
            BundledSQLiteDriver(),
            Dispatchers.IO,
        )
    }
    single(named(RAW_HTTP_CLIENT)) {
        createApiHttpClient(Darwin, get<AppTenantState>())
    }
    single<HttpClient> {
        createApiHttpClient(
            Darwin,
            get<AppTenantState>(),
            get<AppSessionManager>(),
            get<AppTokenRefresher>(),
        )
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun databasePath(): String {
    val documents = NSFileManager.defaultManager.URLForDirectory(
        directory = NSDocumentDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null,
    ) ?: error("Unable to resolve the iOS documents directory")
    return requireNotNull(documents.path).let { "$it/${AppDatabase.DATABASE_NAME}" }
}

fun initializeIosKoin(
    apiBaseUrl: String = IOS_LOCAL_API_BASE_URL,
    initialTenantId: Long? = IOS_LOCAL_TENANT_ID,
): IosClientRuntime {
    val application = startClientKoin(
        platformModule = iosPlatformModule(),
        apiBaseUrl = apiBaseUrl,
        initialTenantId = initialTenantId,
    )
    val systemPushCoordinator = application.koin.get<SystemPushCoordinator>()
    systemPushCoordinator.start()
    return IosClientRuntime(systemPushCoordinator)
}

class IosClientRuntime internal constructor(
    private val systemPushCoordinator: SystemPushCoordinator,
) {
    fun updateSystemPushToken(token: String) {
        systemPushCoordinator.updateDeviceToken(
            platform = im.hikaru.ruoyi.contracts.sync.SyncPushPlatform.IOS,
            token = token,
        )
    }

    fun handleSystemPush(type: String?, resource: String?, cursor: String?): Boolean =
        systemPushCoordinator.handleNotification(type, resource, cursor)
}

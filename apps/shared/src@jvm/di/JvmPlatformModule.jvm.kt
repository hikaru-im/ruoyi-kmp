package im.hikaru.ruoyi.client.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.network.createApiHttpClient
import im.hikaru.ruoyi.client.core.network.JvmNetworkMonitor
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import im.hikaru.ruoyi.client.core.network.RAW_HTTP_CLIENT
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTenantStore
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.JvmBackgroundSyncScheduler
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncRunner
import im.hikaru.ruoyi.client.core.sync.SyncCoordinator
import im.hikaru.ruoyi.client.core.sync.SyncScheduler
import im.hikaru.ruoyi.client.core.sync.SystemPushCoordinator
import im.hikaru.ruoyi.client.core.sync.SystemPushWakeup
import im.hikaru.ruoyi.client.core.session.JvmAppSessionStore
import im.hikaru.ruoyi.client.core.session.JvmAppTenantStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.core.KoinApplication

private const val JVM_LOCAL_API_BASE_URL = "http://127.0.0.1:48080"
private const val JVM_LOCAL_TENANT_ID = 1L

private fun jvmPlatformModule(): Module = module {
    single<AppClock> { AppClock { System.currentTimeMillis() } }
    single<CoroutineScope>(APPLICATION_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<NetworkMonitor> { JvmNetworkMonitor() }
    single<SystemPushWakeup> {
        val scheduler = get<SyncScheduler>()
        SystemPushWakeup(scheduler::requestSync)
    }
    single {
        JvmBackgroundSyncScheduler(
            syncRunner = get<ScheduledSyncRunner>(),
            applicationScope = get(APPLICATION_SCOPE),
        )
    }
    single<AppSessionStore> { JvmAppSessionStore(jvmDataDirectory()) }
    single<AppTenantStore> { JvmAppTenantStore(jvmDataDirectory()) }
    single<AppDatabase> {
        val databaseFile = File(jvmDataDirectory(), AppDatabase.DATABASE_NAME)
        databaseFile.parentFile?.mkdirs()
        buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(databaseFile.absolutePath),
            BundledSQLiteDriver(),
            Dispatchers.IO,
        )
    }
    single(named(RAW_HTTP_CLIENT)) {
        createApiHttpClient(CIO, get<AppTenantState>())
    }
    single<HttpClient> {
        createApiHttpClient(
            CIO,
            get<AppTenantState>(),
            get<AppSessionManager>(),
            get<AppTokenRefresher>(),
        )
    }
}

private fun jvmDataDirectory(): File = File(System.getProperty("user.home"), ".ruoyi-kmp")

fun initializeJvmKoin(
    apiBaseUrl: String = JVM_LOCAL_API_BASE_URL,
    initialTenantId: Long? = JVM_LOCAL_TENANT_ID,
): JvmClientRuntime {
    val application = startClientKoin(
        platformModule = jvmPlatformModule(),
        apiBaseUrl = apiBaseUrl,
        initialTenantId = initialTenantId,
    )
    val scheduler = application.koin.get<JvmBackgroundSyncScheduler>()
    scheduler.start()
    val systemPushCoordinator = application.koin.get<SystemPushCoordinator>()
    systemPushCoordinator.start()
    return JvmClientRuntime(application, scheduler, systemPushCoordinator)
}

class JvmClientRuntime internal constructor(
    private val application: KoinApplication,
    private val scheduler: JvmBackgroundSyncScheduler,
    private val systemPushCoordinator: SystemPushCoordinator,
    private val applicationScope: CoroutineScope = application.koin.get(APPLICATION_SCOPE),
) {
    private var closed = false

    fun shutdown() {
        if (closed) return
        closed = true
        scheduler.stop()
        systemPushCoordinator.stop()
        application.koin.get<SyncCoordinator>().stop()
        applicationScope.cancel()
        application.close()
    }
}

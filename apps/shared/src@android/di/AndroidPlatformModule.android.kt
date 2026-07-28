package im.hikaru.ruoyi.client.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.network.createApiHttpClient
import im.hikaru.ruoyi.client.core.network.AndroidNetworkMonitor
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import im.hikaru.ruoyi.client.core.network.RAW_HTTP_CLIENT
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantStore
import im.hikaru.ruoyi.client.core.session.AndroidAppSessionStore
import im.hikaru.ruoyi.client.core.session.AndroidAppTenantStore
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncRunner
import im.hikaru.ruoyi.client.core.sync.SystemPushCoordinator
import im.hikaru.ruoyi.client.core.sync.SystemPushWakeup
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module

private const val ANDROID_LOCAL_API_BASE_URL = "http://10.0.2.2:48080"
private const val ANDROID_LOCAL_TENANT_ID = 1L

private fun androidPlatformModule(
    context: Context,
    onSystemPushWakeup: () -> Unit,
): Module = module {
    single<AppClock> { AppClock { System.currentTimeMillis() } }
    single<CoroutineScope>(APPLICATION_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<NetworkMonitor> { AndroidNetworkMonitor(context.applicationContext) }
    single<SystemPushWakeup> { SystemPushWakeup(onSystemPushWakeup) }
    single<AppSessionStore> { AndroidAppSessionStore(context) }
    single<AppTenantStore> { AndroidAppTenantStore(context) }
    single<AppDatabase> {
        buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(
                context.applicationContext,
                AppDatabase.DATABASE_NAME,
            ),
            BundledSQLiteDriver(),
            Dispatchers.IO,
        )
    }
    single(named(RAW_HTTP_CLIENT)) {
        createApiHttpClient(OkHttp, get<AppTenantState>())
    }
    single<HttpClient> {
        createApiHttpClient(
            OkHttp,
            get<AppTenantState>(),
            get<AppSessionManager>(),
            get<AppTokenRefresher>(),
        )
    }
}

fun initializeAndroidKoin(
    context: Context,
    apiBaseUrl: String = ANDROID_LOCAL_API_BASE_URL,
    initialTenantId: Long? = ANDROID_LOCAL_TENANT_ID,
    onSystemPushWakeup: () -> Unit = {},
): AndroidClientRuntime {
    val application = startClientKoin(
        platformModule = androidPlatformModule(context, onSystemPushWakeup),
        apiBaseUrl = apiBaseUrl,
        initialTenantId = initialTenantId,
    )
    val systemPushCoordinator = application.koin.get<SystemPushCoordinator>()
    systemPushCoordinator.start()
    return AndroidClientRuntime(
        scheduledSyncRunner = application.koin.get(),
        systemPushCoordinator = systemPushCoordinator,
    )
}

class AndroidClientRuntime internal constructor(
    val scheduledSyncRunner: ScheduledSyncRunner,
    val systemPushCoordinator: SystemPushCoordinator,
)

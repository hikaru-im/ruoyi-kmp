package im.hikaru.ruoyi.client.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusViewModel
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.core.network.RAW_HTTP_CLIENT
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import im.hikaru.ruoyi.client.core.network.UnknownNetworkMonitor
import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantStore
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncRunner
import im.hikaru.ruoyi.client.core.sync.SyncCoordinator
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame

class AppModulesTest {
    @Test
    fun compositionRootResolvesCoreFeatureAndSyncBoundaries() {
        val directory = Files.createTempDirectory("ruoyi-kmp-di-test")
        val database = buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(directory.resolve("test.db").toString()),
            BundledSQLiteDriver(),
            Dispatchers.IO,
        )
        val rawClient = HttpClient(CIO)
        val authenticatedClient = HttpClient(CIO)
        val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val platformModule = module {
            single<AppClock> { AppClock { 1_000L } }
            single<CoroutineScope>(APPLICATION_SCOPE) { applicationScope }
            single<NetworkMonitor> { UnknownNetworkMonitor }
            single<AppSessionStore> { EmptySessionStore() }
            single<AppTenantStore> { EmptyTenantStore() }
            single<AppDatabase> { database }
            single(named(RAW_HTTP_CLIENT)) { rawClient }
            single<HttpClient> { authenticatedClient }
        }
        val application = koinApplication {
            modules(
                platformModule,
                appModule("http://127.0.0.1:48080", 1L),
                coreDataModule(),
                syncModule(),
                systemModule(),
                memberModule(),
            )
        }

        try {
            assertNotNull(application.koin.get<MemberProfileRepository>())
            assertNotNull(application.koin.get<AppTenantRepository>())
            assertNotNull(application.koin.get<AppTokenRefresher>())
            assertNotNull(application.koin.get<AppSyncStatusViewModel>())
            val coordinator = application.koin.get<SyncCoordinator>()
            assertSame(coordinator, application.koin.get<ScheduledSyncRunner>())
            coordinator.stop()
        } finally {
            application.close()
            authenticatedClient.close()
            rawClient.close()
            database.close()
            applicationScope.cancel()
            directory.toFile().deleteRecursively()
        }
    }
}

private class EmptySessionStore : AppSessionStore {
    override fun read(): AppSession? = null

    override fun write(session: AppSession) = Unit

    override fun clear() = Unit
}

private class EmptyTenantStore : AppTenantStore {
    override fun read(): Long? = null

    override fun write(tenantId: Long?) = Unit
}

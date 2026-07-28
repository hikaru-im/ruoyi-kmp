package im.hikaru.ruoyi.client.di

import im.hikaru.ruoyi.client.app.sync.AppSyncStatusViewModel
import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppSessionStore
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTenantStore
import org.koin.core.context.startKoin
import org.koin.core.KoinApplication
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

internal val APPLICATION_SCOPE = named("application-scope")

internal fun appModule(
    apiBaseUrl: String,
    initialTenantId: Long?,
): Module = module {
    single { ApiConfig(apiBaseUrl) }
    single { AppTenantState(initialTenantId, get<AppTenantStore>()) }
    single { AppSessionManager(get<AppSessionStore>()) }
    viewModel { AppSyncStatusViewModel(get(), get(), get(), getAll()) }
}

internal fun startClientKoin(
    platformModule: Module,
    apiBaseUrl: String,
    initialTenantId: Long? = null,
): KoinApplication = startKoin {
    modules(
        platformModule,
        appModule(apiBaseUrl, initialTenantId),
        coreDataModule(),
        syncModule(),
        systemModule(),
        memberModule(),
    )
}

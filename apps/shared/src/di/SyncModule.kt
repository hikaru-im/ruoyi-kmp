package im.hikaru.ruoyi.client.di

import im.hikaru.ruoyi.client.core.sync.CommandIdGenerator
import im.hikaru.ruoyi.client.core.sync.DefaultCommandIdGenerator
import im.hikaru.ruoyi.client.core.sync.ExponentialBackoff
import im.hikaru.ruoyi.client.core.sync.LocalWriteTransaction
import im.hikaru.ruoyi.client.core.sync.OutboxCommandFactory
import im.hikaru.ruoyi.client.core.sync.OutboxCommandHandler
import im.hikaru.ruoyi.client.core.sync.OutboxRepository
import im.hikaru.ruoyi.client.core.sync.OutboxSyncEngine
import im.hikaru.ruoyi.client.core.sync.RoomOutboxRepository
import im.hikaru.ruoyi.client.core.sync.SyncCoordinator
import im.hikaru.ruoyi.client.core.sync.SyncConflictHandler
import im.hikaru.ruoyi.client.core.sync.SyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.SyncPullEngine
import im.hikaru.ruoyi.client.core.sync.SyncPullHandler
import im.hikaru.ruoyi.client.core.sync.SyncRequestBus
import im.hikaru.ruoyi.client.core.sync.SyncRuntime
import im.hikaru.ruoyi.client.core.sync.SyncScheduler
import im.hikaru.ruoyi.client.core.sync.SyncWakeupMonitor
import im.hikaru.ruoyi.client.core.sync.SystemPushCoordinator
import im.hikaru.ruoyi.client.core.sync.RoomSyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncRunner
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteDataSource
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.client.core.sync.remote.SyncPushRegistrationGateway
import im.hikaru.ruoyi.client.core.sync.remote.SyncPushRemoteDataSource
import im.hikaru.ruoyi.client.core.sync.remote.WebSocketSyncWakeupMonitor
import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.NetworkMonitor
import io.ktor.client.HttpClient
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun syncModule(): Module = module {
    single<CommandIdGenerator> { DefaultCommandIdGenerator(get()) }
    single { OutboxCommandFactory(get(), get()) }
    single { ExponentialBackoff() }
    single { SyncRequestBus() }
    single<SyncScheduler> { get<SyncRequestBus>() }
    single<OutboxRepository> { RoomOutboxRepository(get(), get(), get(), get(), get()) }
    single<SyncConflictRepository> {
        RoomSyncConflictRepository(get(), get(), get(), get(), get(), get(), getAll<SyncConflictHandler>())
    }
    single<SyncRemoteGateway> { SyncRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single<SyncPushRegistrationGateway> { SyncPushRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single<SyncWakeupMonitor> {
        WebSocketSyncWakeupMonitor(get<HttpClient>(), get<ApiConfig>(), get(), get())
    }
    single { LocalWriteTransaction(get(), get(), get(), get()) }
    single { OutboxSyncEngine(get(), getAll<OutboxCommandHandler>()) }
    single { SyncPullEngine(get(), get(), get(), getAll<SyncPullHandler>()) }
    single {
        SyncCoordinator(
            engine = get(),
            repository = get(),
            requestBus = get(),
            tenantState = get(),
            sessionManager = get(),
            clock = get(),
            pullEngine = get(),
            networkMonitor = get<NetworkMonitor>(),
            wakeupMonitor = get<SyncWakeupMonitor>(),
            applicationScope = get(APPLICATION_SCOPE),
        )
    }
    single<SyncRuntime> { get<SyncCoordinator>() }
    single<ScheduledSyncRunner> { get<SyncCoordinator>() }
    single {
        SystemPushCoordinator(
            registrationGateway = get(),
            tenantState = get(),
            sessionManager = get(),
            wakeup = get(),
            applicationScope = get(APPLICATION_SCOPE),
        )
    }
}

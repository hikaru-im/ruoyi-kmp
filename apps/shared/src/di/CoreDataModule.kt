package im.hikaru.ruoyi.client.di

import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.core.sync.local.SyncConflictDao
import im.hikaru.ruoyi.client.core.sync.local.SyncCursorDao
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun coreDataModule(): Module = module {
    single<OutboxCommandDao> { get<AppDatabase>().outboxCommandDao() }
    single<SyncCursorDao> { get<AppDatabase>().syncCursorDao() }
    single<SyncConflictDao> { get<AppDatabase>().syncConflictDao() }
}

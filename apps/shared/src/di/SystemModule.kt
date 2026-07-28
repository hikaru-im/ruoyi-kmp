package im.hikaru.ruoyi.client.di

import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.RAW_HTTP_CLIENT
import im.hikaru.ruoyi.client.feature.system.data.AppAreaRepositoryImpl
import im.hikaru.ruoyi.client.feature.system.data.AppDictRepositoryImpl
import im.hikaru.ruoyi.client.feature.system.data.AppSystemRemoteDataSource
import im.hikaru.ruoyi.client.feature.system.data.AppTenantRemoteDataSource
import im.hikaru.ruoyi.client.feature.system.data.AppTenantRepositoryImpl
import im.hikaru.ruoyi.client.feature.system.data.local.AppAreaDao
import im.hikaru.ruoyi.client.feature.system.data.local.AppDictDataDao
import im.hikaru.ruoyi.client.feature.system.data.local.AppTenantDao
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppDictRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module

internal fun systemModule(): Module = module {
    single { AppTenantRemoteDataSource(get(named(RAW_HTTP_CLIENT)), get<ApiConfig>()) }
    single { AppSystemRemoteDataSource(get(named(RAW_HTTP_CLIENT)), get<ApiConfig>()) }
    single<AppAreaDao> { get<AppDatabase>().appAreaDao() }
    single<AppDictDataDao> { get<AppDatabase>().appDictDataDao() }
    single<AppTenantDao> { get<AppDatabase>().appTenantDao() }
    single<AppTenantRepository> { AppTenantRepositoryImpl(get(), get(), get(), get()) }
    single<AppAreaRepository> { AppAreaRepositoryImpl(get(), get()) }
    single<AppDictRepository> { AppDictRepositoryImpl(get(), get(), get(), get()) }
}


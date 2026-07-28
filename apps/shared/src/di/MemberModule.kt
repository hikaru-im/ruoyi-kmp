package im.hikaru.ruoyi.client.di

import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.RAW_HTTP_CLIENT
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import im.hikaru.ruoyi.client.feature.member.data.MemberAccountSecurityRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberAddressRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberExperienceRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberLevelRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberPointRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberProfileRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberSignInRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.MemberSocialRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.auth.MemberAuthCapabilitiesImpl
import im.hikaru.ruoyi.client.feature.member.data.auth.MemberAuthRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.data.auth.MemberAuthRepositoryImpl
import im.hikaru.ruoyi.client.feature.member.data.auth.MemberTokenRefresher
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberExperienceRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberLevelDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberPointRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInConfigDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialTemplateDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialUserDao
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberBenefitsRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberLevelRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSignInRemoteGateway
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSocialRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressOutboxHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressSyncConflictHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressSyncPullHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileOutboxHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileSyncConflictHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileSyncPullHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInOutboxHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInSyncPullHandler
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberAddressSyncIssueClassifier
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberProfileSyncIssueClassifier
import im.hikaru.ruoyi.client.feature.member.data.sync.MemberSignInSyncIssueClassifier
import im.hikaru.ruoyi.client.core.sync.OutboxCommandHandler
import im.hikaru.ruoyi.client.core.sync.SyncConflictHandler
import im.hikaru.ruoyi.client.core.sync.SyncIssueClassifier
import im.hikaru.ruoyi.client.core.sync.SyncPullHandler
import im.hikaru.ruoyi.client.feature.member.domain.MemberAccountSecurityRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberLevelRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialRepository
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthCapabilities
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthRepository
import im.hikaru.ruoyi.client.feature.member.presentation.MemberAddressViewModel
import im.hikaru.ruoyi.client.feature.member.presentation.MemberBenefitsViewModel
import im.hikaru.ruoyi.client.feature.member.presentation.MemberLevelViewModel
import im.hikaru.ruoyi.client.feature.member.presentation.MemberProfileViewModel
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthViewModel
import io.ktor.client.HttpClient
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

internal fun memberModule(): Module = module {
    single {
        MemberAuthRemoteDataSource(
            get(named(RAW_HTTP_CLIENT)),
            get<ApiConfig>(),
            get<AppTenantState>(),
        )
    }
    single<AppTokenRefresher> { MemberTokenRefresher(get(), get()) }
    single<MemberAuthRepository> { MemberAuthRepositoryImpl(get(), get(), get(), get()) }
    single<MemberAuthCapabilities> { MemberAuthCapabilitiesImpl(get(), get()) }

    single<MemberLevelDao> { get<AppDatabase>().memberLevelDao() }
    single<MemberAddressDao> { get<AppDatabase>().memberAddressDao() }
    single<MemberProfileDao> { get<AppDatabase>().memberProfileDao() }
    single<MemberExperienceRecordDao> { get<AppDatabase>().memberExperienceRecordDao() }
    single<MemberPointRecordDao> { get<AppDatabase>().memberPointRecordDao() }
    single<MemberSignInConfigDao> { get<AppDatabase>().memberSignInConfigDao() }
    single<MemberSignInRecordDao> { get<AppDatabase>().memberSignInRecordDao() }
    single<MemberSignInSummaryDao> { get<AppDatabase>().memberSignInSummaryDao() }
    single<MemberSocialUserDao> { get<AppDatabase>().memberSocialUserDao() }
    single<MemberSocialTemplateDao> { get<AppDatabase>().memberSocialTemplateDao() }

    single { MemberLevelRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single { MemberAddressRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single<MemberAddressRemoteGateway> { get<MemberAddressRemoteDataSource>() }
    single { MemberProfileRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single<MemberProfileRemoteGateway> { get<MemberProfileRemoteDataSource>() }
    single { MemberBenefitsRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single<MemberSignInRemoteGateway> { get<MemberBenefitsRemoteDataSource>() }
    single { MemberSocialRemoteDataSource(get<HttpClient>(), get<ApiConfig>()) }
    single<OutboxCommandHandler> { MemberAddressOutboxHandler(get(), get()) }
    single<SyncConflictHandler> { MemberAddressSyncConflictHandler(get()) }
    single<SyncPullHandler> { MemberAddressSyncPullHandler(get(), get(), get()) }
    single<OutboxCommandHandler> { MemberProfileOutboxHandler(get(), get()) }
    single<SyncConflictHandler> { MemberProfileSyncConflictHandler(get()) }
    single<SyncPullHandler> { MemberProfileSyncPullHandler(get(), get(), get()) }
    single<OutboxCommandHandler> { MemberSignInOutboxHandler(get()) }
    single<SyncPullHandler> { MemberSignInSyncPullHandler(get(), get(), get(), get()) }
    single<SyncIssueClassifier> { MemberAddressSyncIssueClassifier() }
    single<SyncIssueClassifier> { MemberProfileSyncIssueClassifier() }
    single<SyncIssueClassifier> { MemberSignInSyncIssueClassifier() }

    single<MemberLevelRepository> { MemberLevelRepositoryImpl(get(), get(), get()) }
    single<MemberAddressRepository> {
        MemberAddressRepositoryImpl(get(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    single<MemberProfileRepository> {
        MemberProfileRepositoryImpl(get(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    single<MemberAccountSecurityRepository> {
        MemberAccountSecurityRepositoryImpl(get(), get(), get(), get())
    }
    single<MemberExperienceRepository> {
        MemberExperienceRepositoryImpl(get(), get(), get(), get())
    }
    single<MemberPointRepository> { MemberPointRepositoryImpl(get(), get(), get(), get()) }
    single<MemberSignInRepository> {
        MemberSignInRepositoryImpl(get(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    single<MemberSocialRepository> {
        MemberSocialRepositoryImpl(get(), get(), get(), get(), get(), get())
    }

    viewModel { MemberAuthViewModel(get(), get()) }
    viewModel { MemberLevelViewModel(get()) }
    viewModel { MemberAddressViewModel(get(), get()) }
    viewModel { MemberProfileViewModel(get()) }
    viewModel { MemberBenefitsViewModel(get(), get(), get()) }
}

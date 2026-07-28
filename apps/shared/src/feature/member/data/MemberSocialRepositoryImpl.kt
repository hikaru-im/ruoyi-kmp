package im.hikaru.ruoyi.client.feature.member.data

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialSubscribeTemplateEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialTemplateDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialUserDao
import im.hikaru.ruoyi.client.feature.member.data.local.toDomain
import im.hikaru.ruoyi.client.feature.member.data.local.toEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSocialRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialCommandResult
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialCommandResultWithValue
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialSubscribeTemplate
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialUser
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialWxaQrcodeRequest
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import im.hikaru.ruoyi.client.feature.system.domain.TenantEnsureResult
import im.hikaru.ruoyi.contracts.app.member.MemberSocialUserBindRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSocialUserUnbindRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSocialWxaQrcodeRequest as WireWxaQrcodeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.minutes

class MemberSocialRepositoryImpl(
    private val userDao: MemberSocialUserDao,
    private val templateDao: MemberSocialTemplateDao,
    private val remote: MemberSocialRemoteDataSource,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
    private val tenantRepository: AppTenantRepository,
) : MemberSocialRepository {
    private val userRefreshCoordinator = KeyedRefreshCoordinator<SocialUserKey>()
    private val templateRefreshCoordinator = KeyedRefreshCoordinator<Long>()
    private val cacheDuration = 5.minutes

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeSocialUser(type: Int): Flow<MemberSocialUser?> = combine(
        tenantState.tenantId,
        sessionManager.session,
    ) { tenantId, session ->
        if (tenantId == null || !session.isAuthenticated) {
            null
        } else {
            session.user?.id?.let { SocialUserKey(tenantId, it, type) }
        }
    }.flatMapLatest { key ->
        if (key == null) {
            flowOf(null)
        } else {
            userDao.observe(key.tenantId, key.userId, key.socialType).map { it?.toDomain() }
        }
    }

    override suspend fun refreshSocialUser(
        type: Int,
        force: Boolean,
    ): MemberSocialRefreshOutcome {
        val key = currentUserKey(type)
            ?: return MemberSocialRefreshOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        try {
            return when (userRefreshCoordinator.run(
                key = key,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val response = remote.get(type)
                if (response.openid.isNullOrBlank()) {
                    userDao.delete(key.tenantId, key.userId, key.socialType)
                } else {
                    userDao.upsert(response.toEntity(key.tenantId, key.userId, key.socialType))
                }
            }) {
                RefreshAttempt.Skipped -> MemberSocialRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> MemberSocialRefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return MemberSocialRefreshOutcome.Failed(failure.toDataError())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeSubscribeTemplates(): Flow<List<MemberSocialSubscribeTemplate>> = tenantState.tenantId
        .flatMapLatest { tenantId ->
            if (tenantId == null) flowOf(emptyList()) else templateDao.observeAll(tenantId)
        }
        .map { items -> items.map { it.toDomain() } }

    override suspend fun refreshSubscribeTemplates(force: Boolean): MemberSocialRefreshOutcome {
        val tenantId = ensureTenantId()
            ?: return MemberSocialRefreshOutcome.Failed(DataError.Validation(ValidationReason.TENANT_REQUIRED))
        try {
            return when (templateRefreshCoordinator.run(
                key = tenantId,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val entities = remote.subscribeTemplates().mapNotNull { it.toEntity(tenantId) }
                templateDao.replaceAll(tenantId, entities)
            }) {
                RefreshAttempt.Skipped -> MemberSocialRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> MemberSocialRefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return MemberSocialRefreshOutcome.Failed(failure.toDataError())
        }
    }

    override suspend fun bind(
        type: Int,
        code: String,
        state: String,
    ): MemberSocialCommandResult {
        if (currentUserKey(type) == null) {
            return MemberSocialCommandResult.Failure(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        }
        return try {
            remote.bind(MemberSocialUserBindRequest(type = type, code = code, state = state))
            refreshSocialUser(type, force = true)
            MemberSocialCommandResult.Success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberSocialCommandResult.Failure(failure.toDataError())
        }
    }

    override suspend fun unbind(type: Int, openid: String): MemberSocialCommandResult {
        val key = currentUserKey(type)
            ?: return MemberSocialCommandResult.Failure(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        return try {
            remote.unbind(MemberSocialUserUnbindRequest(type = type, openid = openid))
            userDao.delete(key.tenantId, key.userId, key.socialType)
            userRefreshCoordinator.invalidate(key)
            MemberSocialCommandResult.Success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberSocialCommandResult.Failure(failure.toDataError())
        }
    }

    override suspend fun getWxaQrcode(
        request: MemberSocialWxaQrcodeRequest,
    ): MemberSocialCommandResultWithValue<String> {
        if (ensureTenantId() == null) {
            return MemberSocialCommandResultWithValue.Failure(
                DataError.Validation(ValidationReason.TENANT_REQUIRED),
            )
        }
        return try {
            val value = remote.wxaQrcode(
                WireWxaQrcodeRequest(
                    scene = request.scene,
                    path = request.path,
                    width = request.width,
                    autoColor = request.autoColor,
                    checkPath = request.checkPath,
                    hyaline = request.hyaline,
                ),
            )
            MemberSocialCommandResultWithValue.Success(value)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberSocialCommandResultWithValue.Failure(failure.toDataError())
        }
    }

    private fun currentUserKey(type: Int): SocialUserKey? {
        val tenantId = tenantState.tenantId.value ?: return null
        val session = sessionManager.current()
        if (!session.isAuthenticated) return null
        val userId = session.user?.id ?: return null
        return SocialUserKey(tenantId, userId, type)
    }

    private suspend fun ensureTenantId(): Long? {
        tenantState.tenantId.value?.let { return it }
        return when (tenantRepository.ensureTenant()) {
            TenantEnsureResult.Selected -> tenantState.tenantId.value
            is TenantEnsureResult.Failed -> null
        }
    }
}

private data class SocialUserKey(
    val tenantId: Long,
    val userId: Long,
    val socialType: Int,
)

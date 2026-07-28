package im.hikaru.ruoyi.client.feature.member.data.auth

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import im.hikaru.ruoyi.client.core.session.AppTokens
import im.hikaru.ruoyi.client.core.session.AppUser
import im.hikaru.ruoyi.client.core.sync.SystemPushCoordinator
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthRepository
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthResult
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthCapabilities
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberCapabilityResult
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberWeixinJsapiSignature
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import im.hikaru.ruoyi.client.feature.system.domain.TenantEnsureResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MemberAuthRepositoryImpl(
    private val remote: MemberAuthRemoteDataSource,
    private val sessionManager: AppSessionManager,
    private val tenantRepository: AppTenantRepository,
    private val systemPushCoordinator: SystemPushCoordinator,
) : MemberAuthRepository {
    override suspend fun login(mobile: String, password: String): MemberAuthResult =
        executeLogin { remote.login(mobile, password) }

    override suspend fun smsLogin(mobile: String, code: String): MemberAuthResult =
        executeLogin { remote.smsLogin(mobile, code) }

    override suspend fun socialLogin(type: Int, code: String, state: String): MemberAuthResult =
        executeLogin { remote.socialLogin(type, code, state) }

    override suspend fun weixinMiniAppLogin(
        phoneCode: String,
        loginCode: String,
        state: String,
    ): MemberAuthResult = executeLogin {
        remote.weixinMiniAppLogin(phoneCode, loginCode, state)
    }

    override suspend fun sendSmsCode(mobile: String, scene: Int): MemberAuthResult =
        executeOnline { remote.sendSmsCode(mobile, scene) }

    override suspend fun validateSmsCode(mobile: String, code: String, scene: Int): MemberAuthResult =
        executeOnline { remote.validateSmsCode(mobile, scene, code) }

    override suspend fun logout() {
        val accessToken = sessionManager.current().tokens?.accessToken
        try {
            try {
                systemPushCoordinator.unregisterCurrentDevice()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Token cleanup is best effort; server logout still continues.
            }
            try {
                if (!accessToken.isNullOrBlank()) remote.logout(accessToken)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Local sign-out must not depend on the server being reachable.
            }
        } finally {
            sessionManager.clear()
        }
    }

    private suspend fun executeLogin(
        request: suspend () -> im.hikaru.ruoyi.contracts.app.member.MemberAuthLoginResponse,
    ): MemberAuthResult {
        return try {
            when (val tenant = tenantRepository.ensureTenant()) {
                TenantEnsureResult.Selected -> Unit
                is TenantEnsureResult.Failed -> return MemberAuthResult.Failure(tenant.error)
            }
            val response = request()
            val userId = response.userId ?: throw im.hikaru.ruoyi.client.core.error.DataException(
                DataError.Validation(im.hikaru.ruoyi.client.core.error.ValidationReason.INVALID_RESPONSE),
            )
            sessionManager.setSession(
                AppSession(
                    tokens = response.toAppTokens(),
                    user = AppUser(id = userId),
                ),
            )
            MemberAuthResult.Success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberAuthResult.Failure(failure.toDataError())
        }
    }

    private suspend fun executeOnline(request: suspend () -> Boolean): MemberAuthResult {
        return try {
            when (val tenant = tenantRepository.ensureTenant()) {
                TenantEnsureResult.Selected -> Unit
                is TenantEnsureResult.Failed -> return MemberAuthResult.Failure(tenant.error)
            }
            if (request()) {
                MemberAuthResult.Success
            } else {
                MemberAuthResult.Failure(DataError.Api(null, null))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberAuthResult.Failure(failure.toDataError())
        }
    }
}

/** Adapter used by Ktor's Auth plugin so refresh logic stays outside the UI and repositories. */
class MemberTokenRefresher(
    private val remote: MemberAuthRemoteDataSource,
    private val sessionManager: AppSessionManager,
) : AppTokenRefresher {
    private val mutex = Mutex()

    override suspend fun refresh(refreshToken: String): AppTokens? = mutex.withLock {
        val current = sessionManager.current().tokens
        if (current?.refreshToken != refreshToken) {
            return@withLock current
        }
        try {
            val tokens = remote.refresh(refreshToken).toAppTokens()
            sessionManager.updateTokens(tokens)
            tokens
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            sessionManager.clear()
            null
        }
    }
}

class MemberAuthCapabilitiesImpl(
    private val remote: MemberAuthRemoteDataSource,
    private val tenantRepository: AppTenantRepository,
) : MemberAuthCapabilities {
    override suspend fun socialAuthRedirect(
        type: Int,
        redirectUri: String,
    ): MemberCapabilityResult<String> = execute { remote.socialAuthRedirect(type, redirectUri) }

    override suspend fun createWeixinJsapiSignature(
        url: String,
    ): MemberCapabilityResult<MemberWeixinJsapiSignature> = execute {
        remote.createWeixinJsapiSignature(url).let {
            MemberWeixinJsapiSignature(
                appId = it.appId,
                nonceStr = it.nonceStr,
                timestamp = it.timestamp,
                url = it.url,
                signature = it.signature,
            )
        }
    }

    private suspend fun <T> execute(request: suspend () -> T): MemberCapabilityResult<T> {
        return try {
            when (val tenant = tenantRepository.ensureTenant()) {
                TenantEnsureResult.Selected -> Unit
                is TenantEnsureResult.Failed -> return MemberCapabilityResult.Failure(tenant.error)
            }
            MemberCapabilityResult.Success(request())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberCapabilityResult.Failure(failure.toDataError())
        }
    }
}

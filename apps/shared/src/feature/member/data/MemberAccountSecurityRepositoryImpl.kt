package im.hikaru.ruoyi.client.feature.member.data

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.domain.MemberAccountCommandResult
import im.hikaru.ruoyi.client.feature.member.domain.MemberAccountSecurityRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import im.hikaru.ruoyi.client.feature.system.domain.TenantEnsureResult
import im.hikaru.ruoyi.contracts.app.member.MemberResetPasswordRequest
import im.hikaru.ruoyi.contracts.app.member.MemberUpdateMobileByWeixinRequest
import im.hikaru.ruoyi.contracts.app.member.MemberUpdateMobileRequest
import im.hikaru.ruoyi.contracts.app.member.MemberUpdatePasswordRequest
import kotlinx.coroutines.CancellationException

class MemberAccountSecurityRepositoryImpl(
    private val remote: MemberProfileRemoteDataSource,
    private val sessionManager: AppSessionManager,
    private val tenantRepository: AppTenantRepository,
    private val profileRepository: MemberProfileRepository,
) : MemberAccountSecurityRepository {
    override suspend fun updateMobile(
        mobile: String,
        code: String,
        oldCode: String?,
    ): MemberAccountCommandResult = executeAuthenticated {
        remote.updateMobile(
            MemberUpdateMobileRequest(
                code = code,
                mobile = mobile,
                oldCode = oldCode,
            ),
        )
    }.also { result ->
        if (result == MemberAccountCommandResult.Success) profileRepository.refreshIfStale(force = true)
    }

    override suspend fun updateMobileByWeixin(code: String): MemberAccountCommandResult =
        executeAuthenticated {
            remote.updateMobileByWeixin(MemberUpdateMobileByWeixinRequest(code))
        }.also { result ->
            if (result == MemberAccountCommandResult.Success) profileRepository.refreshIfStale(force = true)
        }

    override suspend fun updatePassword(password: String, code: String): MemberAccountCommandResult =
        executeAuthenticated {
            remote.updatePassword(MemberUpdatePasswordRequest(password = password, code = code))
        }

    override suspend fun resetPassword(
        mobile: String,
        password: String,
        code: String,
    ): MemberAccountCommandResult = executePublic {
        remote.resetPassword(
            MemberResetPasswordRequest(
                password = password,
                code = code,
                mobile = mobile,
            ),
        )
    }

    private suspend fun executeAuthenticated(request: suspend () -> Boolean): MemberAccountCommandResult {
        if (!sessionManager.current().isAuthenticated) {
            return MemberAccountCommandResult.Failure(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        }
        return executePublic(request)
    }

    private suspend fun executePublic(request: suspend () -> Boolean): MemberAccountCommandResult {
        return try {
            when (val tenant = tenantRepository.ensureTenant()) {
                TenantEnsureResult.Selected -> Unit
                is TenantEnsureResult.Failed -> return MemberAccountCommandResult.Failure(tenant.error)
            }
            if (request()) {
                MemberAccountCommandResult.Success
            } else {
                MemberAccountCommandResult.Failure(DataError.Api(null, null))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            MemberAccountCommandResult.Failure(failure.toDataError())
        }
    }
}

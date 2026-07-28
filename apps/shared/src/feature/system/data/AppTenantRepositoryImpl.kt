package im.hikaru.ruoyi.client.feature.system.data

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.feature.system.data.local.AppTenantDao
import im.hikaru.ruoyi.client.feature.system.data.local.toEntity
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import im.hikaru.ruoyi.client.feature.system.domain.TenantEnsureResult
import kotlinx.coroutines.CancellationException

class AppTenantRepositoryImpl(
    private val remote: AppTenantRemoteDataSource,
    private val tenantState: AppTenantState,
    private val apiConfig: ApiConfig,
    private val tenantDao: AppTenantDao,
) : AppTenantRepository {
    override suspend fun ensureTenant(): TenantEnsureResult {
        if (tenantState.tenantId.value != null) return TenantEnsureResult.Selected
        val website = apiConfig.baseUrl
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
        return try {
            val tenant = remote.findByWebsite(website)
                ?: return TenantEnsureResult.Failed(DataError.Remote.NOT_FOUND)
            val entity = tenant.toEntity(website)
                ?: return TenantEnsureResult.Failed(
                    DataError.Validation(ValidationReason.INVALID_RESPONSE),
                )
            tenantDao.upsert(entity)
            tenantState.selectTenant(entity.tenantId)
            TenantEnsureResult.Selected
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val cached = tenantDao.getByWebsite(website)
            if (cached != null) {
                tenantState.selectTenant(cached.tenantId)
                TenantEnsureResult.Selected
            } else {
                TenantEnsureResult.Failed(failure.toDataError())
            }
        }
    }
}

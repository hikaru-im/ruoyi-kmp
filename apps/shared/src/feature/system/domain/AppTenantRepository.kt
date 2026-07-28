package im.hikaru.ruoyi.client.feature.system.domain

import im.hikaru.ruoyi.client.core.error.DataError

sealed interface TenantEnsureResult {
    data object Selected : TenantEnsureResult
    data class Failed(val error: DataError) : TenantEnsureResult
}

interface AppTenantRepository {
    suspend fun ensureTenant(): TenantEnsureResult
}

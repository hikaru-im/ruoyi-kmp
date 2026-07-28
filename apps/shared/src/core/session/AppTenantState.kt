package im.hikaru.ruoyi.client.core.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface AppTenantStore {
    fun read(): Long?

    fun write(tenantId: Long?)
}

class AppTenantState(
    initialTenantId: Long?,
    private val store: AppTenantStore? = null,
) {
    private val mutableTenantId = MutableStateFlow(store?.read() ?: initialTenantId)

    val tenantId: StateFlow<Long?> = mutableTenantId.asStateFlow()

    fun selectTenant(tenantId: Long?) {
        mutableTenantId.value = tenantId
        store?.write(tenantId)
    }
}

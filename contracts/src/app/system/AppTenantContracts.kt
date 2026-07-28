package im.hikaru.ruoyi.contracts.app.system

import kotlinx.serialization.Serializable

@Serializable
data class AppTenantResponse(
    val id: Long? = null,
    val name: String? = null,
)

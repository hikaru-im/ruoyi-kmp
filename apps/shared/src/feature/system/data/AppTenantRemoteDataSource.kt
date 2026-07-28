package im.hikaru.ruoyi.client.feature.system.data

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.system.AppTenantResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter

class AppTenantRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) {
    suspend fun findByWebsite(website: String): AppTenantResponse? {
        return client
            .get("${apiConfig.baseUrl.trimEnd('/')}/app-api/system/tenant/get-by-website") {
                parameter("website", website)
            }
            .requireApiData<AppTenantResponse?>()
    }
}

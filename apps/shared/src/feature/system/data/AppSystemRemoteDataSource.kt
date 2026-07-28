package im.hikaru.ruoyi.client.feature.system.data

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.system.AppAreaNodeResponse
import im.hikaru.ruoyi.contracts.app.system.AppDictDataResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter

class AppSystemRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) {
    suspend fun areaTree(): List<AppAreaNodeResponse> = client
        .get(url("/app-api/system/area/tree"))
        .requireApiData()

    suspend fun dictData(type: String): List<AppDictDataResponse> = client
        .get(url("/app-api/system/dict-data/type")) {
            parameter("type", type)
        }
        .requireApiData()

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"
}

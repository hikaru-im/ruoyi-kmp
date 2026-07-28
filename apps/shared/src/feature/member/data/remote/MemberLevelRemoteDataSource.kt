package im.hikaru.ruoyi.client.feature.member.data.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.member.MemberLevelResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.get

class MemberLevelRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) {
    suspend fun fetchLevels(tenantId: Long): List<MemberLevelResponse> {
        return client
            .get("${apiConfig.baseUrl.trimEnd('/')}/app-api/member/level/list")
            .requireApiData<List<MemberLevelResponse>>()
    }
}

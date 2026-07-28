package im.hikaru.ruoyi.client.core.sync.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.sync.SyncChangesResponse
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

class SyncRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) : SyncRemoteGateway {
    override suspend fun submit(request: SyncCommandBatchRequest): SyncCommandBatchResponse = client
        .post(url("/app-api/sync/commands")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData()

    override suspend fun changes(
        resource: String,
        cursor: Long,
        limit: Int,
    ): SyncChangesResponse = client
        .get(url("/app-api/sync/changes")) {
            parameter("resource", resource)
            parameter("cursor", cursor)
            parameter("limit", limit)
        }
        .requireApiData()

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"
}

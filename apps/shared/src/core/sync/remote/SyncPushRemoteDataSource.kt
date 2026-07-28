package im.hikaru.ruoyi.client.core.sync.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.sync.SyncPushDeviceRequest
import im.hikaru.ruoyi.contracts.sync.SyncPushDeviceUnregisterRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

class SyncPushRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) : SyncPushRegistrationGateway {
    override suspend fun register(request: SyncPushDeviceRequest) {
        client.post(url("/app-api/sync/push-devices/register")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }.requireApiData<Boolean>()
    }

    override suspend fun unregister(token: String) {
        client.post(url("/app-api/sync/push-devices/unregister")) {
            contentType(ContentType.Application.Json)
            setBody(SyncPushDeviceUnregisterRequest(token))
        }.requireApiData<Boolean>()
    }

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"
}

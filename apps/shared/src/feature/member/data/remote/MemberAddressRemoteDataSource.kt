package im.hikaru.ruoyi.client.feature.member.data.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.member.MemberAddressCreateRequest
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressUpdateRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

interface MemberAddressRemoteGateway {
    suspend fun list(): List<MemberAddressResponse>

    suspend fun get(id: Long): MemberAddressResponse

    suspend fun getDefault(): MemberAddressResponse

    suspend fun create(request: MemberAddressCreateRequest): Long

    suspend fun update(request: MemberAddressUpdateRequest): Boolean

    suspend fun delete(id: Long): Boolean
}

class MemberAddressRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) : MemberAddressRemoteGateway {
    override suspend fun list(): List<MemberAddressResponse> = client
        .get(url("/app-api/member/address/list"))
        .requireApiData()

    override suspend fun get(id: Long): MemberAddressResponse = client
        .get(url("/app-api/member/address/get")) { parameter("id", id) }
        .requireApiData()

    override suspend fun getDefault(): MemberAddressResponse = client
        .get(url("/app-api/member/address/get-default"))
        .requireApiData()

    override suspend fun create(request: MemberAddressCreateRequest): Long = client
        .post(url("/app-api/member/address/create")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData()

    override suspend fun update(request: MemberAddressUpdateRequest): Boolean = client
        .put(url("/app-api/member/address/update")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData()

    override suspend fun delete(id: Long): Boolean = client
        .delete(url("/app-api/member/address/delete")) { parameter("id", id) }
        .requireApiData()

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"
}

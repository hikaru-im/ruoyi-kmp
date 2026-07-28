package im.hikaru.ruoyi.client.feature.member.data.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberResetPasswordRequest
import im.hikaru.ruoyi.contracts.app.member.MemberUpdateMobileByWeixinRequest
import im.hikaru.ruoyi.contracts.app.member.MemberUpdateMobileRequest
import im.hikaru.ruoyi.contracts.app.member.MemberUpdatePasswordRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

interface MemberProfileRemoteGateway {
    suspend fun fetchProfile(): MemberProfileResponse
}

class MemberProfileRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) : MemberProfileRemoteGateway {
    override suspend fun fetchProfile(): MemberProfileResponse {
        return client
            .get("${apiConfig.baseUrl.trimEnd('/')}/app-api/member/user/get")
            .requireApiData<MemberProfileResponse>()
    }

    suspend fun updateMobile(request: MemberUpdateMobileRequest): Boolean = putCommand(
        path = "/app-api/member/user/update-mobile",
        request = request,
    )

    suspend fun updateMobileByWeixin(request: MemberUpdateMobileByWeixinRequest): Boolean = putCommand(
        path = "/app-api/member/user/update-mobile-by-weixin",
        request = request,
    )

    suspend fun updatePassword(request: MemberUpdatePasswordRequest): Boolean = putCommand(
        path = "/app-api/member/user/update-password",
        request = request,
    )

    suspend fun resetPassword(request: MemberResetPasswordRequest): Boolean = putCommand(
        path = "/app-api/member/user/reset-password",
        request = request,
    )

    private suspend inline fun <reified T> putCommand(path: String, request: T): Boolean = client
        .put("${apiConfig.baseUrl.trimEnd('/')}$path") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData<Boolean>()
}

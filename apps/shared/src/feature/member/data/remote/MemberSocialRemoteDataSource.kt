package im.hikaru.ruoyi.client.feature.member.data.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.member.MemberSocialSubscribeTemplateResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSocialUserBindRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSocialUserResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSocialUserUnbindRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSocialWxaQrcodeRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

class MemberSocialRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) {
    suspend fun get(type: Int): MemberSocialUserResponse = client
        .get(url("/app-api/member/social-user/get")) {
            parameter("type", type)
        }
        .requireApiData()

    suspend fun bind(request: MemberSocialUserBindRequest): String = client
        .post(url("/app-api/member/social-user/bind")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData()

    suspend fun unbind(request: MemberSocialUserUnbindRequest): Boolean = client
        .delete(url("/app-api/member/social-user/unbind")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData()

    suspend fun subscribeTemplates(): List<MemberSocialSubscribeTemplateResponse> = client
        .get(url("/app-api/member/social-user/get-subscribe-template-list"))
        .requireApiData()

    suspend fun wxaQrcode(request: MemberSocialWxaQrcodeRequest): String = client
        .post(url("/app-api/member/social-user/wxa-qrcode")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        .requireApiData()

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"
}

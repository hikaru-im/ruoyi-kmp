package im.hikaru.ruoyi.client.feature.member.data.auth

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.AppApiException
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokens
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.contracts.app.member.MemberAuthLoginResponse
import im.hikaru.ruoyi.contracts.app.member.MemberPasswordLoginRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSmsLoginRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSmsSendRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSmsValidateRequest
import im.hikaru.ruoyi.contracts.app.member.MemberSocialLoginRequest
import im.hikaru.ruoyi.contracts.app.member.MemberWeixinJsapiSignatureResponse
import im.hikaru.ruoyi.contracts.app.member.MemberWeixinMiniAppLoginRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType

class MemberAuthRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
    private val tenantState: AppTenantState,
) {
    suspend fun login(mobile: String, password: String): MemberAuthLoginResponse =
        postLogin("/app-api/member/auth/login", MemberPasswordLoginRequest(mobile, password))

    suspend fun smsLogin(mobile: String, code: String): MemberAuthLoginResponse =
        postLogin("/app-api/member/auth/sms-login", MemberSmsLoginRequest(mobile, code))

    suspend fun socialLogin(type: Int, code: String, state: String): MemberAuthLoginResponse =
        postLogin(
            "/app-api/member/auth/social-login",
            MemberSocialLoginRequest(type = type, code = code, state = state),
        )

    suspend fun weixinMiniAppLogin(
        phoneCode: String,
        loginCode: String,
        state: String,
    ): MemberAuthLoginResponse = postLogin(
        "/app-api/member/auth/weixin-mini-app-login",
        MemberWeixinMiniAppLoginRequest(
            phoneCode = phoneCode,
            loginCode = loginCode,
            state = state,
        ),
    )

    suspend fun socialAuthRedirect(type: Int, redirectUri: String): String {
        requireTenant()
        return client
            .get(url("/app-api/member/auth/social-auth-redirect")) {
                parameter("type", type)
                parameter("redirectUri", redirectUri)
            }
            .requireApiData()
    }

    suspend fun createWeixinJsapiSignature(pageUrl: String): MemberWeixinJsapiSignatureResponse {
        requireTenant()
        return client
            .post(this.url("/app-api/member/auth/create-weixin-jsapi-signature")) {
                parameter("url", pageUrl)
            }
            .requireApiData()
    }

    suspend fun sendSmsCode(mobile: String?, scene: Int): Boolean {
        requireTenant()
        return client
            .post(url("/app-api/member/auth/send-sms-code")) {
                contentType(ContentType.Application.Json)
                setBody(MemberSmsSendRequest(mobile = mobile, scene = scene))
            }
            .requireApiData()
    }

    suspend fun validateSmsCode(mobile: String?, scene: Int, code: String): Boolean {
        requireTenant()
        return client
            .post(url("/app-api/member/auth/validate-sms-code")) {
                contentType(ContentType.Application.Json)
                setBody(
                    MemberSmsValidateRequest(
                        mobile = mobile,
                        scene = scene,
                        code = code,
                    ),
                )
            }
            .requireApiData()
    }

    suspend fun refresh(refreshToken: String): MemberAuthLoginResponse {
        requireTenant()
        return client
            .post(url("/app-api/member/auth/refresh-token")) {
                parameter("refreshToken", refreshToken)
            }
            .requireApiData()
    }

    suspend fun logout(accessToken: String) {
        requireTenant()
        client
            .post(url("/app-api/member/auth/logout")) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
            .requireApiData<Boolean>()
    }

    private suspend inline fun <reified T> postLogin(
        path: String,
        request: T,
    ): MemberAuthLoginResponse {
        return client
            .post(url(path)) {
                requireTenant()
                contentType(ContentType.Application.Json)
                setBody(request)
            }
            .requireApiData()
    }

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"

    private fun requireTenant() {
        if (tenantState.tenantId.value == null) {
            throw AppApiException(
                code = null,
                message = "Tenant is required",
                error = DataError.Validation(im.hikaru.ruoyi.client.core.error.ValidationReason.TENANT_REQUIRED),
            )
        }
    }
}

internal fun MemberAuthLoginResponse.toAppTokens(): AppTokens {
    val access = accessToken?.takeIf(String::isNotBlank)
        ?: throw AppApiException(
            code = null,
            message = "Login response did not include an access token",
            error = DataError.Validation(im.hikaru.ruoyi.client.core.error.ValidationReason.INVALID_RESPONSE),
        )
    return AppTokens(
        accessToken = access,
        refreshToken = refreshToken?.takeIf(String::isNotBlank),
        expiresAt = expiresTime,
    )
}

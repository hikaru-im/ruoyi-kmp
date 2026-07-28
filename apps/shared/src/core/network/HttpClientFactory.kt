package im.hikaru.ruoyi.client.core.network

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppTokenRefresher
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

const val RAW_HTTP_CLIENT = "raw-api-http-client"

fun <T : HttpClientEngineConfig> createApiHttpClient(
    engineFactory: HttpClientEngineFactory<T>,
    tenantState: AppTenantState,
    sessionManager: AppSessionManager? = null,
    tokenRefresher: AppTokenRefresher? = null,
): HttpClient = HttpClient(engineFactory) {
    install(dynamicTenantHeaderPlugin(tenantState))
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            },
        )
    }
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 15_000
        socketTimeoutMillis = 15_000
    }
    install(WebSockets)
    if (sessionManager != null && tokenRefresher != null) {
        install(Auth) {
            bearer {
                sendWithoutRequest { true }
                loadTokens {
                    sessionManager.current().tokens?.let { tokens ->
                        BearerTokens(tokens.accessToken, tokens.refreshToken.orEmpty())
                    }
                }
                refreshTokens {
                    val refreshToken = oldTokens?.refreshToken?.takeIf(String::isNotBlank)
                        ?: return@refreshTokens null
                    tokenRefresher.refresh(refreshToken)?.let { tokens ->
                        BearerTokens(tokens.accessToken, tokens.refreshToken.orEmpty())
                    }
                }
            }
        }
    }
    expectSuccess = false
}

private fun dynamicTenantHeaderPlugin(tenantState: AppTenantState) =
    createClientPlugin("DynamicTenantHeader") {
        onRequest { request, _ ->
            tenantState.tenantId.value?.let { tenantId ->
                request.headers.remove(TENANT_ID_HEADER)
                request.headers.append(TENANT_ID_HEADER, tenantId.toString())
            }
        }
    }

class AppApiException(
    val code: Int?,
    override val message: String,
    error: DataError = DataError.Api(code, message),
) : DataException(error, message)

package im.hikaru.ruoyi.client.core.sync.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.TENANT_ID_HEADER
import im.hikaru.ruoyi.client.core.session.AppSession
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.sync.SyncWakeupMonitor
import im.hikaru.ruoyi.contracts.sync.SYNC_CHANGE_NOTIFICATION_TYPE
import im.hikaru.ruoyi.contracts.sync.SyncChangeNotification
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
class WebSocketSyncWakeupMonitor(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
    tenantState: AppTenantState,
    sessionManager: AppSessionManager,
    private val waitBeforeReconnect: suspend (Long) -> Unit = { delay(it) },
) : SyncWakeupMonitor {
    override val notifications: Flow<SyncChangeNotification> = combine(
        tenantState.tenantId,
        sessionManager.session,
        ::connectionCredentials,
    )
        .distinctUntilChanged()
        .flatMapLatest { credentials ->
            credentials?.let(::observeConnection) ?: emptyFlow()
        }

    private fun observeConnection(credentials: ConnectionCredentials): Flow<SyncChangeNotification> = flow {
        var retryDelayMillis = INITIAL_RECONNECT_DELAY_MILLIS
        while (currentCoroutineContext().isActive) {
            try {
                client.webSocket(
                    urlString = syncWebSocketUrl(apiConfig.baseUrl),
                    request = {
                        header(HttpHeaders.Authorization, "Bearer ${credentials.accessToken}")
                        header(TENANT_ID_HEADER, credentials.tenantId.toString())
                    },
                ) {
                    retryDelayMillis = INITIAL_RECONNECT_DELAY_MILLIS
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        decodeSyncChangeNotification(frame.readText())?.let { emit(it) }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // The periodic scheduler and foreground trigger remain the delivery fallback.
            }
            waitBeforeReconnect(retryDelayMillis)
            retryDelayMillis = (retryDelayMillis * 2).coerceAtMost(MAX_RECONNECT_DELAY_MILLIS)
        }
    }
}

private data class ConnectionCredentials(
    val tenantId: Long,
    val userId: Long,
    val accessToken: String,
)

private fun connectionCredentials(tenantId: Long?, session: AppSession): ConnectionCredentials? {
    val token = session.tokens?.accessToken?.takeIf(String::isNotBlank) ?: return null
    val userId = session.user?.id ?: return null
    return tenantId?.let { ConnectionCredentials(it, userId, token) }
}

@Serializable
private data class WebSocketEnvelope(
    val type: String? = null,
    val content: String? = null,
)

internal fun decodeSyncChangeNotification(payload: String): SyncChangeNotification? {
    if (payload == "pong") return null
    val envelope = runCatching {
        SYNC_WAKEUP_JSON.decodeFromString<WebSocketEnvelope>(payload)
    }.getOrNull() ?: return null
    if (envelope.type != SYNC_CHANGE_NOTIFICATION_TYPE) return null
    val content = envelope.content ?: return null
    return runCatching {
        SYNC_WAKEUP_JSON.decodeFromString<SyncChangeNotification>(content)
    }.getOrNull()?.takeIf { notification ->
        val cursor = notification.cursor
        notification.resource.isNotBlank() && (cursor == null || cursor >= 0)
    }
}

internal fun syncWebSocketUrl(baseUrl: String): String {
    val source = Url(baseUrl)
    val protocol = when (source.protocol) {
        URLProtocol.HTTP -> URLProtocol.WS
        URLProtocol.HTTPS -> URLProtocol.WSS
        URLProtocol.WS, URLProtocol.WSS -> source.protocol
        else -> error("Unsupported API URL protocol: ${source.protocol.name}")
    }
    return URLBuilder(source).apply {
        this.protocol = protocol
        pathSegments = SYNC_WEBSOCKET_PATH_SEGMENTS
        parameters.clear()
        fragment = ""
    }.buildString()
}

private val SYNC_WAKEUP_JSON = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

private val SYNC_WEBSOCKET_PATH_SEGMENTS = listOf("infra", "ws")
private const val INITIAL_RECONNECT_DELAY_MILLIS = 1_000L
private const val MAX_RECONNECT_DELAY_MILLIS = 30_000L

package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.sync.remote.SyncPushRegistrationGateway
import im.hikaru.ruoyi.contracts.sync.SYNC_CHANGE_NOTIFICATION_TYPE
import im.hikaru.ruoyi.contracts.sync.SyncChangeNotification
import im.hikaru.ruoyi.contracts.sync.SyncPushDeviceRequest
import im.hikaru.ruoyi.contracts.sync.SyncPushPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

fun interface SystemPushWakeup {
    fun requestSync()
}

/** Owns the active device token and keeps it assigned to the current tenant/member scope. */
class SystemPushCoordinator(
    private val registrationGateway: SyncPushRegistrationGateway,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
    private val wakeup: SystemPushWakeup,
    private val applicationScope: CoroutineScope,
    private val waitBeforeRegistrationRetry: suspend (Long) -> Unit = { delay(it) },
) {
    private val device = MutableStateFlow<SystemPushDevice?>(null)
    private var registrationJob: Job? = null

    fun start() {
        if (registrationJob != null) return
        registrationJob = applicationScope.launch {
            combine(
                tenantState.tenantId,
                sessionManager.session,
                device,
            ) { tenantId, session, currentDevice ->
                val userId = session.user?.id
                if (tenantId == null || userId == null || !session.isAuthenticated || currentDevice == null) {
                    null
                } else {
                    SystemPushRegistration(
                        tenantId = tenantId,
                        userId = userId,
                        device = currentDevice,
                    )
                }
            }
                .distinctUntilChanged()
                .collectLatest { registration ->
                    registration?.let { registerUntilSuccessful(it.device) }
                }
        }
    }

    fun updateDeviceToken(platform: SyncPushPlatform, token: String) {
        token.trim().takeIf { it.isNotEmpty() && it.length <= MAX_PUSH_TOKEN_LENGTH }
            ?.let { device.value = SystemPushDevice(platform, it) }
    }

    fun handleNotification(type: String?, resource: String?, cursor: String?): Boolean {
        decodeSystemPushNotification(type, resource, cursor) ?: return false
        wakeup.requestSync()
        return true
    }

    suspend fun unregisterCurrentDevice() {
        val current = device.value ?: return
        registrationGateway.unregister(current.token)
    }

    fun stop() {
        registrationJob?.cancel()
        registrationJob = null
    }

    private suspend fun registerUntilSuccessful(current: SystemPushDevice) {
        var retryDelayMillis = INITIAL_REGISTRATION_RETRY_MILLIS
        while (true) {
            try {
                registrationGateway.register(
                    SyncPushDeviceRequest(
                        token = current.token,
                        platform = current.platform,
                    ),
                )
                return
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                waitBeforeRegistrationRetry(retryDelayMillis)
                retryDelayMillis = (retryDelayMillis * 2).coerceAtMost(MAX_REGISTRATION_RETRY_MILLIS)
            }
        }
    }
}

internal fun decodeSystemPushNotification(
    type: String?,
    resource: String?,
    cursor: String?,
): SyncChangeNotification? {
    if (type != SYNC_CHANGE_NOTIFICATION_TYPE) return null
    val normalizedResource = resource?.trim()?.takeIf { it.isNotEmpty() && it.length <= 64 } ?: return null
    val normalizedCursor = cursor?.let { value ->
        value.toLongOrNull()?.takeIf { it >= 0L } ?: return null
    }
    return SyncChangeNotification(normalizedResource, normalizedCursor)
}

private data class SystemPushDevice(
    val platform: SyncPushPlatform,
    val token: String,
)

private data class SystemPushRegistration(
    val tenantId: Long,
    val userId: Long,
    val device: SystemPushDevice,
)

private const val MAX_PUSH_TOKEN_LENGTH = 512
private const val INITIAL_REGISTRATION_RETRY_MILLIS = 1_000L
private const val MAX_REGISTRATION_RETRY_MILLIS = 30_000L

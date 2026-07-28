package im.hikaru.ruoyi.client.core.network

import java.net.NetworkInterface
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

class JvmNetworkMonitor(
    private val intervalMillis: Long = DEFAULT_JVM_NETWORK_POLL_INTERVAL_MILLIS,
    private val probe: () -> NetworkAvailability = ::currentJvmNetworkAvailability,
) : NetworkMonitor {
    init {
        require(intervalMillis > 0)
    }

    override val availability: Flow<NetworkAvailability> = flow {
        while (currentCoroutineContext().isActive) {
            emit(runCatching(probe).getOrDefault(NetworkAvailability.Unknown))
            delay(intervalMillis)
        }
    }.distinctUntilChanged()
}

internal fun currentJvmNetworkAvailability(): NetworkAvailability = try {
    val interfaces = NetworkInterface.getNetworkInterfaces()
        ?: return NetworkAvailability.Unavailable
    if (interfaces.asSequence().any { network -> network.isUp && !network.isLoopback }) {
        NetworkAvailability.Available
    } else {
        NetworkAvailability.Unavailable
    }
} catch (_: Exception) {
    NetworkAvailability.Unknown
}

const val DEFAULT_JVM_NETWORK_POLL_INTERVAL_MILLIS: Long = 5_000L

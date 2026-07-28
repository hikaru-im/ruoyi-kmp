package im.hikaru.ruoyi.client.core.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

enum class NetworkAvailability {
    Unknown,
    Unavailable,
    Available,
}

interface NetworkMonitor {
    val availability: Flow<NetworkAvailability>
}

object UnknownNetworkMonitor : NetworkMonitor {
    override val availability: Flow<NetworkAvailability> = flowOf(NetworkAvailability.Unknown)
}

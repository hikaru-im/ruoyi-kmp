package im.hikaru.ruoyi.client.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    override val availability: Flow<NetworkAvailability> = callbackFlow {
        fun publishCurrentAvailability() {
            trySend(connectivityManager.currentAvailability())
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                publishCurrentAvailability()
            }

            override fun onLost(network: Network) {
                publishCurrentAvailability()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                publishCurrentAvailability()
            }

            override fun onUnavailable() {
                publishCurrentAvailability()
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        publishCurrentAvailability()
        connectivityManager.registerNetworkCallback(request, callback)
        awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()
}

private fun ConnectivityManager.currentAvailability(): NetworkAvailability {
    val capabilities = activeNetwork?.let(::getNetworkCapabilities)
    return if (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true) {
        NetworkAvailability.Available
    } else {
        NetworkAvailability.Unavailable
    }
}

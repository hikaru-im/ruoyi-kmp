package im.hikaru.ruoyi.client.core.sync.remote

import im.hikaru.ruoyi.contracts.sync.SyncPushDeviceRequest

interface SyncPushRegistrationGateway {
    suspend fun register(request: SyncPushDeviceRequest)

    suspend fun unregister(token: String)
}

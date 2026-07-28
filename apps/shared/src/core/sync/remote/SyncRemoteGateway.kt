package im.hikaru.ruoyi.client.core.sync.remote

import im.hikaru.ruoyi.contracts.sync.SyncChangesResponse
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchResponse

interface SyncRemoteGateway {
    suspend fun submit(request: SyncCommandBatchRequest): SyncCommandBatchResponse

    suspend fun changes(resource: String, cursor: Long, limit: Int): SyncChangesResponse
}

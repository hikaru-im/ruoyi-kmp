package im.hikaru.ruoyi.client.core.sync.remote

import im.hikaru.contracts.sync.SyncChangesResponse
import im.hikaru.contracts.sync.SyncCommandBatchRequest
import im.hikaru.contracts.sync.SyncCommandBatchResponse

interface SyncRemoteGateway {
    suspend fun submit(request: SyncCommandBatchRequest): SyncCommandBatchResponse

    suspend fun changes(resource: String, cursor: Long, limit: Int): SyncChangesResponse
}

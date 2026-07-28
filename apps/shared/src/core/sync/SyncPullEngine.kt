package im.hikaru.ruoyi.client.core.sync

import androidx.room3.withWriteTransaction
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.local.SyncCursorDao
import im.hikaru.ruoyi.client.core.sync.local.SyncCursorEntity
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangesResponse

fun interface PreparedSyncReset {
    /** Called inside the same Room transaction that advances the reset cursor. */
    suspend fun apply(): Boolean
}

interface SyncPullHandler {
    val resource: String

    /** Return false to keep the cursor immediately before this change. */
    suspend fun apply(scope: OutboxScope, change: SyncChange): Boolean

    /** Fetch and validate a full resource snapshot without holding a Room transaction. */
    suspend fun prepareReset(scope: OutboxScope): PreparedSyncReset
}

data class SyncPullResult(
    val appliedChanges: Int = 0,
    val blockedResources: Int = 0,
    val rebuiltResources: Int = 0,
)

class SyncPullEngine(
    private val database: AppDatabase,
    private val cursorDao: SyncCursorDao,
    private val remote: SyncRemoteGateway,
    handlers: List<SyncPullHandler>,
) {
    private val handlersByResource = handlers.associateBy { it.resource }.also { indexed ->
        require(indexed.size == handlers.size) { "Only one pull handler may own a resource" }
    }

    suspend fun run(
        scope: OutboxScope,
        pageSize: Int = 100,
        maxPagesPerResource: Int = 10,
    ): SyncPullResult {
        var result = SyncPullResult()
        for ((resource, handler) in handlersByResource) {
            var pages = 0
            while (pages < maxPagesPerResource) {
                pages += 1
                val cursor = cursorDao.get(scope.tenantId, scope.userId, resource) ?: 0L
                val response = remote.changes(resource, cursor, pageSize)
                validateResponse(resource, cursor, response)
                if (response.resetRequired) {
                    val resetCursor = requireNotNull(response.resetCursor)
                    val preparedReset = handler.prepareReset(scope)
                    val rebuilt = database.withWriteTransaction {
                        if (!preparedReset.apply()) {
                            false
                        } else {
                            cursorDao.upsert(
                                SyncCursorEntity(scope.tenantId, scope.userId, resource, resetCursor),
                            )
                            true
                        }
                    }
                    if (!rebuilt) {
                        result = result.copy(blockedResources = result.blockedResources + 1)
                        break
                    }
                    result = result.copy(rebuiltResources = result.rebuiltResources + 1)
                    continue
                }
                if (response.items.isEmpty()) break

                val applied = database.withWriteTransaction {
                    var nextCursor = cursor
                    var count = 0
                    for (change in response.items) {
                        if (!handler.apply(scope, change)) break
                        nextCursor = change.cursor
                        count += 1
                    }
                    if (nextCursor != cursor) {
                        cursorDao.upsert(SyncCursorEntity(scope.tenantId, scope.userId, resource, nextCursor))
                    }
                    count
                }
                result = result.copy(appliedChanges = result.appliedChanges + applied)
                if (applied < response.items.size) {
                    result = result.copy(blockedResources = result.blockedResources + 1)
                    break
                }
                if (!response.hasMore) break
            }
        }
        return result
    }

    private fun validateResponse(
        resource: String,
        cursor: Long,
        response: SyncChangesResponse,
    ) {
        if (response.resetRequired) {
            val resetCursor = response.resetCursor
            if (resetCursor == null || resetCursor < 0 || response.nextCursor != resetCursor ||
                response.items.isNotEmpty() || response.hasMore
            ) {
                invalidResponse("Invalid sync reset response")
            }
            return
        }
        if (response.resetCursor != null) invalidResponse("Unexpected sync reset cursor")

        var previous = cursor
        response.items.forEach { change ->
            if (change.resource != resource || change.cursor <= previous) {
                invalidResponse("Sync change cursor is not strictly increasing")
            }
            previous = change.cursor
        }
        if (response.nextCursor != previous || response.items.isEmpty() && response.hasMore) {
            invalidResponse("Sync change page metadata is inconsistent")
        }
    }

    private fun invalidResponse(message: String): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        message,
    )
}

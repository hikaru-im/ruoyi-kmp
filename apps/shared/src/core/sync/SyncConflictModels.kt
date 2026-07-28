package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.error.DataError

data class SyncConflict(
    val commandId: String,
    val tenantId: Long,
    val userId: Long,
    val aggregateType: String,
    val aggregateId: String?,
    val operation: String,
    val localPayload: String,
    val baseVersion: Long?,
    val serverVersion: Long?,
    val serverPayload: String?,
    val reason: String,
    val createdAt: Long,
    val resolution: SyncConflictResolution? = null,
    val resolvedAt: Long? = null,
    val replacementCommandId: String? = null,
)

enum class SyncConflictResolution(val storageValue: String) {
    KeepLocal("KEEP_LOCAL"),
    UseServer("USE_SERVER"),
    ;

    companion object {
        fun fromStorage(value: String): SyncConflictResolution = entries
            .firstOrNull { it.storageValue == value }
            ?: error("Unknown conflict resolution: $value")
    }
}

sealed interface SyncConflictResolutionOutcome {
    data class Resolved(val replacementCommandId: String? = null) : SyncConflictResolutionOutcome
    data object NotFound : SyncConflictResolutionOutcome
    data class Failed(val error: DataError) : SyncConflictResolutionOutcome
}

interface SyncConflictHandler {
    fun supports(conflict: SyncConflict): Boolean

    suspend fun applyLocal(conflict: SyncConflict)

    suspend fun applyServer(conflict: SyncConflict)
}

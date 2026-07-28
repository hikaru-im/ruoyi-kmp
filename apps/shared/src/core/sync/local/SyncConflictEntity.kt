package im.hikaru.ruoyi.client.core.sync.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictResolution

@Entity(
    tableName = "sync_conflicts",
    primaryKeys = ["command_id"],
    indices = [
        Index(
            name = "idx_sync_conflict_scope_open",
            value = ["tenant_id", "user_id", "resolved_at"],
        ),
        Index(
            name = "idx_sync_conflict_aggregate",
            value = ["aggregate_type", "aggregate_id", "resolved_at"],
        ),
    ],
)
data class SyncConflictEntity(
    @ColumnInfo(name = "command_id") val commandId: String,
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "aggregate_type") val aggregateType: String,
    @ColumnInfo(name = "aggregate_id") val aggregateId: String?,
    val operation: String,
    @ColumnInfo(name = "local_payload") val localPayload: String,
    @ColumnInfo(name = "base_version") val baseVersion: Long?,
    @ColumnInfo(name = "server_version") val serverVersion: Long?,
    @ColumnInfo(name = "server_payload") val serverPayload: String?,
    val reason: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val resolution: String?,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long?,
    @ColumnInfo(name = "replacement_command_id") val replacementCommandId: String?,
)

fun SyncConflictEntity.toDomain(): SyncConflict = SyncConflict(
    commandId = commandId,
    tenantId = tenantId,
    userId = userId,
    aggregateType = aggregateType,
    aggregateId = aggregateId,
    operation = operation,
    localPayload = localPayload,
    baseVersion = baseVersion,
    serverVersion = serverVersion,
    serverPayload = serverPayload,
    reason = reason,
    createdAt = createdAt,
    resolution = resolution?.let(SyncConflictResolution::fromStorage),
    resolvedAt = resolvedAt,
    replacementCommandId = replacementCommandId,
)

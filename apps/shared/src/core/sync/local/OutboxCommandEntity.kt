package im.hikaru.ruoyi.client.core.sync.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import im.hikaru.ruoyi.client.core.sync.OutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxStatus

@Entity(
    tableName = "outbox_commands",
    primaryKeys = ["command_id"],
    indices = [
        Index(
            name = "idx_outbox_scope_ready",
            value = ["tenant_id", "user_id", "status", "next_retry_at"],
        ),
        Index(
            name = "idx_outbox_aggregate",
            value = ["aggregate_type", "aggregate_id"],
        ),
    ],
)
data class OutboxCommandEntity(
    @ColumnInfo(name = "command_id") val commandId: String,
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "aggregate_type") val aggregateType: String,
    @ColumnInfo(name = "aggregate_id") val aggregateId: String?,
    val operation: String,
    val payload: String,
    @ColumnInfo(name = "base_version") val baseVersion: Long?,
    val status: String,
    @ColumnInfo(name = "retry_count") val retryCount: Int,
    @ColumnInfo(name = "next_retry_at") val nextRetryAt: Long,
    @ColumnInfo(name = "last_error") val lastError: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

data class OutboxStatusCount(
    val status: String,
    val count: Long,
)

fun OutboxCommandEntity.toDomain(): OutboxCommand = OutboxCommand(
    commandId = commandId,
    tenantId = tenantId,
    userId = userId,
    aggregateType = aggregateType,
    aggregateId = aggregateId,
    operation = operation,
    payload = payload,
    baseVersion = baseVersion,
    status = OutboxStatus.fromStorage(status),
    retryCount = retryCount,
    nextRetryAt = nextRetryAt,
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

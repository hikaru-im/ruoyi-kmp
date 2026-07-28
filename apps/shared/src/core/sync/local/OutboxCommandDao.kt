package im.hikaru.ruoyi.client.core.sync.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxCommandDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(command: OutboxCommandEntity)

    @Query("SELECT * FROM outbox_commands WHERE command_id = :commandId LIMIT 1")
    suspend fun get(commandId: String): OutboxCommandEntity?

    @Query(
        "SELECT COUNT(*) FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND aggregate_type = :aggregateType AND aggregate_id = :aggregateId " +
            "AND status IN ('PENDING', 'RUNNING', 'RETRY', 'CONFLICT')",
    )
    suspend fun countActiveForAggregate(
        tenantId: Long,
        userId: Long,
        aggregateType: String,
        aggregateId: String,
    ): Int

    @Query(
        "SELECT * FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND aggregate_type = :aggregateType AND aggregate_id = :aggregateId " +
            "AND status IN ('PENDING', 'RUNNING', 'RETRY', 'CONFLICT') " +
            "ORDER BY created_at ASC, command_id ASC LIMIT 1",
    )
    suspend fun findActiveForAggregate(
        tenantId: Long,
        userId: Long,
        aggregateType: String,
        aggregateId: String,
    ): OutboxCommandEntity?

    @Query(
        "SELECT * FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND aggregate_type = :aggregateType AND aggregate_id = :aggregateId " +
            "AND status IN ('PENDING', 'RUNNING', 'RETRY', 'CONFLICT') " +
            "ORDER BY created_at ASC, command_id ASC LIMIT 1",
    )
    fun observeActiveForAggregate(
        tenantId: Long,
        userId: Long,
        aggregateType: String,
        aggregateId: String,
    ): Flow<OutboxCommandEntity?>

    @Query(
        "SELECT DISTINCT aggregate_id FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND aggregate_type = :aggregateType AND aggregate_id IS NOT NULL " +
            "AND status IN ('PENDING', 'RUNNING', 'RETRY', 'CONFLICT')",
    )
    suspend fun findActiveAggregateIds(
        tenantId: Long,
        userId: Long,
        aggregateType: String,
    ): List<String>

    @Query(
        "SELECT COUNT(*) FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND aggregate_type = :aggregateType " +
            "AND status IN ('PENDING', 'RUNNING', 'RETRY', 'CONFLICT')",
    )
    suspend fun countActiveForType(
        tenantId: Long,
        userId: Long,
        aggregateType: String,
    ): Int

    @Query(
        "UPDATE outbox_commands SET payload = :payload " +
            "WHERE command_id = :commandId AND status = 'PENDING'",
    )
    suspend fun replacePendingPayload(commandId: String, payload: String): Int

    @Query(
        "UPDATE outbox_commands SET operation = :operation, payload = :payload " +
            "WHERE command_id = :commandId AND status = 'PENDING'",
    )
    suspend fun replacePendingOperation(commandId: String, operation: String, payload: String): Int

    @Query(
        "UPDATE outbox_commands SET status = 'RESOLVED', last_error = NULL, updated_at = :updatedAt " +
            "WHERE command_id = :commandId AND status = 'PENDING'",
    )
    suspend fun markPendingResolved(commandId: String, updatedAt: Long): Int

    @Query(
        "SELECT status, COUNT(*) AS count FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId GROUP BY status",
    )
    fun observeStatusCounts(tenantId: Long, userId: Long): Flow<List<OutboxStatusCount>>

    @Query(
        "SELECT * FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND status = 'REJECTED' " +
            "ORDER BY updated_at DESC, command_id ASC",
    )
    fun observeRejected(tenantId: Long, userId: Long): Flow<List<OutboxCommandEntity>>

    @Query(
        "SELECT * FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND command_id = :commandId AND status = 'REJECTED' LIMIT 1",
    )
    suspend fun getRejected(tenantId: Long, userId: Long, commandId: String): OutboxCommandEntity?

    @Query(
        "SELECT * FROM outbox_commands " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND status IN ('PENDING', 'RETRY') AND next_retry_at <= :now " +
            "ORDER BY created_at ASC, command_id ASC LIMIT :limit",
    )
    suspend fun findReady(
        tenantId: Long,
        userId: Long,
        now: Long,
        limit: Int,
    ): List<OutboxCommandEntity>

    @Query(
        "UPDATE outbox_commands SET status = 'RUNNING', updated_at = :updatedAt, last_error = NULL " +
            "WHERE command_id = :commandId AND status IN ('PENDING', 'RETRY') AND next_retry_at <= :updatedAt",
    )
    suspend fun claim(commandId: String, updatedAt: Long): Int

    @Query(
        "UPDATE outbox_commands SET status = 'RETRY', retry_count = :retryCount, " +
            "next_retry_at = :nextRetryAt, last_error = :lastError, updated_at = :updatedAt " +
            "WHERE command_id = :commandId AND status = 'RUNNING'",
    )
    suspend fun markRetry(
        commandId: String,
        retryCount: Int,
        nextRetryAt: Long,
        lastError: String,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE outbox_commands SET status = :status, last_error = :lastError, updated_at = :updatedAt " +
            "WHERE command_id = :commandId AND status = 'RUNNING'",
    )
    suspend fun markTerminal(
        commandId: String,
        status: String,
        lastError: String?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE outbox_commands SET status = 'COMPLETED', last_error = NULL, updated_at = :updatedAt " +
            "WHERE command_id = :commandId AND status = 'RUNNING'",
    )
    suspend fun markCompleted(commandId: String, updatedAt: Long): Int

    @Query(
        "UPDATE outbox_commands SET status = 'RESOLVED', last_error = NULL, updated_at = :updatedAt " +
            "WHERE command_id = :commandId AND status = 'CONFLICT'",
    )
    suspend fun markConflictResolved(commandId: String, updatedAt: Long): Int

    @Query(
        "UPDATE outbox_commands SET status = 'RESOLVED', last_error = NULL, updated_at = :updatedAt " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND command_id = :commandId AND status = 'REJECTED'",
    )
    suspend fun markRejectedResolved(
        tenantId: Long,
        userId: Long,
        commandId: String,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE outbox_commands SET status = 'RESOLVED', last_error = NULL, updated_at = :updatedAt " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND aggregate_type = :aggregateType AND aggregate_id = :aggregateId " +
            "AND status = 'REJECTED'",
    )
    suspend fun markRejectedResolvedForAggregate(
        tenantId: Long,
        userId: Long,
        aggregateType: String,
        aggregateId: String,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE outbox_commands SET status = 'RETRY', next_retry_at = :now, " +
            "last_error = '同步进程中断，等待重试', updated_at = :now " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND status = 'RUNNING' AND updated_at < :staleBefore",
    )
    suspend fun recoverStaleRunning(
        tenantId: Long,
        userId: Long,
        staleBefore: Long,
        now: Long,
    ): Int

    @Query("DELETE FROM outbox_commands WHERE status IN ('COMPLETED', 'RESOLVED') AND updated_at < :before")
    suspend fun deleteCompletedBefore(before: Long): Int
}

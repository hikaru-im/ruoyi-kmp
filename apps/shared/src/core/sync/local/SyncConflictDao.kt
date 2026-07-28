package im.hikaru.ruoyi.client.core.sync.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncConflictDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(conflict: SyncConflictEntity)

    @Query(
        "SELECT * FROM sync_conflicts " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND resolved_at IS NULL " +
            "ORDER BY created_at DESC, command_id DESC",
    )
    fun observeUnresolved(tenantId: Long, userId: Long): Flow<List<SyncConflictEntity>>

    @Query(
        "SELECT * FROM sync_conflicts " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND command_id = :commandId AND resolved_at IS NULL LIMIT 1",
    )
    suspend fun getUnresolved(tenantId: Long, userId: Long, commandId: String): SyncConflictEntity?

    @Query("SELECT * FROM sync_conflicts WHERE command_id = :commandId LIMIT 1")
    suspend fun get(commandId: String): SyncConflictEntity?

    @Query(
        "UPDATE sync_conflicts SET resolution = :resolution, resolved_at = :resolvedAt, " +
            "replacement_command_id = :replacementCommandId " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND command_id = :commandId AND resolved_at IS NULL",
    )
    suspend fun markResolved(
        tenantId: Long,
        userId: Long,
        commandId: String,
        resolution: String,
        resolvedAt: Long,
        replacementCommandId: String?,
    ): Int
}

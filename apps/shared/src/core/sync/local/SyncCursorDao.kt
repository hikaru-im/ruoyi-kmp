package im.hikaru.ruoyi.client.core.sync.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

@Dao
interface SyncCursorDao {
    @Query(
        "SELECT cursor FROM sync_cursors " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND resource = :resource LIMIT 1",
    )
    suspend fun get(tenantId: Long, userId: Long, resource: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cursor: SyncCursorEntity)
}

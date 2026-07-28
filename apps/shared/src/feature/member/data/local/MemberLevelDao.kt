package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MemberLevelDao {
    @Query("SELECT * FROM member_levels WHERE tenant_id = :tenantId ORDER BY level ASC")
    fun observeAll(tenantId: Long): Flow<List<MemberLevelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberLevelEntity>)

    @Query("DELETE FROM member_levels WHERE tenant_id = :tenantId")
    suspend fun deleteAll(tenantId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, items: List<MemberLevelEntity>) {
        deleteAll(tenantId)
        upsertAll(items)
    }
}

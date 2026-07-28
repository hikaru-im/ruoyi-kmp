package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MemberProfileDao {
    @Query(
        "SELECT * FROM member_profiles " +
            "WHERE tenant_id = :tenantId AND user_id = :userId LIMIT 1",
    )
    fun observe(tenantId: Long, userId: Long): Flow<MemberProfileEntity?>

    @Query(
        "SELECT * FROM member_profiles " +
            "WHERE tenant_id = :tenantId AND user_id = :userId LIMIT 1",
    )
    suspend fun get(tenantId: Long, userId: Long): MemberProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: MemberProfileEntity)

    @Query("DELETE FROM member_profiles WHERE tenant_id = :tenantId AND user_id = :userId")
    suspend fun delete(tenantId: Long, userId: Long)
}

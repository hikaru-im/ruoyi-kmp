package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MemberExperienceRecordDao {
    @Query(
        "SELECT * FROM member_experience_records " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "ORDER BY create_time DESC, record_key DESC",
    )
    fun observeAll(tenantId: Long, userId: Long): Flow<List<MemberExperienceRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberExperienceRecordEntity>)

    @Query("DELETE FROM member_experience_records WHERE tenant_id = :tenantId AND user_id = :userId")
    suspend fun deleteAll(tenantId: Long, userId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, userId: Long, items: List<MemberExperienceRecordEntity>) {
        deleteAll(tenantId, userId)
        upsertAll(items)
    }
}

@Dao
interface MemberPointRecordDao {
    @Query(
        "SELECT * FROM member_point_records " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "ORDER BY create_time DESC, record_id DESC",
    )
    fun observeAll(tenantId: Long, userId: Long): Flow<List<MemberPointRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberPointRecordEntity>)

    @Query("DELETE FROM member_point_records WHERE tenant_id = :tenantId AND user_id = :userId")
    suspend fun deleteAll(tenantId: Long, userId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, userId: Long, items: List<MemberPointRecordEntity>) {
        deleteAll(tenantId, userId)
        upsertAll(items)
    }
}

@Dao
interface MemberSignInConfigDao {
    @Query("SELECT * FROM member_sign_in_configs WHERE tenant_id = :tenantId ORDER BY day ASC")
    fun observeAll(tenantId: Long): Flow<List<MemberSignInConfigEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberSignInConfigEntity>)

    @Query("DELETE FROM member_sign_in_configs WHERE tenant_id = :tenantId")
    suspend fun deleteAll(tenantId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, items: List<MemberSignInConfigEntity>) {
        deleteAll(tenantId)
        upsertAll(items)
    }
}

@Dao
interface MemberSignInRecordDao {
    @Query(
        "SELECT * FROM member_sign_in_records " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "ORDER BY create_time DESC, record_key DESC",
    )
    fun observeAll(tenantId: Long, userId: Long): Flow<List<MemberSignInRecordEntity>>

    @Query(
        "SELECT * FROM member_sign_in_records " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND record_key = :recordKey LIMIT 1",
    )
    suspend fun get(tenantId: Long, userId: Long, recordKey: String): MemberSignInRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberSignInRecordEntity>)

    @Query("DELETE FROM member_sign_in_records WHERE tenant_id = :tenantId AND user_id = :userId")
    suspend fun deleteAll(tenantId: Long, userId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, userId: Long, items: List<MemberSignInRecordEntity>) {
        deleteAll(tenantId, userId)
        upsertAll(items)
    }
}

@Dao
interface MemberSignInSummaryDao {
    @Query(
        "SELECT * FROM member_sign_in_summaries " +
            "WHERE tenant_id = :tenantId AND user_id = :userId LIMIT 1",
    )
    fun observe(tenantId: Long, userId: Long): Flow<MemberSignInSummaryEntity?>

    @Query(
        "SELECT * FROM member_sign_in_summaries " +
            "WHERE tenant_id = :tenantId AND user_id = :userId LIMIT 1",
    )
    suspend fun get(tenantId: Long, userId: Long): MemberSignInSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(summary: MemberSignInSummaryEntity)
}

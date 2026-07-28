package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MemberSocialUserDao {
    @Query(
        "SELECT * FROM member_social_users " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND social_type = :socialType LIMIT 1",
    )
    fun observe(tenantId: Long, userId: Long, socialType: Int): Flow<MemberSocialUserEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MemberSocialUserEntity)

    @Query(
        "DELETE FROM member_social_users " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND social_type = :socialType",
    )
    suspend fun delete(tenantId: Long, userId: Long, socialType: Int)
}

@Dao
interface MemberSocialTemplateDao {
    @Query(
        "SELECT * FROM member_social_templates " +
            "WHERE tenant_id = :tenantId ORDER BY template_id ASC",
    )
    fun observeAll(tenantId: Long): Flow<List<MemberSocialSubscribeTemplateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberSocialSubscribeTemplateEntity>)

    @Query("DELETE FROM member_social_templates WHERE tenant_id = :tenantId")
    suspend fun deleteAll(tenantId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, items: List<MemberSocialSubscribeTemplateEntity>) {
        deleteAll(tenantId)
        upsertAll(items)
    }
}

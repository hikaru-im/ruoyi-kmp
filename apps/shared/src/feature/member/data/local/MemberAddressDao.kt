package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MemberAddressDao {
    @Query(
        "SELECT * FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND deleted = 0 " +
            "ORDER BY default_status DESC, address_id ASC",
    )
    fun observeAll(tenantId: Long, userId: Long): Flow<List<MemberAddressEntity>>

    @Query(
        "SELECT * FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND deleted = 0 " +
            "ORDER BY default_status DESC, address_id ASC",
    )
    suspend fun getAll(tenantId: Long, userId: Long): List<MemberAddressEntity>

    @Query(
        "SELECT * FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "ORDER BY default_status DESC, address_id ASC",
    )
    suspend fun getAllIncludingDeleted(tenantId: Long, userId: Long): List<MemberAddressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberAddressEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MemberAddressEntity)

    @Query(
        "SELECT * FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND address_id = :addressId AND deleted = 0 LIMIT 1",
    )
    suspend fun get(tenantId: Long, userId: Long, addressId: Long): MemberAddressEntity?

    @Query(
        "SELECT * FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND address_id = :addressId LIMIT 1",
    )
    suspend fun getIncludingDeleted(tenantId: Long, userId: Long, addressId: Long): MemberAddressEntity?

    @Query(
        "SELECT MIN(address_id) FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND address_id < 0 AND deleted = 0",
    )
    suspend fun minTemporaryId(tenantId: Long, userId: Long): Long?

    @Query(
        "DELETE FROM member_addresses " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND address_id = :addressId",
    )
    suspend fun delete(tenantId: Long, userId: Long, addressId: Long)

    @Query(
        "UPDATE member_addresses SET deleted = 1, default_status = 0 " +
            "WHERE tenant_id = :tenantId AND user_id = :userId AND address_id = :addressId AND deleted = 0",
    )
    suspend fun markDeleted(tenantId: Long, userId: Long, addressId: Long): Int

    @Query(
        "UPDATE member_addresses SET default_status = 0 " +
            "WHERE tenant_id = :tenantId AND user_id = :userId " +
            "AND address_id != :excludedAddressId AND default_status = 1 AND deleted = 0",
    )
    suspend fun clearOtherDefaults(tenantId: Long, userId: Long, excludedAddressId: Long)

    @Query("DELETE FROM member_addresses WHERE tenant_id = :tenantId AND user_id = :userId")
    suspend fun deleteAll(tenantId: Long, userId: Long)

    @Transaction
    suspend fun replaceAll(tenantId: Long, userId: Long, items: List<MemberAddressEntity>) {
        deleteAll(tenantId, userId)
        upsertAll(items)
    }
}

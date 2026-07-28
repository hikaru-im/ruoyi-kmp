package im.hikaru.ruoyi.client.feature.system.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppAreaDao {
    @Query("SELECT * FROM app_areas ORDER BY area_id ASC")
    fun observeAll(): Flow<List<AppAreaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AppAreaEntity>)

    @Query("DELETE FROM app_areas")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(items: List<AppAreaEntity>) {
        deleteAll()
        upsertAll(items)
    }
}

@Dao
interface AppDictDataDao {
    @Query(
        "SELECT * FROM app_dict_data " +
            "WHERE tenant_id = :tenantId AND dict_type = :dictType " +
            "ORDER BY id ASC, dict_key ASC",
    )
    fun observeType(tenantId: Long, dictType: String): Flow<List<AppDictDataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AppDictDataEntity>)

    @Query("DELETE FROM app_dict_data WHERE tenant_id = :tenantId AND dict_type = :dictType")
    suspend fun deleteType(tenantId: Long, dictType: String)

    @Transaction
    suspend fun replaceType(tenantId: Long, dictType: String, items: List<AppDictDataEntity>) {
        deleteType(tenantId, dictType)
        upsertAll(items)
    }
}

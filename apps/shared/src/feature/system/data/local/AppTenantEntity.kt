package im.hikaru.ruoyi.client.feature.system.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import im.hikaru.ruoyi.contracts.app.system.AppTenantResponse

@Entity(
    tableName = "app_tenants",
    primaryKeys = ["website"],
)
data class AppTenantEntity(
    val website: String,
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    val name: String?,
)

fun AppTenantResponse.toEntity(website: String): AppTenantEntity? = id?.let {
    AppTenantEntity(
        website = website,
        tenantId = it,
        name = name,
    )
}

@Dao
interface AppTenantDao {
    @Query("SELECT * FROM app_tenants WHERE website = :website LIMIT 1")
    suspend fun getByWebsite(website: String): AppTenantEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppTenantEntity)
}

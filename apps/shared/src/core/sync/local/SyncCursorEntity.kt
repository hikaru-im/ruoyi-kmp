package im.hikaru.ruoyi.client.core.sync.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity

@Entity(
    tableName = "sync_cursors",
    primaryKeys = ["tenant_id", "user_id", "resource"],
)
data class SyncCursorEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    val resource: String,
    val cursor: Long,
)

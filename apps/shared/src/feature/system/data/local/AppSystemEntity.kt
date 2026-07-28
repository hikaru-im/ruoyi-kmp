package im.hikaru.ruoyi.client.feature.system.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaNode
import im.hikaru.ruoyi.client.feature.system.domain.AppDictData
import im.hikaru.ruoyi.contracts.app.system.AppAreaNodeResponse
import im.hikaru.ruoyi.contracts.app.system.AppDictDataResponse

@Entity(
    tableName = "app_areas",
    primaryKeys = ["area_id"],
)
data class AppAreaEntity(
    @ColumnInfo(name = "area_id") val areaId: Int,
    @ColumnInfo(name = "parent_id") val parentId: Int?,
    val name: String?,
)

@Entity(
    tableName = "app_dict_data",
    primaryKeys = ["tenant_id", "dict_type", "dict_key"],
)
data class AppDictDataEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "dict_type") val dictType: String,
    @ColumnInfo(name = "dict_key") val dictKey: String,
    val id: Long?,
    val label: String?,
    val value: String?,
)

fun AppDictDataEntity.toDomain(): AppDictData = AppDictData(
    id = id,
    label = label,
    value = value,
    dictType = dictType,
)

fun AppAreaNodeResponse.flatten(
    parentId: Int? = null,
    output: MutableList<AppAreaEntity>,
) {
    val currentId = id ?: return
    output += AppAreaEntity(
        areaId = currentId,
        parentId = parentId,
        name = name,
    )
    children.forEach { child -> child.flatten(currentId, output) }
}

fun AppDictDataResponse.toEntity(tenantId: Long, type: String): AppDictDataEntity? {
    val key = value ?: id?.toString() ?: return null
    return AppDictDataEntity(
        tenantId = tenantId,
        dictType = type,
        dictKey = key,
        id = id,
        label = label,
        value = value,
    )
}

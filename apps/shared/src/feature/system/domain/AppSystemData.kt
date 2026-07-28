package im.hikaru.ruoyi.client.feature.system.domain

import im.hikaru.ruoyi.client.core.error.DataError

data class AppAreaNode(
    val id: Int,
    val name: String?,
    val children: List<AppAreaNode> = emptyList(),
)

data class AppDictData(
    val id: Long?,
    val label: String?,
    val value: String?,
    val dictType: String,
)

sealed interface AppDataRefreshOutcome {
    data object Updated : AppDataRefreshOutcome
    data object Skipped : AppDataRefreshOutcome
    data class Failed(val error: DataError) : AppDataRefreshOutcome
}

interface AppAreaRepository {
    fun observeTree(): kotlinx.coroutines.flow.Flow<List<AppAreaNode>>

    suspend fun refreshIfStale(force: Boolean = false): AppDataRefreshOutcome
}

interface AppDictRepository {
    fun observeType(type: String): kotlinx.coroutines.flow.Flow<List<AppDictData>>

    suspend fun refreshType(
        type: String,
        force: Boolean = false,
    ): AppDataRefreshOutcome
}

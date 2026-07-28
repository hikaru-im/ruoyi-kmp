package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError
import kotlinx.coroutines.flow.Flow

interface MemberLevelRepository {
    fun observeLevels(): Flow<List<MemberLevel>>

    suspend fun refreshIfStale(force: Boolean = false): RefreshOutcome
}

sealed interface RefreshOutcome {
    data object Updated : RefreshOutcome
    data object Skipped : RefreshOutcome
    data class Failed(val error: DataError) : RefreshOutcome
}

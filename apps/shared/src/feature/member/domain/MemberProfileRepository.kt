package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError
import kotlinx.coroutines.flow.Flow

interface MemberProfileRepository {
    fun observeProfile(): Flow<MemberProfile?>

    fun observeConflicts(): Flow<List<MemberProfileConflict>>

    fun observeRejectedUpdates(): Flow<List<MemberProfileRejectedUpdate>>

    suspend fun refreshIfStale(force: Boolean = false): ProfileRefreshOutcome

    suspend fun queueUpdate(profile: MemberProfileUpdate): ProfileWriteOutcome

    suspend fun resolveConflict(
        commandId: String,
        resolution: MemberProfileConflictResolution,
    ): ProfileConflictResolutionOutcome

    suspend fun discardRejectedUpdate(commandId: String): ProfileRejectedResolutionOutcome
}

sealed interface ProfileRefreshOutcome {
    data object Updated : ProfileRefreshOutcome
    data object Skipped : ProfileRefreshOutcome
    data class Failed(val error: DataError) : ProfileRefreshOutcome
}

sealed interface ProfileWriteOutcome {
    data object Queued : ProfileWriteOutcome
    data class Failed(val error: DataError) : ProfileWriteOutcome
}

sealed interface ProfileConflictResolutionOutcome {
    data object Resolved : ProfileConflictResolutionOutcome
    data class Failed(val error: DataError) : ProfileConflictResolutionOutcome
}

sealed interface ProfileRejectedResolutionOutcome {
    data object Resolved : ProfileRejectedResolutionOutcome
    data class Failed(val error: DataError) : ProfileRejectedResolutionOutcome
}

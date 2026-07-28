package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError
import kotlinx.coroutines.flow.Flow

interface MemberAddressRepository {
    fun observeAddresses(): Flow<List<MemberAddress>>

    fun observeConflicts(): Flow<List<MemberAddressConflict>>

    fun observeRejectedUpdates(): Flow<List<MemberAddressRejectedUpdate>>

    suspend fun refreshIfStale(force: Boolean = false): AddressRefreshOutcome

    suspend fun queueCreate(address: NewMemberAddress): AddressWriteOutcome

    suspend fun queueUpdate(address: MemberAddress): AddressWriteOutcome

    suspend fun queueDelete(addressId: Long): AddressWriteOutcome

    suspend fun resolveConflict(
        commandId: String,
        resolution: MemberAddressConflictResolution,
    ): AddressConflictResolutionOutcome

    suspend fun discardRejectedUpdate(commandId: String): AddressRejectedResolutionOutcome
}

sealed interface AddressRefreshOutcome {
    data object Updated : AddressRefreshOutcome
    data object Skipped : AddressRefreshOutcome
    data class Failed(val error: DataError) : AddressRefreshOutcome
}

sealed interface AddressWriteOutcome {
    data object Queued : AddressWriteOutcome
    data class Failed(val error: DataError) : AddressWriteOutcome
}

sealed interface AddressConflictResolutionOutcome {
    data object Resolved : AddressConflictResolutionOutcome
    data class Failed(val error: DataError) : AddressConflictResolutionOutcome
}

sealed interface AddressRejectedResolutionOutcome {
    data object Resolved : AddressRejectedResolutionOutcome
    data class Failed(val error: DataError) : AddressRejectedResolutionOutcome
}

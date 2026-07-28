package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError
import kotlinx.coroutines.flow.Flow

interface MemberExperienceRepository {
    fun observeRecords(): Flow<List<MemberExperienceRecord>>

    suspend fun refreshPage(
        pageNo: Int = 1,
        pageSize: Int = 20,
        force: Boolean = false,
    ): MemberPageRefreshOutcome
}

interface MemberPointRepository {
    fun observeRecords(): Flow<List<MemberPointRecord>>

    suspend fun refreshPage(
        pageNo: Int = 1,
        pageSize: Int = 20,
        addStatus: Boolean? = null,
        force: Boolean = false,
    ): MemberPageRefreshOutcome
}

interface MemberSignInRepository {
    fun observeConfigs(): Flow<List<MemberSignInConfig>>

    fun observeSummary(): Flow<MemberSignInSummary?>

    fun observeRecords(): Flow<List<MemberSignInRecord>>

    fun observeCommandState(): Flow<MemberSignInCommandState>

    suspend fun refresh(
        pageNo: Int = 1,
        pageSize: Int = 20,
        force: Boolean = false,
    ): MemberSignInRefreshOutcome

    suspend fun queueSignIn(): MemberSignInWriteOutcome

    suspend fun dismissRejected(commandId: String): MemberSignInDismissOutcome
}

data class MemberSignInCommandState(
    val pending: Boolean = false,
    val rejected: MemberSignInRejectedCommand? = null,
)

data class MemberSignInRejectedCommand(
    val commandId: String,
    val requestedDate: String,
    val reason: String,
)

sealed interface MemberSignInWriteOutcome {
    data object Queued : MemberSignInWriteOutcome
    data object AlreadyPending : MemberSignInWriteOutcome
    data object AlreadySigned : MemberSignInWriteOutcome
    data class Failed(val error: DataError) : MemberSignInWriteOutcome
}

sealed interface MemberSignInDismissOutcome {
    data object Resolved : MemberSignInDismissOutcome
    data object NotFound : MemberSignInDismissOutcome
    data class Failed(val error: DataError) : MemberSignInDismissOutcome
}

sealed interface MemberPageRefreshOutcome {
    data class Updated(
        val pageNo: Int,
        val total: Long,
    ) : MemberPageRefreshOutcome

    data object Skipped : MemberPageRefreshOutcome

    data class Failed(val error: DataError) : MemberPageRefreshOutcome
}

sealed interface MemberSignInRefreshOutcome {
    data class Updated(val totalRecords: Long) : MemberSignInRefreshOutcome
    data object Skipped : MemberSignInRefreshOutcome
    data class Failed(val error: DataError) : MemberSignInRefreshOutcome
}

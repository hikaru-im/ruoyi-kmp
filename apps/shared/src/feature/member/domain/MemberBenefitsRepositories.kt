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

    suspend fun refresh(
        pageNo: Int = 1,
        pageSize: Int = 20,
        force: Boolean = false,
    ): MemberSignInRefreshOutcome

    suspend fun signIn(): MemberSignInWriteOutcome
}

sealed interface MemberSignInWriteOutcome {
    data class Success(val summary: MemberSignInSummary) : MemberSignInWriteOutcome
    data object AlreadySigned : MemberSignInWriteOutcome
    data class Failed(val error: DataError) : MemberSignInWriteOutcome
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

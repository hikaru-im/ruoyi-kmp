package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.feature.member.domain.MemberProfile
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileUpdate
import im.hikaru.ruoyi.client.feature.member.domain.ProfileConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileWriteOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class MemberProfileViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun validEditQueuesTrimmedProfileAndClosesEditor() = runTest {
        val repository = ProfileViewModelRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberProfileUiAction.Edit)
        viewModel.onAction(MemberProfileUiAction.EditNicknameChanged("  Updated  "))
        viewModel.onAction(MemberProfileUiAction.EditEmailChanged("updated@example.com"))
        viewModel.onAction(MemberProfileUiAction.EditSexChanged(2))
        viewModel.onAction(MemberProfileUiAction.SaveEdit)
        advanceUntilIdle()

        assertEquals("Updated", repository.queuedProfile?.nickname)
        assertEquals("updated@example.com", repository.queuedProfile?.email)
        assertEquals(2, repository.queuedProfile?.sex)
        assertNull(viewModel.uiState.value.edit)
        assertIs<ProfileOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    @Test
    fun invalidEmailKeepsEditorOpenWithoutQueuing() = runTest {
        val repository = ProfileViewModelRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberProfileUiAction.Edit)
        viewModel.onAction(MemberProfileUiAction.EditEmailChanged("invalid"))
        viewModel.onAction(MemberProfileUiAction.SaveEdit)
        advanceUntilIdle()

        assertNull(repository.queuedProfile)
        assertNotNull(viewModel.uiState.value.edit?.errorMessage)
    }

    @Test
    fun conflictResolutionIsForwardedAndPublishesSuccess() = runTest {
        val repository = ProfileViewModelRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(
            MemberProfileUiAction.ResolveConflict(
                "profile-conflict",
                MemberProfileConflictResolution.KeepLocal,
            ),
        )
        advanceUntilIdle()

        assertEquals("profile-conflict", repository.resolvedCommandId)
        assertEquals(MemberProfileConflictResolution.KeepLocal, repository.resolution)
        assertIs<ProfileOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    @Test
    fun rejectedPayloadCanBeReeditedOrDiscarded() = runTest {
        val repository = ProfileViewModelRepository(
            rejected = listOf(
                MemberProfileRejectedUpdate(
                    commandId = "profile-rejected",
                    localProfile = MemberProfileUpdate("Rejected", null, "rejected@example.com", 1),
                    reasonCode = "EMAIL_ALREADY_USED",
                ),
            ),
        )
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberProfileUiAction.EditRejected("profile-rejected"))
        advanceUntilIdle()
        assertEquals("Rejected", viewModel.uiState.value.edit?.nickname)
        viewModel.onAction(MemberProfileUiAction.DismissEditor)
        viewModel.onAction(MemberProfileUiAction.DiscardRejected("profile-rejected"))
        advanceUntilIdle()

        assertEquals("profile-rejected", repository.discardedCommandId)
        assertIs<ProfileOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    private fun viewModel(repository: MemberProfileRepository): MemberProfileViewModel =
        MemberProfileViewModel(repository)
}

private class ProfileViewModelRepository(
    rejected: List<MemberProfileRejectedUpdate> = emptyList(),
) : MemberProfileRepository {
    private val profile = MutableStateFlow(
        MemberProfile(
            userId = 7,
            nickname = "Original",
            avatar = null,
            profileVersion = 1,
            mobile = "13800000000",
            email = "original@example.com",
            sex = 1,
            point = 10,
            experience = 20,
            brokerageEnabled = false,
            level = null,
        ),
    )
    private val conflicts = MutableStateFlow<List<MemberProfileConflict>>(emptyList())
    private val rejectedUpdates = MutableStateFlow(rejected)
    var queuedProfile: MemberProfileUpdate? = null
        private set
    var resolvedCommandId: String? = null
        private set
    var resolution: MemberProfileConflictResolution? = null
        private set
    var discardedCommandId: String? = null
        private set

    override fun observeProfile(): Flow<MemberProfile?> = profile

    override fun observeConflicts(): Flow<List<MemberProfileConflict>> = conflicts

    override fun observeRejectedUpdates(): Flow<List<MemberProfileRejectedUpdate>> = rejectedUpdates

    override suspend fun refreshIfStale(force: Boolean): ProfileRefreshOutcome = ProfileRefreshOutcome.Skipped

    override suspend fun queueUpdate(profile: MemberProfileUpdate): ProfileWriteOutcome {
        queuedProfile = profile
        return ProfileWriteOutcome.Queued
    }

    override suspend fun resolveConflict(
        commandId: String,
        resolution: MemberProfileConflictResolution,
    ): ProfileConflictResolutionOutcome {
        resolvedCommandId = commandId
        this.resolution = resolution
        return ProfileConflictResolutionOutcome.Resolved
    }

    override suspend fun discardRejectedUpdate(commandId: String): ProfileRejectedResolutionOutcome {
        discardedCommandId = commandId
        return ProfileRejectedResolutionOutcome.Resolved
    }
}

package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberPageRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInCommandState
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInDismissOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRejectedCommand
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInSummary
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInWriteOutcome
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
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class MemberBenefitsViewModelTest {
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
    fun queuedSignInWaitsForAuthoritativeSummary() = runTest {
        val signInRepository = BenefitsSignInRepository()
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertEquals(1, signInRepository.queueCount)
        assertEquals(false, viewModel.uiState.value.signInSummary?.todaySignIn)
        assertIs<BenefitsSignInOperationState.Succeeded>(viewModel.uiState.value.signInOperation)
        assertEquals(
            "签到请求已提交，等待服务器确认",
            (viewModel.uiState.value.signInOperation as BenefitsSignInOperationState.Succeeded).message,
        )
    }

    @Test
    fun activeCommandPreventsDuplicateSignIn() = runTest {
        val signInRepository = BenefitsSignInRepository(
            command = MemberSignInCommandState(pending = true),
        )
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertEquals(0, signInRepository.queueCount)
        assertIs<BenefitsSignInOperationState.Idle>(viewModel.uiState.value.signInOperation)
    }

    @Test
    fun confirmedTodaySignInPreventsAnotherCommand() = runTest {
        val signInRepository = BenefitsSignInRepository(
            summary = MemberSignInSummary(totalDay = 3, continuousDay = 2, todaySignIn = true),
        )
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertEquals(0, signInRepository.queueCount)
    }

    @Test
    fun rejectedCommandIsExposedAndCanBeDismissed() = runTest {
        val rejected = MemberSignInRejectedCommand(
            commandId = "sign-in-rejected",
            requestedDate = "2026-07-26",
            reason = "SIGN_IN_DATE_NOT_CURRENT",
        )
        val signInRepository = BenefitsSignInRepository(
            command = MemberSignInCommandState(rejected = rejected),
        )
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        assertEquals(rejected, viewModel.uiState.value.signInCommand.rejected)
        viewModel.onAction(MemberBenefitsUiAction.DismissSignInRejected(rejected.commandId))
        advanceUntilIdle()

        assertEquals(rejected.commandId, signInRepository.dismissedCommandId)
        assertNull(viewModel.uiState.value.signInCommand.rejected)
        assertIs<BenefitsSignInOperationState.Succeeded>(viewModel.uiState.value.signInOperation)
    }

    @Test
    fun alreadyCompletedRejectionRefreshesAuthoritativeSummary() = runTest {
        val rejected = MemberSignInRejectedCommand(
            commandId = "sign-in-completed",
            requestedDate = "2026-07-27",
            reason = SIGN_IN_ALREADY_COMPLETED,
        )
        val signInRepository = BenefitsSignInRepository(
            command = MemberSignInCommandState(rejected = rejected),
        )
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        assertEquals(
            "服务器已记录今日签到，请关闭后刷新确认",
            memberSignInRejectedMessage(rejected),
        )
        viewModel.onAction(MemberBenefitsUiAction.DismissSignInRejected(rejected.commandId))
        advanceUntilIdle()

        assertEquals(1, signInRepository.refreshCount)
        assertEquals(
            "服务器已记录今日签到，正在刷新",
            (viewModel.uiState.value.signInOperation as BenefitsSignInOperationState.Succeeded).message,
        )
    }

    @Test
    fun failedSignInShowsPresentationError() = runTest {
        val signInRepository = BenefitsSignInRepository().apply {
            writeOutcome = MemberSignInWriteOutcome.Failed(DataError.Remote.NO_INTERNET)
        }
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertIs<BenefitsSignInOperationState.Failed>(viewModel.uiState.value.signInOperation)
    }

    private fun viewModel(signInRepository: MemberSignInRepository) = MemberBenefitsViewModel(
        experienceRepository = BenefitsExperienceRepository(),
        pointRepository = BenefitsPointRepository(),
        signInRepository = signInRepository,
    )
}

private class BenefitsExperienceRepository : MemberExperienceRepository {
    override fun observeRecords(): Flow<List<MemberExperienceRecord>> = MutableStateFlow(emptyList())

    override suspend fun refreshPage(
        pageNo: Int,
        pageSize: Int,
        force: Boolean,
    ): MemberPageRefreshOutcome = MemberPageRefreshOutcome.Skipped
}

private class BenefitsPointRepository : MemberPointRepository {
    override fun observeRecords(): Flow<List<MemberPointRecord>> = MutableStateFlow(emptyList())

    override suspend fun refreshPage(
        pageNo: Int,
        pageSize: Int,
        addStatus: Boolean?,
        force: Boolean,
    ): MemberPageRefreshOutcome = MemberPageRefreshOutcome.Skipped
}

private class BenefitsSignInRepository(
    summary: MemberSignInSummary? = MemberSignInSummary(
        totalDay = 2,
        continuousDay = 1,
        todaySignIn = false,
    ),
    command: MemberSignInCommandState = MemberSignInCommandState(),
) : MemberSignInRepository {
    private val configs = MutableStateFlow<List<MemberSignInConfig>>(emptyList())
    private val summary = MutableStateFlow(summary)
    private val records = MutableStateFlow<List<MemberSignInRecord>>(emptyList())
    private val command = MutableStateFlow(command)
    var queueCount = 0
        private set
    var dismissedCommandId: String? = null
        private set
    var refreshCount = 0
        private set
    var writeOutcome: MemberSignInWriteOutcome = MemberSignInWriteOutcome.Queued
    var dismissOutcome: MemberSignInDismissOutcome = MemberSignInDismissOutcome.Resolved

    override fun observeConfigs(): Flow<List<MemberSignInConfig>> = configs

    override fun observeSummary(): Flow<MemberSignInSummary?> = summary

    override fun observeRecords(): Flow<List<MemberSignInRecord>> = records

    override fun observeCommandState(): Flow<MemberSignInCommandState> = command

    override suspend fun refresh(
        pageNo: Int,
        pageSize: Int,
        force: Boolean,
    ): MemberSignInRefreshOutcome {
        refreshCount += 1
        return MemberSignInRefreshOutcome.Skipped
    }

    override suspend fun queueSignIn(): MemberSignInWriteOutcome {
        queueCount += 1
        return writeOutcome
    }

    override suspend fun dismissRejected(commandId: String): MemberSignInDismissOutcome {
        dismissedCommandId = commandId
        if (dismissOutcome == MemberSignInDismissOutcome.Resolved) {
            command.value = command.value.copy(rejected = null)
        }
        return dismissOutcome
    }
}

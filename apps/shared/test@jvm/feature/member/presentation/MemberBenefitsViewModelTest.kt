package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberPageRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRefreshOutcome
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
    fun successfulSignInRefreshesAuthoritativeData() = runTest {
        val signInRepository = BenefitsSignInRepository().apply {
            writeOutcome = MemberSignInWriteOutcome.Success(
                MemberSignInSummary(totalDay = 3, continuousDay = 2, todaySignIn = true),
            )
        }
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertEquals(1, signInRepository.signInCount)
        assertEquals(1, signInRepository.refreshCount)
        assertEquals(true, viewModel.uiState.value.signInSummary?.todaySignIn)
        assertEquals(
            "签到成功",
            (viewModel.uiState.value.signInOperation as BenefitsSignInOperationState.Succeeded).message,
        )
    }

    @Test
    fun confirmedTodaySignInPreventsAnotherRequest() = runTest {
        val signInRepository = BenefitsSignInRepository(
            summary = MemberSignInSummary(totalDay = 3, continuousDay = 2, todaySignIn = true),
        )
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertEquals(0, signInRepository.signInCount)
        assertIs<BenefitsSignInOperationState.Idle>(viewModel.uiState.value.signInOperation)
    }

    @Test
    fun alreadySignedServerResponseIsPresentedWithoutRefresh() = runTest {
        val signInRepository = BenefitsSignInRepository().apply {
            writeOutcome = MemberSignInWriteOutcome.AlreadySigned
        }
        val viewModel = viewModel(signInRepository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberBenefitsUiAction.SignIn)
        advanceUntilIdle()

        assertEquals(1, signInRepository.signInCount)
        assertEquals(0, signInRepository.refreshCount)
        assertEquals(
            "今日已签到",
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

        assertEquals(1, signInRepository.signInCount)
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
) : MemberSignInRepository {
    private val configs = MutableStateFlow<List<MemberSignInConfig>>(emptyList())
    private val summary = MutableStateFlow(summary)
    private val records = MutableStateFlow<List<MemberSignInRecord>>(emptyList())
    var signInCount = 0
        private set
    var refreshCount = 0
        private set
    var writeOutcome: MemberSignInWriteOutcome = MemberSignInWriteOutcome.Success(
        MemberSignInSummary(totalDay = 3, continuousDay = 2, todaySignIn = true),
    )

    override fun observeConfigs(): Flow<List<MemberSignInConfig>> = configs

    override fun observeSummary(): Flow<MemberSignInSummary?> = summary

    override fun observeRecords(): Flow<List<MemberSignInRecord>> = records

    override suspend fun refresh(
        pageNo: Int,
        pageSize: Int,
        force: Boolean,
    ): MemberSignInRefreshOutcome {
        refreshCount += 1
        return MemberSignInRefreshOutcome.Skipped
    }

    override suspend fun signIn(): MemberSignInWriteOutcome {
        signInCount += 1
        (writeOutcome as? MemberSignInWriteOutcome.Success)?.let { success ->
            summary.value = success.summary
        }
        return writeOutcome
    }
}

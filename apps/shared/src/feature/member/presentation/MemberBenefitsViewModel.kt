package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import im.hikaru.ruoyi.client.core.presentation.toUiMessage
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberPageRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInSummary
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInWriteOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MemberBenefitsViewModel(
    private val experienceRepository: MemberExperienceRepository,
    private val pointRepository: MemberPointRepository,
    private val signInRepository: MemberSignInRepository,
) : ViewModel() {
    private val refreshState = MutableStateFlow<BenefitsRefreshState>(BenefitsRefreshState.Idle)
    private val signInOperationState =
        MutableStateFlow<BenefitsSignInOperationState>(BenefitsSignInOperationState.Idle)
    private var hasStarted = false

    private val signInContent = combine(
        signInRepository.observeConfigs(),
        signInRepository.observeSummary(),
        signInRepository.observeRecords(),
    ) { configs, summary, records ->
        BenefitsSignInContent(configs, summary, records)
    }

    private val content = combine(
        experienceRepository.observeRecords(),
        pointRepository.observeRecords(),
        signInContent,
    ) { experience, points, signIn ->
        BenefitsContent(
            experienceRecords = experience,
            pointRecords = points,
            signInConfigs = signIn.configs,
            signInSummary = signIn.summary,
            signInRecords = signIn.records,
        )
    }

    val uiState: StateFlow<MemberBenefitsUiState> = combine(
        content,
        refreshState,
        signInOperationState,
    ) { data, refresh, signInOperation ->
        MemberBenefitsUiState(
            initialized = true,
            experienceRecords = data.experienceRecords,
            pointRecords = data.pointRecords,
            signInConfigs = data.signInConfigs,
            signInSummary = data.signInSummary,
            signInRecords = data.signInRecords,
            signInOperation = signInOperation,
            refresh = refresh,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MemberBenefitsUiState(),
    )

    fun onAction(action: MemberBenefitsUiAction) {
        when (action) {
            MemberBenefitsUiAction.ScreenStarted -> {
                if (!hasStarted) {
                    hasStarted = true
                    refresh(force = false)
                }
            }

            MemberBenefitsUiAction.Refresh -> refresh(force = true)
            MemberBenefitsUiAction.SignIn -> signIn()
            is MemberBenefitsUiAction.DismissSignInRejected -> {
                // 在线签到不需要 dismiss 逻辑
                signInOperationState.value = BenefitsSignInOperationState.Idle
            }
            MemberBenefitsUiAction.DismissSignInOperation ->
                signInOperationState.value = BenefitsSignInOperationState.Idle
        }
    }

    private fun signIn() {
        if (signInOperationState.value is BenefitsSignInOperationState.Working ||
            uiState.value.signInSummary?.todaySignIn == true
        ) {
            return
        }
        signInOperationState.value = BenefitsSignInOperationState.Working
        viewModelScope.launch {
            signInOperationState.value = when (val outcome = signInRepository.signIn()) {
                is MemberSignInWriteOutcome.Success -> {
                    refresh(force = true)
                    BenefitsSignInOperationState.Succeeded("签到成功")
                }
                MemberSignInWriteOutcome.AlreadySigned -> BenefitsSignInOperationState.Succeeded(
                    "今日已签到",
                )
                is MemberSignInWriteOutcome.Failed -> {
                    BenefitsSignInOperationState.Failed(outcome.error.toUiMessage())
                }
            }
        }
    }

    private fun refresh(force: Boolean) {
        if (refreshState.value is BenefitsRefreshState.Refreshing) return
        viewModelScope.launch {
            refreshState.value = BenefitsRefreshState.Refreshing
            val outcomes = listOf(
                experienceRepository.refreshPage(force = force),
                pointRepository.refreshPage(force = force),
                signInRepository.refresh(force = force),
            )
            val errors = outcomes.mapNotNull { outcome ->
                when (outcome) {
                    is MemberPageRefreshOutcome.Failed -> outcome.error.toUiMessage()
                    is MemberSignInRefreshOutcome.Failed -> outcome.error.toUiMessage()
                    else -> null
                }
            }
            refreshState.value = if (errors.isEmpty()) {
                BenefitsRefreshState.Idle
            } else {
                BenefitsRefreshState.Failed(errors.joinToString("；"))
            }
        }
    }
}

private data class BenefitsContent(
    val experienceRecords: List<MemberExperienceRecord>,
    val pointRecords: List<MemberPointRecord>,
    val signInConfigs: List<MemberSignInConfig>,
    val signInSummary: MemberSignInSummary?,
    val signInRecords: List<MemberSignInRecord>,
)

private data class BenefitsSignInContent(
    val configs: List<MemberSignInConfig>,
    val summary: MemberSignInSummary?,
    val records: List<MemberSignInRecord>,
)

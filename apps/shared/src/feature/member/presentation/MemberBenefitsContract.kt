package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInCommandState
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInSummary
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSyncContract

data class MemberBenefitsUiState(
    val initialized: Boolean = false,
    val experienceRecords: List<MemberExperienceRecord> = emptyList(),
    val pointRecords: List<MemberPointRecord> = emptyList(),
    val signInConfigs: List<MemberSignInConfig> = emptyList(),
    val signInSummary: MemberSignInSummary? = null,
    val signInRecords: List<MemberSignInRecord> = emptyList(),
    val signInCommand: MemberSignInCommandState = MemberSignInCommandState(),
    val signInOperation: BenefitsSignInOperationState = BenefitsSignInOperationState.Idle,
    val refresh: BenefitsRefreshState = BenefitsRefreshState.Idle,
)

sealed interface BenefitsSignInOperationState {
    data object Idle : BenefitsSignInOperationState
    data object Working : BenefitsSignInOperationState
    data class Succeeded(val message: String) : BenefitsSignInOperationState
    data class Failed(val message: String) : BenefitsSignInOperationState
}

sealed interface BenefitsRefreshState {
    data object Idle : BenefitsRefreshState
    data object Refreshing : BenefitsRefreshState
    data class Failed(val message: String) : BenefitsRefreshState
}

sealed interface MemberBenefitsUiAction {
    data object ScreenStarted : MemberBenefitsUiAction
    data object Refresh : MemberBenefitsUiAction
    data object SignIn : MemberBenefitsUiAction
    data class DismissSignInRejected(val commandId: String) : MemberBenefitsUiAction
    data object DismissSignInOperation : MemberBenefitsUiAction
}

internal const val SIGN_IN_DATE_NOT_CURRENT = MemberSignInSyncContract.ERROR_DATE_NOT_CURRENT
internal const val SIGN_IN_ALREADY_COMPLETED = MemberSignInSyncContract.ERROR_ALREADY_COMPLETED

package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.feature.member.domain.MemberProfile
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRejectedUpdate

data class MemberProfileUiState(
    val initialized: Boolean = false,
    val profile: MemberProfile? = null,
    val conflicts: List<MemberProfileConflict> = emptyList(),
    val rejectedUpdates: List<MemberProfileRejectedUpdate> = emptyList(),
    val refresh: ProfileRefreshState = ProfileRefreshState.Idle,
    val operation: ProfileOperationState = ProfileOperationState.Idle,
    val edit: ProfileEditState? = null,
)

data class ProfileEditState(
    val nickname: String = "",
    val avatar: String = "",
    val email: String = "",
    val sex: Int = 0,
    val submitting: Boolean = false,
    val errorMessage: String? = null,
)

sealed interface ProfileRefreshState {
    data object Idle : ProfileRefreshState
    data object Refreshing : ProfileRefreshState
    data class Failed(val message: String) : ProfileRefreshState
}

sealed interface ProfileOperationState {
    data object Idle : ProfileOperationState
    data class Working(val commandId: String? = null) : ProfileOperationState
    data class Succeeded(val message: String) : ProfileOperationState
    data class Failed(val message: String) : ProfileOperationState
}

sealed interface MemberProfileUiAction {
    data object ScreenStarted : MemberProfileUiAction
    data object Refresh : MemberProfileUiAction
    data object Edit : MemberProfileUiAction
    data object DismissEditor : MemberProfileUiAction
    data class EditNicknameChanged(val value: String) : MemberProfileUiAction
    data class EditAvatarChanged(val value: String) : MemberProfileUiAction
    data class EditEmailChanged(val value: String) : MemberProfileUiAction
    data class EditSexChanged(val value: Int) : MemberProfileUiAction
    data object SaveEdit : MemberProfileUiAction
    data class ResolveConflict(
        val commandId: String,
        val resolution: MemberProfileConflictResolution,
    ) : MemberProfileUiAction
    data class EditRejected(val commandId: String) : MemberProfileUiAction
    data class DiscardRejected(val commandId: String) : MemberProfileUiAction
    data object DismissOperation : MemberProfileUiAction
}

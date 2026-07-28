package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.feature.member.domain.MemberLevel

data class MemberLevelUiState(
    val initialized: Boolean = false,
    val items: List<MemberLevel> = emptyList(),
    val refresh: RefreshState = RefreshState.Idle,
)

sealed interface RefreshState {
    data object Idle : RefreshState
    data object Refreshing : RefreshState
    data class Failed(val message: String) : RefreshState
}

sealed interface MemberLevelUiAction {
    data object ScreenStarted : MemberLevelUiAction
    data object Refresh : MemberLevelUiAction
}

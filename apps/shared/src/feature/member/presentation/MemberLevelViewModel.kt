package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import im.hikaru.ruoyi.client.core.presentation.toUiMessage
import im.hikaru.ruoyi.client.feature.member.domain.MemberLevelRepository
import im.hikaru.ruoyi.client.feature.member.domain.RefreshOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MemberLevelViewModel(
    private val repository: MemberLevelRepository,
) : ViewModel() {
    private val refreshState = MutableStateFlow<RefreshState>(RefreshState.Idle)
    private var hasStarted = false

    val uiState: StateFlow<MemberLevelUiState> = combine(
        repository.observeLevels(),
        refreshState,
    ) { levels, refresh ->
        MemberLevelUiState(
            initialized = true,
            items = levels,
            refresh = refresh,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MemberLevelUiState(),
    )

    fun onAction(action: MemberLevelUiAction) {
        when (action) {
            MemberLevelUiAction.ScreenStarted -> {
                if (!hasStarted) {
                    hasStarted = true
                    refresh(force = false)
                }
            }

            MemberLevelUiAction.Refresh -> refresh(force = true)
        }
    }

    private fun refresh(force: Boolean) {
        if (refreshState.value is RefreshState.Refreshing) return
        viewModelScope.launch {
            refreshState.value = RefreshState.Refreshing
            refreshState.value = when (val outcome = repository.refreshIfStale(force)) {
                RefreshOutcome.Updated,
                RefreshOutcome.Skipped -> RefreshState.Idle

                is RefreshOutcome.Failed -> RefreshState.Failed(outcome.error.toUiMessage())
            }
        }
    }
}

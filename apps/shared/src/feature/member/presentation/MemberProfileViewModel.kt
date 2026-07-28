package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import im.hikaru.ruoyi.client.core.presentation.toUiMessage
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MemberProfileViewModel(
    private val repository: MemberProfileRepository,
) : ViewModel() {
    private val refreshState = MutableStateFlow<ProfileRefreshState>(ProfileRefreshState.Idle)
    private val operationState = MutableStateFlow<ProfileOperationState>(ProfileOperationState.Idle)
    private val editState = MutableStateFlow<ProfileEditState?>(null)
    private var hasStarted = false

    private val content = combine(
        repository.observeProfile(),
        repository.observeConflicts(),
        repository.observeRejectedUpdates(),
    ) { profile, conflicts, rejected ->
        ProfileContent(profile, conflicts, rejected)
    }

    val uiState: StateFlow<MemberProfileUiState> = combine(
        content,
        refreshState,
        operationState,
        editState,
    ) { content, refresh, operation, edit ->
        MemberProfileUiState(
            initialized = true,
            profile = content.profile,
            conflicts = content.conflicts,
            rejectedUpdates = content.rejectedUpdates,
            refresh = refresh,
            operation = operation,
            edit = edit,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MemberProfileUiState(),
    )

    fun onAction(action: MemberProfileUiAction) {
        when (action) {
            MemberProfileUiAction.ScreenStarted -> {
                if (!hasStarted) {
                    hasStarted = true
                    refresh(force = false)
                }
            }
            MemberProfileUiAction.Refresh -> refresh(force = true)
            MemberProfileUiAction.Edit -> startEdit(uiState.value.profile?.toUpdate())
            MemberProfileUiAction.DismissEditor -> if (editState.value?.submitting != true) editState.value = null
            is MemberProfileUiAction.EditNicknameChanged -> updateEdit { copy(nickname = action.value, errorMessage = null) }
            is MemberProfileUiAction.EditAvatarChanged -> updateEdit { copy(avatar = action.value, errorMessage = null) }
            is MemberProfileUiAction.EditEmailChanged -> updateEdit { copy(email = action.value, errorMessage = null) }
            is MemberProfileUiAction.EditSexChanged -> updateEdit { copy(sex = action.value, errorMessage = null) }
            MemberProfileUiAction.SaveEdit -> saveEdit()
            is MemberProfileUiAction.ResolveConflict -> resolveConflict(action.commandId, action.resolution)
            is MemberProfileUiAction.EditRejected -> {
                val update = uiState.value.rejectedUpdates
                    .firstOrNull { it.commandId == action.commandId }
                    ?.localProfile
                startEdit(update)
            }
            is MemberProfileUiAction.DiscardRejected -> discardRejected(action.commandId)
            MemberProfileUiAction.DismissOperation -> operationState.value = ProfileOperationState.Idle
        }
    }

    private fun startEdit(profile: MemberProfileUpdate?) {
        if (profile == null || operationState.value is ProfileOperationState.Working) return
        editState.value = ProfileEditState(
            nickname = profile.nickname.orEmpty(),
            avatar = profile.avatar.orEmpty(),
            email = profile.email.orEmpty(),
            sex = profile.sex?.takeIf { it in 0..2 } ?: 0,
        )
    }

    private fun updateEdit(transform: ProfileEditState.() -> ProfileEditState) {
        val current = editState.value ?: return
        if (current.submitting) return
        editState.value = current.transform()
    }

    private fun saveEdit() {
        val edit = editState.value ?: return
        if (edit.submitting) return
        val nickname = edit.nickname.trim()
        val avatar = edit.avatar.trim().ifBlank { null }
        val email = edit.email.trim().ifBlank { null }
        if (nickname.isEmpty()) {
            editState.value = edit.copy(errorMessage = "昵称不能为空")
            return
        }
        if (email != null && (!email.contains('@') || email.startsWith('@') || email.endsWith('@'))) {
            editState.value = edit.copy(errorMessage = "请输入有效的邮箱地址")
            return
        }
        editState.value = edit.copy(submitting = true, errorMessage = null)
        viewModelScope.launch {
            when (val outcome = repository.queueUpdate(
                MemberProfileUpdate(
                    nickname = nickname,
                    avatar = avatar,
                    email = email,
                    sex = edit.sex,
                ),
            )) {
                ProfileWriteOutcome.Queued -> {
                    editState.value = null
                    operationState.value = ProfileOperationState.Succeeded("个人资料已保存，等待同步")
                }
                is ProfileWriteOutcome.Failed -> {
                    editState.value = editState.value?.copy(
                        submitting = false,
                        errorMessage = outcome.error.toUiMessage(),
                    )
                }
            }
        }
    }

    private fun resolveConflict(
        commandId: String,
        resolution: MemberProfileConflictResolution,
    ) {
        if (operationState.value is ProfileOperationState.Working) return
        operationState.value = ProfileOperationState.Working(commandId)
        viewModelScope.launch {
            operationState.value = when (val outcome = repository.resolveConflict(commandId, resolution)) {
                ProfileConflictResolutionOutcome.Resolved -> ProfileOperationState.Succeeded(
                    when (resolution) {
                        MemberProfileConflictResolution.KeepLocal -> "已保留本地资料，等待重新同步"
                        MemberProfileConflictResolution.UseServer -> "已采用服务器资料"
                    },
                )
                is ProfileConflictResolutionOutcome.Failed ->
                    ProfileOperationState.Failed(outcome.error.toUiMessage())
            }
        }
    }

    private fun discardRejected(commandId: String) {
        if (operationState.value is ProfileOperationState.Working) return
        operationState.value = ProfileOperationState.Working(commandId)
        viewModelScope.launch {
            operationState.value = when (val outcome = repository.discardRejectedUpdate(commandId)) {
                ProfileRejectedResolutionOutcome.Resolved ->
                    ProfileOperationState.Succeeded("已恢复服务器资料")
                is ProfileRejectedResolutionOutcome.Failed ->
                    ProfileOperationState.Failed(outcome.error.toUiMessage())
            }
        }
    }

    private fun refresh(force: Boolean) {
        if (refreshState.value is ProfileRefreshState.Refreshing) return
        viewModelScope.launch {
            refreshState.value = ProfileRefreshState.Refreshing
            refreshState.value = when (val outcome = repository.refreshIfStale(force)) {
                ProfileRefreshOutcome.Updated,
                ProfileRefreshOutcome.Skipped -> ProfileRefreshState.Idle
                is ProfileRefreshOutcome.Failed -> ProfileRefreshState.Failed(outcome.error.toUiMessage())
            }
        }
    }
}

private data class ProfileContent(
    val profile: MemberProfile?,
    val conflicts: List<MemberProfileConflict>,
    val rejectedUpdates: List<MemberProfileRejectedUpdate>,
)

private fun MemberProfile.toUpdate(): MemberProfileUpdate = MemberProfileUpdate(
    nickname = nickname,
    avatar = avatar,
    email = email,
    sex = sex,
)

package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import im.hikaru.ruoyi.client.core.presentation.toUiMessage
import im.hikaru.ruoyi.client.feature.member.domain.AddressConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressWriteOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRepository
import im.hikaru.ruoyi.client.feature.member.domain.NewMemberAddress
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaNode
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MemberAddressViewModel(
    private val repository: MemberAddressRepository,
    private val areaRepository: AppAreaRepository,
) : ViewModel() {
    private val refreshState = MutableStateFlow<AddressRefreshState>(AddressRefreshState.Idle)
    private val editState = MutableStateFlow<AddressEditState?>(null)
    private val areaPickerOpen = MutableStateFlow(false)
    private val deleteCandidate = MutableStateFlow<MemberAddress?>(null)
    private val operationState = MutableStateFlow<AddressOperationState>(AddressOperationState.Idle)
    private var hasStarted = false

    val uiState: StateFlow<MemberAddressUiState> = combine(
        combine(
            combine(
                repository.observeAddresses(),
                repository.observeConflicts(),
                repository.observeRejectedUpdates(),
            ) { items, conflicts, rejectedUpdates ->
                AddressContent(items, conflicts, rejectedUpdates, emptyList())
            },
            areaRepository.observeTree(),
        ) { content, areaTree ->
            content.copy(areaOptions = areaTree.toAreaOptions())
        },
        refreshState,
        combine(editState, areaPickerOpen, deleteCandidate) { edit, pickerOpen, deleting ->
            AddressOverlay(edit, pickerOpen, deleting)
        },
        operationState,
    ) { content, refresh, overlay, operation ->
        MemberAddressUiState(
            initialized = true,
            items = content.items,
            conflicts = content.conflicts,
            rejectedUpdates = content.rejectedUpdates,
            areaOptions = content.areaOptions,
            refresh = refresh,
            edit = overlay.edit,
            areaPickerOpen = overlay.areaPickerOpen,
            deleteCandidate = overlay.deleteCandidate,
            operation = operation,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        MemberAddressUiState(),
    )

    fun onAction(action: MemberAddressUiAction) {
        when (action) {
            MemberAddressUiAction.ScreenStarted -> {
                if (!hasStarted) {
                    hasStarted = true
                    refresh(false)
                    viewModelScope.launch { areaRepository.refreshIfStale() }
                }
            }

            MemberAddressUiAction.Refresh -> refresh(true)
            MemberAddressUiAction.Add -> startCreate()
            is MemberAddressUiAction.Edit -> startEdit(action.addressId)
            is MemberAddressUiAction.EditRejected -> startRejectedEdit(action.commandId)
            is MemberAddressUiAction.DiscardRejected -> discardRejected(action.commandId)
            MemberAddressUiAction.DismissEditor -> {
                if (editState.value?.submitting != true) {
                    areaPickerOpen.value = false
                    editState.value = null
                }
            }

            MemberAddressUiAction.OpenAreaPicker -> {
                if (editState.value?.submitting != true) areaPickerOpen.value = true
            }
            MemberAddressUiAction.DismissAreaPicker -> areaPickerOpen.value = false
            is MemberAddressUiAction.SelectArea -> selectArea(action.areaId)

            is MemberAddressUiAction.EditNameChanged -> updateEdit { copy(name = action.value, errorMessage = null) }
            is MemberAddressUiAction.EditMobileChanged -> updateEdit {
                copy(mobile = action.value, errorMessage = null)
            }

            is MemberAddressUiAction.EditDetailChanged -> updateEdit {
                copy(detailAddress = action.value, errorMessage = null)
            }

            is MemberAddressUiAction.EditDefaultChanged -> updateEdit {
                copy(defaultStatus = action.value, errorMessage = null)
            }

            MemberAddressUiAction.SaveEdit -> saveEdit()
            is MemberAddressUiAction.RequestDelete -> requestDelete(action.addressId)
            MemberAddressUiAction.ConfirmDelete -> confirmDelete()
            MemberAddressUiAction.DismissDelete -> {
                if (operationState.value !is AddressOperationState.Working) deleteCandidate.value = null
            }
            is MemberAddressUiAction.ResolveConflict -> resolveConflict(action.commandId, action.resolution)
            MemberAddressUiAction.DismissOperation -> operationState.value = AddressOperationState.Idle
        }
    }

    private fun startCreate() {
        if (operationState.value is AddressOperationState.Working) return
        operationState.value = AddressOperationState.Idle
        editState.value = AddressEditState(
            addressId = null,
            name = "",
            mobile = "",
            areaId = null,
            areaName = null,
            detailAddress = "",
            defaultStatus = uiState.value.items.isEmpty(),
        )
    }

    private fun startEdit(addressId: Long) {
        if (operationState.value is AddressOperationState.Working) return
        if (uiState.value.conflicts.any { it.addressId == addressId }) return
        if (uiState.value.rejectedUpdates.any { it.addressId == addressId }) return
        val address = uiState.value.items.firstOrNull { it.id == addressId } ?: return
        val areaId = address.areaId ?: return
        operationState.value = AddressOperationState.Idle
        editState.value = AddressEditState(
            addressId = address.id,
            name = address.name.orEmpty(),
            mobile = address.mobile.orEmpty(),
            areaId = areaId,
            areaName = address.areaName,
            detailAddress = address.detailAddress.orEmpty(),
            defaultStatus = address.defaultStatus,
        )
    }

    private fun startRejectedEdit(commandId: String) {
        if (operationState.value is AddressOperationState.Working) return
        val rejection = uiState.value.rejectedUpdates.firstOrNull { it.commandId == commandId } ?: return
        val address = rejection.localAddress ?: return
        val areaId = address.areaId ?: return
        val current = uiState.value.items.firstOrNull { it.id == address.id }
        operationState.value = AddressOperationState.Idle
        editState.value = AddressEditState(
            addressId = address.id,
            name = address.name.orEmpty(),
            mobile = address.mobile.orEmpty(),
            areaId = areaId,
            areaName = current?.areaName?.takeIf { current.areaId == areaId },
            detailAddress = address.detailAddress.orEmpty(),
            defaultStatus = address.defaultStatus,
        )
    }

    private fun updateEdit(transform: AddressEditState.() -> AddressEditState) {
        val current = editState.value ?: return
        if (current.submitting) return
        editState.value = current.transform()
    }

    private fun selectArea(areaId: Long) {
        val option = uiState.value.areaOptions.firstOrNull { it.id == areaId } ?: return
        updateEdit { copy(areaId = option.id, areaName = option.label, errorMessage = null) }
        areaPickerOpen.value = false
    }

    private fun saveEdit() {
        val edit = editState.value ?: return
        if (edit.submitting) return
        val name = edit.name.trim()
        val mobile = edit.mobile.trim()
        val detailAddress = edit.detailAddress.trim()
        val areaId = edit.areaId
        if (name.isEmpty() || mobile.isEmpty() || areaId == null || detailAddress.isEmpty()) {
            editState.value = edit.copy(errorMessage = "请完整填写收件人、手机号、所在地区和详细地址")
            return
        }
        editState.value = edit.copy(submitting = true, errorMessage = null)
        viewModelScope.launch {
            val outcome = if (edit.addressId == null) {
                repository.queueCreate(
                    NewMemberAddress(
                        name = name,
                        mobile = mobile,
                        areaId = areaId,
                        areaName = edit.areaName,
                        detailAddress = detailAddress,
                        defaultStatus = edit.defaultStatus,
                    ),
                )
            } else {
                repository.queueUpdate(
                    MemberAddress(
                        id = edit.addressId,
                        name = name,
                        mobile = mobile,
                        areaId = areaId,
                        areaName = edit.areaName,
                        detailAddress = detailAddress,
                        defaultStatus = edit.defaultStatus,
                    ),
                )
            }
            when (outcome) {
                AddressWriteOutcome.Queued -> {
                    editState.value = null
                    operationState.value = AddressOperationState.Succeeded("地址已保存")
                }

                is AddressWriteOutcome.Failed -> {
                    editState.value = editState.value?.copy(
                        submitting = false,
                        errorMessage = outcome.error.toUiMessage(),
                    )
                }
            }
        }
    }

    private fun requestDelete(addressId: Long) {
        if (operationState.value is AddressOperationState.Working) return
        if (uiState.value.conflicts.any { it.addressId == addressId }) return
        if (uiState.value.rejectedUpdates.any { it.addressId == addressId }) return
        deleteCandidate.value = uiState.value.items.firstOrNull { it.id == addressId }
    }

    private fun confirmDelete() {
        val address = deleteCandidate.value ?: return
        if (operationState.value is AddressOperationState.Working) return
        operationState.value = AddressOperationState.Working(address.id.toString())
        viewModelScope.launch {
            when (val outcome = repository.queueDelete(address.id)) {
                AddressWriteOutcome.Queued -> {
                    deleteCandidate.value = null
                    operationState.value = AddressOperationState.Succeeded("地址已删除")
                }
                is AddressWriteOutcome.Failed -> {
                    operationState.value = AddressOperationState.Failed(outcome.error.toUiMessage())
                }
            }
        }
    }

    private fun resolveConflict(
        commandId: String,
        resolution: MemberAddressConflictResolution,
    ) {
        if (operationState.value is AddressOperationState.Working) return
        operationState.value = AddressOperationState.Working(commandId)
        viewModelScope.launch {
            operationState.value = when (val outcome = repository.resolveConflict(commandId, resolution)) {
                AddressConflictResolutionOutcome.Resolved -> AddressOperationState.Succeeded(
                    when (resolution) {
                        MemberAddressConflictResolution.KeepLocal ->
                            "已保留本地修改，等待重新同步"

                        MemberAddressConflictResolution.UseServer ->
                            "已采用服务器版本"
                    },
                )

                is AddressConflictResolutionOutcome.Failed ->
                    AddressOperationState.Failed(outcome.error.toUiMessage())
            }
        }
    }

    private fun discardRejected(commandId: String) {
        if (operationState.value is AddressOperationState.Working) return
        operationState.value = AddressOperationState.Working(commandId)
        viewModelScope.launch {
            operationState.value = when (val outcome = repository.discardRejectedUpdate(commandId)) {
                AddressRejectedResolutionOutcome.Resolved ->
                    AddressOperationState.Succeeded("已恢复服务器地址")

                is AddressRejectedResolutionOutcome.Failed ->
                    AddressOperationState.Failed(outcome.error.toUiMessage())
            }
        }
    }

    private fun refresh(force: Boolean) {
        if (refreshState.value is AddressRefreshState.Refreshing) return
        viewModelScope.launch {
            refreshState.value = AddressRefreshState.Refreshing
            refreshState.value = when (val outcome = repository.refreshIfStale(force)) {
                AddressRefreshOutcome.Updated,
                AddressRefreshOutcome.Skipped -> AddressRefreshState.Idle

                is AddressRefreshOutcome.Failed -> AddressRefreshState.Failed(outcome.error.toUiMessage())
            }
        }
    }
}

private data class AddressContent(
    val items: List<MemberAddress>,
    val conflicts: List<MemberAddressConflict>,
    val rejectedUpdates: List<MemberAddressRejectedUpdate>,
    val areaOptions: List<AddressAreaOption>,
)

private data class AddressOverlay(
    val edit: AddressEditState?,
    val areaPickerOpen: Boolean,
    val deleteCandidate: MemberAddress?,
)

private fun List<AppAreaNode>.toAreaOptions(): List<AddressAreaOption> = buildList {
    fun visit(node: AppAreaNode, path: List<String>) {
        val name = node.name?.takeIf(String::isNotBlank) ?: node.id.toString()
        val currentPath = path + name
        if (node.children.isEmpty()) {
            add(AddressAreaOption(node.id.toLong(), currentPath.joinToString(" ")))
        } else {
            node.children.forEach { visit(it, currentPath) }
        }
    }
    this@toAreaOptions.forEach { visit(it, emptyList()) }
}

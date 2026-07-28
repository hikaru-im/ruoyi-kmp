package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedUpdate

data class MemberAddressUiState(
    val initialized: Boolean = false,
    val items: List<MemberAddress> = emptyList(),
    val conflicts: List<MemberAddressConflict> = emptyList(),
    val rejectedUpdates: List<MemberAddressRejectedUpdate> = emptyList(),
    val areaOptions: List<AddressAreaOption> = emptyList(),
    val refresh: AddressRefreshState = AddressRefreshState.Idle,
    val edit: AddressEditState? = null,
    val areaPickerOpen: Boolean = false,
    val deleteCandidate: MemberAddress? = null,
    val operation: AddressOperationState = AddressOperationState.Idle,
)

data class AddressEditState(
    val addressId: Long?,
    val name: String,
    val mobile: String,
    val areaId: Long?,
    val areaName: String?,
    val detailAddress: String,
    val defaultStatus: Boolean,
    val submitting: Boolean = false,
    val errorMessage: String? = null,
)

data class AddressAreaOption(
    val id: Long,
    val label: String,
)

sealed interface AddressRefreshState {
    data object Idle : AddressRefreshState
    data object Refreshing : AddressRefreshState
    data class Failed(val message: String) : AddressRefreshState
}

sealed interface AddressOperationState {
    data object Idle : AddressOperationState
    data class Working(val commandId: String? = null) : AddressOperationState
    data class Succeeded(val message: String) : AddressOperationState
    data class Failed(val message: String) : AddressOperationState
}

sealed interface MemberAddressUiAction {
    data object ScreenStarted : MemberAddressUiAction
    data object Refresh : MemberAddressUiAction
    data object Add : MemberAddressUiAction
    data class Edit(val addressId: Long) : MemberAddressUiAction
    data object DismissEditor : MemberAddressUiAction
    data object OpenAreaPicker : MemberAddressUiAction
    data object DismissAreaPicker : MemberAddressUiAction
    data class SelectArea(val areaId: Long) : MemberAddressUiAction
    data class EditNameChanged(val value: String) : MemberAddressUiAction
    data class EditMobileChanged(val value: String) : MemberAddressUiAction
    data class EditDetailChanged(val value: String) : MemberAddressUiAction
    data class EditDefaultChanged(val value: Boolean) : MemberAddressUiAction
    data object SaveEdit : MemberAddressUiAction
    data class RequestDelete(val addressId: Long) : MemberAddressUiAction
    data object ConfirmDelete : MemberAddressUiAction
    data object DismissDelete : MemberAddressUiAction
    data class ResolveConflict(
        val commandId: String,
        val resolution: MemberAddressConflictResolution,
    ) : MemberAddressUiAction
    data class EditRejected(val commandId: String) : MemberAddressUiAction
    data class DiscardRejected(val commandId: String) : MemberAddressUiAction
    data object DismissOperation : MemberAddressUiAction
}

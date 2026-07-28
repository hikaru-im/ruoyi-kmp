package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictOperation
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedOperation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberAddressScreen(
    state: MemberAddressUiState,
    onAction: (MemberAddressUiAction) -> Unit,
    onBack: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("收货地址") },
                    navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                    actions = {
                        TextButton(
                            onClick = { onAction(MemberAddressUiAction.Add) },
                            enabled = state.operation !is AddressOperationState.Working,
                        ) { Text("新增") }
                        TextButton(
                            onClick = { onAction(MemberAddressUiAction.Refresh) },
                            enabled = state.refresh !is AddressRefreshState.Refreshing,
                        ) { Text("刷新") }
                    },
                )
            },
        ) { contentPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                val hasContent = state.items.isNotEmpty() ||
                    state.conflicts.isNotEmpty() ||
                    state.rejectedUpdates.isNotEmpty()
                when {
                    !state.initialized || (!hasContent && state.refresh is AddressRefreshState.Refreshing) -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }

                    !hasContent -> {
                        AddressEmpty(
                            modifier = Modifier.align(Alignment.Center),
                            errorMessage = (state.refresh as? AddressRefreshState.Failed)?.message,
                            onAdd = { onAction(MemberAddressUiAction.Add) },
                            onRefresh = { onAction(MemberAddressUiAction.Refresh) },
                        )
                    }

                    else -> {
                        val conflictingAddressIds = state.conflicts
                            .mapNotNull(MemberAddressConflict::addressId)
                            .toSet()
                        val rejectedAddressIds = state.rejectedUpdates
                            .mapNotNull(MemberAddressRejectedUpdate::addressId)
                            .toSet()
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (state.operation !is AddressOperationState.Idle) {
                                item(key = "operation") {
                                    AddressOperationBanner(
                                        operation = state.operation,
                                        onDismiss = { onAction(MemberAddressUiAction.DismissOperation) },
                                    )
                                }
                            }
                            items(state.conflicts, key = { "conflict-${it.commandId}" }) { conflict ->
                                AddressConflictCard(
                                    conflict = conflict,
                                    operation = state.operation,
                                    onResolve = { resolution ->
                                        onAction(MemberAddressUiAction.ResolveConflict(conflict.commandId, resolution))
                                    },
                                )
                            }
                            items(state.rejectedUpdates, key = { "rejected-${it.commandId}" }) { rejected ->
                                AddressRejectedCard(
                                    rejected = rejected,
                                    operation = state.operation,
                                    onEdit = {
                                        onAction(MemberAddressUiAction.EditRejected(rejected.commandId))
                                    },
                                    onDiscard = {
                                        onAction(MemberAddressUiAction.DiscardRejected(rejected.commandId))
                                    },
                                )
                            }
                            items(state.items, key = { "address-${it.id}" }) { address ->
                                AddressRow(
                                    address = address,
                                    editEnabled = address.id !in conflictingAddressIds &&
                                        address.id !in rejectedAddressIds &&
                                        state.operation !is AddressOperationState.Working,
                                    deleteEnabled = address.id !in conflictingAddressIds &&
                                        address.id !in rejectedAddressIds &&
                                        state.operation !is AddressOperationState.Working,
                                    onEdit = { onAction(MemberAddressUiAction.Edit(address.id)) },
                                    onDelete = { onAction(MemberAddressUiAction.RequestDelete(address.id)) },
                                )
                            }
                            val failure = state.refresh as? AddressRefreshState.Failed
                            if (failure != null) {
                                item(key = "refresh-failure") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            failure.message,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = { onAction(MemberAddressUiAction.Refresh) }) {
                                            Text("重试")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (state.areaPickerOpen) {
            AddressAreaPickerSheet(
                options = state.areaOptions,
                onSelect = { onAction(MemberAddressUiAction.SelectArea(it)) },
                onDismiss = { onAction(MemberAddressUiAction.DismissAreaPicker) },
            )
        } else {
            state.edit?.let { edit ->
                AddressEditSheet(
                    edit = edit,
                    onAction = onAction,
                )
            }
        }
        state.deleteCandidate?.let { address ->
            AlertDialog(
                onDismissRequest = { onAction(MemberAddressUiAction.DismissDelete) },
                title = { Text("删除收货地址") },
                text = { Text("确定删除 ${address.name ?: "这条地址"}？") },
                confirmButton = {
                    Button(onClick = { onAction(MemberAddressUiAction.ConfirmDelete) }) {
                        Text("删除")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { onAction(MemberAddressUiAction.DismissDelete) }) {
                        Text("取消")
                    }
                },
            )
        }
    }
}

@Composable
private fun AddressRejectedCard(
    rejected: MemberAddressRejectedUpdate,
    operation: AddressOperationState,
    onEdit: () -> Unit,
    onDiscard: () -> Unit,
) {
    val workingCommandId = (operation as? AddressOperationState.Working)?.commandId
    val busy = operation is AddressOperationState.Working
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = when (rejected.operation) {
                    MemberAddressRejectedOperation.Create -> "地址新增未提交"
                    MemberAddressRejectedOperation.Update -> "地址修改未提交"
                    MemberAddressRejectedOperation.Delete -> "地址删除未提交"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = "服务器未接受这次修改",
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            rejected.localAddress?.let { localAddress ->
                AddressConflictSnapshot("未提交的地址", localAddress)
            }
            if (rejected.operation != MemberAddressRejectedOperation.Delete) {
                Button(
                    onClick = onEdit,
                    enabled = !busy && rejected.localAddress?.areaId != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("重新编辑")
                }
            }
            OutlinedButton(
                onClick = onDiscard,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (workingCommandId == rejected.commandId) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                } else {
                    Text(
                        when (rejected.operation) {
                            MemberAddressRejectedOperation.Create -> "放弃新增"
                            MemberAddressRejectedOperation.Update -> "放弃本地修改"
                            MemberAddressRejectedOperation.Delete -> "恢复服务器地址"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AddressRow(
    address: MemberAddress,
    editEnabled: Boolean,
    deleteEnabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    address.name ?: "收件人未填写",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (address.defaultStatus) {
                        Text("默认", color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    TextButton(onClick = onEdit, enabled = editEnabled) { Text("编辑") }
                    TextButton(onClick = onDelete, enabled = deleteEnabled) { Text("删除") }
                }
            }
            Text(address.mobile ?: "手机号未填写")
            Text(
                text = listOfNotNull(address.areaName, address.detailAddress).joinToString(" ")
                    .ifBlank { "地址未填写" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AddressConflictCard(
    conflict: MemberAddressConflict,
    operation: AddressOperationState,
    onResolve: (MemberAddressConflictResolution) -> Unit,
) {
    val workingCommandId = (operation as? AddressOperationState.Working)?.commandId
    val busy = operation is AddressOperationState.Working
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (conflict.operation == MemberAddressConflictOperation.Delete) {
                    "地址删除发生冲突"
                } else {
                    "地址版本冲突"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
            if (conflict.operation == MemberAddressConflictOperation.Delete) {
                Text("本地操作：删除此地址", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                AddressConflictSnapshot("我的修改", conflict.localAddress)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AddressConflictSnapshot("服务器版本", conflict.serverAddress)
            Button(
                onClick = { onResolve(MemberAddressConflictResolution.KeepLocal) },
                enabled = !busy &&
                    conflict.serverVersion != null &&
                    (conflict.operation == MemberAddressConflictOperation.Delete || conflict.localAddress != null),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (workingCommandId == conflict.commandId) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                } else {
                    Text("保留我的修改")
                }
            }
            OutlinedButton(
                onClick = { onResolve(MemberAddressConflictResolution.UseServer) },
                enabled = !busy && conflict.serverAddress != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("采用服务器版本")
            }
        }
    }
}

@Composable
private fun AddressConflictSnapshot(
    label: String,
    address: MemberAddress?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        if (address == null) {
            Text("版本内容不可用", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(listOfNotNull(address.name, address.mobile).joinToString(" · ").ifBlank { "信息未填写" })
            Text(
                listOfNotNull(address.areaName, address.detailAddress).joinToString(" ")
                    .ifBlank { "地址未填写" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AddressOperationBanner(
    operation: AddressOperationState,
    onDismiss: () -> Unit,
) {
    val message = when (operation) {
        AddressOperationState.Idle -> return
        is AddressOperationState.Working -> "正在处理地址"
        is AddressOperationState.Succeeded -> operation.message
        is AddressOperationState.Failed -> operation.message
    }
    val color = if (operation is AddressOperationState.Failed) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = color, modifier = Modifier.weight(1f))
        if (operation !is AddressOperationState.Working) {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddressEditSheet(
    edit: AddressEditState,
    onAction: (MemberAddressUiAction) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = { onAction(MemberAddressUiAction.DismissEditor) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (edit.addressId == null) "新增收货地址" else "编辑收货地址",
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                value = edit.name,
                onValueChange = { onAction(MemberAddressUiAction.EditNameChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("收件人") },
                singleLine = true,
                enabled = !edit.submitting,
            )
            OutlinedTextField(
                value = edit.mobile,
                onValueChange = { onAction(MemberAddressUiAction.EditMobileChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("手机号") },
                singleLine = true,
                enabled = !edit.submitting,
            )
            OutlinedButton(
                onClick = { onAction(MemberAddressUiAction.OpenAreaPicker) },
                enabled = !edit.submitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(edit.areaName ?: edit.areaId?.toString() ?: "选择所在地区")
            }
            OutlinedTextField(
                value = edit.detailAddress,
                onValueChange = { onAction(MemberAddressUiAction.EditDetailChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("详细地址") },
                minLines = 2,
                maxLines = 4,
                enabled = !edit.submitting,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("设为默认地址")
                Switch(
                    checked = edit.defaultStatus,
                    onCheckedChange = { onAction(MemberAddressUiAction.EditDefaultChanged(it)) },
                    enabled = !edit.submitting,
                )
            }
            edit.errorMessage?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { onAction(MemberAddressUiAction.DismissEditor) },
                    enabled = !edit.submitting,
                    modifier = Modifier.weight(1f),
                ) { Text("取消") }
                Button(
                    onClick = { onAction(MemberAddressUiAction.SaveEdit) },
                    enabled = !edit.submitting,
                    modifier = Modifier.weight(1f),
                ) {
                    if (edit.submitting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    } else {
                        Text("保存")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddressAreaPickerSheet(
    options: List<AddressAreaOption>,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember(options) { mutableStateOf("") }
    val filtered = remember(options, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) options else options.filter { it.label.contains(keyword, ignoreCase = true) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("选择所在地区", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("搜索地区") },
                singleLine = true,
            )
            if (filtered.isEmpty()) {
                Text(
                    if (options.isEmpty()) "地区数据暂不可用" else "没有匹配的地区",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                ) {
                    items(filtered, key = AddressAreaOption::id) { option ->
                        ListItem(
                            headlineContent = { Text(option.label) },
                            modifier = Modifier.clickable { onSelect(option.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddressEmpty(
    modifier: Modifier,
    errorMessage: String?,
    onAdd: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("暂时没有收货地址")
        errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Button(onClick = onAdd) { Text("新增地址") }
        TextButton(onClick = onRefresh) { Text("重新加载") }
    }
}

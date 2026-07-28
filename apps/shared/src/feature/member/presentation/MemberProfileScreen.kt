package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfile
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileUpdate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberProfileScreen(
    state: MemberProfileUiState,
    onAction: (MemberProfileUiAction) -> Unit,
    onOpenLevels: () -> Unit,
    onOpenAddresses: () -> Unit,
    onOpenBenefits: () -> Unit,
    onLogout: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("个人中心") },
                    actions = {
                        TextButton(
                            onClick = { onAction(MemberProfileUiAction.Refresh) },
                            enabled = state.refresh !is ProfileRefreshState.Refreshing,
                        ) { Text("刷新") }
                        TextButton(onClick = onLogout) { Text("退出") }
                    },
                )
            },
        ) { contentPadding ->
            val hasContent = state.profile != null ||
                state.conflicts.isNotEmpty() ||
                state.rejectedUpdates.isNotEmpty()
            when {
                !state.initialized || (!hasContent && state.refresh is ProfileRefreshState.Refreshing) -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding)
                            .wrapContentSize(Alignment.Center),
                    )
                }
                !hasContent -> {
                    ProfileEmpty(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                        errorMessage = (state.refresh as? ProfileRefreshState.Failed)?.message,
                        onRefresh = { onAction(MemberProfileUiAction.Refresh) },
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.operation !is ProfileOperationState.Idle) {
                            item(key = "operation") {
                                ProfileOperationBanner(
                                    operation = state.operation,
                                    onDismiss = { onAction(MemberProfileUiAction.DismissOperation) },
                                )
                            }
                        }
                        items(state.conflicts, key = { "conflict-${it.commandId}" }) { conflict ->
                            ProfileConflictCard(
                                conflict = conflict,
                                operation = state.operation,
                                onResolve = { resolution ->
                                    onAction(MemberProfileUiAction.ResolveConflict(conflict.commandId, resolution))
                                },
                            )
                        }
                        items(state.rejectedUpdates, key = { "rejected-${it.commandId}" }) { rejected ->
                            ProfileRejectedCard(
                                rejected = rejected,
                                operation = state.operation,
                                onEdit = { onAction(MemberProfileUiAction.EditRejected(rejected.commandId)) },
                                onDiscard = { onAction(MemberProfileUiAction.DiscardRejected(rejected.commandId)) },
                            )
                        }
                        state.profile?.let { profile ->
                            item(key = "profile") {
                                ProfileCard(
                                    profile = profile,
                                    editEnabled = state.conflicts.isEmpty() &&
                                        state.rejectedUpdates.isEmpty() &&
                                        state.operation !is ProfileOperationState.Working,
                                    onEdit = { onAction(MemberProfileUiAction.Edit) },
                                )
                            }
                            item(key = "levels") {
                                Button(onClick = onOpenLevels, modifier = Modifier.fillMaxWidth()) {
                                    Text("查看会员等级")
                                }
                            }
                            item(key = "addresses") {
                                Button(onClick = onOpenAddresses, modifier = Modifier.fillMaxWidth()) {
                                    Text("收货地址")
                                }
                            }
                            item(key = "benefits") {
                                Button(onClick = onOpenBenefits, modifier = Modifier.fillMaxWidth()) {
                                    Text("会员成长")
                                }
                            }
                        }
                        val failure = state.refresh as? ProfileRefreshState.Failed
                        if (failure != null) {
                            item(key = "refresh-failure") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = failure.message,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { onAction(MemberProfileUiAction.Refresh) }) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        state.edit?.let { edit ->
            ProfileEditSheet(edit = edit, onAction = onAction)
        }
    }
}

@Composable
private fun ProfileCard(
    profile: MemberProfile,
    editEnabled: Boolean,
    onEdit: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = profile.nickname?.takeIf(String::isNotBlank) ?: "会员 ${profile.userId}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onEdit, enabled = editEnabled) { Text("编辑") }
            }
            ProfileField("手机号", profile.mobile ?: "未绑定")
            ProfileField("邮箱", profile.email ?: "未设置")
            ProfileField("性别", sexLabel(profile.sex))
            ProfileField("积分", profile.point.toString())
            ProfileField("经验值", profile.experience.toString())
            profile.level?.let { level ->
                ProfileField(
                    "会员等级",
                    level.name?.takeIf(String::isNotBlank) ?: "Lv.${level.level ?: "-"}",
                )
            }
        }
    }
}

@Composable
private fun ProfileConflictCard(
    conflict: MemberProfileConflict,
    operation: ProfileOperationState,
    onResolve: (MemberProfileConflictResolution) -> Unit,
) {
    val busy = operation is ProfileOperationState.Working
    val workingCommandId = (operation as? ProfileOperationState.Working)?.commandId
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("个人资料版本冲突", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            ProfileUpdateSnapshot("我的修改", conflict.localProfile)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ProfileUpdateSnapshot("服务器版本", conflict.serverProfile)
            Button(
                onClick = { onResolve(MemberProfileConflictResolution.KeepLocal) },
                enabled = !busy && conflict.localProfile != null && conflict.serverVersion != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (workingCommandId == conflict.commandId) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                } else {
                    Text("保留我的修改")
                }
            }
            OutlinedButton(
                onClick = { onResolve(MemberProfileConflictResolution.UseServer) },
                enabled = !busy && conflict.serverProfile != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("采用服务器版本") }
        }
    }
}

@Composable
private fun ProfileRejectedCard(
    rejected: MemberProfileRejectedUpdate,
    operation: ProfileOperationState,
    onEdit: () -> Unit,
    onDiscard: () -> Unit,
) {
    val busy = operation is ProfileOperationState.Working
    val workingCommandId = (operation as? ProfileOperationState.Working)?.commandId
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
                "个人资料修改未提交",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text("服务器未接受这次修改", color = MaterialTheme.colorScheme.onErrorContainer)
            ProfileUpdateSnapshot("未提交的资料", rejected.localProfile)
            Button(
                onClick = onEdit,
                enabled = !busy && rejected.localProfile != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("重新编辑") }
            OutlinedButton(
                onClick = onDiscard,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (workingCommandId == rejected.commandId) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                } else {
                    Text("恢复服务器资料")
                }
            }
        }
    }
}

@Composable
private fun ProfileUpdateSnapshot(label: String, profile: MemberProfileUpdate?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        if (profile == null) {
            Text("版本内容不可用", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(profile.nickname?.takeIf(String::isNotBlank) ?: "昵称未设置")
            Text(
                listOf(profile.email ?: "邮箱未设置", sexLabel(profile.sex)).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProfileOperationBanner(
    operation: ProfileOperationState,
    onDismiss: () -> Unit,
) {
    val message = when (operation) {
        ProfileOperationState.Idle -> return
        is ProfileOperationState.Working -> "正在处理个人资料"
        is ProfileOperationState.Succeeded -> operation.message
        is ProfileOperationState.Failed -> operation.message
    }
    val color = if (operation is ProfileOperationState.Failed) {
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
        if (operation !is ProfileOperationState.Working) {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileEditSheet(
    edit: ProfileEditState,
    onAction: (MemberProfileUiAction) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = { onAction(MemberProfileUiAction.DismissEditor) }) {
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
            Text("编辑个人资料", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = edit.nickname,
                onValueChange = { onAction(MemberProfileUiAction.EditNicknameChanged(it)) },
                label = { Text("昵称") },
                enabled = !edit.submitting,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = edit.avatar,
                onValueChange = { onAction(MemberProfileUiAction.EditAvatarChanged(it)) },
                label = { Text("头像地址") },
                enabled = !edit.submitting,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = edit.email,
                onValueChange = { onAction(MemberProfileUiAction.EditEmailChanged(it)) },
                label = { Text("邮箱") },
                enabled = !edit.submitting,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("性别", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SEX_OPTIONS.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = edit.sex == option.first,
                        onClick = { onAction(MemberProfileUiAction.EditSexChanged(option.first)) },
                        shape = SegmentedButtonDefaults.itemShape(index, SEX_OPTIONS.size),
                        enabled = !edit.submitting,
                    ) { Text(option.second) }
                }
            }
            edit.errorMessage?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = { onAction(MemberProfileUiAction.SaveEdit) },
                enabled = !edit.submitting,
                modifier = Modifier.fillMaxWidth(),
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

@Composable
private fun ProfileField(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 16.dp))
    }
}

@Composable
private fun ProfileEmpty(
    modifier: Modifier,
    errorMessage: String?,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text("暂时无法获取个人资料")
        errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = onRefresh) { Text("重新加载") }
    }
}

private fun sexLabel(sex: Int?): String = when (sex) {
    1 -> "男"
    2 -> "女"
    else -> "未设置"
}

private val SEX_OPTIONS = listOf(0 to "未设置", 1 to "男", 2 to "女")

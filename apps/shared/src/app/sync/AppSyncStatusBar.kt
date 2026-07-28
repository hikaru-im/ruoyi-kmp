package im.hikaru.ruoyi.client.app.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import im.hikaru.ruoyi.client.core.presentation.toUiMessage

@Composable
fun AppSyncStatusBar(
    state: AppSyncStatusUiState,
    onOpenIssues: () -> Unit,
    onRequestSync: () -> Unit,
) {
    if (!state.isVisible) return

    val hasIssues = state.issueCount > 0
    val containerColor = if (hasIssues) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (hasIssues) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = contentColor,
                )
            }
            Text(
                text = state.statusText(),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            when {
                hasIssues -> TextButton(onClick = onOpenIssues) { Text("查看") }
                !state.isRunning -> TextButton(onClick = onRequestSync) {
                    Text(if (state.retryCount > 0 || state.lastError != null) "重试" else "同步")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSyncIssuesSheet(
    state: AppSyncStatusUiState,
    onDismiss: () -> Unit,
    onOpenIssue: (String) -> Unit,
    onRequestSync: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "同步问题",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
            state.issueGroups.forEach { group ->
                val presentation = group.presentation()
                ListItem(
                    headlineContent = { Text(presentation.title) },
                    supportingContent = {
                        Text(
                            listOfNotNull(
                                group.conflictCount.takeIf { it > 0 }
                                    ?.let { "$it 个版本冲突" },
                                group.rejectedCount.takeIf { it > 0 }
                                    ?.let { "$it${presentation.rejectedDescription}" },
                            ).joinToString("，"),
                        )
                    },
                    trailingContent = {
                        if (presentation.openable) {
                            TextButton(onClick = { onOpenIssue(group.issueKey) }) {
                                Text("处理")
                            }
                        }
                    },
                )
                HorizontalDivider()
            }
            if (state.otherConflictCount > 0) {
                ListItem(
                    headlineContent = { Text("其他数据冲突") },
                    supportingContent = {
                        Text("${state.otherConflictCount} 项需要升级客户端或进入对应功能处理")
                    },
                )
                HorizontalDivider()
            }
            if (state.otherRejectedCount > 0) {
                ListItem(
                    headlineContent = { Text("修改未提交") },
                    supportingContent = {
                        Text("${state.otherRejectedCount} 项数据需要由对应功能处理或升级客户端")
                    },
                )
                HorizontalDivider()
            }
            if (state.retryCount > 0 || state.lastError != null) {
                ListItem(
                    headlineContent = { Text("同步暂时中断") },
                    supportingContent = {
                        state.lastError?.let { Text(it.toUiMessage()) }
                    },
                    trailingContent = {
                        TextButton(onClick = onRequestSync) { Text("重试") }
                    },
                )
            }
            Spacer(modifier = Modifier.size(24.dp))
        }
    }
}

private data class SyncIssuePresentation(
    val title: String,
    val rejectedDescription: String,
    val openable: Boolean,
)

private fun AppSyncIssueGroup.presentation(): SyncIssuePresentation = when (issueKey) {
    MEMBER_ADDRESS_SYNC_ISSUE_KEY -> SyncIssuePresentation(
        title = "收货地址",
        rejectedDescription = "项修改未提交",
        openable = true,
    )
    MEMBER_PROFILE_SYNC_ISSUE_KEY -> SyncIssuePresentation(
        title = "个人资料",
        rejectedDescription = "项修改未提交",
        openable = true,
    )
    MEMBER_SIGN_IN_SYNC_ISSUE_KEY -> SyncIssuePresentation(
        title = "会员签到",
        rejectedDescription = "项签到请求未完成",
        openable = true,
    )
    else -> SyncIssuePresentation(
        title = "其他业务数据",
        rejectedDescription = "项数据未提交",
        openable = false,
    )
}

private fun AppSyncStatusUiState.statusText(): String = when {
    issueCount > 0 -> when {
        conflictCount > 0 && rejectedCount > 0 -> "$issueCount 项同步问题需要处理"
        conflictCount > 0 -> "$conflictCount 项修改存在冲突"
        else -> "$rejectedCount 项修改未能提交"
    }

    isRunning -> "正在同步本地修改"
    retryCount > 0 -> "$retryCount 项修改等待重试"
    lastError != null -> lastError.toUiMessage()
    pendingCount > 0 -> "$pendingCount 项修改等待同步"
    pendingRequest -> "准备同步"
    else -> "同步状态已更新"
}

package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import im.hikaru.ruoyi.client.feature.member.domain.MemberLevel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberLevelScreen(
    state: MemberLevelUiState,
    onAction: (MemberLevelUiAction) -> Unit,
    onBack: (() -> Unit)? = null,
    onLogout: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("会员等级") },
                navigationIcon = {
                    if (onBack != null) {
                        TextButton(onClick = onBack) { Text("返回") }
                    }
                },
                actions = {
                    TextButton(
                        onClick = { onAction(MemberLevelUiAction.Refresh) },
                        enabled = state.refresh !is RefreshState.Refreshing,
                    ) {
                        Text("刷新")
                    }
                    TextButton(onClick = onLogout) {
                        Text("退出")
                    }
                },
            )
        },
    ) { contentPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            when {
                !state.initialized || (state.items.isEmpty() && state.refresh is RefreshState.Refreshing) -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                state.items.isEmpty() -> {
                    EmptyMemberLevels(
                        modifier = Modifier.align(Alignment.Center),
                        errorMessage = (state.refresh as? RefreshState.Failed)?.message,
                        onRefresh = { onAction(MemberLevelUiAction.Refresh) },
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            Text(
                                text = "当前可用等级",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                        items(state.items, key = MemberLevel::level) { level ->
                            MemberLevelRow(level)
                        }
                        val failure = state.refresh as? RefreshState.Failed
                        if (failure != null) {
                            item {
                                RefreshFailure(
                                    message = failure.message,
                                    onRetry = { onAction(MemberLevelUiAction.Refresh) },
                                )
                            }
                        }
                    }
                }
            }

            if (state.items.isNotEmpty() && state.refresh is RefreshState.Refreshing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MemberLevelRow(level: MemberLevel) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = level.name.ifBlank { "等级 ${level.level}" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Lv.${level.level}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "升级经验 ${level.experience} · 享受 ${level.discountPercent}% 折扣",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyMemberLevels(
    modifier: Modifier = Modifier,
    errorMessage: String?,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("暂时没有会员等级", style = MaterialTheme.typography.bodyLarge)
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(onClick = onRefresh) { Text("重新加载") }
    }
}

@Composable
private fun RefreshFailure(
    message: String,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

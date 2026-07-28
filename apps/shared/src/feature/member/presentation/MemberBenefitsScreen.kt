package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import im.hikaru.ruoyi.client.feature.member.domain.MemberExperienceRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInCommandState
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRejectedCommand
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInSummary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberBenefitsScreen(
    state: MemberBenefitsUiState,
    onAction: (MemberBenefitsUiAction) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("会员成长") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(
                        onClick = { onAction(MemberBenefitsUiAction.Refresh) },
                        enabled = state.refresh !is BenefitsRefreshState.Refreshing,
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
            when {
                !state.initialized -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "sign-in") {
                            SignInCard(
                                summary = state.signInSummary,
                                command = state.signInCommand,
                                operation = state.signInOperation,
                                onSignIn = { onAction(MemberBenefitsUiAction.SignIn) },
                                onDismissOperation = {
                                    onAction(MemberBenefitsUiAction.DismissSignInOperation)
                                },
                            )
                        }
                        state.signInCommand.rejected?.let { rejected ->
                            item(key = "sign-in-rejected-${rejected.commandId}") {
                                SignInRejectedCard(
                                    rejected = rejected,
                                    dismissing = state.signInOperation is BenefitsSignInOperationState.Working,
                                    onDismiss = {
                                        onAction(
                                            MemberBenefitsUiAction.DismissSignInRejected(
                                                rejected.commandId,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                        if (state.signInConfigs.isNotEmpty()) {
                            item { SectionTitle("签到规则") }
                            items(state.signInConfigs, key = MemberSignInConfig::day) { config ->
                                SignInConfigRow(config)
                            }
                        }
                        item { SectionTitle("经验记录") }
                        if (state.experienceRecords.isEmpty()) {
                            item { EmptySection("暂无经验记录") }
                        } else {
                            items(state.experienceRecords, key = MemberExperienceRecord::key) { record ->
                                ExperienceRecordRow(record)
                            }
                        }
                        item { SectionTitle("积分记录") }
                        if (state.pointRecords.isEmpty()) {
                            item { EmptySection("暂无积分记录") }
                        } else {
                            items(state.pointRecords, key = MemberPointRecord::id) { record ->
                                PointRecordRow(record)
                            }
                        }
                        item { SectionTitle("签到记录") }
                        if (state.signInRecords.isEmpty()) {
                            item { EmptySection("暂无签到记录") }
                        } else {
                            items(state.signInRecords, key = MemberSignInRecord::key) { record ->
                                SignInRecordRow(record)
                            }
                        }
                        val failure = state.refresh as? BenefitsRefreshState.Failed
                        if (failure != null) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = failure.message,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { onAction(MemberBenefitsUiAction.Refresh) }) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (state.initialized && state.refresh is BenefitsRefreshState.Refreshing) {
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
private fun SignInCard(
    summary: MemberSignInSummary?,
    command: MemberSignInCommandState,
    operation: BenefitsSignInOperationState,
    onSignIn: () -> Unit,
    onDismissOperation: () -> Unit,
) {
    val todaySigned = summary?.todaySignIn == true
    val working = operation is BenefitsSignInOperationState.Working
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("签到统计", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            SummaryField("累计签到", summary?.let { "${it.totalDay} 天" } ?: "--")
            SummaryField("连续签到", summary?.let { "${it.continuousDay} 天" } ?: "--")
            SummaryField(
                "今日状态",
                when {
                    todaySigned -> "已签到"
                    command.pending -> "等待服务器确认"
                    else -> "未签到"
                },
            )
            Button(
                onClick = onSignIn,
                enabled = !todaySigned && !command.pending && !working,
                modifier = Modifier.fillMaxWidth(),
            ) {
                when {
                    working -> CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    todaySigned -> Text("今日已签到")
                    command.pending -> Text("签到请求同步中")
                    else -> Text("立即签到")
                }
            }
            when (operation) {
                BenefitsSignInOperationState.Idle,
                BenefitsSignInOperationState.Working -> Unit
                is BenefitsSignInOperationState.Succeeded,
                is BenefitsSignInOperationState.Failed -> {
                    val message = when (operation) {
                        is BenefitsSignInOperationState.Succeeded -> if (todaySigned) {
                            "签到已由服务器确认"
                        } else {
                            operation.message
                        }
                        is BenefitsSignInOperationState.Failed -> operation.message
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = message,
                            color = if (operation is BenefitsSignInOperationState.Failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissOperation) { Text("关闭") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInRejectedCard(
    rejected: MemberSignInRejectedCommand,
    dismissing: Boolean,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "签到请求未完成",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                memberSignInRejectedMessage(rejected),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onDismiss, enabled = !dismissing) {
                Text(
                    if (rejected.reason == SIGN_IN_ALREADY_COMPLETED) {
                        "关闭并刷新"
                    } else {
                        "关闭并重新签到"
                    },
                )
            }
        }
    }
}

internal fun memberSignInRejectedMessage(rejected: MemberSignInRejectedCommand): String =
    when (rejected.reason) {
        SIGN_IN_DATE_NOT_CURRENT ->
            "${rejected.requestedDate} 的签到请求已经跨日，请关闭后重新签到"
        SIGN_IN_ALREADY_COMPLETED ->
            "服务器已记录今日签到，请关闭后刷新确认"
        else -> "服务器未接受这次签到请求，请关闭后重试"
    }

@Composable
private fun SignInConfigRow(config: MemberSignInConfig) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("第 ${config.day} 天")
        Text("奖励 ${config.point} 积分", color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ExperienceRecordRow(record: MemberExperienceRecord) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(record.title ?: "经验变动", fontWeight = FontWeight.SemiBold)
                Text(signedAmount(record.experience), color = MaterialTheme.colorScheme.primary)
            }
            record.description?.takeIf(String::isNotBlank)?.let { Text(it) }
            record.createTime?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun PointRecordRow(record: MemberPointRecord) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(record.title ?: "积分变动", fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (record.point >= 0) "+${record.point}" else record.point.toString(),
                    color = if (record.point >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            record.description?.takeIf(String::isNotBlank)?.let { Text(it) }
            record.createTime?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SignInRecordRow(record: MemberSignInRecord) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("第 ${record.day} 天", fontWeight = FontWeight.SemiBold)
                record.createTime?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${signedAmount(record.point)} 积分", color = MaterialTheme.colorScheme.primary)
                Text("${signedAmount(record.experience)} 经验", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SummaryField(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun EmptySection(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun signedAmount(value: Int): String = if (value >= 0) "+$value" else value.toString()

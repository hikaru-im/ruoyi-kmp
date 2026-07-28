package im.hikaru.ruoyi.client.feature.member.presentation.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberAuthScreen(
    state: MemberAuthUiState,
    onAction: (MemberAuthUiAction) -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("会员登录") }) },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = "登录后继续使用会员服务",
                style = MaterialTheme.typography.titleMedium,
            )
            PrimaryTabRow(
                selectedTabIndex = if (state.mode == MemberAuthMode.Password) 0 else 1,
            ) {
                Tab(
                    selected = state.mode == MemberAuthMode.Password,
                    onClick = { onAction(MemberAuthUiAction.ModeChanged(MemberAuthMode.Password)) },
                    text = { Text("密码登录") },
                )
                Tab(
                    selected = state.mode == MemberAuthMode.Sms,
                    onClick = { onAction(MemberAuthUiAction.ModeChanged(MemberAuthMode.Sms)) },
                    text = { Text("验证码登录") },
                )
            }
            OutlinedTextField(
                value = state.mobile,
                onValueChange = { onAction(MemberAuthUiAction.MobileChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("手机号") },
                singleLine = true,
                enabled = !state.submitting && !state.sendingSmsCode,
            )
            when (state.mode) {
                MemberAuthMode.Password -> OutlinedTextField(
                    value = state.password,
                    onValueChange = { onAction(MemberAuthUiAction.PasswordChanged(it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = !state.submitting,
                )

                MemberAuthMode.Sms -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.smsCode,
                        onValueChange = { onAction(MemberAuthUiAction.SmsCodeChanged(it)) },
                        modifier = Modifier.weight(1f),
                        label = { Text("验证码") },
                        singleLine = true,
                        enabled = !state.submitting && !state.sendingSmsCode,
                    )
                    androidx.compose.material3.TextButton(
                        onClick = { onAction(MemberAuthUiAction.SendSmsCode) },
                        enabled = !state.submitting && !state.sendingSmsCode && state.smsCooldownSeconds == 0,
                        modifier = Modifier.widthIn(min = 104.dp),
                    ) {
                        when {
                            state.sendingSmsCode -> CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            state.smsCooldownSeconds > 0 -> Text("${state.smsCooldownSeconds}秒")
                            else -> Text("获取验证码")
                        }
                    }
                }
            }
            state.errorMessage?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Button(
                onClick = { onAction(MemberAuthUiAction.Submit) },
                enabled = !state.submitting && !state.sendingSmsCode,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.submitting) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                else Text("登录")
            }
        }
    }
}

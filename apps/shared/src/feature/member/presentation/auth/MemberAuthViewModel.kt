package im.hikaru.ruoyi.client.feature.member.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import im.hikaru.ruoyi.client.core.presentation.toUiMessage
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthRepository
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberAuthResult
import im.hikaru.ruoyi.client.feature.member.domain.auth.MemberSmsScene
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MemberAuthViewModel(
    private val repository: MemberAuthRepository,
    sessionManager: AppSessionManager,
) : ViewModel() {
    private val form = MutableStateFlow(MemberAuthUiState())

    val uiState: StateFlow<MemberAuthUiState> = combine(
        form,
        sessionManager.session,
    ) { current, session -> current.copy(session = session) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            MemberAuthUiState(),
    )

    private var smsCountdownJob: Job? = null

    fun onAction(action: MemberAuthUiAction) {
        when (action) {
            is MemberAuthUiAction.ModeChanged -> form.value = form.value.copy(
                mode = action.value,
                errorMessage = null,
            )
            is MemberAuthUiAction.MobileChanged -> form.value = form.value.copy(mobile = action.value, errorMessage = null)
            is MemberAuthUiAction.PasswordChanged -> form.value = form.value.copy(password = action.value, errorMessage = null)
            is MemberAuthUiAction.SmsCodeChanged -> form.value = form.value.copy(smsCode = action.value, errorMessage = null)
            MemberAuthUiAction.SendSmsCode -> sendSmsCode()
            MemberAuthUiAction.Submit -> submit()
            MemberAuthUiAction.Logout -> logout()
        }
    }

    private fun sendSmsCode() {
        val current = form.value
        if (current.submitting || current.sendingSmsCode || current.smsCooldownSeconds > 0) return
        if (current.mobile.isBlank()) {
            form.value = current.copy(errorMessage = "请输入手机号")
            return
        }
        viewModelScope.launch {
            form.value = form.value.copy(sendingSmsCode = true, errorMessage = null)
            when (val result = repository.sendSmsCode(current.mobile.trim(), MemberSmsScene.Login)) {
                MemberAuthResult.Success -> {
                    form.value = form.value.copy(
                        sendingSmsCode = false,
                        smsCooldownSeconds = SMS_COOLDOWN_SECONDS,
                    )
                    startSmsCountdown()
                }

                is MemberAuthResult.Failure -> form.value = form.value.copy(
                    sendingSmsCode = false,
                    errorMessage = result.error.toUiMessage(),
                )
            }
        }
    }

    private fun startSmsCountdown() {
        smsCountdownJob?.cancel()
        smsCountdownJob = viewModelScope.launch {
            for (seconds in SMS_COOLDOWN_SECONDS - 1 downTo 0) {
                delay(1_000)
                form.value = form.value.copy(smsCooldownSeconds = seconds)
            }
        }
    }

    private fun submit() {
        val current = form.value
        if (current.submitting) return
        if (current.mobile.isBlank()) {
            form.value = current.copy(errorMessage = "请输入手机号")
            return
        }
        if (current.mode == MemberAuthMode.Password && current.password.isBlank()) {
            form.value = current.copy(errorMessage = "请输入密码")
            return
        }
        if (current.mode == MemberAuthMode.Sms && current.smsCode.isBlank()) {
            form.value = current.copy(errorMessage = "请输入验证码")
            return
        }
        viewModelScope.launch {
            form.value = form.value.copy(submitting = true, errorMessage = null)
            val result = when (current.mode) {
                MemberAuthMode.Password -> repository.login(current.mobile.trim(), current.password)
                MemberAuthMode.Sms -> repository.smsLogin(current.mobile.trim(), current.smsCode)
            }
            form.value = when (result) {
                MemberAuthResult.Success -> form.value.copy(
                    submitting = false,
                    password = "",
                    smsCode = "",
                )
                is MemberAuthResult.Failure -> form.value.copy(
                    submitting = false,
                    errorMessage = result.error.toUiMessage(),
                )
            }
        }
    }

    private fun logout() {
        if (form.value.submitting) return
        viewModelScope.launch {
            form.value = form.value.copy(submitting = true, errorMessage = null)
            repository.logout()
            form.value = form.value.copy(submitting = false)
        }
    }

    private companion object {
        const val SMS_COOLDOWN_SECONDS = 60
    }
}

package im.hikaru.ruoyi.client.feature.member.presentation.auth

import im.hikaru.ruoyi.client.core.session.AppSession

data class MemberAuthUiState(
    val session: AppSession = AppSession(),
    val mode: MemberAuthMode = MemberAuthMode.Password,
    val mobile: String = "",
    val password: String = "",
    val smsCode: String = "",
    val submitting: Boolean = false,
    val sendingSmsCode: Boolean = false,
    val smsCooldownSeconds: Int = 0,
    val errorMessage: String? = null,
)

enum class MemberAuthMode {
    Password,
    Sms,
}

sealed interface MemberAuthUiAction {
    data class ModeChanged(val value: MemberAuthMode) : MemberAuthUiAction
    data class MobileChanged(val value: String) : MemberAuthUiAction
    data class PasswordChanged(val value: String) : MemberAuthUiAction
    data class SmsCodeChanged(val value: String) : MemberAuthUiAction
    data object SendSmsCode : MemberAuthUiAction
    data object Submit : MemberAuthUiAction
    data object Logout : MemberAuthUiAction
}

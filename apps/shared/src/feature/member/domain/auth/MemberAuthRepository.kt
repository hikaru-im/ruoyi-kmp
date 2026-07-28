package im.hikaru.ruoyi.client.feature.member.domain.auth

import im.hikaru.ruoyi.client.core.error.DataError

sealed interface MemberAuthResult {
    data object Success : MemberAuthResult
    data class Failure(val error: DataError) : MemberAuthResult
}

object MemberSmsScene {
    const val Login: Int = 1
}

interface MemberAuthRepository {
    suspend fun login(mobile: String, password: String): MemberAuthResult

    suspend fun smsLogin(mobile: String, code: String): MemberAuthResult

    suspend fun socialLogin(type: Int, code: String, state: String): MemberAuthResult

    suspend fun weixinMiniAppLogin(
        phoneCode: String,
        loginCode: String,
        state: String,
    ): MemberAuthResult

    suspend fun sendSmsCode(mobile: String, scene: Int = MemberSmsScene.Login): MemberAuthResult

    suspend fun validateSmsCode(
        mobile: String,
        code: String,
        scene: Int = MemberSmsScene.Login,
    ): MemberAuthResult

    suspend fun logout()
}

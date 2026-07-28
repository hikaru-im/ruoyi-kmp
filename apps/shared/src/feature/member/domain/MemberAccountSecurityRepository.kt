package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError

sealed interface MemberAccountCommandResult {
    data object Success : MemberAccountCommandResult
    data class Failure(val error: DataError) : MemberAccountCommandResult
}

interface MemberAccountSecurityRepository {
    suspend fun updateMobile(
        mobile: String,
        code: String,
        oldCode: String? = null,
    ): MemberAccountCommandResult

    suspend fun updateMobileByWeixin(code: String): MemberAccountCommandResult

    suspend fun updatePassword(
        password: String,
        code: String,
    ): MemberAccountCommandResult

    suspend fun resetPassword(
        mobile: String,
        password: String,
        code: String,
    ): MemberAccountCommandResult
}

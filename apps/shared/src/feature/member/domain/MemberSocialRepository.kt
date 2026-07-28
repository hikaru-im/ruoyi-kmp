package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError
import kotlinx.coroutines.flow.Flow

interface MemberSocialRepository {
    fun observeSocialUser(type: Int): Flow<MemberSocialUser?>

    suspend fun refreshSocialUser(
        type: Int,
        force: Boolean = false,
    ): MemberSocialRefreshOutcome

    fun observeSubscribeTemplates(): Flow<List<MemberSocialSubscribeTemplate>>

    suspend fun refreshSubscribeTemplates(
        force: Boolean = false,
    ): MemberSocialRefreshOutcome

    suspend fun bind(
        type: Int,
        code: String,
        state: String,
    ): MemberSocialCommandResult

    suspend fun unbind(
        type: Int,
        openid: String,
    ): MemberSocialCommandResult

    suspend fun getWxaQrcode(request: MemberSocialWxaQrcodeRequest): MemberSocialCommandResultWithValue<String>
}

sealed interface MemberSocialCommandResultWithValue<out T> {
    data class Success<T>(val value: T) : MemberSocialCommandResultWithValue<T>
    data class Failure(val error: DataError) : MemberSocialCommandResultWithValue<Nothing>
}

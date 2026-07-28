package im.hikaru.ruoyi.client.feature.member.domain

import im.hikaru.ruoyi.client.core.error.DataError

data class MemberSocialUser(
    val type: Int,
    val openid: String?,
    val nickname: String?,
    val avatar: String?,
)

data class MemberSocialSubscribeTemplate(
    val id: String,
    val title: String?,
    val content: String?,
    val example: String?,
    val type: Int?,
)

data class MemberSocialWxaQrcodeRequest(
    val scene: String? = null,
    val path: String,
    val width: Int? = null,
    val autoColor: Boolean? = null,
    val checkPath: Boolean? = null,
    val hyaline: Boolean? = null,
)

sealed interface MemberSocialRefreshOutcome {
    data object Updated : MemberSocialRefreshOutcome
    data object Skipped : MemberSocialRefreshOutcome
    data class Failed(val error: DataError) : MemberSocialRefreshOutcome
}

sealed interface MemberSocialCommandResult {
    data object Success : MemberSocialCommandResult
    data class Failure(val error: DataError) : MemberSocialCommandResult
}

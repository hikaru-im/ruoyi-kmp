package im.hikaru.ruoyi.client.feature.member.domain.auth

import im.hikaru.ruoyi.client.core.error.DataError

data class MemberWeixinJsapiSignature(
    val appId: String?,
    val nonceStr: String?,
    val timestamp: Long?,
    val url: String?,
    val signature: String?,
)

sealed interface MemberCapabilityResult<out T> {
    data class Success<T>(val value: T) : MemberCapabilityResult<T>
    data class Failure(val error: DataError) : MemberCapabilityResult<Nothing>
}

interface MemberAuthCapabilities {
    suspend fun socialAuthRedirect(
        type: Int,
        redirectUri: String,
    ): MemberCapabilityResult<String>

    suspend fun createWeixinJsapiSignature(
        url: String,
    ): MemberCapabilityResult<MemberWeixinJsapiSignature>
}

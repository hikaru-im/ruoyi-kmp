package im.hikaru.ruoyi.client.feature.member.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialSubscribeTemplate
import im.hikaru.ruoyi.client.feature.member.domain.MemberSocialUser
import im.hikaru.ruoyi.contracts.app.member.MemberSocialSubscribeTemplateResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSocialUserResponse

@Entity(
    tableName = "member_social_users",
    primaryKeys = ["tenant_id", "user_id", "social_type"],
)
data class MemberSocialUserEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "social_type") val socialType: Int,
    val openid: String?,
    val nickname: String?,
    val avatar: String?,
)

fun MemberSocialUserEntity.toDomain(): MemberSocialUser = MemberSocialUser(
    type = socialType,
    openid = openid,
    nickname = nickname,
    avatar = avatar,
)

fun MemberSocialUserResponse.toEntity(
    tenantId: Long,
    userId: Long,
    socialType: Int,
): MemberSocialUserEntity = MemberSocialUserEntity(
    tenantId = tenantId,
    userId = userId,
    socialType = socialType,
    openid = openid,
    nickname = nickname,
    avatar = avatar,
)

@Entity(
    tableName = "member_social_templates",
    primaryKeys = ["tenant_id", "template_id"],
)
data class MemberSocialSubscribeTemplateEntity(
    @ColumnInfo(name = "tenant_id") val tenantId: Long,
    @ColumnInfo(name = "template_id") val templateId: String,
    val title: String?,
    val content: String?,
    val example: String?,
    @ColumnInfo(name = "template_type") val templateType: Int?,
)

fun MemberSocialSubscribeTemplateEntity.toDomain(): MemberSocialSubscribeTemplate =
    MemberSocialSubscribeTemplate(
        id = templateId,
        title = title,
        content = content,
        example = example,
        type = templateType,
    )

fun MemberSocialSubscribeTemplateResponse.toEntity(tenantId: Long): MemberSocialSubscribeTemplateEntity? =
    id?.takeIf(String::isNotBlank)?.let {
        MemberSocialSubscribeTemplateEntity(
            tenantId = tenantId,
            templateId = it,
            title = title,
            content = content,
            example = example,
            templateType = type,
        )
    }

package im.hikaru.ruoyi.client.app.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * 应用导航路由定义
 * 使用 Kotlin Serialization 提供类型安全的导航
 */
@Serializable
sealed interface AppRoute : NavKey {
    /**
     * 会员认证（登录）
     */
    @Serializable
    data object Auth : AppRoute

    /**
     * 会员个人资料
     */
    @Serializable
    data object Profile : AppRoute

    /**
     * 会员等级
     */
    @Serializable
    data object Levels : AppRoute

    /**
     * 收货地址列表
     */
    @Serializable
    data object Addresses : AppRoute

    /**
     * 会员成长/福利
     */
    @Serializable
    data object Benefits : AppRoute
}

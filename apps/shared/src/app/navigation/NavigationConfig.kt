package im.hikaru.ruoyi.client.app.navigation

import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

/**
 * Navigation 3 序列化配置
 * 用于配置 rememberNavBackStack 的 SerializersModule
 */
val appSerializersModule = SerializersModule {
    polymorphic(AppRoute::class) {
        subclass(AppRoute.Auth::class, AppRoute.Auth.serializer())
        subclass(AppRoute.Profile::class, AppRoute.Profile.serializer())
        subclass(AppRoute.Levels::class, AppRoute.Levels.serializer())
        subclass(AppRoute.Addresses::class, AppRoute.Addresses.serializer())
        subclass(AppRoute.Benefits::class, AppRoute.Benefits.serializer())
    }
}

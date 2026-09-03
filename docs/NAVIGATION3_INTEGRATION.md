# Navigation 3 集成完成

## 概述

已成功将 **Jetpack Compose Navigation 3** 集成到 KMP 项目中，替换了原有的简单枚举导航方案。

## 添加的依赖

```yaml
# apps/shared/module.yaml
dependencies:
  - org.jetbrains.androidx.navigation3:navigation3-ui:1.1.0-alpha01
  # 注意：navigation3-runtime 不需要单独添加，
  # 它会被 navigation3-ui 自动引入
```

## 核心架构

### 1. 路由定义 (NavigationRoutes.kt)

使用 Kotlin Serialization 实现类型安全的路由：

```kotlin
@Serializable
sealed interface AppRoute : NavKey {
    @Serializable data object Auth : AppRoute
    @Serializable data object Profile : AppRoute
    @Serializable data object Levels : AppRoute
    @Serializable data object Addresses : AppRoute
    @Serializable data object Benefits : AppRoute
}
```

### 2. 序列化配置 (NavigationConfig.kt)

配置多态序列化模块：

```kotlin
val appSerializersModule = SerializersModule {
    polymorphic(AppRoute::class) {
        subclass(AppRoute.Auth::class, AppRoute.Auth.serializer())
        subclass(AppRoute.Profile::class, AppRoute.Profile.serializer())
        // ...
    }
}
```

### 3. 导航显示 (AppNavHost.kt)

使用 `NavDisplay` + `entryProvider` DSL：

```kotlin
@Composable
fun AppNavDisplay(
    backStack: MutableList<AppRoute>,
    ...
) {
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<AppRoute.Profile> {
                MemberProfileRoute(...)
            }
            // ...
        }
    )
}
```

### 4. 应用入口 (RuoYiApp.kt)

使用 `rememberNavBackStack` 创建返回栈：

```kotlin
val backStack = rememberNavBackStack(
    AppRoute.Profile,  // 初始路由
    configuration = SavedStateConfiguration {
        serializersModule = appSerializersModule
    }
)
```

## Navigation 3 的优势

### ✅ 相比旧方案的改进

| 特性 | 旧方案 (枚举) | Navigation 3 |
|------|--------------|--------------|
| **返回栈管理** | ❌ 无 | ✅ 完整支持 |
| **参数传递** | ❌ 手动回调 | ✅ 类型安全 |
| **状态保存** | ❌ 切换丢失 | ✅ 自动保存 |
| **深度链接** | ❌ 不支持 | ✅ 原生支持 |
| **转场动画** | ❌ 无 | ✅ 可配置 |
| **扩展性** | ❌ 修改枚举 | ✅ 添加路由 |

### ✅ Navigation 3 vs Navigation 2

| 对比项 | Navigation 2 | Navigation 3 |
|--------|--------------|--------------|
| **API 风格** | 命令式 NavController | 声明式 user-owned back stack |
| **多平台支持** | 仅 Android | 完整 KMP 支持 |
| **状态所有权** | 框架管理 | 开发者拥有 |
| **类型安全** | 字符串路由 | Kotlin Serialization |
| **Compose 优先** | 后期添加 | 原生设计 |

## 使用方式

### 导航到新界面

```kotlin
// 在任何 Composable 中（需要访问 backStack）
backStack.add(AppRoute.Levels)
```

### 返回上一页

```kotlin
backStack.removeLastOrNull()
```

### 清空栈并重置

```kotlin
backStack.clear()
backStack.add(AppRoute.Auth)
```

### 带参数的路由（未来扩展）

```kotlin
@Serializable
data class ProfileRoute(val userId: Long) : AppRoute

// 导航
backStack.add(ProfileRoute(userId = 123))

// 接收
entry<ProfileRoute> { route ->
    ProfileScreen(userId = route.userId)
}
```

## 文件结构

```
apps/shared/src/app/
├── RuoYiApp.kt                      # 应用入口，创建 backStack
└── navigation/
    ├── NavigationRoutes.kt          # 路由定义 (AppRoute)
    ├── NavigationConfig.kt          # 序列化配置
    └── AppNavHost.kt                # NavDisplay 配置
```

## 注意事项

1. **只添加 navigation3-ui**
   - `navigation3-runtime` 会自动引入
   - JetBrains 不发布单独的 runtime 包

2. **版本兼容性**
   - `navigation3-ui:1.1.0-alpha01` 需要配合
   - `lifecycle-viewmodel-navigation3:2.10.0`

3. **序列化配置是必须的**
   - KMP 项目必须显式配置 `SerializersModule`
   - Android 原生项目可以使用反射序列化器

4. **Back Stack 所有权**
   - Navigation 3 的核心理念是开发者拥有返回栈
   - 使用 `MutableList<AppRoute>` 作为状态
   - 框架只负责渲染和状态保存

## 编译状态

✅ **Navigation 3 集成成功**
- 依赖解析通过
- 所有 Navigation 相关代码编译通过
- 现有编译错误（MemberBenefitsViewModel）与 Navigation 无关

## 参考资料

- [Navigation 3 官方文档](https://developer.android.com/jetpack/androidx/releases/navigation3)
- [Kotlin Multiplatform Navigation 3](https://kotlinlang.org/docs/multiplatform/compose-navigation-3.html)
- [Navigation 3 发布说明](https://developer.android.com/jetpack/androidx/releases/navigation3)

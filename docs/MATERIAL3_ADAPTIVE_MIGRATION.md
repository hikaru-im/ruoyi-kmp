# Material 3 Adaptive Migration

本文定义 RuoYi KMP 客户端迁移到 Material 3 Adaptive 的目标结构、版本边界和实施顺序。
它是 [`CLIENT_ARCHITECTURE.md`](CLIENT_ARCHITECTURE.md) 的 UI 与导航专项设计，不替代其中的
数据、同步、安全和 Feature 分层约束。

结论先行：当前应采用“兼容轨”，在 Kotlin Toolchain `0.11.1` 已解析的 Compose `1.10.x`
基础上接入稳定版 Navigation 3、同线 Navigation Suite 和 Adaptive `1.3.0-beta02`；不要为了
追逐最新 Material 3 alpha 单独把 UI 依赖提升到 Compose `1.12.x`。

## Goals

- 同一套共享 UI 在 Android、iOS 和 JVM Desktop 上根据窗口能力自然适配。
- 用 Navigation 3 的类型安全 BackStack 表达页面历史、深链和恢复，不再使用全局 `enum + when`。
- 顶层导航在 bottom bar、rail 和 wide rail/drawer 之间切换时不改变业务目的地语义。
- 地址等层级内容在窄屏保持顺序导航，在宽屏同时展示 list/detail，并保持一致的返回行为。
- 自适应状态只影响展示，不进入 Domain、Repository 或业务 ViewModel。
- 每个阶段都可以独立构建、测试和回滚，不要求一次性重写所有 Screen。

Non-goals：

- 不把“自适应”理解成按 Android/iOS/Desktop 分别维护页面。
- 不根据设备名称或方向决定布局，也不在 Feature 中散落手写宽度断点。
- 不为只有一个内容层级的页面强行创建双窗格。
- 不在本轮因为参考项目是多模块而立即物理拆分 `apps/shared`。
- 不同时升级 Kotlin Toolchain、Compose、导航、设计系统和全部页面。

## Baseline and reference findings

### Current project

- Kotlin Toolchain：`0.11.1`。
- `$compose.material3` 实际解析为 `1.10.0-alpha05`。
- 客户端目标：Android、iOS Arm64、iOS Simulator Arm64、JVM Desktop。
- `RuoYiApp.kt` 通过 `MemberDestination enum + when` 切换页面，没有可恢复 BackStack。
- 每个会员页面已有 Route/Screen/ViewModel 分层，但页面各自直接创建 Material 3 `Scaffold`。
- Lifecycle Compose 已对齐到 `2.10.0`；`apps/shared/module.yaml` 尚未声明 Navigation 3、
  Navigation Suite 或 Adaptive。

### What to learn from `references/app`

参考项目已经验证了以下结构：

- App 作为 composition root，聚合认证图和主业务图。
- Feature 通过 `EntryProviderScope<NavKey>.featureGraph()` 注册入口。
- Route 是 `@Serializable NavKey`，BackStack 使用 saveable-state 和 ViewModel store decorators。
- `NavigationSuiteScaffold` 使用 `currentWindowAdaptiveInfoV2()` 决定顶层导航形态。
- Session 失效由 App Shell 清理 BackStack，Feature 不持有全局导航控制器。

需要有意识地不照搬：

- 参考项目使用 Kotlin `2.4.0`、Compose Multiplatform `1.11.1`、Material 3
  `1.11.0-alpha07`，不能把其依赖版本原样复制到当前 Toolchain。
- 参考项目使用 Koin annotations/KSP；本项目已决定保留显式 Koin DSL。
- 参考项目已经物理拆成大量 Gradle module；本项目先保持 package 边界，达到既定门槛再拆。
- 参考项目当前只使用 Adaptive Navigation Suite，尚未落地 list-detail/supporting pane；双窗格方案
  依据官方 Adaptive/Navigation 3 API 设计，不把参考项目视为这部分的验证证据。

## Architecture decisions

### One navigation model, multiple presentations

Navigation 3 BackStack 是页面历史的唯一事实源。窗口变化只能改变同一组 NavEntry 的呈现方式，
不能创建第二份业务导航状态：

```mermaid
flowchart LR
    Intent["User intent / deep link"] --> Stack["Navigation 3 BackStack"]
    Stack --> Strategy["Adaptive scene strategy"]
    Info["WindowAdaptiveInfo V2"] --> Strategy
    Strategy --> Compact["Compact: one entry at a time"]
    Strategy --> Expanded["Expanded: coordinated panes"]
```

例如 `MemberAddressDetail(addressId)` 在 compact 窗口中是独立页面，在 expanded 窗口中是地址列表
右侧 detail pane；两者使用同一个 NavKey。禁止再在列表 ViewModel 中维护另一份
`selectedAddressId` 作为导航真相。

### App Shell ownership

目标 App Shell：

```text
RuoYiApp
  RuoYiTheme
  AppSessionGate
    LoggedOutGraph
    LoggedInShell
      AppAdaptiveScaffold
        NavigationSuiteScaffold
        ConnectivityBanner
        GlobalSnackbarHost
        SyncStatusSurface
        AppNavigationHost (NavDisplay)
          Feature entry providers
          Adaptive scene strategies
  DeepLinkDispatcher
```

职责边界：

| Owner | Owns | Must not own |
| --- | --- | --- |
| `AppSessionGate` | 登录根图、登出清栈、待恢复深链 | Feature 页面状态 |
| `AppAdaptiveScaffold` | WindowAdaptiveInfo、顶层导航形态、全局 chrome/insets | 业务加载与选择状态 |
| `AppNavigationHost` | BackStack、entry decorators、scene strategies、Feature Graph 聚合 | Repository 和业务判断 |
| Feature Graph | Route 到 Route/Screen 的绑定、局部导航回调 | Session 根切换和其他 Feature 实现 |
| Feature Route | ViewModel 获取、状态收集、副作用和导航回调 | Window breakpoint 和全局 BackStack 生命周期 |
| Feature Screen | 纯渲染、局部交互、pane 内容 | DAO、HTTP、NavController/BackStack |

### Adaptive information policy

- 使用 `currentWindowAdaptiveInfoV2()`；旧的 `currentWindowAdaptiveInfo()` 已弃用。
- 决策基于 `WindowSizeClass + Posture`，不得只读取设备型号、平台或 portrait/landscape。
- `WindowAdaptiveInfo` 属于 Compose 展示层。不得放进 UiState、Domain Model 或 Repository。
- App Shell 可以将同一份 `WindowAdaptiveInfo` 传给 Navigation Suite 与 pane strategy，避免同一帧
  使用不同规则。
- Feature 需要简单响应式排版时，接收 UI 层派生的 layout mode 或使用 design-system layout token；
  不要把原始像素宽度传给 ViewModel。
- 使用库提供的 `calculatePaneScaffoldDirective()` 和默认 adapt strategy 作为起点；只有产品行为确实
  不满足时才覆盖 pane priority、reflow、levitate、preferred size 或 animation。

V2 默认宽度等级如下，具体布局仍需结合 posture 和可用空间：

| Width class | Default range | Primary policy |
| --- | --- | --- |
| Compact | `< 600dp` | 单窗格、bottom navigation、全宽内容 |
| Medium | `600dp ..< 840dp` | rail 或双列内容；pane 是否并排由 directive 决定 |
| Expanded | `840dp ..< 1200dp` | rail + list/detail 或 supporting pane |
| Large | `1200dp ..< 1600dp` | wide rail/drawer + 受约束的多窗格内容 |
| Extra large | `>= 1600dp` | 保持内容最大宽度，避免无边界拉伸；按需第三 pane |

这些范围不是业务常量。Feature 不应复制 `600/840/1200/1600`；统一封装在 design-system 的
layout policy，或直接交给 Adaptive library。

### Top-level navigation policy

`NavigationSuiteScaffold` 只负责顶层目的地的视觉容器：

- 初始目的地只包含真实高频业务入口；当前会员切片先保留 `Profile`，后续按产品信息架构加入首页、
  消息等，不把“等级”“地址详情”伪装成顶层 tab。
- compact 默认 bottom navigation；medium/expanded 默认 rail；large/XL 可评估 wide rail 或 drawer。
- 切换形态时 route identity、选中项和 content state 不变。
- 二级 detail route 是否显示顶层导航由 App-owned route metadata 决定。compact detail 默认隐藏
  bottom bar；expanded detail 可保留 rail，避免页面宽度跳变。
- 选择当前 tab 时回到该 tab 根；选择其他 tab 时替换上一个 top-level segment。
- 第一阶段保持单一根 BackStack。只有产品明确要求跨 tab 保留多层历史，且恢复/深链测试完善后，
  才引入 per-tab back stack。

建议由 App 定义少量稳定 metadata/marker，而不是让 Feature 操作 Scaffold：

```kotlin
interface TopLevelDestination : NavKey

enum class NavigationVisibility {
    Adaptive,
    Hidden,
}
```

### Insets and edge-to-edge

- 平台入口启用 edge-to-edge；App Shell 是 system bars、navigation suite 和全局 banner 的 inset owner。
- padding 每层只能消费一次。Feature Screen 不得再次无条件叠加 system bar insets。
- Top app bar 若处于已处理 safe area 的 host 内，应显式使用零 window insets；若独立预览/使用，
  由 design-system scaffold wrapper 提供正确 insets。
- 键盘、IME、display cutout 和折叠铰链必须进入验证矩阵，不能只在普通竖屏手机上验收。

## Screen mapping

| Current screen | Target adaptive pattern | Compact | Expanded/Large | Navigation truth |
| --- | --- | --- | --- | --- |
| Member auth | Constrained single pane | 全宽表单 + 合理边距 | 居中，表单最大宽度约 `480dp` | Auth NavKey |
| Member profile | Top-level + supporting content | 摘要与操作顺序排列 | 资料摘要与操作/状态分栏；有独立上下文后再用 supporting pane | `MemberProfile` |
| Member levels | Responsive list | 单列列表 | 受约束列表或多列；无 detail 前不使用 pane scaffold | `MemberLevels` |
| Member addresses | List-detail | 列表进入独立详情页 | 地址列表与详情并排，编辑可按需成为 extra pane | `MemberAddresses` + `MemberAddressDetail(id)` |
| Member benefits | Supporting pane | 摘要、签到、记录顺序排列 | 主记录流 + 持续可见的签到/统计 supporting pane | 独立 NavKey 或 scene metadata |

补充约束：

- Pane 是信息层级，不是卡片装饰。没有独立选择、详情或返回语义时，优先普通响应式 Row/Grid。
- 地址是第一个 pane pilot，因为它同时具备稳定 ID、列表选择、详情/编辑和明确返回语义。
- profile/benefits 只有在 supporting 内容具有独立状态或导航价值时才升级为 Scene Strategy。
- 所有长列表使用稳定 key；窗口变化不能重置滚动、分页、表单输入或刷新状态。
- Large/XL 下使用 `contentMaxWidth`、pane preferred size 和 margin token，避免表单/文本横跨整个窗口。

## Navigation 3 and pane integration

### Route model

建议的首批 route：

```kotlin
@Serializable
data object MemberProfile : TopLevelDestination

@Serializable
data object MemberLevels : NavKey

@Serializable
data object MemberAddresses : NavKey

@Serializable
data class MemberAddressDetail(val addressId: Long) : NavKey

@Serializable
data object MemberBenefits : NavKey
```

Feature 提供 `EntryProviderScope<NavKey>.memberGraph(...)`，App 只负责调用它。Route 参数只保存稳定
ID；Screen 通过 ViewModel/Repository 观察 Room，不把 Domain Model 放入 BackStack。

### State restoration

`NavDisplay` 至少安装：

- saveable-state holder decorator，恢复每个 entry 的 Compose saveable state；
- ViewModel store decorator，使 ViewModel 生命周期与 NavEntry 对齐；
- App-owned chrome decorator/metadata（若采用），统一 top bar、FAB 和 navigation visibility。

所有 NavKey 注册到 `SerializersModule`。恢复后的 Route 只重建本地数据观察，远端请求仍经过
`refreshIfStale()`，避免旋转、窗口拖拽或进程恢复导致请求风暴。

### Pane strategy choice

推荐最终使用 `adaptive-navigation3`：

- `rememberListDetailSceneStrategy()` + list/detail metadata 管理地址。
- `rememberSupportingPaneSceneStrategy()` + main/supporting metadata 管理确有导航意义的 supporting pane。
- Scene strategy 加到 `NavDisplay`，使 compact/expanded 共用同一 BackStack 和 predictive back 语义。

迁移中间态可以先用 `rememberListDetailPaneScaffoldNavigator()` / individual pane scaffold，在
Navigation 3 根导航稳定后再接 Scene Strategy。但同一个 Feature 不能长期同时维护 pane navigator
history 和 Navigation 3 history；中间态必须标记移除期限。

`adaptive-navigation3` 在 `1.3.0-beta02` 仍标记 experimental。所有 opt-in 集中在
`app/navigation/adaptive` 和少量 Feature graph 文件，不向 Domain 或通用 UI 组件扩散。

## Version strategy

截至 2026-07-25 的版本证据：

| Component | Current/effective | Latest checked | Decision now |
| --- | --- | --- | --- |
| Kotlin Toolchain | `0.11.1` | project-controlled | 保持 |
| Material 3 | `1.10.0-alpha05` | `1.12.0-alpha03` | 保持 Toolchain 解析版本 |
| Navigation Suite | not present | `1.12.0-alpha03` | 使用 `1.10.0-alpha05` 与 Material 3 对齐 |
| Adaptive | not present | `1.3.0-beta02` | 使用 `1.3.0-beta02` |
| Navigation 3 UI | not present | `1.2.0-alpha02` | 使用稳定补丁 `1.1.1` |
| Adaptive Navigation 3 | not present | `1.3.0-beta02` | 地址 pilot 启用 `1.3.0-beta02` |
| Lifecycle Compose/Navigation 3 | `2.10.0` / not present | `2.11.0` | 保持 `2.10.0`，与 Compose 1.10/Navigation 3 `1.1.1` 对齐 |

兼容轨建议依赖：

```yaml
dependencies:
  - org.jetbrains.androidx.navigation3:navigation3-ui:1.1.1
  - org.jetbrains.androidx.lifecycle:lifecycle-viewmodel:2.10.0
  - org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0
  - org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.10.0
  - org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-navigation3:2.10.0
  - org.jetbrains.compose.material3:material3-adaptive-navigation-suite:1.10.0-alpha05
  - org.jetbrains.compose.material3.adaptive:adaptive:1.3.0-beta02
  - org.jetbrains.compose.material3.adaptive:adaptive-navigation3:1.3.0-beta02
```

依据：Adaptive `1.3.0-beta02` 的发布 POM 依赖 Compose foundation/ui `1.10.0`；
Adaptive Navigation 3 依赖 Navigation 3 UI `1.1.0`；Navigation 3 UI `1.1.1` 同样依赖 Compose
`1.10.0`。这与当前 Toolchain 的 Compose 线相容。Navigation Suite `1.10.0-alpha05` 与当前
Material 3 精确对齐，直接声明 Adaptive `1.3.0-beta02` 会统一其传递的旧 Adaptive `1.2.0`。
Navigation 3 UI 需要 Lifecycle `2.10.0` 线；当前三项 Lifecycle 已同步对齐。Lifecycle
`2.11.0` 会依赖 Compose runtime `1.11.0`，因此留到 Toolchain/Compose 整体升级。

升级轨规则：

1. 先升级 Kotlin Toolchain，并确认它统一解析 Compose foundation/runtime/ui、Material 3 和编译器。
2. Material 3 与 Navigation Suite 始终使用同一版本线，例如同时升级到 `1.12.0-alpha03`。
3. 检查 Adaptive/Navigation 3 POM，不允许同一图中同时出现两条 Compose minor line。
4. JVM、Android、iOS metadata 和实际编译全部通过后才提交版本升级。
5. 不因“latest”单独固定 Material 3 `1.12.x`；该版本会拉入 Compose `1.12.0-beta01`，当前不能
   作为局部依赖升级。

### Validation record (2026-07-25)

使用临时依赖声明对当前 `apps/shared` 执行 Amper 探针，随后已恢复原始 `module.yaml`：

- `show dependencies` 成功解析 Android、JVM、iOS Arm64 和 iOS Simulator Arm64 的
  `adaptive-navigation3:1.3.0-beta02` 变体。
- Compose foundation 最终统一为 Toolchain 提供的 `1.10.3`；Material 3 保持
  `1.10.0-alpha05`，没有引入 Compose `1.11/1.12`。
- Navigation Suite 保持 `1.10.0-alpha05`；Adaptive core/layout/navigation/navigation3 统一为
  `1.3.0-beta02`。
- 初始 Navigation 3 探针曾提示 Lifecycle `2.9.6` 被 `2.10.0` 覆盖；客户端依赖审计后已将
  Lifecycle Compose 三项显式对齐到 `2.10.0`，不再保留旧的直接声明。
- 独立最小 KMP 探针实际调用 `currentWindowAdaptiveInfoV2()`、`NavigationSuiteScaffold`、
  `rememberListDetailSceneStrategy()` 和 `rememberSupportingPaneSceneStrategy()`；JVM 与 Android
  均编译成功，证明关键 API 在推荐版本组合中可用。探针源与临时依赖声明在验证后已移除。
- JVM 编译在依赖解析和 KSP 后，停在现有 `AppDatabaseMigrations.kt` 的 Room 3
  `async/executeSQL` 未解析，共 16 个错误。恢复原始依赖后重跑得到完全相同错误，因此不是
  Adaptive/Navigation 引入的回归。
- Android 共享代码编译会遇到同一基线阻塞，本轮不将 Android build 标记为通过；iOS link/runtime
  也未在 Windows/WSL 环境声称已验证。
- 后续客户端依赖审计已移除 Android/JVM/iOS 重复的 `sqlite-bundled` 声明，公共 KMP 依赖仍覆盖
  全部目标，重复节点 warning 已清零。Toolchain 隐式 serialization `1.10.0` 被项目统一使用的
  `1.11.0` 覆盖仍会产生提示，待 Toolchain catalog 升级后自然消除。

## Migration phases

### Phase 0: dependency and behavior baseline

1. 增加兼容轨依赖，记录所有平台的解析图。
2. 保持现有页面行为不变，完成 JVM/Android compile 与现有测试。
3. 建立 compact/medium/expanded/large/XL 的 screenshot/semantics 测试夹具。

Exit：无依赖降级、无第二条 Compose minor line、无新增编译 warning。

### Phase 1: Navigation 3 application shell

1. 创建 serializable `AppNavKey`/member routes 和 serializers module。
2. 创建 `AppSessionGate`、`AppNavigationHost`、Feature Graph。
3. 安装 saveable-state/ViewModel decorators，迁移 auth reset、back 和 deep link。
4. 删除 `MemberDestination enum + when`。

Exit：登录/登出、系统返回、深链、进程恢复和重复 `ScreenStarted` 测试通过。

### Phase 2: Adaptive top-level shell

1. 引入 `currentWindowAdaptiveInfoV2()` 和 `NavigationSuiteScaffold`。
2. 统一 edge-to-edge、system/IME insets、Snackbar、connectivity/sync surface。
3. 添加 route chrome metadata，明确 compact detail 的导航栏可见性。

Exit：窗口跨等级实时变化时 route、选中项、滚动和表单状态不丢失，页面无双重 padding。

### Phase 3: address list-detail pilot

1. 将地址列表、详情、编辑建模为独立 NavKey。
2. 用 `ListDetailSceneStrategy` 在 expanded 窗口组合 pane。
3. 覆盖 compact back、expanded selection、窗口缩放、删除当前项和深链到详情。
4. 观察 beta API、性能和跨平台差异，再决定是否推广。

Exit：同一测试用例在单 pane 与双 pane 下得到一致业务结果；BackStack 是唯一选择事实源。

### Phase 4: controlled rollout

1. Member benefits 按实际交互引入 supporting pane。
2. Profile 和 levels 先完成 content width/grid，自有独立详情后再使用 pane。
3. 抽取被两个以上 Feature 验证过的 layout token/component 到 `core/designsystem`。

Exit：无 Feature 私有断点复制，无纯装饰 pane，无不可访问的宽屏操作。

### Phase 5: toolchain upgrade

独立变更升级 Toolchain/Compose/Material 3。不得与新 Feature、数据库迁移或同步协议发布绑定。

## Verification matrix

建议最低窗口集合：

| Case | Viewport example | Assertions |
| --- | --- | --- |
| Compact phone | `390 x 844dp` | bottom navigation、单 pane、IME 后主操作可见 |
| Medium/foldable | `700 x 1000dp` | rail/directive 正确、折叠特征不遮挡内容 |
| Expanded tablet | `1024 x 768dp` | list/detail、返回与选择一致 |
| Large desktop | `1440 x 900dp` | wide chrome、内容最大宽度、键盘/鼠标操作 |
| Extra-large desktop | `1800 x 1000dp` | 内容不无限拉伸、pane margin/size 合理 |

每个阶段至少验证：

- Navigation：冷启动、登录、登出、系统返回、predictive back、深链、进程/窗口恢复。
- Adaptive：跨 size class 动态 resize、横竖切换、fold posture、pane count 和 navigation suite type。
- State：列表滚动、分页、表单输入、当前地址、Snackbar 和 refresh state 不因 resize 重建。
- Insets：status/navigation bar、display cutout、IME、app banner、top app bar 不重叠、不重复 padding。
- Accessibility：语义顺序、focus traversal、键盘导航、触控目标、字体缩放和高对比度。
- Data：恢复或重组不会绕过 `refreshIfStale()`，离线缓存仍保留。
- Platforms：JVM 和 Android 是本地必过门槛；iOS metadata 可在当前环境检查，framework/link/runtime
  最终由 macOS/Xcode gate 完成。

## Risks and controls

| Risk | Control |
| --- | --- |
| Material/Adaptive prerelease API 变化 | 集中 opt-in 与 adapter，按阶段锁版本，不在 Feature 广泛暴露库类型 |
| Compose minor line 混装 | 每次升级保存 `show dependencies` 结果，检查 foundation/runtime/ui/material3 |
| Navigation 3 与 pane 双重历史 | 目标只保留 NavBackStack；legacy pane navigator 仅允许有期限的迁移中间态 |
| resize 触发重复请求 | Window info 不进 ViewModel；初始化统一走幂等 `refreshIfStale()` |
| nested Scaffold/insets 重复 | App Shell 单一 inset owner，design-system 提供统一 screen scaffold |
| wide layout 只是拉宽手机版 | 使用 content max width、pane semantics 和大屏键鼠/focus 验收 |
| beta Scene Strategy 跨平台差异 | 地址单 Feature pilot，保留普通单 pane route 渲染作为自然降级路径 |
| 参考项目过度影响本项目边界 | 只复用已验证模式，继续遵守显式 Koin DSL 和 package-first 模块策略 |

## Evidence

- [JetBrains Compose adaptive layouts](https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-adaptive-layouts.html)
- [Android adaptive navigation](https://developer.android.com/develop/ui/compose/layouts/adaptive/build-adaptive-navigation)
- [Android list-detail layout](https://developer.android.com/develop/ui/compose/layouts/adaptive/list-detail)
- [AndroidX Material 3 Adaptive releases](https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive)
- [Adaptive Maven metadata](https://repo1.maven.org/maven2/org/jetbrains/compose/material3/adaptive/adaptive/maven-metadata.xml)
- [Adaptive Navigation 3 Maven metadata](https://repo1.maven.org/maven2/org/jetbrains/compose/material3/adaptive/adaptive-navigation3/maven-metadata.xml)
- [Navigation Suite Maven metadata](https://repo1.maven.org/maven2/org/jetbrains/compose/material3/material3-adaptive-navigation-suite/maven-metadata.xml)
- [Navigation 3 UI Maven metadata](https://repo1.maven.org/maven2/org/jetbrains/androidx/navigation3/navigation3-ui/maven-metadata.xml)

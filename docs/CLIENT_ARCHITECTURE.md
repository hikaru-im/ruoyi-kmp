# Client Architecture

本文定义 RuoYi KMP 客户端的目标架构。它适用于 Android、iOS 和 JVM Desktop，
并作为页面、数据访问、同步、导航和平台能力演进时的实现约束。

当前客户端已经具备 Compose Multiplatform、Feature 级 MVVM/UDF、Room v12、Ktor、
Koin、平台安全会话存储和事务型 Outbox 基础。本文描述的是在该基线上继续演进的目标状态，
不是对已完成工作的实施计划复述。当前落地情况记录在
[`CLIENT_IMPLEMENTATION.md`](CLIENT_IMPLEMENTATION.md)。

## Architecture decisions

已确认的决策：

- UI 使用 Compose Multiplatform。
- 展示层采用 Feature 级 MVVM/UDF：`UiState + UiAction`，按需要增加 `UiEffect`。
- 状态流使用 Kotlin Coroutines `Flow` / `StateFlow`，不使用 LiveData。
- Room KMP 是本地业务数据的唯一可信来源（single source of truth）。
- Koin 只负责依赖组装，不定义业务边界，也不作为 Service Locator 使用。
- Repository 隐藏 Room、网络和同步策略；UI 与 ViewModel 不直接访问 DAO 或网络客户端。
- UseCase 按复杂度引入，不要求每个 Repository 方法都包装一层 UseCase。
- 当前先在 `apps/shared` 内以 package 边界实施，不因追求形式而立即拆出大量模块。
- App 只依赖 `/app-api/**` 白名单，不承载后台管理业务，也不使用 Admin 菜单和权限模型。
- 应用导航使用类型安全、可序列化的 Route；Feature 自己声明路由和入口，App 只负责聚合。
- `contracts` 是客户端与同仓后端共享的网络协议，不承担 Domain Model 或 Room Entity 职责。
- 允许离线的写操作必须采用“业务数据 + Outbox”同一 Room 事务；禁止 destructive migration。
- 同步命令优先通过 HTTP 获得确定回执；WebSocket 和系统 Push 只承担变化通知和触发增量拉取。
- Koin 使用显式 DSL module 和构造函数注入，不要求引入注解扫描或生成式绑定。

## Goals

- UI 在无网络时仍能读取本地数据并完成允许离线执行的操作。
- 所有平台共享业务规则、状态协调、数据访问策略和同步状态机。
- 页面状态可预测、可测试，不因重组、配置更改或短暂离线产生重复请求。
- 技术实现可替换，领域逻辑不依赖 Room、Ktor、Koin 或平台 API。
- 服务端继续负责权限校验、数据版本和高风险操作的最终裁决。
- 登录、租户、深链和同步状态变化不会破坏导航栈或造成跨账号数据泄漏。
- 新 Feature 可以沿既定纵向切片独立开发、测试，并在达到明确门槛后物理拆分。

暂不追求：

- 全局 Redux Store 或全应用单一状态树。
- 为简单 CRUD 强制创建 UseCase、Mapper 和独立模块。
- 通用 CRDT；只有出现真正的多人协同编辑需求时再评估。
- 在首个垂直写入切片验证前，为全部业务同时实现后台同步和冲突策略。
- 为没有产品需求的平台提前增加 Web/Wasm 客户端。
- 用服务端下发数据动态拼装整个 Compose 页面结构。

## Architecture overview

### Compile-time dependencies

```mermaid
flowchart TD
    Platform["Platform apps"] --> App["App shell / composition root"]
    App --> Navigation["Navigation + deep links"]
    Navigation --> Presentation["Feature presentation"]
    App --> Data["Data implementations"]
    App --> Sync["Sync runtime"]
    App --> PlatformServices["Platform services"]
    Presentation --> Domain["Domain contracts and rules"]
    Data --> Domain
    Data --> Contracts["Network contracts"]
    Data --> Room["Room KMP"]
    Data --> Remote["Remote client"]
    Sync --> Domain
    Sync --> Room
    Sync --> Remote
    PlatformServices --> Domain
```

`presentation` 依赖领域接口，`data` 实现这些接口；展示层不能依赖具体 Repository、
DAO 或网络实现。`app` 是 composition root，Koin module 在这里把接口与实现连接起来。
`sync` 是独立运行时能力，不归属任何页面，也不能通过 ViewModel 的存活来维持。

### Runtime data flow

```mermaid
flowchart LR
    UI["Compose Screen"] -->|UiAction| VM["Feature ViewModel"]
    VM --> UseCase["UseCase when needed"]
    UseCase --> Repository["Repository"]
    Repository --> Local["Room DAO"]
    Repository --> Remote["Remote data source"]
    Local -->|Flow| Repository
    Repository -->|Domain Flow| VM
    VM -->|StateFlow UiState| UI
    Remote -->|transactional merge| Local
```

运行时调用可以从 ViewModel 进入 Repository，但 UI 看到的数据始终来自 Room 的
`Flow`。网络响应不能绕过 Room 直接成为页面数据。

## Application shell and navigation

应用壳只负责全局状态和 Feature 组装，不承载具体业务页面实现：

```text
RuoYiApp
  AppTheme
  AppSessionGate
    LoggedOutGraph
    LoggedInGraph
  AppNavigationHost
  GlobalSnackbarHost
  ConnectivityBanner
  SyncStatusSurface
  DeepLinkDispatcher
```

导航采用 Navigation 3 的类型安全 `NavKey`，Route 使用 `@Serializable` data class 或
data object。每个 Feature 提供自己的 Route 和 `EntryProviderScope` 扩展，App 统一聚合，
不再用全局 `enum + when` 手工切换页面。

```kotlin
@Serializable
data object MemberProfile : NavKey

@Serializable
data class MemberAddressDetail(val addressId: Long) : NavKey
```

导航规则：

- App 持有唯一根 BackStack，Feature 只接收导航回调或受限的导航接口。
- 登录状态决定根图；登出清空需要认证的 BackStack，并回到认证图。
- 指向受保护页面的深链在未登录时保存为 `PendingDestination`，登录成功后消费一次。
- Route 参数只保存稳定 ID 和必要标志，不传递大型 Domain Model、DTO 或敏感字段。
- 深链先校验 scheme、host、路径和参数，再转换为 NavKey；无效深链进入安全默认页。
- Android、iOS、JVM 只负责把平台 URI 交给共享 `DeepLinkDispatcher`。
- 返回栈恢复不能触发无条件网络请求，页面仍通过 `refreshIfStale()` 决定是否刷新。

App Shell 可以拆为 `AppSessionGate`、`AppNavigationHost`、`AppScaffold` 和启动协调器，
避免把主题、导航、深链、同步启动和全局提示持续堆积到 `RuoYiApp.kt`。

### Adaptive UI policy

登录后的 App Shell 使用 Material 3 Adaptive Navigation Suite，在 bottom navigation、rail 和
wide rail/drawer 之间切换；Feature route 与 BackStack 不因导航组件形态变化而改变。窗口能力
统一通过 `currentWindowAdaptiveInfoV2()` 获取，并同时考虑 WindowSizeClass 与 posture，禁止按
设备型号、平台或横竖屏硬编码布局。

具有真实层级关系的页面使用 Navigation 3 与 Adaptive pane scene 共享同一个 BackStack：compact
窗口顺序展示 NavEntry，expanded 窗口将相同 NavEntry 组合为 list-detail 或 supporting pane。
窗口信息只属于 Compose 展示层，不进入 ViewModel、Domain 或 Repository；布局变化不得触发无条件
网络刷新。App Shell 是 system bars、Navigation Suite 和全局 banner 的 inset owner，Feature
不得重复消费 safe-area padding。

地址作为第一个 list-detail 验证切片；profile、levels 和 auth 先采用内容最大宽度与响应式排版，
只有存在独立详情/选择/返回语义时才增加 pane。依赖版本、逐页映射、迁移阶段和测试矩阵见
[`MATERIAL3_ADAPTIVE_MIGRATION.md`](MATERIAL3_ADAPTIVE_MIGRATION.md)。

## Presentation contract

每个 Feature 默认包含 Route、Screen、ViewModel 和展示契约：

```text
FeatureRoute
  - 从 Koin 获取 ViewModel
  - 生命周期感知地收集 StateFlow
  - 执行导航和平台 UI 副作用

FeatureScreen
  - 纯渲染函数
  - 输入 UiState
  - 输出 UiAction

FeatureViewModel
  - 协调 UI 状态
  - 调用 UseCase 或 Repository
  - 不访问 DAO、HTTP 客户端和 NavController
```

建议契约：

```kotlin
data class NoticeUiState(
    val initialized: Boolean = false,
    val items: List<NoticeItemUi> = emptyList(),
    val refresh: RefreshState = RefreshState.Idle,
    val sync: SyncSummary = SyncSummary(),
    val dialog: NoticeDialog? = null,
)

sealed interface RefreshState {
    data object Idle : RefreshState
    data object Refreshing : RefreshState
    data class Failed(val message: UiMessage) : RefreshState
}

sealed interface NoticeAction {
    data object ScreenStarted : NoticeAction
    data object Refresh : NoticeAction
    data class OpenNotice(val id: Long) : NoticeAction
    data class DeleteNotice(val id: Long) : NoticeAction
    data object DismissDialog : NoticeAction
}
```

页面整体使用不可变 `data class`，允许“有数据 + 正在刷新 + 存在待同步操作”等合法组合。
只有真正互斥的局部状态，例如 `RefreshState`，才使用 sealed 类型表达互斥性。

禁止将整个 local-first 页面简单建模为互斥的 `Loading / Success / Error`。刷新失败时，
本地内容仍应保留；全屏 Loading 只用于 Room 第一次尚未产生数据的短暂阶段。

## State, action, and effect policy

不是所有一次性行为都使用同一种机制。按可靠性分类：

| 类型 | 建模方式 | 示例 |
| --- | --- | --- |
| 可持续、可恢复的事实 | `UiState` 或 Room | 登录状态、同步冲突、提交被拒绝 |
| 根级导航 | 由应用状态派生 | 已登录后展示主界面 |
| 用户直接触发的导航 | Screen 向 Route 回调 | 点击列表项打开详情 |
| 业务判断后的关键副作用 | 带 ID 的 pending effect + acknowledge | 保存成功后进入详情 |
| 可丢失的短暂提示 | `Channel<UiEffect>` 可接受 | 非关键 Snackbar、Toast |

`Channel` 不提供跨进程的 exactly-once 保证。必须被用户看到或必须恢复的结果不能只放在
Channel 中。关键 pending effect 至少包含稳定 ID，Route 执行后调用 ViewModel 确认；
需要跨进程恢复时，应将其持久化到 Room。

ViewModel 不持有 `NavController`。导航库和路由栈属于 Route 或更高层的应用导航组件。

## Initial observation and refresh

Room 数据观察与远程刷新是两件事：

1. ViewModel 创建后即可建立 Repository `Flow` 到 `StateFlow<UiState>` 的响应式管道。
2. Route 首次进入组合时可以发送 `UiAction.ScreenStarted`，但不能直接调用 `loadData()`。
3. `ScreenStarted` 只调用幂等的 `refreshIfStale()`；Repository 根据 TTL、当前刷新状态和
   请求键决定是否发起网络请求。
4. 下拉刷新发送显式 `UiAction.Refresh`，允许忽略 TTL，但仍应防止并发重复请求。
5. 返回页面、重组或配置更改可以再次发送 `ScreenStarted`，但不能造成无条件重复请求。

对于纯本地页面，不需要 `ScreenStarted`。对于复杂响应式页面，可以使用 Flow trigger，
但触发器仍必须表达业务语义，例如 `RefreshReason.Initial` 或 `RefreshReason.UserRequested`。

## Design system and resources

共享 UI 规范放在 `core/designsystem`，Feature 不重复定义主题、通用输入框、按钮、加载、
空状态和错误状态。Design System 分为三层：

```text
foundation
  color, typography, spacing, shape, elevation, motion

components
  button, text field, dialog, list item, app bar, loading, feedback

patterns
  paged list, editable form, offline banner, sync status, destructive confirmation
```

规则：

- Feature 优先组合通用组件，但领域专属组件仍留在 Feature 内。
- 颜色、字体和间距通过 token 使用，不在业务 Screen 中散落魔法值。
- 文案使用 Compose Resources；Domain 和 Data 不引用资源，也不生成最终用户文案。
- 通用组件至少提供 Light/Dark Preview；完整 Screen 覆盖手机和宽屏布局。
- 动效尊重系统 reduced-motion 设置，不能成为完成关键操作的唯一反馈。
- 触控目标、语义标签、对比度和动态字体是组件验收条件，不留给页面重复处理。
- `TextFieldState`、焦点和键盘属于 Compose 边界；可恢复的表单值与校验状态才进入 UiState。

UI 只允许展示 `UiMessage`：动态服务端业务消息、资源 key 和带参数资源由 presentation
统一解析。Repository 不返回硬编码中文或英文提示。

## Layer responsibilities

### Compose UI

- 只渲染 `UiState` 并发送 `UiAction`。
- 可以包含纯展示逻辑，例如格式化、展开状态和焦点状态。
- 不执行数据库查询、HTTP 请求、同步重试或权限判断。

### ViewModel

- 将领域 Flow 组合和映射为单一 `StateFlow<UiState>`。
- 管理页面级临时状态和用户意图。
- 调用 UseCase 或简单 Repository 操作。
- 不承载可跨页面复用的业务规则，不进行 DTO/Entity 映射。

### UseCase

满足下列任一条件时引入：

- 操作包含验证、权限、事务或多个 Repository 的协调。
- 同一业务规则被多个页面或平台入口复用。
- 需要以纯 Kotlin 方式独立测试重要规则。

简单的一次查询或一次 Repository 操作可以由 ViewModel 直接调用 Repository，避免空壳类。

### Repository

- 对上层暴露领域模型和领域错误。
- 决定本地读取、远程刷新、写入队列和冲突策略。
- 将远程结果在 Room 事务中合并。
- 不返回 Room Entity、HTTP Response 或原始技术异常。

### Data sources

- LocalDataSource 只封装 Room DAO 与事务。
- RemoteDataSource 只封装请求、响应和网络错误映射。
- SyncEngine 处理 outbox、pull cursor、重试和冲突，不承担页面状态协调。

## Model boundaries

App API 的接口白名单、排除项和现有后端 Controller 盘点见
[`APP_API_SCOPE.md`](APP_API_SCOPE.md)。客户端只为白名单接口提取 KMP contract。

```text
contracts DTO <-> remote mapper <-> domain model
Room Entity   <-> local mapper  <-> domain model
domain model  <-> UI mapper     <-> UiModel
```

- `contracts` 继续只存放平台无关、可序列化的网络契约。
- Room Entity 不进入 `contracts`，也不直接暴露给 UI。
- Domain Model 不包含 Room、HTTP、Compose 或平台类型。
- UiModel 可以包含已经格式化的展示字段，但不反向进入数据层。

简单且字段完全一致的模型允许使用同一个领域模型，前提是没有把框架注解和传输语义泄漏到
领域层。Mapper 应解决真实边界问题，不为追求层数而创建。

### Contract evolution

- `contracts` 只覆盖已批准的 `/app-api/**` 用例，后端 Controller/VO 通过显式 Adapter 转换。
- 新字段优先采用可选字段和兼容默认值；改变字段语义、类型或必填性属于破坏性变更。
- 枚举和状态码必须有 unknown/fallback 路径，旧客户端不能因服务端增加取值而反序列化失败。
- 金额、时间、时区、分页游标和 ID 的 wire format 在契约中明确，不依赖平台默认格式。
- 请求/响应契约由客户端与后端共同执行序列化测试；服务端实现不能只验证自己的 JVM VO。
- 破坏性协议通过新 endpoint/version 演进，不用运行时猜测响应结构兼容多个版本。

## Local-first data rules

### Reads

- Room 是上层唯一读取来源。
- Repository 的查询 API 优先返回 `Flow<T>`。
- 网络刷新成功后，在事务中 upsert 数据、处理 tombstone 并更新 sync cursor。
- 网络失败不会清空已有本地数据。
- 每个已发布 schema version 不可修改；新增版本必须提交显式 migration 和可复现 schema snapshot。

### Writes

允许离线的写操作在同一 Room 事务中完成：

1. 更新业务 Entity，使 UI 立即看到结果。
2. 插入包含稳定 `commandId` 的 outbox command。
3. 提交事务后请求 SyncScheduler 调度同步。

不允许先修改业务表、随后再单独写 outbox，否则进程在两步之间终止会导致永久丢失同步命令。

### Authority matrix

| 数据或操作 | 客户端行为 | 最终权威 |
| --- | --- | --- |
| 公告、字典、菜单展示 | 本地缓存，后台刷新 | 服务端 |
| 纯本地草稿和页面偏好 | 本地立即写入，不进入业务同步 | 当前设备 |
| 地址新增、更新、删除 | 本地乐观写入并进入 outbox，已接入幂等、临时 ID 和 tombstone 协议 | 服务端版本规则 |
| 资料等普通编辑 | 各操作完成幂等与冲突设计后再逐项接入 outbox | 服务端版本规则 |
| 权限、角色、租户策略 | 可缓存用于展示，不能作为安全判断 | 服务端 |
| 登录、验证码、密码、社交授权 | 在线完成，敏感参数不落 Room/outbox | 服务端 |
| 支付、退款、审批、批量删除 | 在线确认，不做通用乐观成功 | 服务端及外部渠道 |
| 同步冲突 | 保留本地与服务端版本，按业务策略处理 | 业务规则 |

服务端必须重新执行认证、租户隔离和权限校验，不能信任客户端缓存的权限信息。

## Sync architecture

### Local state

客户端同步基础表至少包括：

```text
outbox_command
  command_id, tenant_id, user_id, aggregate_type, aggregate_id, operation,
  payload, base_version, status, retry_count, next_retry_at, last_error

sync_cursor
  tenant_id, user_id, resource, cursor

conflict
  command_id, tenant_id, user_id, aggregate_type, aggregate_id, operation,
  local_payload, base_version, server_version, server_payload, reason,
  created_at, resolution, resolved_at, replacement_command_id
```

业务 Entity 需要服务端 ID、服务端版本、删除标记和同步状态。删除采用 tombstone，不能只物理
删除本地行。

Outbox 状态机固定为：

```mermaid
stateDiagram-v2
    [*] --> Pending
    Pending --> Running: claim
    Running --> Completed: applied / duplicate
    Running --> Retry: timeout / 429 / 5xx
    Retry --> Running: nextRetryAt reached
    Running --> Rejected: authentication / validation / permission
    Running --> Conflict: baseVersion mismatch
    Running --> Pending: stale-running recovery
    Conflict --> Resolved: keep local / use server
```

`Rejected` 和 `Conflict` 是可观察的业务事实，不能无限重试或只写日志。页面和全局同步状态都应
能够展示并引导用户处理。`Completed` 按保留期清理，不能在收到服务端确定回执前删除。
冲突回执必须持久化本地 payload、`serverVersion` 和可用的服务端快照。“保留本地”不能复用原
`commandId`，因为服务端会重放第一次冲突结果；客户端必须以服务端版本为新 baseVersion 创建新命令。

每个支持离线写入的 Feature 通过 Koin 注册 `SyncIssueClassifier`，把自己能够处理的持久化
`Conflict` 和 `Rejected` 映射到稳定的 `issueKey`。App Shell 只聚合统一的 `issueGroups`，不为每个
业务继续增加专用计数字段。所有 key 必须非空且全局唯一，应用启动解析 ViewModel 时快速失败；未被
当前客户端识别的问题必须保留在 `otherConflictCount / otherRejectedCount`，提示升级或进入对应功能，
不能由 core 猜测业务恢复方式。Classifier 只负责归属判断，不执行导航、文案映射、数据恢复或网络请求。

### Feature sync onboarding

新增离线写 Feature 时，稳定的 `resource / operation / business error code` 必须先定义在
`contracts` 的业务同步契约中，客户端 Outbox/Pull/Classifier 与服务端 Handler/change writer 引用
同一常量来源，禁止两端分别复制协议字符串。通用同步 envelope 留在 `contracts.sync`，业务 payload
继续使用对应 App contract，服务端 Web 边界维持 Jackson、KMP 客户端维持 kotlinx.serialization。

每个新资源按以下顺序接入：

1. 在 contracts 声明唯一 resource、允许的 operation 和客户端需要识别的稳定错误码。
2. 服务端实现 `SyncCommandHandler`，并让在线 Controller 与同步 Handler 调用同一个 application
   command service；业务修改、change record 和命令确定回执必须处于同一事务。
3. 客户端 Repository 在同一 Room 事务提交本地业务状态与 Outbox，随后注册
   `OutboxCommandHandler`、`SyncPullHandler`，有冲突时再注册 `SyncConflictHandler`。
4. Feature 注册 `SyncIssueClassifier` 和业务恢复入口；App Shell 只按稳定 issue key 路由。
5. contracts 测试验证目录唯一性，后端 wire 测试验证 Jackson 与 KMP DTO 的实际传输兼容；后端集成
   测试覆盖幂等、scope、冲突及在线写路径，客户端测试覆盖重放、Pull、cursor 和恢复。

上述门禁全部通过后才能开放入口或把 Handler 加入正式 DI 图。密码、验证码、支付和授权类操作不能
因为已有模板而默认离线化，仍需单独完成安全性与权威性设计。

### Server protocol

推荐由后端提供 App 专用同步协议：

```text
POST /app-api/sync/commands
GET  /app-api/sync/changes?resource=<resource>&cursor=<cursor>&limit=<limit>
```

命令请求至少包含 `commandId`、`aggregateType`、`aggregateId`、`operation`、`payload` 和
`baseVersion`。`tenantId` 与 `userId` 由服务端根据认证和 `tenant-id` 请求头确定，不能信任
客户端 payload 中声明的作用域。

服务端必须在同一个数据库事务中完成：

1. 按作用域登记或读取 `commandId` 幂等记录。
2. 校验认证、租户、业务权限和 `baseVersion`。
3. 执行业务修改。
4. 写入具有单调游标的 change record/tombstone。
5. 持久化命令结果，并返回 `Applied / Duplicate / Rejected / Conflict`。

重复提交同一 `commandId` 必须返回第一次的确定结果，不能重复产生地址、积分、签到、订单或
其他业务副作用。Changes API 返回 opaque cursor、稳定顺序、分页结束标志和下一 cursor；
客户端只能在整页变化成功合并到 Room 后推进本地 cursor。

服务端以 `app_sync_change_retention` 持久化每个 `tenantId + userId + resource` 已清理 change 的
最大游标。请求 cursor 低于该 watermark，或高于当前资源 high watermark 时，Changes API 返回
空 items、`resetRequired=true` 和 `resetCursor=<high watermark>`，不能把过期 cursor 伪装成
“没有新变化”。清理任务必须在同一数据库事务中先推进 watermark 再删除 change。

不要只依赖 `updatedAt > lastSyncTime`，因为设备时间、删除记录和分页期间的并发更新会导致
遗漏。cursor 由服务端生成并保持单调语义。

普通全量快照刷新也必须服从 Outbox 权威边界：在同一个 Room 写事务中读取当前 scope 的活跃命令，
保留对应本地聚合，只替换其余服务端快照。服务端暂时缺失某个待同步聚合时不能删除本地行；如果
待同步本地地址是默认地址，合并后的其他远端地址不能同时保留默认标记。

cursor 过期重建采用更严格的规则：先在事务外获取并验证权威快照，再在事务内重新确认该资源没有
`PENDING / RUNNING / RETRY` 命令，随后原子替换业务表并写入 `resetCursor`。存在活跃命令时必须
阻塞重建且不推进 cursor，避免跳过已经落在 reset high watermark 以内的命令 change。

### Sync runtime

单次同步循环：

1. Push pending outbox commands。
2. 服务端按 `commandId` 幂等处理，并用 `baseVersion` 做乐观并发检查。
3. Pull `cursor` 之后的服务端变化。
4. 在 Room 事务中合并变化、冲突和新 cursor。
5. 对可重试错误使用指数退避与抖动；权限拒绝和业务冲突不做无限重试。

`SyncCoordinator` 是 application-scope 对象，负责串行化同一 `tenantId + userId` 的同步，
并消费下列触发器：

```text
LocalWriteTransaction committed
Member session became authenticated
App entered foreground
Network changed to potentially available
Background scheduler fired
Push/WebSocket announced remote changes
```

触发器只表示“值得尝试”，多个触发应合并；网络状态不能证明请求会成功。Coordinator 暴露
`StateFlow<SyncRuntimeState>`，至少包含 active scope、是否运行、最近成功时间、待处理数量、
重试数量、冲突数量和最近非敏感错误。

账号或租户切换时必须取消旧 scope 的同步任务，再启动新 scope；任何延迟重试都要在执行前
重新校验当前 scope。401 允许统一 Token Refresh 一次，刷新失败后清理会话并停止同步；
403/业务校验失败进入 `Rejected`，409/版本不匹配进入 `Conflict`，429/超时/5xx 才进入
指数退避。

WebSocket 和推送只传递“哪些资源可能变化”及可选 cursor，不承载敏感业务快照，也不作为
写命令成功的唯一证明。客户端收到通知后仍通过 Changes API 拉取并事务合并，因此断开连接、
重复通知和乱序通知不会破坏最终收敛。

系统 Push registration identifier 只在存在 tenant、已认证 Member session 和 userId 时注册。
Android 使用 Firebase Messaging installation ID，iOS 使用 Firebase Messaging token；服务端以
当前 `tenantId + userId` 作为归属作用域，同一 identifier 在账号或租户变化后转移到新作用域。
客户端登出前尽力注销，但注销失败不能阻止本地会话清理；服务端发送失败时负责清除已失效记录。

平台 Scheduler 只负责唤醒公共 Coordinator：Android 使用 WorkManager，iOS 使用
BGTaskScheduler 能力允许范围内的 best-effort 调度，JVM 使用应用级 CoroutineScope。
后台能力差异不能改变命令和游标语义。

## Dependency injection with Koin

Koin module 按职责组织：

```text
platformModule
  database path, secure storage, background scheduler, platform services

coreDataModule
  Room database, DAO, network client

syncModule
  outbox repository, command handlers, sync engine, coordinator

memberModule / systemModule / future feature modules
  remote/local data sources, repository implementation, use cases, ViewModel,
  feature-owned sync issue classifiers

appModule
  navigation services, startup coordinators, application-scope bindings,
  global sync status aggregation
```

规则：

- 平台 App 只启动一次 Koin，并提供平台实现。
- 使用构造函数注入；业务代码不调用全局 `get()` 或访问 Koin context。
- Domain 接口和模型不依赖 Koin annotation 或 API。
- DAO、Repository implementation 和 SyncEngine 通常为 `single`。
- 无状态 UseCase 可以是 `factory`；Feature ViewModel 使用 Koin ViewModel DSL。
- 一个文件不集中声明所有 Feature；module 可以由 composition root 聚合，但保持独立定义。
- 使用显式 Koin DSL，绑定处写明接口类型；不依赖 package 扫描推断业务边界。
- Feature 以 `single<SyncIssueClassifier>` 增量注册问题归属；App 通过 `getAll` 消费，不反向依赖
  Feature 的 DataSource、Repository implementation 或 Handler。
- application-scope CoroutineScope 由 DI 管理并在应用退出时取消，不能在各 singleton 中私建。
- Koin module 必须有独立验证测试，确保 Android、iOS 和 JVM 依赖图可解析。

## Platform boundaries

共享代码定义接口或 `expect/actual` 边界，平台代码负责：

- Room 数据库文件路径和平台数据库构造。
- Android Keystore、iOS Keychain 等安全存储。
- Android WorkManager、iOS BGTaskScheduler、JVM 调度器。
- 网络状态提示、应用前后台状态、深链入口和系统权限。
- 平台安全分享、通知、文件选择等系统交互。

网络可达性只作为触发同步的提示，不能作为请求必然成功的判断。公共 SyncEngine 必须直接处理
超时、断网和服务端错误。

优先在 common code 定义接口并由 Koin 注入平台实现。只有编译器或框架要求静态分派时才使用
`expect/actual`，避免把平台条件分支散落到业务代码。

## Package layout

当前阶段保持一个 `apps/shared` KMP 模块，以 package 边界表达架构：

```text
apps/shared/src/
  app/
    RuoYiApp.kt
    navigation/
      AppNavigationHost.kt
      AppNavKeys.kt
      DeepLinkDispatcher.kt
    startup/
      AppStartupCoordinator.kt

  core/
    designsystem/
    error/
    database/
    network/
    session/
    security/
    sync/
    platform/

  feature/
    member/
      domain/
        MemberRepository.kt
        MemberModels.kt
      data/
        local/
        remote/
        MemberRepositoryImpl.kt
      presentation/
        MemberRoute.kt
        MemberScreen.kt
        MemberViewModel.kt
        MemberContract.kt
      navigation/
        MemberNavKeys.kt
        MemberGraph.kt

    system/
      domain/
      data/

  di/
    AppModule.kt
    CoreDataModule.kt
    SyncModule.kt
    MemberModule.kt
    SystemModule.kt
```

Feature 采用纵向切片，Domain、Data、Presentation 放在同一 Feature 下；不建立覆盖全部业务的
全局 `data/` 和 `domain/` 大目录。跨 Feature 的稳定能力才进入 `core`。

package 边界升级为独立 Amper module 前，至少应满足下列两项：

- 编译分析证明该边界显著影响增量构建时间。
- 不同团队或负责人需要独立维护和测试所有权。
- 当前单模块无法通过工具稳定阻止非法依赖。
- 能力被两个以上正式 App 或 Feature 复用。
- 该 Feature 有独立平台依赖、KSP 配置或发布需求。

物理拆分时优先提取稳定的 `core:domain`、`core:designsystem`、`core:data`，再按 Feature 提取
`domain/data/presentation`；不得为了目录对称创建没有行为的空模块。Amper 的共享配置继续通过
`.module-template.yaml` 维护，不引入第二套 Gradle convention build。

## Error model

各层使用自己的错误语言，公共错误保持可分类、可测试：

```text
IOException / HTTP / SQLite exception
    -> DataError
    -> FeatureError / DomainError
    -> UiMessage or field error
```

建议公共分类：

```kotlin
sealed interface DataError {
    data object NoConnection : DataError
    data object Timeout : DataError
    data object Unavailable : DataError
    data object Serialization : DataError
    data object Unauthorized : DataError
    data object Forbidden : DataError
    data class Conflict(val serverVersion: Long?) : DataError
    data class Business(val code: Int, val safeMessage: String?) : DataError
    data class Local(val kind: LocalFailureKind) : DataError
}

sealed interface UiMessage {
    data class Resource(val key: UiStringKey, val args: List<Any?> = emptyList()) : UiMessage
    data class Dynamic(val value: String) : UiMessage
}
```

- RemoteDataSource 和 LocalDataSource 捕获并分类技术错误。
- Repository 转换为领域错误，不向 ViewModel 暴露原始异常。
- ViewModel 决定错误是页面状态、字段错误、冲突提示还是可丢失 Snackbar。
- 表单校验使用字段级错误，不把可预期的校验失败记录为系统异常。
- 服务端业务文案只有经过安全筛选后才能作为 `UiMessage.Dynamic` 展示；否则映射到本地资源。
- 领域 API 使用统一的显式结果类型，不使用 `null` 同时表达“无数据”和“操作失败”。
- 日志保留可诊断原因，UI 不展示堆栈和内部服务信息。

## Security and tenant isolation

- Access token 和 refresh token 不存入普通 Room 表或明文 DataStore。
- Token 使用平台安全存储，并由共享接口访问。
- 所有本地业务数据、outbox 和 cursor 必须按 `tenantId + userId` 隔离。
- 切换租户或账号时使用独立数据库或强制作用域过滤；不能依赖 UI 过滤保证隔离。
- 同步任务携带不可变 `SessionScope`；发送前再次确认当前会话，禁止旧任务借新 Token 执行。
- 登出时立即停止旧 scope 的同步并撤销凭证；缓存和未提交命令按产品策略保留或清理，但绝不
  转移到新账号。
- 密码、短信验证码、OAuth code/state、支付参数和完整 Token 不进入 Room、Outbox 或日志。
- Outbox payload 只保存重放所需最小字段；包含个人信息时必须进入数据保留和删除策略。
- 生产 API 地址和密钥来自平台构建配置，不保留可发布的本地默认凭据。
- TLS 是默认传输边界；是否启用证书固定由威胁模型和证书轮换能力决定，不把 pinning 当作默认装饰。
- 缓存的菜单和权限只能控制展示，服务端仍必须执行授权。

Room 数据库默认不是秘密存储。确需本地保存高敏感数据时，应先明确加密、平台文件保护、备份
排除、密钥轮换和卸载后的数据生命周期，不能仅因数据库位于应用沙箱就视为已加密。

## Lifecycle, startup, and performance

- 平台入口只初始化 Koin、平台依赖和共享 `RuoYiApp`，不复制业务 UI。
- Koin 启动阶段只构造轻量对象；数据库迁移、缓存预热和同步不能阻塞首帧。
- 登录状态和 Room Flow 建立后即可展示缓存，刷新在 application scope 中并发但受 Repository
  mutex 或请求 key 去重。
- Feature ViewModel 使用 `SharingStarted.WhileSubscribed`，长期后台任务归 Coordinator，
  不能依赖页面 ViewModel 存活。
- DAO 查询、序列化和大批量 merge 不占用 UI dispatcher；批量变更使用事务和合理 page size。
- 列表必须使用稳定 key；分页状态按 `tenantId + userId + query` 隔离。
- 进程恢复后先从 Room 和安全会话存储重建状态，再决定是否请求网络。

## Observability

日志和指标围绕边界记录，不记录敏感 payload：

```text
network: requestId, route template, status class, duration, retry
sync: commandId, resource, transition, retryCount, duration
database: migration version, transaction failure category
session: login/logout/refresh outcome, opaque scope id
navigation: route type, deep-link resolution outcome
```

- 使用结构化 logger 接口，common code 不直接依赖某个平台日志 API。
- Token、密码、验证码、Cookie、个人资料正文和支付参数必须脱敏或完全省略。
- 服务端 `requestId/traceId` 应贯穿 App API 错误和同步命令回执，便于跨端定位。
- `SyncRuntimeState` 是用户界面、日志和指标的共同事实源，避免各处自行推断同步状态。
- 崩溃上报和产品分析属于平台适配能力，必须经过隐私策略确认后启用。

## Testing strategy

### Presentation

- 给定 UiAction，断言 ViewModel 的 UiState 转换。
- 验证本地数据存在时，刷新失败不会清空内容。
- 验证重复 `ScreenStarted` 不产生并发重复刷新。
- 验证关键 pending effect 的 acknowledge 行为。
- 使用 Fake Repository 和 Turbine/Flow 测试，不通过真实 Koin 获取 ViewModel。
- 测试登录切图、受保护深链恢复、BackStack 清理和无效深链回退。

### Data

- 使用真实 Room 测试数据库验证 DAO、事务和迁移。
- 使用 Fake RemoteDataSource 测试 Repository 的刷新与错误映射。
- 验证业务 Entity 与 outbox command 的原子写入。
- 验证每个 DAO 查询都包含必要的 tenant/user scope，账号切换不会串读。
- 从每个仍受支持的历史 schema 执行真实迁移，迁移后验证数据和 Outbox 均保留。

### Sync

- 覆盖断网、超时、重复 command、进程重启、乱序变化和版本冲突。
- 验证重复执行同步最终收敛，且幂等命令不会造成重复业务操作。
- 验证租户和账号之间不能读取或推送彼此的数据。
- 验证 Feature classifier 对 conflict/rejected 的归属、未知问题保留，以及重复/空白 key 快速失败。
- 使用后端集成测试证明“幂等记录 + 业务修改 + change record”处于同一事务。
- 覆盖 Token 刷新失败、旧 scope 延迟任务、stale-running 恢复和分页中断。

### Composition

- 验证所有 Koin module 能在目标平台完成依赖解析。
- Android、iOS 和 JVM 至少各有一个数据库创建与简单读写测试。
- 通过架构测试或静态规则禁止 `presentation -> data/local/remote`、`domain -> framework` 导入。
- `contracts` 为 App 白名单接口提供客户端与后端双向序列化测试。

### Delivery gates

- 客户端变更至少通过 common/JVM 测试、Android 编译和数据库迁移测试。
- iOS 在 Kotlin/KSP/Room 工具链兼容时进入必过门禁；不可验证期间必须在变更说明中明确风险。
- 新的离线写 Feature 在后端幂等集成测试、客户端重放测试和冲突测试完成前不能开放入口。
- 新数据库版本必须提供迁移和迁移测试，禁止通过清库让 CI 变绿。

## Evolution plan from the current baseline

### Phase A: application guardrails

1. 用 Navigation 3 NavKey/Feature Graph 替换 `MemberDestination enum`。
2. 提取 `AppSessionGate`、`AppNavigationHost` 和 `DeepLinkDispatcher`。
3. 引入 Adaptive App Scaffold；先迁移 Navigation Suite，再以地址验证 list-detail pane。
4. 建立 `core/designsystem` 与 Compose Resources 文案边界。
5. 引入类型化 DataError/FeatureError/UiMessage，清除 Data/Domain 中的最终用户文案。
6. 将单一 Koin 文件拆为 app/core/sync/member/system modules，并增加图验证测试。

### Phase B: first complete offline write slice

当前已完成地址 create/update/delete 验证切片：后端具备 `commandId` 幂等、`baseVersion` 校验、
真实 ID 回执、冲突快照和 change record；客户端已实现负数临时 ID、tombstone、回执与业务表原子
提交，并覆盖“保留本地/采用服务端”、拒绝、重试、进程恢复和待处理命令合并。地址页已开放离线
新增、编辑、删除、地区选择、冲突双版本展示和解决操作。

### Phase C: pull sync and lifecycle

`sync_cursor`、Changes API、地址 pull handler、change/cursor 原子事务、change retention watermark
以及 cursor 过期全量重建已经完成。当前 pull 在遇到同聚合活跃 Outbox 命令时停住 cursor；资源
重建则在存在任一活跃地址命令时阻塞。全局同步状态条和问题面板已经汇总 pending、retry、
rejected 与 conflict，并可将地址冲突定位到业务页面；App 前台恢复、三平台网络恢复和 WebSocket
变化提示已经接入公共 Coordinator。Android/iOS 系统 Push 同样只解析
`sync-change + resource + cursor` 并唤醒 Coordinator，不直接写 Room 或推进 cursor；服务端在事务
提交后的 notifier 链路中通过 FCM HTTP v1 发送，并按 tenant/member scope 选择设备。
`ScheduledSyncRunner` 可以等待公共执行循环的批次结果；Android 已通过唯一
WorkManager 周期任务接入联网约束和指数退避，JVM 已接入应用级周期调度与退出清理。
Android 使用 Internet capability、JVM 使用活动网络接口轮询、iOS 使用 `NWPathMonitor` 提供
potentially available 信号；三者都只负责唤醒 Coordinator，不作为跳过真实网络请求的门禁。
服务端在 change record 事务提交后通过现有 WebSocket sender 发送 `resource + cursor`，客户端收到
`sync-change` 后仍执行完整 Changes API 拉取。broker envelope 携带 tenantId，确保多实例消费节点
恢复与本地 sender 相同的租户过滤上下文。
地址 rejected command 已接入全局汇总与业务页恢复：重新编辑创建新命令并原子解决旧拒绝，放弃
修改则用服务端快照恢复业务表。未知资源保留问题记录并提示升级，不在 core 层猜测业务回滚方式。

下一步：

1. 在 macOS/Xcode 和移动真机完成 Firebase/APNs、签名、后台唤醒与 Changes API 的端到端验证。
2. iOS 在工具链和系统调度能力允许时接入 BGTaskScheduler，补充 Push 之外的周期 best-effort 调度。
3. 新离线资源必须随业务 Handler 一并提供 rejected/conflict 恢复映射；未知资源继续安全保留记录。

iOS 的 `NWPathMonitor` 源码已由独立 Kotlin/Native 编译探针验证；完整 shared iOS 构建仍在业务源码
编译前受 Room Native KSP 阻塞。该限制不改变网络信号的提示语义，也不能据此宣称 iOS 数据库或
运行时门禁已经通过。

### Phase D: controlled expansion

地址、资料和签到已经采用已验证模式；后续只将其扩展到满足接入门禁的普通业务写入。支付、密码、
验证码、社交授权和高风险管理操作继续保持在线模式，除非各自完成独立的权威性与冲突设计。

### Phase E: module extraction when justified

用编译数据、依赖违规和团队所有权验证拆分收益，再按 Package layout 中的门槛提取 Amper
module。模块化不能与业务扩张同时进行大规模重写。

## Architectural invariants

以下规则应通过代码评审和测试持续维护：

- Composable 不直接访问 DAO、网络客户端或 Koin 全局 context。
- ViewModel 不持有 NavController，不返回 Room Entity 或网络 DTO。
- Presentation 只依赖 Domain 契约，不导入 Feature Data、DAO 或 RemoteDataSource。
- 网络响应不直接成为 UI 数据，必须先合并到 Room。
- 允许离线的业务写入与 outbox 插入必须处于同一事务。
- 数据库升级必须保留业务缓存、Outbox、cursor 和 conflict；禁止 destructive migration。
- Domain 不依赖 Compose、Room、Ktor、Koin 或平台 API。
- 权限缓存不作为安全边界，所有敏感操作由服务端重新授权。
- 技术异常不越过 Repository 边界。
- Domain 和 Data 不产生最终用户文案，不持有 Compose Resource。
- 同步命令以 HTTP 确定回执为准，WebSocket/push 只触发拉取。
- 同一时刻只有当前 SessionScope 可以发起认证请求和同步。
- Feature 导航参数只包含稳定 ID，不传递 DTO、Entity、Token 或大型对象。
- WindowAdaptiveInfo 只存在于 Compose 展示层；窗口变化不改变业务状态或触发无条件刷新。
- Compact 与 expanded 布局共享同一个 Navigation 3 BackStack，不维护第二份 pane 选择历史。
- System bars、Navigation Suite 与全局 banner 的 insets 由 App Shell 消费一次。
- 新增抽象和模块必须解决可观察的复杂度、复用或所有权问题。

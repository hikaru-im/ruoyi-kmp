# Client Implementation

## Current slices

首个客户端切片使用：

```text
GET /app-api/member/level/list
```

该接口不需要 Member access token，但仍受租户隔离约束，因此请求必须携带 `tenant-id`。当前本地开发入口默认使用租户 `1`；后续接入租户发现或账号会话后，由 `AppTenantState` 切换租户。

运行时数据流：

```text
MemberLevelRoute
  -> MemberLevelViewModel (UiState + UiAction)
  -> MemberLevelRepository
  -> MemberLevelRemoteDataSource (Ktor)
  -> MemberLevelDao.replaceAll() (Room transaction)
  -> MemberLevelDao.observeAll(tenantId) (Room Flow)
  -> MemberLevelViewModel
  -> Compose
```

网络结果不会直接进入 UI。刷新失败时保留 Room 中已有数据，并只更新刷新错误状态。

第二个业务切片是：

```text
MemberProfileRoute
  -> MemberProfileViewModel (UiState + UiAction)
  -> MemberProfileRepository
  -> MemberProfileRemoteDataSource (Ktor Bearer client)
  -> MemberProfileDao.upsert() (Room)
  -> MemberProfileDao.observe(tenantId, userId) (Room Flow)
  -> MemberProfileViewModel
  -> Compose
```

个人资料表使用 `tenant_id + user_id` 作为复合主键。登出时不把网络失败传给页面；本地会话仍然立即清除。
资料编辑通过 `member_profiles` 乐观写入与 Outbox command 的同一 Room 事务完成；在线
`PUT /app-api/member/user/update` 和离线 `member-profile/update` 命令在服务端复用同一个
Command Service。独立的 `profileVersion` 只覆盖 `nickname + avatar + email + sex`，不把积分、经验、
等级、手机号等其他服务端投影错误地纳入资料编辑冲突域。

第三个业务切片是 Member 成长数据：

```text
MemberBenefitsRoute
  -> MemberBenefitsViewModel (UiState + UiAction)
  -> MemberExperienceRepository / MemberPointRepository / MemberSignInRepository
  -> MemberBenefitsRemoteDataSource (Ktor Bearer client)
  -> Room snapshot tables
  -> Flow
  -> Compose
```

已覆盖：经验记录分页、积分记录分页、签到配置、签到统计和签到记录分页。第一页刷新会替换当前会员的本地快照，后续页追加；网络失败时保留已有快照。签到创建采用
`OUTBOX_IMMEDIATE`：客户端先持久化 `member-sign-in/create` 命令并立即唤醒同步，只有
`member-sign-in` Change Feed 被 Pull 到 Room 后，页面才显示“今日已签到”。

## Typed data boundary

共享数据边界已经统一使用 `DataError`，不再把 Ktor、序列化、Room/SQLite 异常或异常文本暴露给
Domain 和 Presentation：

```text
HTTP status / ApiResult / Ktor / SQLite exception
  -> DataError.Remote / DataError.Local / DataError.Api / DataError.Validation
  -> Feature Repository outcome
  -> presentation-owned toUiMessage()
  -> UiState
```

- `HttpResponse.requireApiData()` 同时处理非 2xx 状态与 App API envelope；成功响应缺少 `data`
  统一归类为 `Validation(INVALID_RESPONSE)`。
- Repository outcome 只携带 `DataError`，不再携带最终展示文案、DTO、Room Entity、
  `HttpResponse` 或原始异常。
- `CancellationException` 始终重新抛出，避免刷新和同步破坏结构化并发。
- 服务端 `msg` 保留在 `DataError.Api` 供诊断，但当前不会未经筛选直接展示；中文错误文案仅在
  Presentation 的 `toUiMessage()` 中生成。
- Outbox 的 `last_error` 保存稳定诊断码或 handler 明确提供的非敏感细节，不保存捕获异常的原始
  `message`。

## Refresh coordination

所有远程缓存切片通过 `KeyedRefreshCoordinator` 统一执行 `refreshIfStale`/分页刷新：

- key 包含实际隔离维度，例如 tenant、user、页码、页大小和筛选条件。
- 普通进入页面遵守 TTL；用户强制刷新绕过 TTL。
- 同 key 的在途调用会合并为一次，包括多个并发 `force=true`；不同 key 可并行。
- 只有成功刷新才更新时间戳；失败和取消会传播给所有等待者，随后仍允许重试。
- 远程结果先写入 Room，页面继续只观察 Room `Flow`；刷新失败不会清空本地快照。

## Outbox foundation

通用写入基础设施最初加入 Room v5；当前数据库已经演进到 Room v12：

```text
Feature Repository
  -> LocalWriteTransaction
  -> Room writer transaction
       business entity mutation
       outbox_commands insert
  -> SyncRequestBus
  -> OutboxSyncEngine handlers (按业务增量注册)
```

`outbox_commands` 按 `tenant_id + user_id` 隔离，保存稳定 `command_id`、聚合、操作、payload、
base version、重试次数、下次重试时间和错误状态。事务失败时业务修改和 outbox 会一起回滚。
`member-address/create|update|delete` 已注册 `MemberAddressOutboxHandler`，通过
`/app-api/sync/commands` 获得幂等确定回执。服务端回执应用与 `RUNNING -> COMPLETED` 在同一个 Room
事务中提交：create 将负数临时 ID 替换为服务端 ID，update 回填版本，delete 物理清理 tombstone。
`member-profile/update` 已注册 `MemberProfileOutboxHandler`，以当前 userId 作为聚合 ID，使用
`profileVersion` 处理 Applied、Conflict、Rejected 和幂等重放；连续 Pending 编辑会合并 payload，
同时保留原 `commandId` 和 `baseVersion`。`member-sign-in/create` 已注册
`MemberSignInOutboxHandler`；payload 只保存 `requestedDate`，聚合 ID 必须等于当前 userId，且不允许
`baseVersion`。服务端以 `commandId` 确定性重放，同一会员同一业务日只产生一次签到奖励；不同
`commandId` 的同日重复请求返回 `SIGN_IN_ALREADY_COMPLETED`，客户端关闭问题后刷新权威汇总。

三条业务的 resource、operation 和签到稳定错误码统一定义在 contracts 的
`MemberSyncContracts.kt`。客户端 Repository、Push/Pull/Conflict/Issue classifier 与服务端
command handler/change writer 均引用该目录，不再各自复制协议字符串。`SyncWireContractTest` 使用
真实 Jackson 与 kotlinx.serialization 验证 KMP 命令请求可由 Spring VO 读取，Spring 命令回执和
Changes 响应可由 KMP DTO 读取；新 Handler 必须扩展同一门禁。

Room v6-v8 增加了社交账号、微信订阅模板、区域、字典和租户发现缓存；Room v9 增加按
`tenant_id + user_id + resource` 隔离的 `sync_cursors`；Room v10 增加 `sync_conflicts`，并把旧
Outbox 中已有的 `CONFLICT` 记录回填进新表；Room v11 为地址增加 tombstone，Room v12 为个人资料
增加 `profile_version`。JVM 测试会真实执行 v5 -> v12 迁移链，避免已有
客户端数据库只能靠清库升级。

## Application sync runtime

`SyncCoordinator` 是 Koin 单例，启动操作幂等，由 `RuoYiApp` 或平台后台入口确保启动，不依赖任何
ViewModel 的存活。它消费 `SyncRequestBus`，并把频繁触发合并为当前批次之后最多一次待运行批次。

- 只有同时存在 tenant、已认证 Member session 和 userId 时才建立 `OutboxScope`。
- scope 是不可变的 `tenantId + userId`；账号或租户变化通过 `collectLatest` 取消旧 scope 的
  Outbox 执行和状态观察，再创建新 scope。
- `SyncRuntimeState` 暴露 active scope、运行/待运行状态、最近开始/结束/成功时间、最近批次结果、
  类型化非敏感错误，以及从 Room 观察到的 pending、retry、rejected、conflict 汇总。
- `AppSyncStatusViewModel` 将运行状态与当前 scope 的未解决 conflict/rejected command 合并；Member
  Feature 以三个 `SyncIssueClassifier` 注册地址、个人资料和签到的问题归属，App 通过 `getAll` 聚合为
  统一 `issueGroups`，不再维护逐业务计数字段。认证后的所有页面顶部都会展示同步中、待同步、重试、
  拒绝或冲突状态；问题面板可定位到对应页面，未知问题保留为其他问题。“同步/重试”操作只通过公共
  `SyncRuntime` 唤醒协调器。
- `RuoYiApp` 在前台恢复时请求同步。Android 的 `AndroidNetworkMonitor` 监听具有 Internet capability
  的网络；JVM 的 `JvmNetworkMonitor` 每 5 秒探测可用、非回环且已启动的网络接口；iOS 的
  `IosNetworkMonitor` 使用 `NWPathMonitor`。三者都只在状态恢复为 potentially available 时唤醒
  协调器，网络信号不短路真实请求和错误处理，也不承诺目标服务端一定可达。
- 认证会话通过现有 `/infra/ws` 建立 WebSocket，握手携带 access token 和 tenant header；账号、Token
  或租户变化会取消旧连接并建立新连接，断开后按 1 到 30 秒指数退避重连。客户端只接受
  `sync-change` 的 `resource + cursor` 提示并唤醒公共 Coordinator，不直接写 Room 或推进 cursor。
  服务端在 change record 所在事务提交后才发送提示；本地及 Redis/RabbitMQ/Kafka/RocketMQ sender
  都保留租户上下文。漏发、重复和乱序通知仍由 Changes API、前台触发和周期调度收敛。
- `SystemPushCoordinator` 只在 tenant、已认证 Member session、userId 和设备 registration identifier
  同时存在时注册，并在 identifier、账号或租户变化后重新绑定。注册失败按 1 到 30 秒指数退避；
  登出前尽力注销，但失败不阻止清理本地会话。Android 使用 Firebase Messaging 25.1.1 的 FID
  registration API，iOS 使用 FirebaseCore/FirebaseMessaging 12.16.0 SPM；两端收到合法提示后只唤醒
  公共同步入口。服务端使用轻量 FCM HTTP v1 gateway，Android 消息为 high priority，APNs 消息为
  `background + content-available`，失效 identifier 只从当前 tenant/member scope 删除。部署配置见
  [`SYNC_PUSH_DEPLOYMENT.md`](SYNC_PUSH_DEPLOYMENT.md)。
- `ScheduledSyncRunner` 使用单调批次编号等待当前或下一批同步完成，账号/租户切换时安全跳过，并将
  technical failure 分类为 retryable 或 deterministic。Android 使用 WorkManager 2.11.0 注册唯一的
  15 分钟周期任务，要求网络连接并采用指数退避；系统 Push 另排入唯一的 expedited 一次性任务，
  配额不足时降级为普通任务。WorkManager 在 Koin 初始化后按需启动，Worker 通过自定义 Factory
  构造注入并等待批次结果。
  JVM 使用相同的 15 分钟周期调度器，应用退出时停止定时任务、Coordinator 和 DI application scope。
- `LocalWriteTransaction` 提交“业务修改 + outbox command”后只发送同步触发，不直接启动页面任务。
- Push engine 已具备 claim、stale-running recovery、指数退避和终态流转；地址和个人资料 handler 会把
  `APPLIED / CONFLICT / REJECTED` 映射为本地确定状态，技术失败保持可重试。
- 冲突回执将本地 payload、`baseVersion`、`serverVersion`、服务端快照和原因原子写入
  `sync_conflicts`。`RoomSyncConflictRepository` 支持采用服务端快照，或重新应用本地快照并以
  新 `commandId + serverVersion` 创建替代命令；任一步失败都会回滚业务表、Outbox 和 conflict。
- `MemberAddressRepository` 将 scope 内冲突转换为 Member Domain；地址页可离线新增、编辑、删除，
  使用 System 区域树选择和搜索地区，并直接展示本地/服务器两个版本及解决操作。
- 地址 create/update/delete 的 `REJECTED` command 同样转换为 Member Domain 并显示持久化的本地修改。“重新编辑”不会
  复用已得到确定回执的 `commandId`，而是在业务写入、新命令插入和旧拒绝解决的同一事务中生成新
  命令；“放弃本地修改”先获取地址服务端快照，再原子恢复 Room 并将旧命令转为 `RESOLVED`。未知
  资源的问题只提示升级或进入对应功能，不在缺少业务 Handler 时执行通用回滚。
- 个人资料的 Conflict 同样保留本地与服务端双快照，可选择保留本地并基于服务端版本创建替代命令，
  或采用服务端快照。Rejected 更新支持重新编辑生成新命令，或刷新服务端资料并原子恢复本地状态。
- `SyncCoordinator` 每轮先 push，再由 `SyncPullEngine` 调用
  `/app-api/sync/changes` 分别按 `member-address`、`member-profile`、`member-sign-in` 资源拉取增量变化。
- 地址 change 与对应 cursor 在同一个 Room 事务提交；任一 change 无法解析或应用时整页回滚，
  cursor 不前进。
- 如果 change 对应的地址仍有 `PENDING / RUNNING / RETRY / CONFLICT` 命令，pull 会停在该 change 之前，
  防止服务端旧值覆盖本地乐观修改。
- 服务端按 scope/resource 持久化 change retention watermark，并每日分批清理超过保留期的日志。
  旧 cursor 或异常超前 cursor 会收到 `resetRequired + resetCursor`，不会被解释成空增量页。
- 地址 cursor 过期时，客户端先获取完整地址快照，再在同一 Room 事务中替换地址表并推进
  `resetCursor`；资源存在任一活跃 Outbox 命令时重建阻塞，业务表和 cursor 都保持不变。
- 地址全量刷新同样在 Room 事务内保护活跃 Outbox 聚合；服务端快照中的同地址值或缺失记录都不会
  覆盖、删除待同步本地修改。重复 `PENDING` 编辑会合并 payload，并保留原 `commandId` 和
  `baseVersion`。
- 个人资料 pull 或普通 refresh 遇到活跃资料命令时保留昵称、头像、邮箱、性别和本地
  `profileVersion`，同时仍可刷新手机号、积分、经验、等级等不属于资料冲突域的投影字段；资料 change
  与 cursor 也在同一 Room 事务提交。
- 签到 change 同时携带签到记录和最新汇总，并与 cursor 在同一 Room 事务提交。活跃签到命令会阻止旧
  change 覆盖本地同步过程；cursor 失效时分页获取完整签到记录和汇总后原子重建。
- 签到业务时区固定为 `Asia/Shanghai`。服务端只接受 `requestedDate` 等于当前业务日期的命令，跨日或
  未来日期以 `SIGN_IN_DATE_NOT_CURRENT` 确定性拒绝；客户端持久展示该拒绝并允许关闭后重新签到。
- 服务端 `member_sign_in_record.sign_date` 对新记录保存业务日期，并以
  `(tenant_id, user_id, sign_date)` 唯一索引争抢当天唯一事实。历史演示记录保持 `NULL`，避免迁移时把既有
  重复数据错误折叠；只有成功插入当天记录的请求发放积分和经验。

## Composition

Koin 使用显式 DSL 和构造函数注入，按职责组装以下 module：

```text
platform module
  AppDatabase
  HttpClient
  AppClock
  secure session / tenant stores

appModule
  ApiConfig
  AppTenantState
  AppSessionManager

coreDataModule
  OutboxCommandDao / SyncCursorDao / SyncConflictDao

syncModule
  OutboxRepository / SyncConflictRepository / OutboxSyncEngine / SyncPullEngine
  SyncRemoteGateway / SyncRemoteDataSource
  SyncPushRegistrationGateway / SystemPushCoordinator
  LocalWriteTransaction / SyncRequestBus
  SyncCoordinator

systemModule
  tenant / area / dictionary remote, DAO and repository bindings

memberModule
  member auth, profile, address, level, benefits and social data bindings
  feature ViewModels

memberModule examples
  MemberLevelDao
  MemberLevelRemoteDataSource
  MemberLevelRepository
  MemberLevelViewModel
  MemberProfileDao
  MemberProfileRemoteDataSource
  MemberProfileRepository
  MemberProfileViewModel
  MemberExperienceRecordDao / MemberPointRecordDao
  MemberSignInConfigDao / MemberSignInRecordDao / MemberSignInSummaryDao
  MemberBenefitsRemoteDataSource
  MemberExperienceRepository / MemberPointRepository / MemberSignInRepository
  MemberBenefitsViewModel
  MemberSocialUserDao / MemberSocialTemplateDao
  MemberSocialRepository
```

当前仍保留一个物理 `apps/shared` KMP module，先通过 package 与 Koin module 建立边界；没有照搬
参考项目的注解/KSP DI 或模块数量。待业务边界和构建收益达到文档中的拆分门槛后再物理拆分。

平台实现：

| 平台 | Ktor engine | Room 路径 | 本地 API |
| --- | --- | --- | --- |
| Android | OkHttp | 应用数据库目录 | `http://10.0.2.2:48080` |
| JVM | CIO | `~/.ruoyi-kmp/ruoyi-kmp.db` | `http://127.0.0.1:48080` |
| iOS | Darwin | Documents/`ruoyi-kmp.db` | `http://127.0.0.1:48080` |

Room 的会员等级主键为 `tenant_id + level`。切换租户时 Repository 会切换到对应 Room Flow，避免跨租户读取缓存。

## Session boundary

客户端会话已经改为 `AppSession + AppUser + AppTokens`，不再依赖 Admin 的 `AuthPermissionInfo`、菜单、角色或权限集合。现有 Admin contracts 暂时保留给后端兼容代码使用，但 `apps/shared` 不再引用它们。

## Authentication slice

当前已落地 Member 认证基础链路：

```text
登录页
  -> MemberAuthViewModel
  -> MemberAuthRepository
  -> MemberAuthRemoteDataSource (raw Ktor client)
  -> Android Keystore / iOS Keychain / JVM 本地受限文件
  -> AppSessionManager
  -> Ktor Bearer Auth
  -> 401 refresh-token -> 更新会话并重试原请求
```

- 密码登录使用 `/app-api/member/auth/login`。
- 验证码登录使用 `/app-api/member/auth/send-sms-code`、`/app-api/member/auth/sms-login`；验证码发送和登录都在线完成，验证码只存在于内存中的表单状态。
- `/app-api/member/auth/validate-sms-code` 已作为在线校验能力接入 Repository，供后续改手机号、改密码和找回密码流程复用。
- 社交登录、微信小程序登录、社交跳转地址和 JSAPI 签名已经进入在线协议/能力层；平台浏览器回调和具体页面尚未接入。
- 刷新使用 `/app-api/member/auth/refresh-token?refreshToken=...`。
- 退出始终清理本地会话，即使网络撤销请求失败。
- 登录前若没有租户上下文，会调用 `/app-api/system/tenant/get-by-website` 进行启动发现。
- 认证模型只包含 Member session，不包含 Admin roles、menus 或 permissions。

## System cache

- `/app-api/system/area/tree` 扁平写入 `app_areas`，Repository 再从 Room `Flow` 重建区域树。
- `/app-api/system/dict-data/type` 按 `tenantId + type` 缓存，切换租户时自动切换观察范围。
- `/app-api/system/tenant/get-by-website` 成功后写入 `app_tenants`；只有网络或服务异常时才回退缓存，服务端明确返回无租户时不会使用旧记录。

## Social and account security

- 已绑定社交账号按 `tenantId + userId + socialType` 缓存，微信订阅模板按租户缓存。
- bind/unbind、二维码、授权跳转和签名均在线执行；code、state、base64 二维码和签名不写 Room/outbox。
- 改手机号、微信改手机号、改密码和重置密码已进入在线 Repository；密码与验证码只存在调用栈中，页面流程待接。

## Write boundary

个人资料使用 `tenantId + userId` 作为 Room 主键，应用入口登录后先展示个人中心；资料刷新失败时
保留本地快照。地址 create/update/delete 已形成 `本地乐观写入 + Outbox -> push -> pull` 完整闭环；
新增使用负数临时 ID，删除使用 tombstone，页面和冲突/拒绝恢复入口均已开放。现有地址 CRUD 接口
继续可供必须在线的客户端使用；个人资料 update 也已形成相同闭环，并在个人中心提供编辑、冲突双
快照和拒绝恢复入口。签到创建采用“不乐观伪造业务事实”的 `OUTBOX_IMMEDIATE` 闭环：页面展示排队、
服务器确认和跨日拒绝状态，签到记录与汇总只由 Pull 写入。离线链路只通过同步协议重放显式白名单命令。

下一阶段：

1. 将单网站租户发现扩展为产品明确需要的租户选择流程；当前已持久化已发现租户与选择编号。
2. 在 macOS/Xcode 和移动真机验证 Firebase/APNs 后台 Push 闭环，并为 iOS 增加 Push 之外的
   BGTaskScheduler 周期调度。
3. 为下一批普通业务写入提炼 Handler 接入模板、同步诊断和统一 Pending/Rejected/Conflict 展示模式。
4. 接入社交授权回调、账号安全和找回密码页面；底层在线协议已具备。
5. 在订单模型、幂等键和支付状态同步策略确定后再接入 Pay。

当前没有引入数据驱动 UI 或服务端驱动 UI。Compose 页面结构仍由客户端 Feature 决定。

## Verification coverage

共享 JVM 测试当前覆盖：

- HTTP/API、序列化、网络、SQLite 和取消语义的 `DataError` 映射。
- 刷新 TTL、强制刷新、同 key 并发合并、失败共享、取消清理和失败后重试。
- `SyncCoordinator` 的认证门禁、Room 状态汇总、触发合并、网络/WebSocket 唤醒、可等待后台批次、
  失败分类及租户切换取消旧 scope；WebSocket URL、消息类型和非法提示过滤。
- 系统 Push 的认证门禁、账号/租户变化重新注册、封顶指数退避、合法提示过滤、服务端 registration
  identifier 幂等转移与作用域注销、notifier payload 和失效 identifier 的作用域清理。
- JVM 周期调度的幂等启动、定时执行和退出清理。
- App 全局同步状态的 scope 隔离、Feature classifier 注册、地址/个人资料/签到/未知
  conflict/rejected 分组、重复 key 防护、业务页面定位和手动同步触发。
- Room v5 -> v12 真实迁移及旧冲突回填、业务写入与 Outbox 原子回滚、Outbox 状态机和退避。
- 地址命令确定结果映射、pull 与 cursor 原子提交、活跃命令阻塞增量覆盖以及无效 change 回滚。
- 冲突双版本持久化、“保留本地”生成新命令、“采用服务端”不生成命令，以及解决失败原子回滚。
- 地址 Repository 的乐观更新/Outbox 写入、冲突 Domain 映射与 scope；ViewModel 的编辑校验、提交
  和冲突操作状态。
- 地址 rejected payload 映射、重新编辑生成新命令、放弃修改恢复服务端快照及页面操作状态。
- cursor 过期快照重建、活跃资源阻塞重建，以及快照写入失败时业务数据/cursor 原子回滚。
- 地址全量刷新保留活跃 Outbox 聚合、保留服务端快照中已缺失的待同步地址，并正常替换其余行。
- 地址 create 的事务内负 ID 分配、待处理编辑合并、幂等真实 ID 回填，以及 delete tombstone、
  update-to-delete 合并、回执清理和删除冲突双向恢复。
- 个人资料乐观写入与 Outbox 原子性、Pending 编辑合并、Applied/Conflict/Rejected 回执、pull 阻塞、
  非冲突投影刷新、双向冲突解决、拒绝恢复和个人中心操作状态。
- 签到命令的同聚合去重、上海业务日期、Applied/Rejected 回执、Pull 原子写入、cursor 重建、页面排队
  与拒绝恢复状态，以及服务端同日唯一奖励和在线接口复用写路径。
- Member 同步协议目录的资源/操作唯一性，以及 Spring Jackson 与 KMP kotlinx.serialization 对命令、
  回执、Changes 和 `sync-change` 提示 wire model 的跨序列化器兼容。
- Koin composition root 对核心、System、Member 与 Sync 边界的真实解析。

验证命令：

```bash
./kotlin test --include-module=shared --platform=jvm
./kotlin build --module=shared --platform=jvm
./kotlin build --module=shared --platform=android
./kotlin build --module=jvm-app --platform=jvm
./kotlin build --module=android-app --platform=android
```

## Client dependency baseline

- `contracts` 显式使用 `kotlinx-serialization-core/json:1.11.0`；客户端经 contracts 和 Ktor 最终也解析
  到同一 `1.11.0` 版本，没有跨模块运行时分裂。
- 当前 Kotlin Toolchain 会因 `settings.kotlin.serialization: json` 隐式声明 `1.10.0`，依赖解析由显式
  `1.11.0` 覆盖，因此构建提示是 Toolchain catalog 滞后，不是需要把 contracts 降级到 `1.10.0` 的依据。
- 在 Toolchain 提供受支持的版本设置或升级 catalog 前保持现状；升级时重新检查 Android、JVM、iOS 的
  解析图和 contracts 双向序列化测试。

## Platform status

- JVM、Android：共享模块、Room KSP、平台应用入口和验证测试已通过；JVM 网络监听另有探针异常、
  状态去重和可用性变化测试。
- iOS：FirebaseCore/FirebaseMessaging SPM、AppDelegate delegate、APNs token、silent notification、
  `aps-environment` entitlement 和 `remote-notification` background mode 已完成静态集成；仍需在
  macOS/Xcode 与真机验证 SPM 解析、签名和后台回调。`IosNetworkMonitor` 已使用项目同版
  Kotlin/Native `2.3.21`、`iosSimulatorArm64` 和
  coroutines `1.11.0` 对真实 `NetworkMonitor.kt`、`IosNetworkMonitor.ios.kt` 完成独立源码编译，
  `NWPathMonitor` API 签名已验证。完整 shared iOS 构建仍在进入业务源码编译前被 Room `3.0.0`
  Native KSP 的 `cannot find required type XTypeName[kotlin.UByte / kotlin.UByte]` 阻塞，因此 iOS
  数据库生成、framework 链接、模拟器运行和系统后台调度仍不能宣称已验证。

# App API Authority Matrix

本文把 `/app-api/**` 操作映射为客户端数据权威模式。App 只承载 Member 终端业务，任何
`/admin-api/**`、Admin 用户、角色、菜单和权限模型都不进入客户端。

## Modes

| 模式 | 客户端行为 |
| --- | --- |
| `CACHED_READ` | 远程刷新写入 Room，UI 只观察 Room `Flow` |
| `SESSION_PROTOCOL` | 必须在线执行，凭证只进入平台安全存储，不写业务 Room 或 outbox |
| `OUTBOX_DEFERRED` | 业务 Entity 与 outbox command 在同一 Room 事务提交，可离线排队 |
| `OUTBOX_IMMEDIATE` | 先持久化非敏感命令，再立即同步；未明确业务语义前不允许跨日或长期延迟 |
| `ONLINE_COMMAND` | 必须在线确认；密码、短信码、社交授权码和支付参数不得持久化到通用 outbox |
| `ONLINE_CAPABILITY` | 上传、签名、二维码等短生命周期能力，不作为业务事实缓存 |

`OUTBOX_DEFERRED` 和 `OUTBOX_IMMEDIATE` 都要求稳定 `commandId`。创建类操作在服务端没有
幂等回执或可对账标识时，客户端只能保留为未启用状态，不能用盲重试制造重复数据。
表中的 Outbox 模式描述业务操作的客户端策略；现有 CRUD endpoint 继续支持在线调用，离线重放
统一通过 `/sync/commands` 的显式命令白名单，不把 CRUD URL 本身保存为通用重放请求。

## System

| API | 模式 | 本地权威 |
| --- | --- | --- |
| `GET /system/dict-data/type` | `CACHED_READ` | 按字典类型和租户缓存 |
| `GET /system/area/tree` | `CACHED_READ` | 区域树快照 |
| `GET /system/tenant/get-by-website` | `CACHED_READ` | 启动发现和租户选择 |

## Infra

| API | 模式 | 约束 |
| --- | --- | --- |
| `POST /infra/file/upload` | `ONLINE_CAPABILITY` | 登录、MIME、大小、资源归属和限流收敛后接入 |
| `GET /infra/file/presigned-url` | `ONLINE_CAPABILITY` | URL 短期使用，不作为业务事实 |
| `POST /infra/file/create` | `ONLINE_COMMAND` | 只登记已完成上传；不能在通用 outbox 中保存文件正文 |

## Member Authentication

| API | 模式 | 约束 |
| --- | --- | --- |
| `POST /member/auth/login` | `SESSION_PROTOCOL` | 密码不落盘 |
| `POST /member/auth/logout` | `SESSION_PROTOCOL` | 本地立即清会话，远程撤销尽力执行 |
| `POST /member/auth/refresh-token` | `SESSION_PROTOCOL` | refresh token 只在安全存储中保存 |
| `POST /member/auth/sms-login` | `SESSION_PROTOCOL` | 验证码不落盘 |
| `POST /member/auth/send-sms-code` | `ONLINE_COMMAND` | 限流，不进入 outbox |
| `POST /member/auth/validate-sms-code` | `ONLINE_COMMAND` | 验证码不进入 outbox |
| `GET /member/auth/social-auth-redirect` | `ONLINE_CAPABILITY` | 外部授权流程 |
| `POST /member/auth/social-login` | `SESSION_PROTOCOL` | code/state 不落盘 |
| `POST /member/auth/weixin-mini-app-login` | `SESSION_PROTOCOL` | 临时授权码不落盘 |
| `POST /member/auth/create-weixin-jsapi-signature` | `ONLINE_CAPABILITY` | 短期签名和频率限制 |

## Member Self-service

| API | 模式 | 本地权威 |
| --- | --- | --- |
| `GET /member/user/get` | `CACHED_READ` | `member_profiles` |
| `PUT /member/user/update` | `OUTBOX_DEFERRED`（已启用） | 昵称、头像、邮箱、性别与 `member-profile/update` 命令同事务；使用独立 `profileVersion`；CRUD 仍可在线调用 |
| `PUT /member/user/update-mobile` | `ONLINE_COMMAND` | 手机号和验证码不进入通用 outbox |
| `PUT /member/user/update-mobile-by-weixin` | `ONLINE_COMMAND` | 微信临时码不落盘 |
| `PUT /member/user/update-password` | `ONLINE_COMMAND` | 新旧密码不落盘 |
| `PUT /member/user/reset-password` | `ONLINE_COMMAND` | 密码和验证码不落盘 |

## Address

| API | 模式 | 本地权威 |
| --- | --- | --- |
| `POST /member/address/create` | `OUTBOX_DEFERRED`（已启用） | 负数临时 ID 与 create command 同事务；Applied 回执原子替换为服务端 ID；CRUD 仍可在线调用 |
| `PUT /member/address/update` | `OUTBOX_DEFERRED`（已启用） | 本地乐观更新和命令同事务；同步命令为 `member-address/update`，CRUD 仍可在线调用 |
| `DELETE /member/address/delete` | `OUTBOX_DEFERRED`（已启用） | tombstone 与带 `baseVersion` 的 delete command 同事务；Applied 后物理清理；CRUD 仍可在线调用 |
| `GET /member/address/get` | `CACHED_READ` | `member_addresses` |
| `GET /member/address/get-default` | `CACHED_READ` | 从地址快照派生默认地址 |
| `GET /member/address/list` | `CACHED_READ` | `member_addresses` |

## Membership And Records

| API | 模式 | 本地权威 |
| --- | --- | --- |
| `GET /member/level/list` | `CACHED_READ` | `member_levels` |
| `GET /member/experience-record/page` | `CACHED_READ` | `member_experience_records` |
| `GET /member/point/record/page` | `CACHED_READ` | `member_point_records` |
| `GET /member/sign-in/config/list` | `CACHED_READ` | `member_sign_in_configs` |
| `GET /member/sign-in/record/get-summary` | `CACHED_READ` | `member_sign_in_summaries` |
| `POST /member/sign-in/record/create` | `ONLINE_COMMAND` | 必须在线执行；服务端验证时间（防跨日作弊）、GPS位置（如有）和同日唯一性；确认后刷新本地缓存 |
| `GET /member/sign-in/record/page` | `CACHED_READ` | `member_sign_in_records` |

## Social Accounts

| API | 模式 | 约束 |
| --- | --- | --- |
| `POST /member/social-user/bind` | `ONLINE_COMMAND` | 授权 code/state 不进入 outbox |
| `DELETE /member/social-user/unbind` | `ONLINE_COMMAND` | 服务端成功后刷新本地账号快照 |
| `GET /member/social-user/get` | `CACHED_READ` | 按租户、会员和社交类型缓存 |
| `POST /member/social-user/wxa-qrcode` | `ONLINE_CAPABILITY` | base64 图片短期使用 |
| `GET /member/social-user/get-subscribe-template-list` | `CACHED_READ` | 按租户缓存模板快照 |

## Pay

| API | 模式 | 约束 |
| --- | --- | --- |
| `GET /pay/channel/get-enable-code-list` | `CACHED_READ` | 支付渠道能力快照 |
| `GET /pay/order/get` | `CACHED_READ` | 订单状态由服务端最终裁决 |
| `POST /pay/order/submit` | `ONLINE_COMMAND` | 必须携带业务幂等键，不允许通用离线重放 |
| `GET /pay/transfer/sync` | `ONLINE_COMMAND` | 主动向服务端/渠道核对状态 |
| `GET /pay/wallet/get` | `CACHED_READ` | 钱包余额仅供展示，服务端权威 |
| `POST /pay/wallet-recharge/create` | `ONLINE_COMMAND` | 必须在线创建支付单并使用幂等键 |
| `GET /pay/wallet-recharge/page` | `CACHED_READ` | 充值记录快照 |
| `GET /pay/wallet-recharge-package/list` | `CACHED_READ` | 充值套餐快照 |
| `GET /pay/wallet-transaction/page` | `CACHED_READ` | 钱包流水快照 |
| `GET /pay/wallet-transaction/get-summary` | `CACHED_READ` | 汇总快照，服务端权威 |

## Sync Protocol

Member 同步白名单的稳定 resource、operation 和客户端需识别的业务错误码以
`contracts/src/app/member/MemberSyncContracts.kt` 为唯一代码来源；客户端和服务端 Handler 不得复制
字符串。通用 envelope 由 `contracts/src/sync/SyncContracts.kt` 定义，并通过 Jackson 与
kotlinx.serialization 的跨序列化器测试保持 wire 兼容。

**白名单机制：** 服务端通过 `SyncCommandWhitelist` 显式控制哪些操作允许离线排队和延迟同步。只有列入白名单的操作才能通过 `/sync/commands` 执行；未列入的操作会收到 `SYNC_NOT_ALLOWED` 错误。当前白名单：

- ✅ `member-address/create|update|delete` — 个人地址管理
- ✅ `member-profile/update` — 个人资料编辑
- ❌ `member-sign-in/create` — 已从白名单移除，必须使用在线命令

添加新操作到白名单前必须确认：
1. 是个人数据管理，不涉及库存、配额或外部系统
2. 容忍 7 天内的同步延迟
3. 冲突可通过 KeepLocal/UseServer 人工解决
4. 不需要防作弊或实时验证（时间窗口、GPS、唯一性）

| API | 模式 | 约束 |
| --- | --- | --- |
| `POST /sync/commands` | `ONLINE_COMMAND` | 传输已持久化的**白名单** Outbox 命令；服务端按认证 scope 和 `commandId` 幂等处理，冲突回执包含服务端版本与快照；非白名单操作返回 `SYNC_NOT_ALLOWED` |
| `GET /sync/changes` | `CACHED_READ` | 按资源和稳定 cursor 拉取；过期时按 resetCursor 原子重建快照；业务 change 与 cursor 同事务提交 |

## Implementation Order

1. **已完成基础**：通用 outbox、conflict、状态机、事务协调器、push/pull 和 cursor 已落地；当前数据库为 Room v12，并包含 v5 到 v12 的迁移测试。
2. **已完成两个写切片闭环**：地址 create/update/delete 与个人资料 update 均已接入服务端幂等命令、版本冲突快照、客户端原子解决、change pull 和页面操作；地址创建额外返回真实 ID。
3. **已接入同步生命周期**：App Shell 汇总 pending、retry、rejected 和 conflict，地址和个人资料问题可定位到业务页面；两类 rejected 均支持新命令重编或服务端快照恢复，前台恢复、Android 网络恢复、Android WorkManager 和 JVM 周期调度都复用公共 Coordinator。
4. 安全认证和社交授权保持在线执行，敏感参数不进入 Room；社交账号与订阅模板只缓存非敏感响应快照。
5. System 的区域、字典和租户发现快照已接入；Infra 和 Pay 仍按真实页面需求启用。

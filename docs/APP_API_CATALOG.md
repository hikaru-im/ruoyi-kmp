# App API Catalog

本目录按当前后端 `controller.app` 源码盘点，当前共 **52** 条操作。`公开` 表示不需要 Member access token；`Member 登录` 表示需要当前 Member 会话；`需修正` 表示 Controller 注解和实际业务约束存在不一致，客户端接入前要先收敛后端行为。

可用 `node tools/list-app-api.mjs` 从 Controller 重新生成源码清单；加 `--json` 可输出结构化结果。
各接口在客户端应采用缓存读取、outbox、在线命令或短期能力中的哪一种模式，见
[APP_API_AUTHORITY_MATRIX.md](APP_API_AUTHORITY_MATRIX.md)。

## System（3）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| GET | `/app-api/system/dict-data/type` | 公开 | **已落地按租户、类型的 Room 快照** |
| GET | `/app-api/system/area/tree` | 公开 | **已落地区域树 Room 快照** |
| GET | `/app-api/system/tenant/get-by-website` | 公开 | **已落地远程发现、Room 缓存与断网回退** |

System 只提供 App 真正需要的启动或表单基础数据，不承载字典、租户或区域后台管理。

## Infra（3）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| POST | `/app-api/infra/file/upload` | 公开（需后端收敛） | 按需，附件上传 |
| GET | `/app-api/infra/file/presigned-url` | Member 登录 | 按需，对象存储直传 |
| POST | `/app-api/infra/file/create` | 公开（需后端收敛） | 按需，登记上传结果 |

文件接口是能力接口，不是文件管理后台。接入前必须补齐登录、租户、MIME/大小、资源归属和限流约束。

## Member（34）

### Authentication（10）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| POST | `/app-api/member/auth/login` | 公开 | **P1，已落地密码登录** |
| POST | `/app-api/member/auth/logout` | 公开（携带 Token 时撤销） | **P1，已落地远程撤销与本地优先退出** |
| POST | `/app-api/member/auth/refresh-token` | 公开 | **P1，已落地 Token 刷新** |
| POST | `/app-api/member/auth/sms-login` | 公开 | **P2，已落地在线验证码登录** |
| POST | `/app-api/member/auth/send-sms-code` | 公开 | **P2，已落地在线发送** |
| POST | `/app-api/member/auth/validate-sms-code` | 公开 | **P2，已落地在线校验** |
| GET | `/app-api/member/auth/social-auth-redirect` | 公开 | **P3，在线 capability 已接入，平台回调 UI 待接** |
| POST | `/app-api/member/auth/social-login` | 公开 | **P3，在线会话协议已接入** |
| POST | `/app-api/member/auth/weixin-mini-app-login` | 公开 | **P3，在线会话协议已接入** |
| POST | `/app-api/member/auth/create-weixin-jsapi-signature` | 公开（需参数/频率约束） | **P3，在线 capability 已接入** |

### Member self-service（6）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| GET | `/app-api/member/user/get` | Member 登录 | **P1，已落地 Room 个人资料读取及 `profileVersion`** |
| PUT | `/app-api/member/user/update` | Member 登录 | **在线接口保留；离线资料编辑已通过 Sync command 接入** |
| PUT | `/app-api/member/user/update-mobile` | Member 登录 | **P3，在线 Repository 已接入，页面流程待接** |
| PUT | `/app-api/member/user/update-mobile-by-weixin` | Member 登录 | **P3，在线 Repository 已接入，页面流程待接** |
| PUT | `/app-api/member/user/update-password` | Member 登录 | **P3，在线 Repository 已接入，页面流程待接** |
| PUT | `/app-api/member/user/reset-password` | 公开 | **P3，在线 Repository 已接入，找回密码页面待接** |

### Address（6）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| POST | `/app-api/member/address/create` | Member 登录 | **在线接口保留；离线新增已通过 Sync command 接入** |
| PUT | `/app-api/member/address/update` | Member 登录 | **在线接口保留；离线更新已通过 Sync command 接入** |
| DELETE | `/app-api/member/address/delete` | Member 登录 | **在线接口保留；离线删除已通过 Sync command 接入** |
| GET | `/app-api/member/address/get` | Member 登录 | **P2，已落地 Room 只读切片** |
| GET | `/app-api/member/address/get-default` | Member 登录 | **P2，远程能力已覆盖，页面使用本地快照** |
| GET | `/app-api/member/address/list` | Member 登录 | **P2，已落地 Room 地址簿快照** |

现有地址 CRUD 不因同步协议而废弃。在线客户端可以继续直接调用；允许离线排队的地址写入使用
`member-address/create|update|delete` 命令，并复用服务端相同的业务写路径。

### Membership and records（7）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| GET | `/app-api/member/level/list` | 公开 | **P1，已落地首个 Room 切片** |
| GET | `/app-api/member/experience-record/page` | Member 登录 | **P2，已落地 Room 分页快照** |
| GET | `/app-api/member/point/record/page` | Member 登录 | **P2，已落地 Room 分页快照** |
| GET | `/app-api/member/sign-in/config/list` | 公开 | **P2，已落地 Room 快照** |
| GET | `/app-api/member/sign-in/record/get-summary` | Member 登录 | **P2，已落地 Room 快照** |
| POST | `/app-api/member/sign-in/record/create` | Member 登录 | **P3，在线命令已接入，服务端实时验证时间和唯一性** |
| GET | `/app-api/member/sign-in/record/page` | Member 登录 | **P2，已落地 Room 分页快照** |

### Social accounts（5）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| POST | `/app-api/member/social-user/bind` | Member 登录 | **P3，在线命令已接入，授权 UI 待接** |
| DELETE | `/app-api/member/social-user/unbind` | Member 登录 | **P3，在线命令已接入** |
| GET | `/app-api/member/social-user/get` | Member 登录 | **P3，已落地 Room 账号快照** |
| POST | `/app-api/member/social-user/wxa-qrcode` | 公开（需参数/频率约束） | **P3，在线 capability 已接入** |
| GET | `/app-api/member/social-user/get-subscribe-template-list` | 公开 | **P3，已落地 Room 模板快照** |

## Pay（10）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| GET | `/app-api/pay/channel/get-enable-code-list` | Member 登录 | P4，支付 |
| GET | `/app-api/pay/order/get` | Member 登录 | P4，支付 |
| POST | `/app-api/pay/order/submit` | Member 登录 | P4，支付 |
| GET | `/app-api/pay/transfer/sync` | Member 登录 | P4，支付 |
| GET | `/app-api/pay/wallet/get` | Member 登录 | P4，钱包 |
| POST | `/app-api/pay/wallet-recharge/create` | Member 登录 | P4，钱包 |
| GET | `/app-api/pay/wallet-recharge/page` | Member 登录 | P4，钱包 |
| GET | `/app-api/pay/wallet-recharge-package/list` | Member 登录 | P4，钱包 |
| GET | `/app-api/pay/wallet-transaction/page` | Member 登录 | P4，钱包 |
| GET | `/app-api/pay/wallet-transaction/get-summary` | Member 登录 | P4，钱包 |

## Sync（2）

| 方法 | 路径 | 访问 | 客户端阶段 |
| --- | --- | --- | --- |
| POST | `/app-api/sync/commands` | Member 登录 | **已落地幂等命令批次、版本冲突快照与确定性重放；当前白名单为 `member-address/create\|update\|delete`、`member-profile/update`、`member-sign-in/create`** |
| GET | `/app-api/sync/changes` | Member 登录 | **已落地稳定 cursor 增量分页、过期检测和 resetCursor；当前资源为 member-address、member-profile、member-sign-in** |

## Client implementation order

1. **P1（已落地）**：Member 密码登录、Token 安全存储、刷新/退出、个人资料和会员等级的 `Ktor -> Repository -> Room -> Flow -> ViewModel -> Compose` 链路。
2. **P2（已覆盖当前页面）**：地址簿、签到规则/统计/记录、积分记录、经验记录走 Room 快照；短信登录已有完整页面，密码和验证码不落盘。
3. **P3（进行中）**：社交登录、账号安全和微信能力的数据层已接入；平台授权回调与页面流程待接。地址 create/update/delete、个人资料 update 与签到 create 已完成 Room Outbox、服务端幂等命令、拒绝/冲突恢复、增量 pull 和页面操作；地址额外覆盖临时 ID、tombstone 与地区选择，签到采用上海业务日和同日唯一奖励规则。全局同步状态入口、前台与 Android 网络恢复触发、Android WorkManager 和 JVM 周期调度也已接入。iOS 后台调度仍待接。
4. **P4**：支付与钱包；这部分需要先确定订单幂等、支付状态同步和钱包一致性策略。
5. System 的区域、字典、租户发现已按终端需求接入；Infra 仍按真实附件业务增量接入，不为“接口齐全”预先建立客户端业务层。

当前不引入数据驱动 UI/服务端驱动 UI。页面结构由客户端 Feature 和 Compose 代码决定，接口只提供业务数据。

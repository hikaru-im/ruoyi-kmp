# ruoyi-kotlin / references/ruoyi-vue-pro -> ruoyi-kmp 迁移验证结论报告

## 1. 报告信息

- 验证日期：2026-07-23
- 原有迁移源：同级目录 `ruoyi-kotlin`
- 本轮模块源：`references/ruoyi-vue-pro/yudao-module-member`、`references/ruoyi-vue-pro/yudao-module-mp`、`references/ruoyi-vue-pro/yudao-module-pay`
- 迁移目标：`backend/features/member`、`backend/features/mp`、`backend/features/pay`
- 技术方案：Kotlin + Spring Boot + Exposed + PostgreSQL
- 验证方式：静态契约扫描、运行时 OpenAPI、前端类型检查、自动化测试、隔离数据库装载、真实接口冒烟

## 2. 总体结论

`member`、`mp`、`pay` 已按当前项目采用的迁移方案接入 KMP 后端，并纳入应用依赖、数据库基线、API 门禁、前端契约和目标构建矩阵。

1. 三个模块的 Controller、VO、Service、API、Convert、DO、Exposed Table/DAO 和枚举已迁移。
2. 支付钱包扣款、退款、转账，支付宝、微信、钱包和 mock 支付客户端已接入。
3. 支付通知已对齐正式 DTO、租户请求头、Redisson 锁、重试状态机、并发线程池和 Quartz Job。
4. 会员创建事件在事务提交后通过 `MemberUserProducer` 发布。
5. 33 张新增业务表均包含 `tenant_id`，并接入 DAO 租户过滤。
6. 静态 API 契约、前端请求契约、数据库门禁、后端测试和 KMP 目标构建通过。
7. 支付订单、退款、转账回调恢复条件更新、幂等回调、渠道实际状态同步和租户上下文切换语义。
8. 钱包创建及余额变更使用 Redisson 锁，并在锁内重新读取余额后写入连续流水。

本地环境仍有三个非代码限制：未提供旧后端运行时 OpenAPI、当前数据库没有 master 文件存储配置、RabbitMQ 未启动。对应验证结果在第 7 节单独列出。

## 3. 验证结果

| 验证域 | 结果 | 关键数据 |
| --- | --- | --- |
| 应用编译 | 通过 | `server`、`member`、`mp`、`pay` JVM 构建成功 |
| 应用上下文 | 通过 | 三模块核心 Service、OpenAPI 分组、支付线程池和 5 个支付 Job 均注册 |
| 静态 API 契约 | 通过 | 旧路由 514，当前路由 517，缺失 0，新增 3 |
| 安全与请求契约 | 通过 | 514 个旧契约全部完成权限、租户和请求参数比对 |
| 模型字段与类型 | 通过 | member、mp、pay 共 196 个 VO/DTO/BO/DO 完成静态 parity |
| 当前 OpenAPI | 通过 | 525 个 path，606 个 operation |
| 模块 OpenAPI | 通过 | `/v3/api-docs/member`、`/v3/api-docs/mp`、`/v3/api-docs/pay` 均返回非空文档 |
| 前端 API | 通过 | 2081 次调用，2074 个唯一调用，`migrationMissing=0`、`stale=0`、`unresolved=0` |
| 前端请求体 | 通过 | 105 个 required body 契约全部匹配，`bodyUnresolved=0` |
| 前端类型 | 通过 | `web-antdv-next` 的 `vue-tsc --noEmit --skipLibCheck` 成功 |
| 后端测试 | 通过 | `./kotlin test` 成功；迁移模块共 17 个 H2/Exposed、状态机和 Converter 场景 |
| 数据库结构 | 通过 | MySQL 权威导出为 33 表、570 列；合并 catalog 为 82 表、1282 列、81 主键、154 索引、82 唯一索引、81 序列 |
| 数据库流程 | 通过 | MySQL/PostgreSQL 双库 catalog、触发器、序列及 1925 行数据逐字段一致，隔离库核心 CRUD 成功 |
| KMP 构建 | 通过 | JVM、Android 及三组 iOS 源目标编译成功 |
| 运行时冒烟 | 有条件通过 | 健康、登录、权限、Redis、member tag、mp account、pay app CRUD/createTime、refresh/logout 通过；文件和 RabbitMQ 受本地环境限制 |

## 4. 本轮迁移内容

### 4.1 Member

- 会员用户、地址、标签、分组、等级、经验、积分、签到和配置能力已迁移。
- 管理端和 App 端接口已接入当前安全、租户、Swagger 和异常体系。
- `MemberUserProducer` 在用户事务提交后发布 `MemberUserCreateMessage`。
- 新增 `MemberWebConfiguration`，提供独立 OpenAPI 分组。

### 4.2 MP

- 公众号账号、粉丝、标签、素材、菜单、消息、自动回复和模板消息已迁移。
- 微信 SDK 接入沿用现有依赖，多个互相引用的 Service 使用 `ObjectProvider` 延迟解析。
- 账号缓存初始化显式依赖 Exposed 事务管理器，并兼容首次启动时账号表尚未创建的场景。
- `mp_account.url` 已补齐到 DO、Table、DAO、VO 和 Converter，账号字段长度与 MySQL 导出一致。
- `mp_account.app_id` 沿用 MySQL 源文件中的普通索引，不额外增加唯一约束。

### 4.3 Pay

- 支付应用、渠道、订单、退款、转账、通知、钱包、充值套餐和 demo 流程已迁移。
- 支付客户端工厂支持 wallet、alipay、weixin 和 mock。
- 新增以下 Quartz handler：
  - `payNotifyJob`
  - `payOrderExpireJob`
  - `payOrderSyncJob`
  - `payRefundSyncJob`
  - `payTransferSyncJob`
- 支付通知线程池为 8 个核心线程、16 个最大线程、100 队列容量。
- 回调体使用 `PayOrderNotifyReqDTO`、`PayRefundNotifyReqDTO`、`PayTransferNotifyReqDTO`。
- 回调请求携带 `tenant-id`，通过任务级 Redisson 锁和通知次数条件更新避免重复执行。
- 任务状态更新和通知日志写入位于同一个 Exposed 事务中。
- 默认最多通知 9 次，重试间隔为 15、15、30、180、1800、1800、1800、3600 秒。
- 主支付订单创建时不提前分配渠道支付单号；只有 extension 提交时生成支付单号。
- 支付成功写入 extension、渠道单号、渠道用户、手续费率和手续费金额，重复回调不重复创建通知任务。
- 渠道关闭只关闭当前 extension；主订单由过期任务在确认所有渠道状态后关闭。
- 退款金额、退款状态、转账 WAITING/PROCESSING/SUCCESS/CLOSED 迁移均使用状态条件更新。
- `pay_demo_order.transfer_channel_package_info` 已补齐到 DO、Table、DAO、响应 VO 和 Converter。
- `pay_app.app_key` 沿用 MySQL 源文件中的普通索引，不额外增加唯一约束。

## 5. 数据库结论

PostgreSQL 核心基线保持与 reference 原始文件一致，本轮结构拆分到三个独立模块脚本：

```text
backend/database/postgresql/member/member.sql
backend/database/postgresql/mp/mp.sql
backend/database/postgresql/pay/pay.sql
```

每个模块的结构和数据分开维护，可选历史/演示数据位于：

```text
backend/database/postgresql/member/data.sql
backend/database/postgresql/mp/data.sql
backend/database/postgresql/pay/data.sql
```

`member-2026-07-26.sql`、`mp-2026-06-26.sql`、`pay-2026-07-26.sql` 是结构、索引和数据的权威来源。同步工具从三份导出生成 PostgreSQL 脚本，并由双库验证工具分别装载 MySQL 8 和 PostgreSQL，比较 catalog、字段、默认值、注释、索引、触发器、序列及逐表逐行逐字段数据。本轮覆盖 member 11 表、mp 8 表、pay 14 表，共 33 表、570 列、1925 行数据。

验证结果：

- 表：82
- 字段：1282
- 主键：81
- 索引：154
- 唯一约束：0
- 唯一索引：82（81 个主键索引 + MySQL 原始 `member_user_idx_mobile`）
- 序列：81
- MySQL 权威结构：33 表、570 字段
- reference DO 最小覆盖：33 表、568 字段；额外两列来自 MySQL 权威导出
- 模块数据：1925 行，双库逐字段一致
- 管理员、租户、超级管理员、角色菜单等关键 seed：通过
- 三套数据库核心创建、更新、删除流程：通过

核心基线 SHA-256 为 `ed13e7641934ce4b1b436a6a822e89fbbe3a8abae1d6f8ec65ceb0ae2cb72c90`，当前文件与 reference 逐字节一致。三个模块中仅保留 MySQL 源文件已有的业务索引，不创建 `mp_account.app_id`、`pay_app.app_key` 或 `pay_wallet_transaction (biz_id, biz_type)` 等额外唯一索引。

MySQL 的 `utf8mb4_unicode_ci`、`utf8mb4_general_ci` 和 `utf8mb4_bin` 元数据保留在生成 SQL 注释中；PostgreSQL 运行时使用原生排序规则。本轮不引入依赖 ICU 环境的自定义 collation，因为它无法严格复现 MySQL 8 的全部排序语义。

禁止直接对已有数据库执行完整 `ruoyi-vue-pro.sql` 或三个模块结构脚本，因为它们会删除并重建各自管理的表。已有环境必须按实际版本单独评审并编写增量迁移。

## 6. 前端契约修复

以下 API 类型已与当前后端 OpenAPI 对齐：

- member level：`level`、`backgroundUrl`
- mp auto-reply：`responseMessageType` 及各消息类型字段
- mp message send：`userId`、`title`、`description`、`thumbMediaId`、`articles`
- pay app：`orderNotifyUrl`
- pay order submit：使用明确的 `SubmitOrder` 类型替代 `any`
- system register：补充 `nickname`
- system login：`username/password` 改为必填
- 公共租户发现：使用不参与 token refresh 的 `publicRequestClient`

当前仍有 1667 个前端调用指向未启用模块，均被门禁归类为 disabled，不属于 member、mp、pay 的迁移缺口。member、mp、pay 的 `migrationMissing` 为 0。

## 7. 已知限制

### 7.1 旧运行时 OpenAPI

本次没有提供 `MIGRATION_OLD_OPENAPI_URL`，因此运行时新旧 OpenAPI 结构比较未执行。静态 Controller、安全和请求契约比较已通过，旧路由缺失为 0。

### 7.2 文件存储

当前 live 数据库没有 master 文件配置，默认文件冒烟会在临时存储切换前失败。使用 `MIGRATION_SKIP_FILE_SMOKE=true` 后，其余运行时冒烟全部通过。部署环境应先配置可用的 master 文件存储，再执行完整文件上传、下载和删除验证。

### 7.3 RabbitMQ

本机 `127.0.0.1:5672` 未监听，AMQP 握手检查记为 warning。需要 RabbitMQ 的环境应设置 `MIGRATION_REQUIRE_RABBITMQ=true` 并重新运行完整门禁。

### 7.4 iOS

Linux 已完成 `iosArm64`、`iosSimulatorArm64`、`iosX64` 源码编译。framework 链接、模拟器运行和 XCTest 仍需 macOS/Xcode 环境。

## 8. 验收判定

| 判定项 | 结论 |
| --- | --- |
| member 后端迁移 | 通过 |
| mp 后端迁移 | 通过 |
| pay 后端迁移 | 通过 |
| 前后端请求契约 | 通过 |
| PostgreSQL 结构与租户字段 | 通过 |
| 后端测试和应用上下文 | 通过 |
| JVM/Android/iOS 源目标构建 | 通过 |
| 旧运行时 OpenAPI 对比 | 待提供旧实例 |
| 文件存储完整冒烟 | 待配置 master 文件存储 |
| RabbitMQ 强制验证 | 待启动本地或目标 RabbitMQ |

最终判定：**member、mp、pay 的代码迁移、MySQL 到 PostgreSQL 基线转换和仓库内门禁已完成；已有数据库仍需按实际版本编写增量迁移，部署环境相关的旧实例、文件存储和 RabbitMQ 强制验证需在对应服务可用后补跑。**

## 9. 复验命令

静态契约和前端：

```bash
MIGRATION_OPENAPI_URL=http://127.0.0.1:48081/v3/api-docs \
MIGRATION_REQUIRE_RUNTIME_OPENAPI=false \
./scripts/api-contract-diff.sh

MIGRATION_OPENAPI_URL=http://127.0.0.1:48081/v3/api-docs \
./scripts/frontend-api-check.sh
```

数据库、测试和目标构建：

```bash
node tools/module-sql-sync.mjs --check
node tools/module-database-verify.mjs
./scripts/database-schema-check.sh
./scripts/backend-unit-test.sh
./scripts/kmp-target-build.sh
```

当前本地环境可执行的运行时冒烟：

```bash
MIGRATION_BASE_URL=http://127.0.0.1:48081 \
MIGRATION_SKIP_FILE_SMOKE=true \
./scripts/backend-smoke-test.sh
```

服务齐全后的完整门禁：

```bash
MIGRATION_BASE_URL=http://127.0.0.1:48081 \
MIGRATION_OPENAPI_URL=http://127.0.0.1:48081/v3/api-docs \
MIGRATION_OLD_OPENAPI_URL=http://127.0.0.1:48083/v3/api-docs \
MIGRATION_REQUIRE_RABBITMQ=true \
./scripts/full-migration-gate.sh
```

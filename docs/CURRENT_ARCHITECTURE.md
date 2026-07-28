# 当前系统架构

> 依据仓库当前代码、模块描述和 `backend/deploy/compose.yaml` 整理，日期：2026-07-25。

## 结论

当前系统是一个**前后端分离的模块化单体系统**：多个后端业务模块在构建时组装到同一个 Spring Boot JVM 应用中，并不是已经拆分完成的微服务集群。

默认部署由一个后端容器、PostgreSQL、Redis 和 RabbitMQ 组成；管理端前端是 Vue 3/Vben Admin，另有 Android、iOS、JVM Desktop 共用的 Compose Multiplatform 客户端骨架。

## 1. 整体拓扑

```mermaid
flowchart TB
    subgraph Clients[客户端]
        Admin["Vue 3 + Vben Admin\n当前主要管理端：web-antdv-next"]
        KMP["Compose Multiplatform\nAndroid / iOS / JVM Desktop"]
    end

    BrowserStatic["Nginx\n静态资源（可选）"]
    Server["Spring Boot\nyudao-server :48080\n模块化单体"]

    subgraph Business[后端业务模块]
        System["system\n认证、用户、权限、租户"]
        Infra["infra\n文件、配置、日志、任务、代码生成、WebSocket"]
        Member["member\n会员、用户资料、积分、等级"]
        MP["mp\n微信公众号、素材、消息"]
        Pay["pay\n支付、退款、转账、钱包"]
    end

    subgraph Framework[公共框架层]
        Cross["common + framework\nWeb、安全、租户、缓存、锁、限流、幂等、审计、加密、追踪"]
    end

    PG[(PostgreSQL 17\n默认业务数据库)]
    Redis[(Redis 7\n缓存、锁、限流、Redis MQ)]
    Quartz[(Quartz JDBC\n定时任务与重试)]
    Rabbit[(RabbitMQ 4\n可选 WebSocket 跨节点广播)]
    External["外部服务\n支付宝 / 微信支付 / 微信公众号\n邮件、短信、对象存储等"]

    Admin -->|HTTP /admin-api| Server
    Admin -->|WebSocket /infra/ws| Server
    KMP -->|HTTP /app-api\ncontracts 协议| Server
    BrowserStatic -.提供前端静态文件.-> Admin
    Server --> Business
    Business --> Cross
    Cross --> PG
    Cross --> Redis
    Cross --> Quartz
    Cross -.sender-type=rabbitmq 时.-> Rabbit
    Pay --> External
    MP --> External
    Infra --> External
```

`Nginx` 只负责前端静态文件时，浏览器会直接请求后端 `48080`；开发环境则由 Vite 将 `/admin-api` 代理到后端。

## 2. 编译期模块关系

```mermaid
flowchart LR
    Android[android-app] --> Shared[apps/shared]
    IOS[ios-app] --> Shared
    JVM[jvm-app] --> Shared
    Shared --> Contracts[contracts]

    Server[backend/server\nSpring Boot 启动入口] --> InfraF[features/infra]
    Server --> SystemF[features/system]
    Server --> MemberF[features/member]
    Server --> MpF[features/mp]
    Server --> PayF[features/pay]
    Server --> FrameworkF[framework]
    Server --> Common[common]
    PayF --> SystemF
    MemberF --> SystemF
    MpF --> SystemF
    SystemF --> InfraF
    InfraF --> FrameworkF
    SystemF --> FrameworkF
    MemberF --> FrameworkF
    MpF --> FrameworkF
    PayF --> FrameworkF
    FrameworkF --> Common
    Common --> Contracts
```

后端依赖方向由 `../backend/server` 统一组装，最终生成一个可执行 JAR。各 `features` 仍保留 `controller / service / dal / api` 等边界，便于后续拆分，但当前运行时仍是同一个进程、同一个应用上下文。

## 3. 后端分层

| 层次 | 当前模块 | 主要职责 |
| --- | --- | --- |
| 启动与组合 | `../backend/server` | Spring Boot 启动、环境配置、端口、Actuator、组件组装 |
| 业务特性 | `backend/features/*` | system、infra、member、mp、pay 的 Controller、Service、DTO、DAO |
| 框架能力 | `backend/framework` | Spring MVC/Security、租户、数据权限、缓存、Redis、Quartz、WebSocket、MQ、锁、限流、幂等、日志、加密、追踪 |
| 公共代码 | `backend/common` | 通用结果、分页、校验、枚举、工具和公共业务 API |
| 跨平台协议 | `contracts` | Kotlin Serialization API 请求/响应模型，供 JVM、Android、iOS 共用 |
| 数据访问 | 各 Feature 的 `dal` + framework 数据源 | Exposed/JDBC、HikariCP；目录中部分包名仍保留迁移前的 `dal:mysql` 命名 |

后端对外接口主要分为：

- `/admin-api/**`：管理后台接口，使用后台权限、角色、菜单和租户校验。
- `/app-api/**`：用户 App 接口，供 KMP 客户端等消费。
- `/infra/ws`：WebSocket 长连接。
- `/actuator/**`、`/swagger-ui`：运维和接口文档入口。

请求通常携带 Bearer Token、`tenant-id`、`visit-tenant-id`；配置开启时还会经过 API AES 加解密。

## 4. 管理端前端

`backend/ui` 是 pnpm + Turborepo 的 Vben Admin Monorepo，基于 Vue 3、Vite、Pinia、Vue Router 和 Axios。仓库同时保留多个 UI 实现：

```text
web-antdv-next   当前重点使用的 Ant Design Vue Next 版本
web-antd         Ant Design Vue 版本
web-naive        Naive UI 版本
web-tdesign      TDesign 版本
web-ele          Element Plus 版本
```

各应用共享 `packages` 中的 request、access、stores、layouts、styles、locales、utils 等包。请求层负责 Token 刷新、租户请求头、统一错误处理和 API 加解密；权限菜单采用后端模式动态加载。

## 5. 基础设施与部署

| 组件 | 当前用途 | 现状 |
| --- | --- | --- |
| PostgreSQL 17 | 业务数据、Quartz 表 | `compose.yaml` 默认启动；框架同时带有多种数据库驱动 |
| Redis 7 | 缓存、验证码、分布式锁、限流、幂等、部分消息能力 | 后端默认使用 Redis Cache |
| Quartz JDBC | 支付订单过期、状态同步、通知重试、日志清理等 | 支持集群配置；本地配置的 `auto-startup` 默认是 `false` |
| RabbitMQ 4 | WebSocket 跨节点消息发送的可选实现 | 部署文件默认启动，但 `yudao.websocket.sender-type` 默认 `local` |
| Nginx | 前端静态资源 | 前端 Docker 部署脚本使用 Nginx |
| Actuator / Spring Boot Admin / SkyWalking | 健康检查、运行监控、链路和指标 | 后端已接入相关依赖和配置入口 |

Kafka、RocketMQ 也有 WebSocket sender 的可选实现，但不在当前 Compose 基础部署中。

## 6. 支付核心链路

```mermaid
sequenceDiagram
    participant C as 管理端/App
    participant API as Spring Boot
    participant Pay as pay 模块
    participant DB as PostgreSQL
    participant Provider as 支付渠道
    participant Redis as Redis
    participant Q as Quartz/通知线程池
    participant M as 商户回调地址

    C->>API: 提交支付订单 /admin-api 或 /app-api
    API->>Pay: PayOrderService
    Pay->>DB: 创建订单、校验幂等
    Pay->>Provider: 同步统一下单
    Provider-->>Pay: 支付参数
    Pay-->>C: 返回支付参数

    Provider->>API: 支付渠道异步回调
    API->>Pay: 校验签名并更新订单状态
    Pay->>DB: 写入订单状态与通知任务
    Pay->>Redis: 分布式锁/重复执行保护
    Pay-->>Provider: 返回渠道确认
    Q->>DB: 扫描待通知任务
    Q->>M: 商户 HTTP 回调
    M-->>Q: 成功或失败
    Q->>DB: 记录通知结果并按策略重试
```

退款、转账和钱包扣款沿用相同的 Service、DAO、Redis 锁和 Quartz 重试体系；支付宝和微信支付属于外部依赖，不经过 RabbitMQ。

## 7. 当前架构边界与注意事项

1. **不是微服务架构**：没有发现服务注册中心、API 网关或独立部署的业务服务；当前是模块化单体。
2. **支付不依赖 RabbitMQ**：RabbitMQ 主要用于选择 `rabbitmq` WebSocket sender 时的跨节点广播；支付状态和通知任务主要落 PostgreSQL，并由本地线程池/Quartz 执行。
3. **KMP 客户端尚未完整落地**：Android、iOS、JVM 入口和 `contracts` 已存在，但 `apps/shared` 当前主要是平台展示和会话骨架；`Room/Koin/SyncEngine` 等更多内容属于目标架构文档中的演进方向。
4. **横向扩展前需要统一跨节点能力**：多实例部署时应启用合适的 WebSocket sender（Redis/RabbitMQ/Kafka/RocketMQ），确认 Quartz 集群、Redis 锁、数据库连接池和会话策略。
5. **生产配置不能直接沿用 local**：数据库连接池、Quartz 启动开关、默认凭据、API 加密密钥、RabbitMQ/Redis 密码以及外部支付密钥都应由生产配置覆盖。

## 一句话概括

```text
Vue/Vben 管理端 + Compose Multiplatform 客户端
        -> Spring Boot 模块化单体
        -> system / infra / member / mp / pay 业务模块
        -> common / framework 横切能力
        -> PostgreSQL + Redis + Quartz，RabbitMQ 作为可选 WebSocket 广播组件
```

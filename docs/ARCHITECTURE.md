# Architecture

## Module graph

```text
android-app --+
ios-app -----+--> apps/shared --> contracts
jvm-app -----+

backend/server
  --> backend/features/system
  --> backend/features/infra
        --> backend/framework
              --> backend/common --> contracts
```

## Boundaries

- `contracts` 只包含平台无关、可序列化的网络模型，不包含 Spring、Swagger、Excel、
  Exposed 或 `java.time` 类型。
- `apps/shared` 同时承载共享客户端逻辑和 Compose UI，但不依赖任何后端模块。
- `apps/shared/src/app` 是 Compose 入口，`core` 放共享状态与平台抽象，`feature`
  放业务界面；平台源码只实现平台能力，不复制 UI。
- 平台 App 只负责入口和平台能力实现。
- 后端 Feature 保留迁移前的 controller/service/dal 包结构，避免在语言与构建迁移期间
  同时进行大规模业务重构。
- `../backend/server` 负责启动和装配，不放业务实现。

服务端校验 VO 可以保留 Jakarta Validation 和 Swagger 注解；对外响应通过显式适配器
转换成 `contracts` 模型。认证与文件接口已经采用该模式。

契约按客户端用例增量提取，不与服务端 VO 一对一复制。仅用于服务端校验、Excel 导入导出、
文件上传或后台内部装配的模型继续留在 JVM Feature；客户端开始消费某个接口时，应同时补充
对应的纯 KMP 请求/响应模型、服务端适配器和序列化测试。

## Client architecture

客户端采用 Feature 级 MVVM/UDF、Room KMP 本地优先数据源和 Koin 依赖组装。
UI 只观察 Room 驱动的状态流，网络响应先合并到 Room；允许离线的写操作与 outbox
命令在同一事务中提交。详细的状态、同步、错误、平台边界和测试约束见
[`CLIENT_ARCHITECTURE.md`](CLIENT_ARCHITECTURE.md)。App API 白名单、Admin API 排除项
和现有 Controller 盘点见 [`APP_API_SCOPE.md`](APP_API_SCOPE.md)。

## Amper modules

项目包含 10 个正式模块：4 个客户端模块、1 个 KMP 契约模块和 5 个 JVM 后端模块。
模板文件使用 Amper 强制要求的 `.module-template.yaml` 后缀。

因此结构设计中的 `backend.yaml` 与 `kmp.yaml` 在实际仓库中分别命名为
`backend.module-template.yaml` 与 `kmp.module-template.yaml`；这是 Amper 的文件名约束，
不是额外模块。

# RuoYi KMP

RuoYi/Yudao 的 Kotlin Multiplatform 单仓库实现。项目使用 JetBrains Amper，包含
Compose Multiplatform 客户端、跨平台 API 契约和 Spring Boot JVM 后端。

## 模块

- `contracts`: JVM、Android、iOS 共用的序列化 API 契约。
- `apps/shared`: 客户端共享业务逻辑和 Compose UI。
- `apps/*-app`: Android、iOS 和 Desktop 平台入口。
- `backend/common`: 后端公共能力。
- `backend/framework`: Web、安全、数据访问和中间件框架。
- `backend/features`: System 与 Infra 业务模块。
- `backend/server`: Spring Boot 启动和运行配置。

## 常用命令

```bash
./kotlin build
./kotlin test
./kotlin run -m server
./kotlin run -m jvm-app
./kotlin package -m server -f executable-jar
```

`local` profile 下短信验证码固定为 `123456`，验证码仍会写库并遵守发送频率、过期时间和
一次性使用约束，但不会调用短信渠道。可通过 `YUDAO_SMS_CODE_LOCAL_FIXED_CODE` 修改；
非 `local` profile 不启用固定验证码。

本地数据库初始化和部署方式分别见 `backend/database/README.md` 与
`backend/deploy/README.md`。项目总边界、客户端架构与迁移记录分别见
`docs/ARCHITECTURE.md`、`docs/CLIENT_ARCHITECTURE.md`、`docs/APP_API_SCOPE.md` 和
`docs/PROGRESS.md`；系统级同步 Push 配置见 `docs/SYNC_PUSH_DEPLOYMENT.md`。

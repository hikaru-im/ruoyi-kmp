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

## 作为快速开发基座使用

RuoYi-KMP 是一个完整的 Kotlin Multiplatform 快速开发基座，提供：
- ✅ 离线优先架构（Outbox + Sync）
- ✅ 完整的示例模块（地址、资料、签到）
- ✅ 清晰的文档和使用指南
- ✅ 上游同步工具和策略

### 开发新项目

```bash
# 1. Fork 或 Clone 基座
git clone https://github.com/hikaru-im/ruoyi-kmp.git my-project
cd my-project

# 2. 添加基座为 upstream
git remote rename origin upstream-kmp
git remote add origin https://github.com/your-org/my-project.git

# 3. 开始开发业务模块
mkdir -p backend/features/my-feature
mkdir -p apps/shared/src/feature/my-feature

# 4. 定期检查基座更新
./scripts/check-base-updates.sh
```

### 上游同步

RuoYi-KMP 维护者可以同步 ruoyi-vue-pro 的更新：

```bash
# 1. 检查上游更新
./scripts/check-upstream.sh

# 2. 可选：更新本地参考仓库
./scripts/update-references.sh

# 3. 选择性同步
git checkout -b sync-upstream-YYYYMMDD
# 参考脚本输出的指令进行同步
```

详细说明见：
- [上游同步策略](docs/UPSTREAM_SYNC_STRATEGY.md) — 战略层规划
- [上游同步指南](docs/UPSTREAM_SYNC_GUIDE.md) — 实操手册
- [References 使用说明](docs/REFERENCES_GUIDE.md) — 本地参考仓库

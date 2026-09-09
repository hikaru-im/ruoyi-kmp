# 上游同步实用指南

## 快速开始

### RuoYi-KMP 维护者：同步 ruoyi-vue-pro 更新

```bash
# 1. 检查上游更新
./scripts/check-upstream.sh

# 2. 查看特定模块的变更
./scripts/check-upstream.sh member

# 3. 按照脚本提示进行同步
```

### Cube 项目开发者：同步 RuoYi-KMP 更新

```bash
# 1. 检查基座更新
./scripts/check-base-updates.sh

# 2. 按照脚本提示进行同步
```

---

## 三层架构关系

```
┌─────────────────────────────────────────┐
│  ruoyi-vue-pro (上游开源)                │
│  https://gitee.com/zhijiantianya/       │
│        ruoyi-vue-pro                     │
└─────────────────────────────────────────┘
              ↓ 选择性同步
┌─────────────────────────────────────────┐
│  RuoYi-KMP (快速开发基座)                │
│  backend/ + apps/ + contracts/           │
│  提供离线优先、Sync、KMP 能力            │
└─────────────────────────────────────────┘
              ↓ fork/clone + 定期同步
┌─────────────────────────────────────────┐
│  Cube 项目 (具体业务)                    │
│  基座能力 + Cube 业务逻辑                │
└─────────────────────────────────────────┘
```

---

## 场景一：RuoYi-KMP 同步上游 bug 修复

### 问题

ruoyi-vue-pro 修复了一个安全漏洞，需要同步到 RuoYi-KMP

### 步骤

```bash
# 1. 检查更新
./scripts/check-upstream.sh

# 输出示例：
# 📦 上游有新提交：
# abc123 修复 SQL 注入漏洞
# def456 优化查询性能

# 2. 创建同步分支
git checkout -b sync-security-fix-20260903

# 3. 只同步安全相关文件
git fetch upstream-ruoyipro
git checkout upstream-ruoyipro/master -- \
  backend/framework/security/ \
  backend/common/util/validation/

# 4. 测试修复
./gradlew test

# 5. 提交
git add .
git commit -m "Sync upstream: Security fix from ruoyi-vue-pro (commit abc123)"

# 6. 合并到主分支
git checkout main
git merge sync-security-fix-20260903
git push origin main
```

### 注意事项

- ✅ **只同步必要的文件** — 不要 merge all
- ✅ **保留 KMP 定制** — 特别是 `backend/framework/sync/`
- ✅ **运行测试** — 确保同步没有破坏现有功能

---

## 场景二：RuoYi-KMP 同步上游新功能

### 问题

ruoyi-vue-pro 新增了一个 CRM 客户管理模块，想要同步到 RuoYi-KMP

### 评估

**先问自己：**
1. 这个功能 RuoYi-KMP 需要吗？
2. 如果同步，需要适配 KMP 吗？
3. 需要添加客户端支持吗？

### 步骤（假设需要）

```bash
# 1. 检查新增内容
./scripts/check-upstream.sh
git diff main..upstream-ruoyipro/master -- backend/features/crm/

# 2. 创建功能分支
git checkout -b feature/crm-module

# 3. 同步后端代码
git checkout upstream-ruoyipro/master -- backend/features/crm/
git add backend/features/crm/

# 4. 添加 Sync 支持（如果需要离线优先）
# 创建 CrmSyncContract.kt
# 实现 CrmOutboxHandler.kt
# 添加到白名单

# 5. 添加客户端支持
# 创建 apps/shared/src/feature/crm/
# 实现 CrmRepository, ViewModel, UI

# 6. 提交
git commit -m "Feature: Add CRM module from ruoyi-vue-pro with KMP support"

# 7. 合并
git checkout main
git merge feature/crm-module
```

### 决策树

```
上游有新功能
    ↓
需要这个功能？
    ├─ 否 → 不同步
    └─ 是 ↓
         只需要后端？
         ├─ 是 → 直接同步 backend/features/
         └─ 否 → 同步后端 + 实现客户端 + 添加 Sync（如需要）
```

---

## 场景三：Cube 项目同步 RuoYi-KMP 框架更新

### 问题

RuoYi-KMP 更新了 Sync 框架性能，Cube 项目想要同步

### 步骤

```bash
# 在 Cube 项目目录下

# 1. 检查基座更新
./scripts/check-base-updates.sh

# 输出示例：
# 📦 基座有新提交：
# abc123 优化 Sync 性能
# def456 添加 Sync 白名单机制
#
# ✓ 框架层有更新：
# backend/framework/sync/SyncCoordinator.kt
# backend/features/sync/SyncCommandWhitelist.kt
#
# ✓ 基座更新不影响 Cube 业务代码

# 2. 创建同步分支
git checkout -b sync-base-20260903

# 3. Merge 基座更新
git merge upstream-kmp/main

# 如果有冲突（通常不会，因为业务代码独立）
# 解决冲突，保留 Cube 的业务逻辑

# 4. 测试
./gradlew build
./gradlew test

# 5. 验证 Cube 业务功能
# 启动 App，测试 Cube 相关功能

# 6. 提交
git add .
git commit -m "Sync base: Update Sync framework from RuoYi-KMP"

# 7. 合并到主分支
git checkout main
git merge sync-base-20260903
git push origin main
```

---

## 场景四：Cube 项目同步基座新功能

### 问题

RuoYi-KMP 新增了支付钱包功能，Cube 项目想要使用

### 步骤

```bash
# 1. 检查更新
./scripts/check-base-updates.sh

# 2. 创建功能分支
git checkout -b feature/add-wallet

# 3. 选择性同步支付模块
git fetch upstream-kmp
git checkout upstream-kmp/main -- \
  backend/features/pay/ \
  apps/shared/src/feature/pay/

# 4. 集成到 Cube
# - 在 Cube 业务中使用支付功能
# - 更新 DI 配置
# - 添加 UI 入口

# 5. 测试
./gradlew test

# 6. 提交
git add .
git commit -m "Feature: Add wallet from RuoYi-KMP base"

# 7. 合并
git checkout main
git merge feature/add-wallet
```

---

## 场景五：冲突处理

### 问题

同步时出现冲突，如何处理？

### 类型 1：框架代码冲突（罕见）

```bash
# 示例：你修改了 SyncCoordinator.kt，基座也更新了

# 查看冲突
git status
# backend/framework/sync/SyncCoordinator.kt (both modified)

# 方案 A：保留基座版本（推荐）
git checkout --theirs backend/framework/sync/SyncCoordinator.kt
# 然后在业务代码里适配新接口

# 方案 B：保留你的版本（不推荐）
git checkout --ours backend/framework/sync/SyncCoordinator.kt
# 失去基座的优化和修复

# 方案 C：手动合并（最好）
# 打开文件，手动选择保留哪些部分
vim backend/framework/sync/SyncCoordinator.kt
git add backend/framework/sync/SyncCoordinator.kt
```

### 类型 2：业务代码冲突（常见）

```bash
# 示例：Cube 修改了 Member 模块，基座也更新了

# 查看冲突
git status
# backend/features/member/MemberService.kt (both modified)

# 方案：保留 Cube 的业务逻辑
git checkout --ours backend/features/member/
git add backend/features/member/

# 如果需要基座的修复，手动应用
git show upstream-kmp/main:backend/features/member/MemberService.kt > /tmp/base-version.kt
# 对比差异，手动合并需要的部分
```

### 类型 3：配置文件冲突

```bash
# 示例：application.yml 冲突

# 保留两边的配置，手动合并
vim backend/server/src/main/resources/application.yml

# Cube 的配置
cube.feature.enabled=true

# 基座的配置
sync.performance.optimized=true

# 合并后
cube.feature.enabled=true
sync.performance.optimized=true

git add backend/server/src/main/resources/application.yml
```

---

## 最佳实践

### 1. 定期同步

**RuoYi-KMP 维护者：**
- ⏰ **每月检查一次** ruoyi-vue-pro 更新
- 🔍 **优先同步** 安全补丁和 bug 修复
- 📝 **记录同步日志** 在 README 或 CHANGELOG

**Cube 项目开发者：**
- ⏰ **每周检查一次** RuoYi-KMP 更新
- 🔍 **优先同步** 框架层和核心模块更新
- 📝 **记录基座版本** 在项目文档

### 2. 保护业务代码

**在 Cube 项目创建 `.gitattributes`：**

```gitattributes
# 冲突时优先保留本地版本（Cube 业务代码）
backend/features/cube/** merge=ours
backend/features/cube-*/** merge=ours
apps/shared/src/feature/cube/** merge=ours
```

**配置 merge 策略：**

```bash
git config merge.ours.driver true
```

现在同步时，Cube 业务代码会自动保留本地版本。

### 3. 分支策略

```
main (生产)
  ↑
  └── sync-base-YYYYMMDD (同步分支)
        ↑
        └── upstream-kmp/main (基座)
```

**永远不要直接在 main 上 merge：**

```bash
# ❌ 错误
git checkout main
git merge upstream-kmp/main

# ✅ 正确
git checkout -b sync-base-20260903
git merge upstream-kmp/main
# 测试无误后
git checkout main
git merge sync-base-20260903
```

### 4. 版本标记

**在 `README.md` 里记录：**

```markdown
## 版本信息

- **Cube 项目版本**: v2.1.0
- **基于 RuoYi-KMP**: v1.0.0-kmp
- **上次同步基座**: 2026-09-03

### 同步历史

- 2026-09-03: 同步 Sync 框架性能优化 (commit abc123)
- 2026-08-15: 同步支付钱包功能 (commit def456)
```

### 5. 测试策略

**同步后必须测试：**

```bash
# 1. 编译测试
./gradlew build

# 2. 单元测试
./gradlew test

# 3. 功能测试
# - 启动后端: ./gradlew bootRun
# - 启动客户端: ./kotlin run -m android-app
# - 测试关键业务流程

# 4. Sync 测试
# - 离线操作 → 在线同步
# - 验证数据一致性
```

---

## 故障排查

### 问题 1：同步后编译失败

```bash
# 原因：基座更新了接口，业务代码未适配

# 解决：
# 1. 查看基座的变更日志
git log upstream-kmp/main --oneline -10

# 2. 查看具体的接口变更
git diff HEAD~1 backend/framework/

# 3. 更新业务代码以适配新接口
```

### 问题 2：同步后功能异常

```bash
# 原因：基座修改了行为，业务逻辑依赖旧行为

# 解决：
# 1. 回滚到同步前的版本
git revert <sync-commit>

# 2. 逐个 cherry-pick 基座的提交
git cherry-pick <safe-commit-1>
git cherry-pick <safe-commit-2>

# 3. 跳过有问题的提交，手动分析后再处理
```

### 问题 3：无法解决的冲突

```bash
# 原因：你的修改和基座的修改完全不兼容

# 解决方案 A：放弃同步，保留当前版本
git merge --abort

# 解决方案 B：重新实现业务逻辑以适配基座
# 1. 先接受基座的所有更改
git checkout --theirs .
git add .

# 2. 重新实现 Cube 业务逻辑
# ... 编写代码

git commit -m "Sync base and re-implement Cube business logic"
```

---

## 工具脚本说明

### `check-upstream.sh`

**用途：** RuoYi-KMP 维护者检查 ruoyi-vue-pro 更新

**参数：**
- 无参数：显示所有更新
- `[module]`：显示特定模块的更新

**示例：**
```bash
./scripts/check-upstream.sh           # 查看所有更新
./scripts/check-upstream.sh member    # 只看 Member 模块
./scripts/check-upstream.sh security  # 只看 Security 模块
```

### `check-base-updates.sh`

**用途：** Cube 项目开发者检查 RuoYi-KMP 基座更新

**输出：**
- 基座新提交列表
- 影响分析（框架、示例、客户端、文档）
- 冲突预测（是否影响 Cube 业务代码）
- 同步操作指令

---

## 总结

### 关键原则

1. ✅ **选择性同步** — 不是所有上游更新都要同步
2. ✅ **保护业务代码** — Cube 的业务逻辑永远优先
3. ✅ **测试再合并** — 在测试分支验证无误后再合并到 main
4. ✅ **记录版本** — 清楚地知道当前基于哪个版本
5. ✅ **定期检查** — 不要积累太多更新，小步快跑

### 推荐流程

```
检查更新 → 创建分支 → 选择性同步 → 测试验证 → 合并主分支 → 记录版本
```

### 需要帮助？

- 📖 查看 [UPSTREAM_SYNC_STRATEGY.md](./UPSTREAM_SYNC_STRATEGY.md) 了解详细策略
- 🔧 运行 `./scripts/check-upstream.sh` 或 `./scripts/check-base-updates.sh`
- 💬 在项目 Issues 里提问

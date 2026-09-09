# RuoYi-KMP 上游同步完整方案总结

## 已完成的工作

### ✅ 1. 文档体系

| 文档 | 用途 | 目标读者 |
|------|------|---------|
| [UPSTREAM_SYNC_STRATEGY.md](./UPSTREAM_SYNC_STRATEGY.md) | 战略规划，方案对比 | RuoYi-KMP 维护者 |
| [UPSTREAM_SYNC_GUIDE.md](./UPSTREAM_SYNC_GUIDE.md) | 实操手册，场景示例 | RuoYi-KMP 维护者 + Cube 开发者 |
| [REFERENCES_GUIDE.md](./REFERENCES_GUIDE.md) | 本地参考仓库使用 | 所有开发者 |
| [README.md](../README.md) | 快速开始和概览 | 所有开发者 |

### ✅ 2. 自动化工具

| 脚本 | 功能 | 使用者 |
|------|------|--------|
| `scripts/check-upstream.sh` | 检查 ruoyi-vue-pro 更新 | RuoYi-KMP 维护者 |
| `scripts/check-base-updates.sh` | 检查 RuoYi-KMP 基座更新 | Cube 项目开发者 |
| `scripts/update-references.sh` | 更新本地参考仓库 | 所有开发者 |

### ✅ 3. Git 配置

- `.gitignore` 已添加 `references/`
- 本地参考仓库不会被提交到主仓库

---

## 三层架构的更新流

```
┌─────────────────────────────────────────────────────────┐
│  Level 1: ruoyi-vue-pro (上游开源)                       │
│  https://github.com/YunaiV/ruoyi-vue-pro                 │
│  https://gitee.com/zhijiantianya/ruoyi-vue-pro           │
└─────────────────────────────────────────────────────────┘
              ↓
    [选择性手动同步]
    tools: check-upstream.sh
           update-references.sh
              ↓
┌─────────────────────────────────────────────────────────┐
│  Level 2: RuoYi-KMP (快速开发基座)                       │
│  https://github.com/hikaru-im/ruoyi-kmp                  │
│                                                           │
│  backend/ (参考上游 + KMP 定制)                          │
│  apps/ (KMP 客户端，完全新增)                            │
│  contracts/ (前后端协议)                                 │
│  离线优先 + Sync 框架 + 白名单机制                       │
└─────────────────────────────────────────────────────────┘
              ↓
    [fork/clone + 定期 merge]
    tools: check-base-updates.sh
    protection: .gitattributes
              ↓
┌─────────────────────────────────────────────────────────┐
│  Level 3: Cube 项目 (具体业务)                           │
│  https://github.com/your-org/cube-project                │
│                                                           │
│  继承基座能力                                             │
│  backend/features/cube*/ (Cube 业务)                     │
│  apps/shared/src/feature/cube/ (Cube 客户端)             │
└─────────────────────────────────────────────────────────┘
```

---

## 核心策略

### 推荐方式：Git Remote + 选择性同步

**为什么不用 Submodule 或 Subtree？**

1. **Submodule**
   - ❌ 管理复杂，开发者体验差
   - ❌ 无法修改 submodule 内容
   - ❌ 不适合深度定制的项目

2. **Subtree**
   - ❌ Merge 冲突频繁
   - ❌ 难以区分哪些是上游，哪些是本地修改
   - ❌ 无法推送修改回上游

3. **Git Remote（推荐）** ✅
   - ✅ 灵活：可以 cherry-pick 特定提交
   - ✅ 可控：选择性同步，保留本地定制
   - ✅ 清晰：历史记录独立，易于追踪

---

## 使用流程

### RuoYi-KMP 维护者工作流

```bash
# 1. 检查上游更新（每月一次）
./scripts/check-upstream.sh

# 输出示例：
# 📦 上游有新提交：
# abc123 修复 SQL 注入漏洞
# def456 优化查询性能

# 2. 可选：更新本地参考仓库
./scripts/update-references.sh

# 3. 决定是否同步
# - 安全补丁：✅ 立即同步
# - Bug 修复：✅ 定期同步
# - 新功能：⚠️ 评估后决定
# - 前端代码：❌ 不同步（我们用 KMP）

# 4. 创建同步分支
git checkout -b sync-upstream-20260903

# 5. 选择性同步
git fetch upstream-ruoyipro
git checkout upstream-ruoyipro/master -- backend/framework/security/
git commit -m "Sync upstream: Security fix"

# 6. 测试并合并
./gradlew test
git checkout main
git merge sync-upstream-20260903
```

### Cube 项目开发者工作流

```bash
# 1. 检查基座更新（每周一次）
./scripts/check-base-updates.sh

# 输出示例：
# 📦 基座有新提交：
# abc123 优化 Sync 性能
# def456 添加白名单机制
#
# ✓ 框架层有更新
# ✓ 基座更新不影响 Cube 业务代码

# 2. 创建同步分支
git checkout -b sync-base-20260903

# 3. Merge 基座更新
git merge upstream-kmp/main

# 如果有冲突，Cube 业务代码会被自动保留（.gitattributes）

# 4. 测试并合并
./gradlew test
# 测试 Cube 业务功能
git checkout main
git merge sync-base-20260903
```

---

## 同步清单

### RuoYi-KMP 同步上游

| 模块 | 同步策略 | 原因 |
|------|---------|------|
| `backend/common/` | ✅ 定期同步 | 基础工具类，bug 修复 |
| `backend/framework/web/` | ✅ 定期同步 | Spring Boot 配置 |
| `backend/framework/security/` | ✅ 定期同步 | 安全更新（优先） |
| `backend/framework/sync/` | ❌ 不同步 | RuoYi-KMP 独有 |
| `backend/features/member/` | ⚠️ 选择性 | API 新增同步，Sync Handler 保留 |
| `backend/features/system/` | ✅ 定期同步 | 基础模块 |
| `backend/ui/` | ❌ 不同步 | RuoYi-KMP 用 KMP 客户端 |

### Cube 项目同步基座

| 模块 | 同步策略 | 原因 |
|------|---------|------|
| `backend/framework/` | ✅ 定期同步 | 框架优化和修复 |
| `backend/common/` | ✅ 定期同步 | 工具类更新 |
| `apps/shared/src/core/` | ✅ 定期同步 | 客户端核心更新 |
| `backend/features/member/` | ⚠️ 可选同步 | 示例模块 |
| `backend/features/cube*/` | ❌ 不同步 | Cube 业务代码 |
| `apps/shared/src/feature/cube/` | ❌ 不同步 | Cube 客户端代码 |

---

## 保护机制

### 1. References 目录隔离

```gitignore
# .gitignore
references/
```

- `references/` 是本地参考仓库，不提交到主仓库
- 每个开发者可以有不同版本的参考
- 用于学习和对比，不用于直接复制

### 2. Cube 项目业务代码保护

```gitattributes
# Cube 项目的 .gitattributes
backend/features/cube/** merge=ours
backend/features/cube-*/** merge=ours
apps/shared/src/feature/cube/** merge=ours
```

```bash
git config merge.ours.driver true
```

- 冲突时自动保留 Cube 的业务代码
- 不会被基座更新覆盖

### 3. 白名单机制

```kotlin
// backend/features/sync/SyncCommandWhitelist.kt
private val allowedOperations: Set<Pair<String, String>> = setOf(
    MemberAddressSyncContract.RESOURCE to MemberAddressSyncContract.CREATE,
    MemberAddressSyncContract.RESOURCE to MemberAddressSyncContract.UPDATE,
    MemberAddressSyncContract.RESOURCE to MemberAddressSyncContract.DELETE,
    MemberProfileSyncContract.RESOURCE to MemberProfileSyncContract.UPDATE,
)
```

- 代码层面限制哪些操作可以离线同步
- 防止误用离线优先架构

---

## 版本管理

### RuoYi-KMP 版本标记

```markdown
## 版本信息

- **当前版本**: v1.0.0-kmp
- **基于上游**: ruoyi-vue-pro v2.5.0
- **上次同步**: 2026-09-03

### 同步日志

- 2026-09-03: 同步安全补丁 (commit abc123)
- 2026-08-15: 同步 Member 模块新增 API (commit def456)
```

### Cube 项目版本标记

```markdown
## 版本信息

- **Cube 版本**: v2.1.0
- **基于 RuoYi-KMP**: v1.0.0-kmp
- **上次同步基座**: 2026-09-03

### 同步历史

- 2026-09-03: 同步 Sync 框架优化 (commit abc123)
- 2026-08-15: 同步支付钱包功能 (commit def456)
```

---

## 最佳实践

### ✅ 推荐做法

1. **定期检查，小步快跑**
   - RuoYi-KMP：每月检查 ruoyi-vue-pro 更新
   - Cube 项目：每周检查 RuoYi-KMP 更新

2. **选择性同步，不是全盘接受**
   - 安全补丁：优先同步
   - Bug 修复：定期同步
   - 新功能：评估后决定

3. **测试分支验证，主分支保持稳定**
   ```bash
   # ✅ 正确
   git checkout -b sync-YYYYMMDD
   git merge upstream/main
   # 测试验证
   git checkout main
   git merge sync-YYYYMMDD

   # ❌ 错误
   git checkout main
   git merge upstream/main  # 直接在 main 上合并
   ```

4. **记录版本和同步日志**
   - 清楚地知道基于哪个版本
   - 方便排查问题和回滚

### ❌ 避免的做法

1. **不要积累太多更新**
   - 积累太多会增加冲突概率
   - 小步快跑更容易处理

2. **不要盲目同步所有东西**
   - 评估每个更新是否需要
   - 保留项目的特色和定制

3. **不要在 main 分支直接操作**
   - 使用测试分支
   - 验证无误后再合并

---

## 故障排查

### 问题 1：同步后编译失败

**原因：** 基座更新了接口，业务代码未适配

**解决：**
```bash
# 查看基座变更
git diff HEAD~1 backend/framework/

# 更新业务代码适配新接口
```

### 问题 2：同步后功能异常

**原因：** 基座修改了行为，业务逻辑依赖旧行为

**解决：**
```bash
# 回滚到同步前
git revert <sync-commit>

# 逐个 cherry-pick 安全的提交
git cherry-pick <safe-commit>
```

### 问题 3：无法解决的冲突

**原因：** 修改和基座完全不兼容

**解决方案 A：** 放弃同步
```bash
git merge --abort
```

**解决方案 B：** 重新实现业务逻辑
```bash
# 接受基座所有更改
git checkout --theirs .
git add .

# 重新实现业务逻辑
# ... 编写代码

git commit -m "Sync base and re-implement business logic"
```

---

## 工具使用说明

### `check-upstream.sh`

检查 ruoyi-vue-pro 的更新

```bash
# 查看所有更新
./scripts/check-upstream.sh

# 查看特定模块
./scripts/check-upstream.sh member
./scripts/check-upstream.sh security
```

### `check-base-updates.sh`

检查 RuoYi-KMP 基座的更新

```bash
./scripts/check-base-updates.sh
```

输出：
- 基座新提交列表
- 影响分析（框架、示例、客户端、文档）
- 冲突预测
- 同步操作指令

### `update-references.sh`

更新本地参考仓库

```bash
./scripts/update-references.sh
```

功能：
- 自动检查并拉取 references 中的参考仓库
- 显示更新信息和版本统计
- 如果 references 不存在，可选择自动克隆

---

## 总结

### RuoYi-KMP 的完整能力

```
✅ 离线优先架构（Outbox + Sync）
✅ Sync 白名单机制（防止误用）
✅ 完整的示例模块（地址、资料、签到）
✅ 清晰的文档体系（架构、API、使用指南）
✅ 上游同步策略（工具 + 文档）
✅ 业务代码保护（.gitattributes）
✅ 版本管理规范
```

### 三层架构的清晰定位

1. **ruoyi-vue-pro** — 上游开源，Java Web 实现
2. **RuoYi-KMP** — 快速开发基座，KMP + 离线优先
3. **Cube 项目** — 具体业务，基座能力 + 业务逻辑

### 核心价值

- ✅ **清晰的更新路径** — 知道如何同步上游
- ✅ **保护本地定制** — 不会被上游覆盖
- ✅ **自动化工具** — 减少手动工作
- ✅ **完整的文档** — 新手也能快速上手

**简单、清晰、实用 — 这就是快速开发基座的正确姿势！**

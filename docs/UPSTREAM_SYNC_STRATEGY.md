# 上游同步策略

## 问题描述

RuoYi-KMP 作为快速开发基座，存在三层更新关系：

```
ruoyi-vue-pro (上游)
    ↓ 同步后端代码
RuoYi-KMP (开发基座)
    ↓ 开发者 fork/clone
Cube 项目 (具体业务项目)
```

**核心问题：**
1. RuoYi-KMP 如何同步 ruoyi-vue-pro 的更新？
2. Cube 项目如何同步 RuoYi-KMP 的更新？
3. 如何避免同步时覆盖自己的修改？

---

## 当前状态分析

### RuoYi-KMP 的组成

```
ruoyi-kmp/
├── backend/          # 来自 ruoyi-vue-pro（Java/Spring Boot）
│   ├── common/
│   ├── framework/
│   ├── features/     # 业务模块
│   └── server/
├── apps/             # KMP 客户端（新增）
│   ├── shared/
│   ├── android-app/
│   ├── ios-app/
│   └── desktop-app/
├── contracts/        # 前后端协议（新增）
└── docs/            # 架构文档（新增）
```

**来源分类：**
- ✅ `backend/` — 主要来自 ruoyi-vue-pro，但有 KMP 定制修改
- ✅ `apps/` — 完全新增，ruoyi-vue-pro 没有
- ✅ `contracts/` — 完全新增，共享协议
- ✅ `docs/` — 新增架构文档

### 当前 backend/ui 状态

```bash
$ ls backend/ui/.git
# backend/ui 有独立的 .git 目录
```

**问题：**
- `backend/ui` 是从 vben-admin fork 来的独立仓库
- 不是 git submodule，而是直接复制进来的
- 这导致无法轻松同步 vben-admin 的更新

---

## 方案对比

### 方案 1：Git Subtree（推荐）

**适合场景：** 你想把上游代码"合并"到自己的仓库，并保持同步能力

#### 设置方式

```bash
# 1. 添加 ruoyi-vue-pro 作为 remote
git remote add upstream-ruoyipro https://gitee.com/zhijiantianya/ruoyi-vue-pro.git
git fetch upstream-ruoyipro

# 2. 初次导入 backend（如果还没有）
git subtree add --prefix=backend upstream-ruoyipro master --squash

# 3. 后续同步更新
git fetch upstream-ruoyipro
git subtree pull --prefix=backend upstream-ruoyipro master --squash
```

#### 优点

- ✅ **单一仓库** — 开发者 clone 一次就有全部代码
- ✅ **历史清晰** — 每次同步是一个 merge commit
- ✅ **无额外依赖** — 不需要 submodule 的 `git submodule update`

#### 缺点

- ❌ **merge 冲突** — 如果你修改了 backend 代码，同步时会冲突
- ❌ **无法直接推送修改回上游** — subtree push 复杂

#### 冲突处理

```bash
# 同步时发生冲突
git subtree pull --prefix=backend upstream-ruoyipro master --squash

# 手动解决冲突
git status
# 编辑冲突文件，保留你的修改或上游修改

git add backend/
git commit -m "Merge upstream ruoyi-vue-pro updates"
```

---

### 方案 2：Git Submodule

**适合场景：** backend 基本不修改，只是引用上游代码

#### 设置方式

```bash
# 1. 删除现有 backend（先备份！）
mv backend backend.backup

# 2. 添加为 submodule
git submodule add https://gitee.com/zhijiantianya/ruoyi-vue-pro.git backend
git commit -m "Add ruoyi-vue-pro as submodule"

# 3. 后续同步更新
cd backend
git pull origin master
cd ..
git add backend
git commit -m "Update backend to latest ruoyi-vue-pro"
```

#### 优点

- ✅ **独立仓库** — backend 保持独立 git 历史
- ✅ **更新简单** — `git pull` 就行
- ✅ **版本固定** — 可以锁定特定 commit

#### 缺点

- ❌ **开发者体验差** — clone 后要 `git submodule update --init --recursive`
- ❌ **无法修改** — 一旦修改 submodule，同步会冲突
- ❌ **不适合 KMP 项目** — 我们需要在 backend 里加 Sync 模块

---

### 方案 3：Fork + 定期手动 Merge（当前状态）

**当前实际情况：** RuoYi-KMP 已经是一个独立仓库

#### 工作流程

```bash
# 1. 添加上游 remote
git remote add upstream-ruoyipro https://gitee.com/zhijiantianya/ruoyi-vue-pro.git
git fetch upstream-ruoyipro

# 2. 创建临时分支对比
git checkout -b sync-upstream
git merge upstream-ruoyipro/master --no-commit --no-ff

# 3. 手动选择要同步的部分
git status
# 只 add 需要的文件
git checkout --ours backend/features/sync/  # 保留我们的 Sync 模块
git checkout --theirs backend/features/member/  # 采用上游的 Member 模块
git add backend/features/member/

git commit -m "Sync upstream: Update Member module from ruoyi-vue-pro"
git checkout main
git merge sync-upstream
```

#### 优点

- ✅ **完全控制** — 可以选择性同步
- ✅ **保留修改** — 你的 KMP 定制不会被覆盖
- ✅ **适合深度定制** — RuoYi-KMP 已经有很多自己的东西

#### 缺点

- ❌ **手动工作量大** — 每次同步都要仔细选择
- ❌ **容易漏更新** — 可能错过上游的 bug 修复

---

## 推荐方案：分层 Git Remote

### 核心思路

**RuoYi-KMP 不是 ruoyi-vue-pro 的"分支"，而是"衍生框架"**

```
ruoyi-vue-pro (Java Web)
    ↓ 参考后端设计
RuoYi-KMP (Java Web + KMP Client)
    ↓ fork/clone
Cube 项目 (具体业务)
```

### 实施步骤

#### 1. RuoYi-KMP → ruoyi-vue-pro 同步

**策略：选择性手动同步，不是自动 merge**

```bash
# 添加上游 remote（只做一次）
git remote add upstream-ruoyipro https://gitee.com/zhijiantianya/ruoyi-vue-pro.git
git remote add upstream-vben https://github.com/vbenjs/vue-vben-admin.git

# 定期查看上游更新
git fetch upstream-ruoyipro
git log upstream-ruoyipro/master --oneline -20

# 选择性同步某个功能
git checkout -b sync-feature-xxx
git cherry-pick <commit-hash>  # 挑选特定 commit
# 或者手动复制代码

git checkout main
git merge sync-feature-xxx
```

**同步清单（定期检查）：**

| 模块 | 同步策略 | 原因 |
|------|---------|------|
| `backend/common/` | ✅ 定期同步 | 基础工具类，bug 修复 |
| `backend/framework/web/` | ✅ 定期同步 | Spring Boot 配置 |
| `backend/framework/security/` | ✅ 定期同步 | 安全更新 |
| `backend/framework/sync/` | ❌ 不同步 | RuoYi-KMP 独有 |
| `backend/features/member/` | ⚠️ 选择性同步 | API 新增同步，但 Sync Handler 保留 |
| `backend/features/system/` | ✅ 定期同步 | 基础模块 |
| `apps/` | ❌ 不同步 | RuoYi-KMP 独有 |
| `contracts/` | ❌ 不同步 | RuoYi-KMP 独有 |

#### 2. Cube 项目 → RuoYi-KMP 同步

**策略：Git Remote + Selective Merge**

```bash
# Cube 项目初始化
git clone https://github.com/hikaru-im/ruoyi-kmp.git cube-project
cd cube-project
git remote rename origin upstream-kmp
git remote add origin https://github.com/your-org/cube-project.git

# 开始开发
git checkout -b feature/cube-business
# ... 开发 Cube 业务代码

# 后续同步 RuoYi-KMP 更新
git fetch upstream-kmp
git merge upstream-kmp/main
# 解决冲突，保留 Cube 的业务代码
```

**Cube 项目结构：**

```
cube-project/
├── backend/
│   ├── common/          # ← 从 RuoYi-KMP 同步
│   ├── framework/       # ← 从 RuoYi-KMP 同步
│   ├── features/
│   │   ├── member/      # ← 从 RuoYi-KMP 同步
│   │   ├── cube/        # ← Cube 业务（新增）
│   │   └── cube-order/  # ← Cube 业务（新增）
│   └── server/
├── apps/
│   ├── shared/
│   │   ├── core/        # ← 从 RuoYi-KMP 同步
│   │   └── feature/
│   │       ├── member/  # ← 从 RuoYi-KMP 同步
│   │       └── cube/    # ← Cube 业务（新增）
│   └── android-app/
└── docs/
```

**同步策略：**

```bash
# 创建 .gitattributes 标记哪些文件优先保留谁
echo "backend/features/cube/** merge=ours" >> .gitattributes
echo "apps/shared/src/feature/cube/** merge=ours" >> .gitattributes

git config merge.ours.driver "cp %A %A"  # 冲突时保留本地版本

# 同步时
git merge upstream-kmp/main
# Cube 业务代码不会被覆盖
```

---

## 最佳实践

### 1. 明确分层

```
上游开源（ruoyi-vue-pro）
    ↓ 参考设计，选择性同步
框架基座（RuoYi-KMP）
    ↓ fork + 定期 pull
业务项目（Cube）
```

### 2. 文件组织原则

**RuoYi-KMP 应该：**
- ✅ 保留 `backend/features/` 的示例模块（member、system）
- ✅ 提供 `backend/framework/sync/` 作为核心能力
- ✅ `apps/shared/` 提供完整的客户端示例
- ✅ `docs/` 提供架构文档和使用指南

**Cube 项目应该：**
- ✅ 新增业务模块放在 `backend/features/cube*/`
- ✅ 客户端业务代码放在 `apps/shared/src/feature/cube/`
- ✅ 不修改 `backend/framework/`（除非必要）
- ✅ 不修改 `backend/common/`

### 3. 冲突最小化

#### RuoYi-KMP 维护者

```bash
# 同步上游前，确认影响范围
git fetch upstream-ruoyipro
git diff main..upstream-ruoyipro/master --stat

# 只同步必要的模块
git checkout -b sync-security-fix
git checkout upstream-ruoyipro/master -- backend/framework/security/
git commit -m "Sync: Security fix from ruoyi-vue-pro"
```

#### Cube 项目开发者

```bash
# 同步基座前，确认影响范围
git fetch upstream-kmp
git diff main..upstream-kmp/main --stat

# 如果只是框架更新，直接 merge
git merge upstream-kmp/main

# 如果有冲突，优先保留业务代码
git checkout --ours backend/features/cube/
git add backend/features/cube/
```

### 4. 版本标记

**RuoYi-KMP 版本号：**
```
v1.0.0-kmp
  - 基于 ruoyi-vue-pro v2.5.0
  - 新增 KMP 客户端
  - 新增 Sync 框架

v1.1.0-kmp
  - 同步 ruoyi-vue-pro v2.6.0 的安全更新
  - 优化 Sync 性能
```

**在 README 里标注：**
```markdown
## 版本信息

- **当前版本**: v1.0.0-kmp
- **基于上游**: ruoyi-vue-pro v2.5.0
- **上次同步**: 2026-09-03

### 同步日志

- 2026-09-03: 同步 ruoyi-vue-pro 安全补丁 (commit abc123)
- 2026-08-15: 同步 Member 模块新增 API
```

---

## 自动化工具（可选）

### 同步检测脚本

```bash
#!/bin/bash
# scripts/check-upstream-updates.sh

echo "检查 ruoyi-vue-pro 更新..."
git fetch upstream-ruoyipro

LAST_SYNC=$(git log --grep="Sync upstream" -1 --format="%H")
NEW_COMMITS=$(git log ${LAST_SYNC}..upstream-ruoyipro/master --oneline)

if [ -n "$NEW_COMMITS" ]; then
    echo "上游有新更新："
    echo "$NEW_COMMITS"
    echo ""
    echo "运行以下命令同步："
    echo "  git checkout -b sync-upstream-$(date +%Y%m%d)"
    echo "  # 手动选择要同步的文件"
else
    echo "上游无新更新"
fi
```

### Cube 项目同步检测

```bash
#!/bin/bash
# cube-project/scripts/check-base-updates.sh

echo "检查 RuoYi-KMP 更新..."
git fetch upstream-kmp

LAST_SYNC=$(git log --grep="Sync base" -1 --format="%H")
NEW_COMMITS=$(git log ${LAST_SYNC}..upstream-kmp/main --oneline)

if [ -n "$NEW_COMMITS" ]; then
    echo "基座有新更新："
    echo "$NEW_COMMITS"
    echo ""
    echo "影响的文件："
    git diff ${LAST_SYNC}..upstream-kmp/main --stat
else
    echo "基座无新更新"
fi
```

---

## 总结

### RuoYi-KMP 的定位

**不是 ruoyi-vue-pro 的 fork，而是衍生框架：**
- ✅ 参考 ruoyi-vue-pro 的后端设计
- ✅ 选择性同步必要的更新
- ✅ 新增 KMP 客户端和 Sync 能力
- ✅ 作为独立的快速开发基座

### 推荐的同步策略

1. **RuoYi-KMP ← ruoyi-vue-pro**
   - 添加 upstream remote
   - 定期手动选择性同步
   - 保留 KMP 独有模块

2. **Cube ← RuoYi-KMP**
   - Fork + remote upstream
   - 定期 merge 基座更新
   - 使用 `.gitattributes` 保护业务代码

3. **版本管理**
   - RuoYi-KMP 明确标注基于的上游版本
   - Cube 项目记录基座版本
   - 提供同步日志和更新说明

### 关键原则

1. ✅ **分层清晰** — 上游 → 基座 → 业务
2. ✅ **选择性同步** — 不是盲目 merge all
3. ✅ **保护定制** — 业务代码和 KMP 特有模块不被覆盖
4. ✅ **文档化** — 记录每次同步的内容和原因

# References 目录说明

## 用途

`references/` 目录用于存放上游项目的本地克隆，作为开发和同步参考。

```
ruoyi-kmp/
├── backend/              # 当前项目的后端代码
├── apps/                 # KMP 客户端
├── references/           # 上游参考（不提交到 git）
│   └── ruoyi-vue-pro/    # ruoyi-vue-pro 的本地克隆
└── docs/
```

**注意：** 如果需要学习其他技术实现（例如 Material3 Adaptive），可以临时克隆参考项目到 `references/` 目录。这些参考项目也不会被提交到 git。

## 为什么需要 References？

### 1. 本地对比和学习

```bash
# 对比当前代码和上游代码
diff -u references/ruoyi-vue-pro/backend/features/member/MemberService.java \
        backend/features/member/MemberService.kt

# 学习上游的实现
cd references/ruoyi-vue-pro
git log --oneline backend/features/crm/
```

### 2. 更新同步的基准

```bash
# 检查上游更新
cd references/ruoyi-vue-pro
git pull origin master

# 然后在主项目里选择性同步
cd ../..
./scripts/check-upstream.sh
```

### 3. 多分支对比

```bash
cd references/ruoyi-vue-pro

# 查看不同分支的实现
git checkout master-jdk17
git checkout master-jdk21

# 对比差异
git diff master-jdk17..master-jdk21
```

---

## 设置 References

### 初次设置

```bash
# 1. 创建 references 目录
mkdir -p references

# 2. 克隆 ruoyi-vue-pro
cd references
git clone https://github.com/YunaiV/ruoyi-vue-pro.git
cd ruoyi-vue-pro
git remote add gitee https://gitee.com/zhijiantianya/ruoyi-vue-pro.git

# 3. 添加到 .gitignore（如果还没有）
cd ../..
echo "references/" >> .gitignore
```

### 更新 References

```bash
# 定期更新参考仓库
cd references/ruoyi-vue-pro
git pull origin master
git pull gitee master  # 如果添加了 gitee remote

# 或者使用脚本
cd ../..
./scripts/update-references.sh
```

---

## Git 配置

### 主项目的 `.gitignore`

```gitignore
# References 目录（本地参考，不提交）
references/
```

**原因：**
- ✅ 避免嵌套 git 仓库问题
- ✅ 每个开发者可以有自己的参考版本
- ✅ 保持主仓库干净

### 如果要跟踪 References（不推荐）

如果确实需要团队共享同一个参考版本，使用 Git Submodule：

```bash
# 删除现有的 references/ruoyi-vue-pro
rm -rf references/ruoyi-vue-pro

# 添加为 submodule
git submodule add https://github.com/YunaiV/ruoyi-vue-pro.git references/ruoyi-vue-pro
git commit -m "Add ruoyi-vue-pro as submodule reference"

# 团队其他成员拉取
git clone --recurse-submodules https://github.com/your-org/ruoyi-kmp.git
```

**但我们推荐保持 `references/` 未跟踪，原因：**
- ⚠️ Submodule 管理复杂
- ⚠️ 开发者可能需要不同版本的参考
- ⚠️ 增加仓库体积

---

## 使用场景

### 场景 1：学习上游新功能

```bash
# 1. 更新参考仓库
cd references/ruoyi-vue-pro
git pull origin master

# 2. 查看新功能提交
git log --oneline --since="1 month ago" backend/features/crm/

# 3. 查看具体实现
git show abc123:backend/features/crm/CrmService.java

# 4. 在主项目中实现 KMP 版本
cd ../..
# 参考上游实现，写 Kotlin 版本 + 添加 Sync 支持
```

### 场景 2：对比实现差异

```bash
# 对比 Member 模块的实现差异
cd references/ruoyi-vue-pro
git show master:backend/features/member/MemberService.java > /tmp/upstream.java

cd ../..
cat backend/features/member/MemberService.kt > /tmp/kmp.kt

# 使用你喜欢的 diff 工具
diff -u /tmp/upstream.java /tmp/kmp.kt
# 或
code --diff /tmp/upstream.java /tmp/kmp.kt
```

### 场景 3：追踪上游 bug 修复

```bash
cd references/ruoyi-vue-pro

# 查找安全相关的提交
git log --grep="安全" --grep="security" -i --oneline

# 查看具体修复
git show abc123

# 应用到主项目
cd ../..
git checkout -b fix/security-patch
# 手动应用修复
git commit -m "Fix: Apply security patch from ruoyi-vue-pro (commit abc123)"
```

---

## 自动化脚本

### `scripts/update-references.sh`

创建一个脚本来自动更新所有参考仓库：

```bash
#!/bin/bash
# 更新 references 目录下的所有参考仓库

set -e

GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

echo -e "${GREEN}=== 更新 References ===${NC}\n"

if [ ! -d "references" ]; then
    echo -e "${YELLOW}references/ 目录不存在，跳过${NC}"
    exit 0
fi

# 更新 ruoyi-vue-pro
if [ -d "references/ruoyi-vue-pro" ]; then
    echo -e "${YELLOW}更新 ruoyi-vue-pro...${NC}"
    cd references/ruoyi-vue-pro
    git fetch origin
    git pull origin master
    echo -e "${GREEN}✓ ruoyi-vue-pro 已更新${NC}\n"
    cd ../..
fi

# 可以在这里添加其他参考项目的更新逻辑
# 例如：
# if [ -d "references/other-project" ]; then
#     echo -e "${YELLOW}更新 other-project...${NC}"
#     cd references/other-project
#     git pull origin main
#     cd ../..
# fi

echo -e "${GREEN}所有参考仓库已更新完成${NC}"
```

### 集成到 `check-upstream.sh`

修改同步检查脚本，使其先更新 references：

```bash
# 在 check-upstream.sh 开头添加
if [ -d "references/ruoyi-vue-pro" ]; then
    echo -e "${YELLOW}正在更新本地参考仓库...${NC}"
    cd references/ruoyi-vue-pro
    git fetch origin
    cd ../..
    echo -e "${GREEN}✓ 参考仓库已更新${NC}\n"
fi
```

---

## 最佳实践

### ✅ 推荐做法

1. **保持 references 未跟踪**
   ```bash
   echo "references/" >> .gitignore
   ```

2. **定期更新参考仓库**
   ```bash
   # 每周或每月
   cd references/ruoyi-vue-pro
   git pull origin master
   ```

3. **用 references 作为学习参考**
   ```bash
   # 不要直接复制代码
   # 而是理解实现后，写 KMP 版本
   ```

4. **在 README 里说明**
   ```markdown
   ## 开发环境设置

   可选：克隆上游参考项目
   ```bash
   mkdir -p references
   git clone https://github.com/YunaiV/ruoyi-vue-pro.git references/ruoyi-vue-pro
   ```
   ```

### ❌ 不推荐做法

1. **不要把 references 提交到 git**
   - 会造成嵌套 git 仓库问题
   - 增加仓库体积

2. **不要直接在 references 里开发**
   - references 只是参考
   - 开发应该在主项目进行

3. **不要假设所有人都有 references**
   - 这是可选的开发辅助工具
   - 不应该成为构建的必要条件

---

## 团队协作

### 在团队文档里说明

```markdown
## 可选：设置上游参考

如果你需要频繁对比或学习上游实现，可以克隆参考仓库：

```bash
mkdir -p references
cd references
git clone https://github.com/YunaiV/ruoyi-vue-pro.git
cd ..
```

这个目录不会被提交到 git（已在 .gitignore 中）。
```

### 不同开发者可以有不同的 references

```bash
# 开发者 A：只克隆主分支
cd references
git clone --single-branch --branch master \
  https://github.com/YunaiV/ruoyi-vue-pro.git

# 开发者 B：克隆所有分支用于对比
cd references
git clone https://github.com/YunaiV/ruoyi-vue-pro.git
cd ruoyi-vue-pro
git checkout -b master-jdk17 origin/master-jdk17
git checkout -b master-jdk21 origin/master-jdk21
```

---

## 总结

### References 的作用

1. ✅ **学习参考** — 查看上游实现
2. ✅ **同步基准** — 对比差异，选择性同步
3. ✅ **本地工具** — 不影响主仓库

### 关键原则

1. ✅ **References 是可选的** — 不是必须的
2. ✅ **保持未跟踪** — 添加到 `.gitignore`
3. ✅ **定期更新** — 获取最新的上游代码
4. ✅ **只用于参考** — 不直接复制，而是理解后实现

### 与 Git Remote 的区别

| 方式 | 用途 | 适用场景 |
|------|------|---------|
| `references/` | 本地对比学习 | 需要频繁查看上游代码 |
| `git remote` | 同步更新 | 实际合并上游代码到项目 |

**推荐组合使用：**
- 用 `references/` 学习和对比
- 用 `git remote` + `git merge` 实际同步

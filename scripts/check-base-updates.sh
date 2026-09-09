#!/bin/bash
# Cube 项目检查 RuoYi-KMP 基座更新
# 用法: ./scripts/check-base-updates.sh

set -e

BASE_REMOTE="upstream-kmp"
BASE_URL="https://github.com/hikaru-im/ruoyi-kmp.git"
BASE_BRANCH="main"

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

echo -e "${BLUE}=== Cube 项目基座更新检查 ===${NC}\n"

# 1. 检查 upstream remote 是否存在
if ! git remote | grep -q "^${BASE_REMOTE}$"; then
    echo -e "${YELLOW}未找到 ${BASE_REMOTE} remote，正在添加...${NC}"
    git remote add ${BASE_REMOTE} ${BASE_URL}
    echo -e "${GREEN}✓ 已添加 ${BASE_REMOTE}${NC}\n"
fi

# 2. 拉取基座最新代码
echo -e "${YELLOW}正在拉取基座更新...${NC}"
git fetch ${BASE_REMOTE} ${BASE_BRANCH}
echo -e "${GREEN}✓ 拉取完成${NC}\n"

# 3. 找到上次同步的 commit
LAST_SYNC=$(git log --grep="Sync base" --grep="sync.*ruoyi-kmp" -i --all -1 --format="%H" 2>/dev/null || echo "")

if [ -z "$LAST_SYNC" ]; then
    echo -e "${YELLOW}⚠ 未找到上次同步记录，使用初始 commit${NC}\n"
    LAST_SYNC=$(git log --reverse --format="%H" | head -1)
fi

LAST_SYNC_DATE=$(git log -1 --format="%ai" $LAST_SYNC 2>/dev/null || echo "未知")
echo -e "${GREEN}上次同步: ${LAST_SYNC_DATE}${NC}"
echo -e "${GREEN}Commit: ${LAST_SYNC}${NC}\n"

# 4. 检查新的提交
NEW_COMMITS=$(git log ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --oneline 2>/dev/null || echo "")

if [ -z "$NEW_COMMITS" ]; then
    echo -e "${GREEN}✓ 基座无新更新${NC}"
    exit 0
fi

echo -e "${YELLOW}📦 基座有新提交：${NC}\n"
echo "$NEW_COMMITS"
echo ""

# 5. 分析影响范围
echo -e "${BLUE}=== 影响分析 ===${NC}\n"

# 检查框架层变更
FRAMEWORK_CHANGES=$(git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- backend/framework/ backend/common/ 2>/dev/null | tail -1 || echo "")
if [ -n "$FRAMEWORK_CHANGES" ]; then
    echo -e "${GREEN}✓ 框架层有更新：${NC}"
    git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- backend/framework/ backend/common/ | head -20
    echo ""
fi

# 检查示例模块变更
EXAMPLE_CHANGES=$(git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- backend/features/member/ backend/features/system/ 2>/dev/null | tail -1 || echo "")
if [ -n "$EXAMPLE_CHANGES" ]; then
    echo -e "${YELLOW}⚠ 示例模块有更新：${NC}"
    git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- backend/features/member/ backend/features/system/ | head -20
    echo ""
fi

# 检查客户端变更
CLIENT_CHANGES=$(git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- apps/shared/src/core/ 2>/dev/null | tail -1 || echo "")
if [ -n "$CLIENT_CHANGES" ]; then
    echo -e "${GREEN}✓ 客户端核心有更新：${NC}"
    git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- apps/shared/src/core/ | head -20
    echo ""
fi

# 检查文档变更
DOC_CHANGES=$(git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- docs/ 2>/dev/null | tail -1 || echo "")
if [ -n "$DOC_CHANGES" ]; then
    echo -e "${BLUE}ℹ 文档有更新：${NC}"
    git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --stat -- docs/ | head -10
    echo ""
fi

# 6. 冲突预测
echo -e "${BLUE}=== 冲突预测 ===${NC}\n"

# 列出 Cube 项目的业务代码
if [ -d "backend/features/cube" ] || ls backend/features/cube* >/dev/null 2>&1; then
    echo -e "${GREEN}✓ Cube 业务模块：${NC}"
    ls -d backend/features/cube* 2>/dev/null | sed 's/^/  /'
    echo ""
fi

if [ -d "apps/shared/src/feature/cube" ]; then
    echo -e "${GREEN}✓ Cube 客户端模块：${NC}"
    echo "  apps/shared/src/feature/cube/"
    echo ""
fi

# 检查是否会影响业务代码
BUSINESS_CONFLICT=$(git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} --name-only | grep -E "cube|Cube" || echo "")
if [ -n "$BUSINESS_CONFLICT" ]; then
    echo -e "${RED}⚠ 警告: 基座更新可能影响 Cube 业务代码${NC}"
    echo "$BUSINESS_CONFLICT"
    echo ""
else
    echo -e "${GREEN}✓ 基座更新不影响 Cube 业务代码${NC}\n"
fi

# 7. 提供操作指令
echo -e "${BLUE}=== 同步操作 ===${NC}\n"

TODAY=$(date +%Y%m%d)
BRANCH_NAME="sync-base-${TODAY}"

cat <<EOF
${GREEN}方案 1: 直接 merge（推荐，如果无冲突）${NC}

git checkout -b ${BRANCH_NAME}
git merge ${BASE_REMOTE}/${BASE_BRANCH}

# 如果有冲突，保留 Cube 业务代码
git checkout --ours backend/features/cube*/
git checkout --ours apps/shared/src/feature/cube/
git add .
git commit -m "Sync base: Merge RuoYi-KMP updates on ${TODAY}"

git checkout main
git merge ${BRANCH_NAME}

---

${GREEN}方案 2: 选择性同步特定模块${NC}

git checkout -b ${BRANCH_NAME}

# 只同步框架层
git checkout ${BASE_REMOTE}/${BASE_BRANCH} -- backend/framework/
git checkout ${BASE_REMOTE}/${BASE_BRANCH} -- backend/common/
git add backend/framework/ backend/common/
git commit -m "Sync base: Update framework from RuoYi-KMP"

# 只同步客户端核心
git checkout ${BASE_REMOTE}/${BASE_BRANCH} -- apps/shared/src/core/
git add apps/shared/src/core/
git commit -m "Sync base: Update client core from RuoYi-KMP"

git checkout main
git merge ${BRANCH_NAME}

---

${GREEN}方案 3: 查看详细变更后决定${NC}

# 查看框架层变更
git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} backend/framework/

# 查看客户端核心变更
git diff ${LAST_SYNC}..${BASE_REMOTE}/${BASE_BRANCH} apps/shared/src/core/

EOF

# 8. 安全检查清单
echo -e "${BLUE}=== 同步前检查清单 ===${NC}\n"

cat <<EOF
${YELLOW}同步前请确认：${NC}

□ 当前分支已提交所有改动
□ 已备份重要的业务代码
□ 理解了基座更新的内容
□ 确认不会覆盖 Cube 的业务逻辑
□ 准备好解决可能的冲突

${YELLOW}同步后请验证：${NC}

□ 编译通过: ./gradlew build
□ 测试通过: ./gradlew test
□ Cube 业务功能正常
□ 客户端 App 可以正常运行

EOF

echo -e "${GREEN}提示: 建议先在测试分支上同步，验证无误后再合并到 main${NC}"

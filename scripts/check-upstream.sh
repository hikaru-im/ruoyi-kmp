#!/bin/bash
# 检查 ruoyi-vue-pro 上游更新
# 用法: ./scripts/check-upstream.sh [module]

set -e

UPSTREAM_REMOTE="upstream-ruoyipro"
UPSTREAM_URL="https://gitee.com/zhijiantianya/ruoyi-vue-pro.git"
UPSTREAM_BRANCH="master"

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

echo -e "${GREEN}=== RuoYi-KMP 上游同步检查工具 ===${NC}\n"

# 1. 检查 upstream remote 是否存在
if ! git remote | grep -q "^${UPSTREAM_REMOTE}$"; then
    echo -e "${YELLOW}未找到 upstream remote，正在添加...${NC}"
    git remote add ${UPSTREAM_REMOTE} ${UPSTREAM_URL}
    echo -e "${GREEN}✓ 已添加 ${UPSTREAM_REMOTE}${NC}\n"
fi

# 2. 拉取最新代码
echo -e "${YELLOW}正在拉取上游更新...${NC}"
git fetch ${UPSTREAM_REMOTE} ${UPSTREAM_BRANCH}
echo -e "${GREEN}✓ 拉取完成${NC}\n"

# 3. 找到上次同步的 commit
LAST_SYNC=$(git log --grep="Sync upstream" --grep="sync.*ruoyi-vue-pro" -i --all -1 --format="%H" 2>/dev/null || echo "")

if [ -z "$LAST_SYNC" ]; then
    echo -e "${YELLOW}⚠ 未找到上次同步记录，显示最近 20 条上游提交${NC}\n"
    COMPARE_BASE="${UPSTREAM_REMOTE}/${UPSTREAM_BRANCH}~20"
else
    LAST_SYNC_DATE=$(git log -1 --format="%ai" $LAST_SYNC)
    echo -e "${GREEN}上次同步: ${LAST_SYNC_DATE}${NC}"
    echo -e "${GREEN}Commit: ${LAST_SYNC}${NC}\n"
    COMPARE_BASE=$LAST_SYNC
fi

# 4. 检查新的提交
NEW_COMMITS=$(git log ${COMPARE_BASE}..${UPSTREAM_REMOTE}/${UPSTREAM_BRANCH} --oneline 2>/dev/null || echo "")

if [ -z "$NEW_COMMITS" ]; then
    echo -e "${GREEN}✓ 上游无新更新${NC}"
    exit 0
fi

echo -e "${YELLOW}📦 上游有新提交：${NC}\n"
echo "$NEW_COMMITS"
echo ""

# 5. 按模块分类显示变更
MODULE="$1"

if [ -n "$MODULE" ]; then
    echo -e "${YELLOW}📁 模块 [$MODULE] 的变更：${NC}\n"
    git diff ${COMPARE_BASE}..${UPSTREAM_REMOTE}/${UPSTREAM_BRANCH} --stat -- "*${MODULE}*"
    echo ""
else
    echo -e "${YELLOW}📊 整体变更统计：${NC}\n"
    git diff ${COMPARE_BASE}..${UPSTREAM_REMOTE}/${UPSTREAM_BRANCH} --stat | head -30
    echo ""
fi

# 6. 提供同步建议
echo -e "${GREEN}=== 同步建议 ===${NC}\n"

echo "可同步的模块："
echo -e "  ${GREEN}✓ backend/common/${NC} - 基础工具类"
echo -e "  ${GREEN}✓ backend/framework/web/${NC} - Spring Boot 配置"
echo -e "  ${GREEN}✓ backend/framework/security/${NC} - 安全更新"
echo -e "  ${GREEN}✓ backend/features/system/${NC} - 系统模块"
echo ""

echo "需谨慎处理的模块："
echo -e "  ${YELLOW}⚠ backend/features/member/${NC} - 检查是否影响 Sync Handler"
echo -e "  ${YELLOW}⚠ backend/features/pay/${NC} - 检查钱包逻辑"
echo ""

echo "不应同步的模块："
echo -e "  ${RED}✗ backend/framework/sync/${NC} - RuoYi-KMP 独有"
echo -e "  ${RED}✗ backend/features/*/sync/${NC} - Sync Handler 不同步"
echo ""

# 7. 提供操作指令
echo -e "${GREEN}=== 同步操作 ===${NC}\n"

TODAY=$(date +%Y%m%d)
BRANCH_NAME="sync-upstream-${TODAY}"

cat <<EOF
# 1. 创建同步分支
git checkout -b ${BRANCH_NAME}

# 2. 选择性同步某个模块（例如 common）
git checkout ${UPSTREAM_REMOTE}/${UPSTREAM_BRANCH} -- backend/common/
git add backend/common/
git commit -m "Sync upstream: Update common module from ruoyi-vue-pro"

# 3. 或者手动 merge（需要解决冲突）
git merge ${UPSTREAM_REMOTE}/${UPSTREAM_BRANCH} --no-commit --no-ff
# 检查冲突，保留 RuoYi-KMP 的定制
git checkout --ours backend/framework/sync/
git checkout --ours backend/features/*/sync/
git add .
git commit -m "Sync upstream: Merge ruoyi-vue-pro updates on ${TODAY}"

# 4. 合并回主分支
git checkout main
git merge ${BRANCH_NAME}

# 5. 查看特定模块的变更详情
./scripts/check-upstream.sh member
EOF

echo ""
echo -e "${YELLOW}提示: 同步前请仔细检查变更内容，避免覆盖 KMP 定制功能${NC}"

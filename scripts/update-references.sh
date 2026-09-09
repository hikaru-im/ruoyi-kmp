#!/bin/bash
# 更新 references 目录下的所有参考仓库

set -e

GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
RED='\033[0;31m'
NC='\033[0m'

echo -e "${BLUE}=== 更新 References 参考仓库 ===${NC}\n"

# 检查 references 目录
if [ ! -d "references" ]; then
    echo -e "${YELLOW}references/ 目录不存在${NC}"
    echo -e "${BLUE}是否创建并克隆上游参考项目？(y/n)${NC}"
    read -r response
    if [[ "$response" == "y" ]]; then
        mkdir -p references
        echo -e "${GREEN}✓ 已创建 references/ 目录${NC}\n"

        echo -e "${YELLOW}正在克隆 ruoyi-vue-pro...${NC}"
        git clone https://github.com/YunaiV/ruoyi-vue-pro.git references/ruoyi-vue-pro

        # 添加 gitee remote
        cd references/ruoyi-vue-pro
        git remote add gitee https://gitee.com/zhijiantianya/ruoyi-vue-pro.git
        cd ../..

        echo -e "${GREEN}✓ ruoyi-vue-pro 已克隆完成${NC}"

        # 确保在 .gitignore 中
        if ! grep -q "^references/" .gitignore 2>/dev/null; then
            echo "references/" >> .gitignore
            echo -e "${GREEN}✓ 已添加 references/ 到 .gitignore${NC}"
        fi
    else
        echo -e "${YELLOW}跳过，保持 references/ 不存在${NC}"
        exit 0
    fi
fi

# 更新 ruoyi-vue-pro
if [ -d "references/ruoyi-vue-pro" ]; then
    echo -e "${YELLOW}更新 ruoyi-vue-pro...${NC}"
    cd references/ruoyi-vue-pro

    # 保存当前分支
    CURRENT_BRANCH=$(git branch --show-current)

    # 获取远程更新
    git fetch origin

    # 检查是否有 gitee remote
    if git remote | grep -q "gitee"; then
        git fetch gitee
    fi

    # 显示更新信息
    if [ -n "$CURRENT_BRANCH" ]; then
        BEHIND=$(git rev-list --count HEAD..origin/$CURRENT_BRANCH 2>/dev/null || echo "0")
        if [ "$BEHIND" -gt 0 ]; then
            echo -e "${GREEN}发现 $BEHIND 个新提交${NC}"
            git log HEAD..origin/$CURRENT_BRANCH --oneline | head -10
            echo ""

            echo -e "${BLUE}是否拉取更新？(y/n)${NC}"
            read -r response
            if [[ "$response" == "y" ]]; then
                git pull origin $CURRENT_BRANCH
                echo -e "${GREEN}✓ ruoyi-vue-pro 已更新到最新版本${NC}"
            else
                echo -e "${YELLOW}跳过更新${NC}"
            fi
        else
            echo -e "${GREEN}✓ ruoyi-vue-pro 已是最新版本${NC}"
        fi
    else
        echo -e "${YELLOW}⚠ 处于 detached HEAD 状态，跳过更新${NC}"
    fi

    # 显示当前版本信息
    LATEST_COMMIT=$(git log -1 --format="%h - %s (%cr)")
    echo -e "${BLUE}当前版本: ${LATEST_COMMIT}${NC}"

    cd ../..
    echo ""
fi

# 可以在这里添加其他参考项目的更新逻辑
# 例如：
# if [ -d "references/other-project" ]; then
#     echo -e "${YELLOW}更新 other-project...${NC}"
#     cd references/other-project
#     git pull origin main
#     cd ../..
# fi

echo -e "${GREEN}=== 所有参考仓库已处理完成 ===${NC}\n"

# 显示统计信息
echo -e "${BLUE}=== References 状态 ===${NC}\n"

if [ -d "references/ruoyi-vue-pro" ]; then
    cd references/ruoyi-vue-pro
    COMMIT_COUNT=$(git rev-list --count HEAD)
    LAST_UPDATE=$(git log -1 --format="%ai" | cut -d' ' -f1)
    echo -e "${GREEN}ruoyi-vue-pro:${NC}"
    echo -e "  - 总提交数: $COMMIT_COUNT"
    echo -e "  - 最后更新: $LAST_UPDATE"
    cd ../..
fi

echo ""
echo -e "${BLUE}提示：使用 ./scripts/check-upstream.sh 检查可同步的更新${NC}"

# 目标

将 `backend/ui` 对应的 `hikaru-im/yudao-ui-admin-vben` fork 与官方 `yudao-ui-admin-vben` 上游重新对齐，同时保留 RuoYi-KMP 的管理端定制，并让根仓库继续固定到经过验证的 UI 提交。

# 范围

- 调查并处理 `backend/ui` 的 `origin` 与 `upstream` 分叉。
- 当前基线：本地 `751b0e1a8`，上游最新 `486870dd8`；本地相对上游落后 261 个提交，并保留 2 个本地定制提交。
- 评估并同步上游公共基座、依赖和 `web-antdv-next` 业务页面变更，保留 RuoYi-KMP 所需的本地定制。
- 只保留 `web-antdv-next` 应用；删除 `web-antd`、`web-ele`、`web-naive`、`web-tdesign`，但不裁剪 `web-antdv-next` 内的 ERP、CRM、商城、IoT 等可选业务模块页面。
- 验证 `web-antdv-next` 的类型检查和构建，并在根仓库更新 `backend/ui` gitlink。

# 非目标

- 不改动 Kotlin 后端或 KMP `contracts`，除非验证发现明确的前后端接口兼容问题。
- 未经用户明确授权不向远程仓库推送。

# 验收示例

- A1：本地 UI 已同步所需的上游公共基座与 `web-antdv-next` 完整业务页面；应用目录只保留 `web-antdv-next`，且 RuoYi-KMP 定制仍保留。
- A2：`web-antdv-next` 类型检查通过。
- A3：`web-antdv-next` 生产构建通过。
- A4：根仓库记录已验证的 `backend/ui` 提交，且上游同步提交可追溯。
- A5：不向 fork 推送；验证后的同步提交只保留在本地，并在根仓库记录对应 gitlink。

# 约束与不变量

- `backend/ui` 是根仓库通过 `.gitmodules` 跟踪的独立 Git 子仓库。
- 上游 remote 为 `https://github.com/yudaocode/yudao-ui-admin-vben`，fork origin 为 `https://github.com/hikaru-im/yudao-ui-admin-vben`。
- 本地定制包括应用命名、公开 API 客户端和认证接口类型。
- 应用集合保持单一：`apps` 下只保留 `web-antdv-next`；这不等于裁剪 `web-antdv-next` 内的可选业务模块页面。
- 上游当前包含 PMS、HRM、FMS 等大量业务和多端变更，不能把“提交数量落后”直接等同于“全部可合并”。

# 决策

- 采用 Native change 单独处理 UI 上游同步，不与后端迁移 change 混合。
- 先抓取和分层评估差异，再同步 `upstream/master` 中公共基座、依赖与 `web-antdv-next` 相关变更。
- 删除 `web-antd`、`web-ele`、`web-naive`、`web-tdesign`，只保留 `web-antdv-next` 这一应用。
- 保留 `web-antdv-next` 内的 ERP、CRM、商城、IoT 等可选业务模块页面，以及 RuoYi-KMP 的必要定制；`web-antdv-next` 是唯一的类型检查和生产构建验证目标。

# 待解决问题

- 无。

# 验证预期

- `pnpm --filter @vben/web-antdv-next typecheck`
- `pnpm build:antdv-next`
- 检查根仓库 gitlink、子仓库分支状态和同步提交历史。

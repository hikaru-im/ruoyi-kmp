# 目标

将 `contracts` KMP 模块的根包名从 `im.hikaru.ruoyi.contracts` 改为
`im.hikaru.contracts`，并同步更新仓库内所有 Kotlin 消费者，使共享契约继续在
JVM、Android、iOS 和 Wasm 目标上可用。

# 范围

- 更新 `contracts/src` 和 `contracts/test` 中的 package 声明、import 与全限定名。
- 更新 `apps`、`backend` 生产代码和测试中对旧 contracts 包名的全部引用。
- 保持原有子包层级，例如 `app.member`、`app.system`、`auth`、`common`、`infra`、
  `sync` 和 `system` 仅更换根包名前缀。
- 当前调查基线为 95 个 Kotlin 文件、229 处旧包名前缀引用。
- 运行 contracts 定向测试和仓库级构建/测试，确认所有第一方消费者完成迁移。

# 非目标

- 不修改 `im.hikaru.ruoyi.app` Android applicationId/namespace。
- 不修改后端、客户端及其他非 contracts 类型自身的 `im.hikaru.ruoyi.*` 包名。
- 不改变契约类型名称、字段、序列化名称、HTTP 路径或同步协议行为。
- 不提供旧包名的兼容 typealias 或双包发布。
- 不因本次逻辑包名迁移重排与包声明无关的源码目录。

# 验收示例

- A1：`contracts` 的生产代码和测试均声明在 `im.hikaru.contracts` 或其现有子包下，
  不再声明 `im.hikaru.ruoyi.contracts`。
- A2：仓库参与构建的 Kotlin 生产代码和测试不再引用
  `im.hikaru.ruoyi.contracts`，所有第一方消费者改用 `im.hikaru.contracts`。
- A3：现有 contracts 序列化测试通过，证明包名迁移未改变契约的 JSON
  字段、必填约束及编码/解码行为。
- A4：仓库级构建与测试通过，证明 contracts、共享客户端、Android 入口和后端消费者
  在新包名下可共同编译并通过现有测试。
- A5：Android applicationId/namespace 以及非 contracts 的
  `im.hikaru.ruoyi.*` 包声明保持不变。

# 约束与不变量

- `contracts` 仍是 `kmp/lib`，平台集合保持
  `jvm`、`android`、`iosArm64`、`iosSimulatorArm64` 和 `wasmJs`。
- 迁移是源码级破坏性包名变更；仓库外消费者需要改用新 import。
- 工作区使用当前目录和当前 `main` 分支；保留与本 change 无关的现有未提交文件。
- 只有属于本 change 的实现与正式产物可以进入后续候选。

# 决策

- 新根包名固定为 `im.hikaru.contracts`。
- 采用一次性迁移，不保留旧包名兼容层。
- 只改 contracts 自身及其引用点，不扩大到整个仓库的品牌包名迁移。
- 本次保持单个 Native change；所有引用必须原子更新才能恢复可编译状态。

# 待解决问题

- 无。

# 验证预期

- `./kotlin test -m contracts`
- `./kotlin build`
- `./kotlin test`
- 搜索参与构建的 Kotlin 源码，确认不存在 `im.hikaru.ruoyi.contracts`。
- 核对 `apps/android-app/module.yaml` 中 applicationId 和 namespace 未变化。

# Contracts 包命名空间

## 目标

`contracts` 模块对第一方 Kotlin 消费者公开的根包名为 `im.hikaru.contracts`。
模块继续提供现有认证、通用分页、基础设施、系统、应用端会员、应用端系统和同步契约，
不改变这些契约的线格式和运行时语义。

## 包结构

- 根包及所有子包使用 `im.hikaru.contracts` 前缀。
- 既有子包后缀保持不变：
  - `app.member`
  - `app.system`
  - `auth`
  - `common`
  - `infra`
  - `sync`
  - `system`
- contracts 测试与被测类型使用相同的新包层级。
- 第一方 apps 与 backend 消费者只通过新包名 import 或全限定引用 contracts 类型。

## 兼容性

- 不在 `im.hikaru.ruoyi.contracts` 下保留声明、typealias 或转发包装。
- 类型名、公开属性、序列化注解与默认值保持不变。
- JSON 键名、必填字段约束、HTTP 数据结构和同步消息结构保持不变。
- Android applicationId/namespace 及非 contracts 源码的包名不属于本 capability。

## 验收场景

Scenario: contracts 源码采用新根包名

GIVEN `contracts/src` 与 `contracts/test` 中的 Kotlin 源码
WHEN 检查 package 声明及模块内引用
THEN 所有 contracts 声明均位于 `im.hikaru.contracts` 或既有子包下
AND 不存在 `im.hikaru.ruoyi.contracts` 声明或引用。

Scenario: 第一方消费者采用新根包名

GIVEN 仓库内参与构建的 apps 与 backend Kotlin 生产代码和测试
WHEN 检查 contracts 类型的 import 与全限定引用
THEN 所有引用均以 `im.hikaru.contracts` 开头
AND 不存在旧 contracts 包名前缀。

Scenario: 线协议保持兼容

GIVEN 包名迁移前已有的 contracts 序列化测试
WHEN 使用新包名下的契约类型运行编码与解码测试
THEN JSON 字段、必填约束和编码解码结果与迁移前一致。

Scenario: 全仓消费者可构建和测试

GIVEN contracts 及其第一方 consumers 已完成原子迁移
WHEN 执行 contracts 定向测试以及仓库级构建和测试
THEN 新包名下的类型均可解析
AND 相关检查全部通过。

Scenario: 非目标标识保持不变

GIVEN Android 应用配置和非 contracts Kotlin 类型
WHEN 比较本 change 的实现改动
THEN Android applicationId/namespace 保持 `im.hikaru.ruoyi.app`
AND 非 contracts 类型不会仅因本 change 被迁移到新的根包名。

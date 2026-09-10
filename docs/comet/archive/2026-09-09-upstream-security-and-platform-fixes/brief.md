# 目标

将参考仓库中已确认适用于当前 Kotlin/KMP 实现的安全、异常处理、用户状态、文件存储和配置校验修复迁移到本项目，并保留已有微信支付内存证书修复。

# 范围

- Security：禁止 `TokenAuthenticationFilter` 被 Spring Boot 作为 Servlet 全局 Filter 重复注册，仅由 SecurityFilterChain 管理。
- Infra：App 文件上传和创建文件记录接口不再允许匿名访问；OSS/七牛预签名使用服务商 endpoint。
- Web：`ServiceException` 携带成功码时按内部服务器错误返回；`WebProperties` 对嵌套配置执行级联校验。
- Member/System：禁用会员时撤销已有 OAuth2 token；按部门获取用户精简列表时只返回启用用户。
- Pay：保留并验证微信支付 V2/V3 内存证书配置修复。

# 非目标

- 不同步支付宝小程序支付、依赖大版本升级、HRM/FMS/PMS、`socail` 包重命名或其他新增功能。
- 不修改 `.codegraph/`、`tools/__pycache__/` 等无关未跟踪内容。

# 验收示例

- Scenario: TokenAuthenticationFilter 只由 SecurityFilterChain 执行
  Given 应用注册 TokenAuthenticationFilter Bean
  When Spring Boot 创建 Servlet Filter 注册
  Then 该注册被禁用，过滤器不会在 SecurityFilterChain 之外重复处理请求

- Scenario: App 文件接口需要认证
  Given 未携带认证信息的请求
  When 调用 App 文件上传或创建文件记录接口
  Then 请求被拒绝，不再因 `@PermitAll` 放行

- Scenario: ServiceException 成功码不会触发二次异常
  Given ServiceException 的错误码为成功码 0
  When GlobalExceptionHandler 处理异常
  Then 返回内部服务器错误结果，不抛出 IllegalArgumentException

- Scenario: 禁用会员立即撤销 token
  Given 会员存在有效 OAuth2 token
  When 会员状态被更新为禁用
  Then 该会员对应 userId 和 userType 的 access/refresh token 均被撤销

- Scenario: 部门精简列表过滤禁用用户
  Given 同一部门同时存在启用和禁用用户
  When 查询该部门的精简用户列表
  Then 结果只包含启用用户

- Scenario: OSS provider 预签名使用 provider endpoint
  Given 阿里云或七牛配置了自定义 domain
  When 生成预签名 URL
  Then 签名 endpoint 使用服务商 endpoint，不使用自定义访问域名

- Scenario: WebProperties 校验嵌套字段
  Given appApi、adminApi 或 adminUi 的嵌套字段为空
  When Spring 配置校验执行
  Then 启动配置校验失败并指出无效字段

- Scenario: 微信支付证书使用内存配置
  Given V2/V3 微信支付证书内容
  When 初始化支付客户端
  Then 使用 ByteArray 证书配置，不创建临时证书文件

# 约束与不变量

- 迁移必须保持 Kotlin、Spring Boot、Exposed 和现有模块边界，不直接复制 Java/MyBatis 实现。
- 修改必须可在当前目录完成；现有未提交支付修复纳入本 change，无关未跟踪目录保持原样。
- 完成前至少执行 infra、member、system、pay 测试及 jvm-app 构建，记录实际结果。

# 决策

- 工作区：使用当前目录和当前 `main` 分支，不创建新分支或 worktree。
- 迁移策略：只迁移已确认的行为修复；新增功能和纯包名重构另立任务。

# 待解决问题

- 无。用户已确认上述目标、范围、验收场景和非目标，进入 Build。

# 验证预期

- 开发期检查：`./kotlin test --include-module infra`、`member`、`system`、`pay`，以及 `./kotlin build --module jvm-app`。
- 由独立只读 Verifier 逐项判断全部 Scenario；自动检查结果不能替代语义验收。

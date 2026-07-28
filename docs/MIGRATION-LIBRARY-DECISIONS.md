# 库迁移决策表 (yudao → kotlin-toolchain)

> 状态：**已实施** (2026-07-23)
> 依据：`references/ruoyi-vue-pro/` 项目迁移到 Kotlin Toolchain，并以 `backend/features` 承载业务模块

决策分级：
- 🔴 **替换** — 与 Java/构建强耦合，必须用 Kotlin 方案重写
- 🟡 **替换为 Kotlin 优先** — 现有 Java 库可用但建议替换，逐模块进行
- 🟢 **保留** — 纯 Java 库，Kotlin 可无缝调用，保留以控制风险

---

## 一、构建与语言层（🔴 必须替换）

| # | 原库 / 机制 | 用量 | 决策 | 迁移目标 |
|---|---|---|---|---|
| 1 | **Maven + pom.xml 多模块** | 整个构建 | 🔴 替换 | **Amper `module.yaml`**（顶层 + 子模块各自一个 `module.yaml`） |
| 2 | **Lombok** (`@Data`×294, `@Slf4j`×109, `@AllArgs`×107, `@Getter`×46, `@Builder`×40, `@Setter`×7) | **458 文件** | 🔴 替换 | **Kotlin 原生**：`data class`、主构造默认参数、`@Slf4j`→顶层 `log` / `by inject()`、`@Builder`→具名参数 + builder 扩展 |
| 3 | **MapStruct + mapstruct-processor** | 63 个 `@Mapper` 文件 | 🔴 替换 | **Kotlin 手写 / 扩展函数映射**（小规模）或 **KSP 注解处理器手写 Converter**（规模化）。**不引入 KAPT**（与 kotlin-toolchain 哲学冲突） |

---

## 二、数据访问层（🔴 必须替换）

| # | 原库 | 用量 | 决策 | 迁移目标 |
|---|---|---|---|---|
| 4 | **MyBatis + MyBatis-Plus** (`BaseMapperX`/`BaseDO`/`LambdaQueryWrapperX`/5 个 `TypeHandler`/`MyBatisUtils`) | 76 文件 | 🔴 替换 | **JetBrains Exposed** |
| 5 | **MyBatis-Plus-Join (MPJ)** | 联表查询 | 🔴 替换 | **Exposed `join`** DSL |
| 6 | **mybatis-plus-generator** | infra 代码生成器 | 🔴 替换 | 基于 Exposed/JDBC 元数据 **重写代码生成器** |
| 7 | **easy-trans** (`@Translation` + MP 扩展, 9 文件) | VO 字典翻译 | 🔴 替换 | **自定义 Kotlin 翻译机制**（注解 + 反射/扩展函数，脱离 MyBatis） |
| 8 | **Druid 连接池** + `DruidAdRemoveFilter` | 2 文件 | 🔴 替换 | **HikariCP**（Spring Boot 默认） |
| 9 | **dynamic-datasource** | 多数据源 | 🔴 替换 | Spring Boot 原生多 `DataSource` + Hikari / Exposed 多 `Database` |

> **Exposed 迁移杠杆点**：`BaseMapperX`（30+ 重载）、`BaseDO`（自动填充 createTime/updater + 逻辑删除 `@TableLogic`）、`LambdaQueryWrapperX`、分页 (`PageParam`/`PageResult`/`IPage`)、5 个 `TypeHandler`（`StringListTypeHandler`/`LongListTypeHandler`/`EncryptTypeHandler` 等）—— 这些必须在 Exposed 上重建等价能力。

---

## 三、序列化（🟢 保留并统一）

| # | 原库 | 用量 | 决策 | 迁移目标 |
|---|---|---|---|---|
| 10 | **Jackson 2/3 混用** | HTTP、缓存、数据库 JSON 字段 | 🟡 收敛 | 业务实现统一到 Spring Boot 4 使用的 **Jackson 3 `tools.jackson`**；保留必要兼容注解 |
| 11 | 自封装 `JsonUtils` | 业务层广泛调用 | 🟢 保留 API | Kotlin `object` 封装 Jackson 3，统一 Java/Kotlin `LocalDateTime`、集合与泛型处理 |

> **关键约束**：Spring MVC、Redis 和 Exposed JSON 字段共用 Jackson 语义，避免同一 DTO 在不同边界出现两套格式。`kotlinx.serialization` 仅用于 KMP contracts/client 的跨平台 wire model。

---

## 四、测试（🟡 替换为 Kotlin 优先）

| # | 原库 | 用量 | 决策 | 迁移目标 |
|---|---|---|---|---|
| 12 | **mockito-inline** | test | 🟢 随 Spring Test 保留 | 优先接口假实现、JDK Proxy、H2 + Exposed；已有 Spring 测试继续使用 Mockito，不额外引入 MockK |
| 13 | **podam** (随机 POJO) | test | 🟡 替换 | 明确的 Kotlin fixture / 手写 factory，保证状态机用例可读且确定 |
| 14 | **transmittable-thread-local (TTL)** | 父子线程传值 | 🟡 替换 | kotlinx-coroutines `ThreadContextElement` / 保留（若协程化不彻底） |
| 15 | **jedis-mock** (内嵌 Redis) | test | 🟢 按需保留 | Redis 行为优先使用轻量接口替身或真实本地容器验证 |

---

## 五、工具库（决策：分而治之）

### Hutool（424 处调用，202 文件 — 全量迁移成本最高）

| # | 原库 | 用量 | 决策 | 迁移目标 |
|---|---|---|---|---|
| 16a | **Hutool-core** | 382 处 | 🟡 **保留并逐步收敛** | **初期保留**（Kotlin 可直接调用），新增代码禁用 Hutool；长期用 **kotlin-stdlib + kotlinx + apache-commons** 替换热点（`CollUtil`/`StrUtil`/`DateUtil`） |
| 16b | **Hutool-extra/crypto/poi** | 42 处 | 🟢 保留 | 非热点，迁移收益低 |

> **理由**：Hutool 渗透 202 文件，强行全量迁移会阻塞整体进度。采用「保留 + 收敛」策略：框架层（`yudao-common`）封装薄抽象，业务层逐步替换。

### Guava（用量小）

| # | 原库 | 用量 | 决策 | 迁移目标 |
|---|---|---|---|---|
| 17a | Guava `@VisibleForTesting` | 28 处 | 🟡 替换 | 删除注解或用 Kotlin `internal`（模块内可见性更合适） |
| 17b | Guava `Cache`/`CacheLoader`/`LoadingCache` | 10 处 | 🟡 替换 | Caffeine（Spring Boot 内建缓存抽象）或 kotlinx |
| 17c | Guava collect (`Sets`/`Maps`/`Multimap`/`Table`) | ~15 处 | 🟡 替换 | **kotlin-stdlib** (`setOf`/`mutableMapOf`/`groupBy`)；`Multimap` 用自定义或保留 |

---

## 六、可保留的 Java 库（🟢 纯 Java，Kotlin 无缝调用）

### Spring 全家桶（核心，全部保留）

| # | 原库 | 说明 |
|---|---|---|
| 18 | spring-boot-starter-{web, security, websocket, quartz, mq, mail, restclient, validation, actuator, cache, aspectj} | 全部保留，改为 Amper 依赖声明 |

### 中间件

| # | 原库 | 用量 | 决策 |
|---|---|---|---|
| 19 | **Redisson** | 7 文件 | 🟢 保留 |
| 20 | **Lock4j-redisson** | 服务保障 | 🟢 保留 |
| 21 | spring-kafka / spring-rabbit / rocketmq-spring | MQ（可选） | 🟢 保留 |

### 文件 / 文档 / API 文档

| # | 原库 | 用量 | 决策 |
|---|---|---|---|
| 22 | **FastExcel** | 29 文件 | 🟢 保留 |
| 23 | **knife4j + springdoc-openapi** | 219 swagger 注解 | 🟢 保留 |
| 24 | **AWS S3 SDK** | 1 文件 | 🟢 保留 |
| 25 | jsch (sftp) / commons-net (ftp) / tika (文件类型) | 文件客户端 | 🟢 保留 |
| 26 | **velocity** | infra 代码生成模板 | 🟢 保留（仅模板引擎层） |

### 监控

| # | 原库 | 决策 |
|---|---|---|
| 27 | **Skywalking** (apm-toolkit) + **opentracing-util** (`TracerUtils` getTraceId) | 🟢 保留 | opentracing 实际仅作 Skywalking 的桥接层，归属监控 |
| 28 | Spring Boot Admin / micrometer-prometheus | 🟢 保留 |

### 第三方云服务（业务模块）

| # | 原库 | 用量 | 决策 |
|---|---|---|---|
| 29 | weixin-java (pay/mp/miniapp) | 微信 | 🟢 保留 |
| 30 | **JustAuth** + justauth-starter | 6 文件 | 🟢 保留 |
| 31 | alipay-sdk-java | 支付 | 🟢 保留 |
| 32 | anji-plus captcha | 5 文件 | 🟢 保留 |

### 其他工具

| # | 原库 | 决策 |
|---|---|---|
| 33 | commons-lang3 / commons-net | 🟢 保留 |
| 34 | jsoup / ip2region / pinyin4j / bouncycastle | 🟢 保留 |
| 35 | fastjson2 | 🟢 保留（仅被三方库间接使用） |
| 36 | **bizlog-sdk** (`com.mzt.logapi`, `@LogRecord` 注解式业务操作日志) | system 模块 `RoleServiceImpl` 等 | 🟢 保留 |

---

## 七、模块结构决策

### 4 个待决策点的最终方案

| # | 决策点 | **方案** | 理由 |
|---|---|---|---|
| **A** | **Hutool** | **保留 + 收敛**（16a/16b） | 202 文件渗透太深，全量迁移阻塞整体进度；框架层封装薄抽象，业务层增量替换为 kotlin-stdlib |
| **B** | **Guava** | **全量替换**（17a/17b/17c） | 用量极小（~53 处，多为 `@VisibleForTesting`），替换收益 > 成本 |
| **C** | **MapStruct** | **Kotlin 手写映射 / KSP**（3） | 63 个 Mapper，规模可控；不引入 KAPT，避免与 kotlin-toolchain 哲学冲突 |
| **D** | **Kotlin Toolchain 多模块结构** | **按当前 KMP 项目职责聚合** | 见下 |

### 多模块结构方案（D）

保留业务模块边界，但按当前仓库职责组织目录，每个模块使用独立 `module.yaml`：

```
ruoyi-kmp/
├── backend/common
├── backend/framework               # 合并原 Spring Starter
├── backend/features/
│   ├── infra
│   ├── system
│   ├── member
│   ├── mp
│   └── pay
├── backend/server                  # Spring Boot 聚合启动
├── contracts                       # JVM / Android / iOS wire contracts
└── apps                            # shared / Android / iOS / Desktop
```

**理由**：
1. `common`、`framework`、`features`、`server` 的依赖方向清晰，并与现有 KMP 客户端隔离。
2. 原 starter 自动配置合并进 `backend/framework`，业务模块仍保持独立编译和 OpenAPI 分组。
3. `module-templates/backend.module-template.yaml` 复用公共 Kotlin/Spring 配置，避免业务模块重复声明。

---

## 八、迁移优先级与顺序建议

| Phase | 范围 | 关键产出 |
|---|---|---|
| **P0 骨架** | 清理样例代码 ✅ + 搭多模块 `module.yaml` 骨架 + 共享片段 | `./kotlin build` 通过（空模块） |
| **P1 common** | `yudao-common`：Lombok→Kotlin + Guava 移除 + Jackson→kotlinx.serialization（`JsonUtils`） | `PageParam`/`PageResult`/`CommonResult`/`JsonUtils` Kotlin 版 |
| **P2 mybatis** | Exposed 版 `BaseDO`/`BaseMapperX`/分页/`TypeHandler` + Druid→HikariCP | Exposed 迁移杠杆点全部落地 |
| **P3 framework starters** | redis/security/web/job/mq 等逐个 Kotlin 化（Spring 保留） | starters 可独立编译 |
| **P4 infra + system** | 业务模块迁移，Hutool 边迁移边收敛，MapStruct 手写 | 全量编译通过 |
| **P5 server** | 聚合启动 + 集成测试 | `./kotlin run` 启动成功 |
| **P6 member + mp + pay** | 沿用相同 Kotlin/Exposed/PostgreSQL 方案迁移三个 feature | 模型/API/schema parity、状态机测试和运行时 CRUD 通过 |

---

## 九、不迁移项（明确排除）

- **yudao-ui/**：前端，不在本次 Kotlin 后端迁移范围。
- **数据库基线**：核心 PostgreSQL 文件保持与 reference 一致；member、mp、pay
  的结构和可选数据脚本从三份 MySQL 导出生成并分别维护，字段、默认值、索引
  和数据以对应导出为准。唯一索引严格沿用 MySQL 源文件，不额外添加业务唯一
  约束；已有数据库需要另行评审、版本化的增量迁移，不能直接执行会删表的基线脚本。
- **script/**：部署脚本，按需保留。
- 其余未启用 yudao-module-*（bpm/mall/crm/erp/ai/iot/mes/wms/im 等）本次不迁移；`member`、`mp`、`pay` 已启用。

### 仅 BOM 预声明、活跃构建不引用（不迁移，但需登记）

下列依赖**只出现在 `yudao-dependencies`（BOM）**，为被注释掉的 IoT/MES/BPM/Report 等模块预声明版本，活跃构建（common/framework/infra/system/server）不引用。本次迁移**不纳入**，登记如下以防后续误判为遗漏：

- **IoT/物联**：`vertx-core`/`vertx-web`/`vertx-mqtt`、`californium-core`（CoAP）、`j2mod`（Modbus）、`org.eclipse.paho.client.mqttv3`（MQTT）、`okhttp`/`mockwebserver`、`taos-jdbcdriver`（时序库）
- **工作流**：`flowable-spring-boot-starter-*`
- **报表**：`jimureport`/`jimubi`（积木报表）
- **其他**：`fastjson`(v1)、`sensitive-word`、`pinyin4j`、`spring-cloud-commons`、`spring-boot-admin-server-cloud`、`bcprov-jdk15on`（旧版，已被 jdk18on 取代）

> 后续若启用这些业务模块，再单独评估其依赖迁移。

---

## 附：替换前后对照速查

| 维度 | yudao (Java) | kotlin-toolchain |
|---|---|---|
| 构建 | Maven pom.xml | Amper `module.yaml` |
| 实体 | `@Data` + Lombok | `data class` |
| ORM | MyBatis-Plus + MPJ + Druid | Exposed + HikariCP |
| 连表 | `MPJLambdaWrapper` | Exposed `join` |
| 逻辑删除 | `@TableLogic` | Exposed `SqlExpressionBuilder`/自定义 |
| 自动填充 | `@TableField(fill=...)` + `MetaObjectHandler` | Exposed `EntityHook`/拦截 |
| VO 翻译 | easy-trans | 自定义 Kotlin 注解 + 扩展 |
| 对象映射 | MapStruct | Kotlin 手写/KSP |
| JSON (业务层) | Jackson 2/3 + `JsonUtils` | Jackson 3 + Kotlin `JsonUtils` |
| JSON (Web 层) | Jackson | Jackson 3（Spring Boot 4 内建） |
| 缓存 | Guava Cache | Caffeine |
| 测试 Mock | mockito-inline | Spring Test Mockito + 接口假实现/JDK Proxy |
| 随机数据 | podam | 明确的 Kotlin fixtures |
| 工具 | Hutool(全量) + Guava | Hutool(收敛) + kotlin-stdlib + commons |

# Sync 白名单机制实施完成

## 概述

为了防止开发者错误地将不适合的操作加入离线同步，我们在服务端和客户端都实施了白名单检查机制。

## 实施内容

### ✅ 服务端 (Backend)

#### 1. 核心白名单类
**文件**: `backend/features/sync/src/im/hikaru/ruoyi/module/sync/service/SyncCommandWhitelist.kt`

```kotlin
@Component
class SyncCommandWhitelist {
    private val allowedOperations: Set<Pair<String, String>> = setOf(
        // ✅ 地址管理
        MemberAddressSyncContract.RESOURCE to MemberAddressSyncContract.CREATE,
        MemberAddressSyncContract.RESOURCE to MemberAddressSyncContract.UPDATE,
        MemberAddressSyncContract.RESOURCE to MemberAddressSyncContract.DELETE,
        
        // ✅ 个人资料
        MemberProfileSyncContract.RESOURCE to MemberProfileSyncContract.UPDATE,
    )
    
    fun isAllowed(aggregateType: String, operation: String): Boolean
}
```

**作用：**
- 显式定义哪些操作允许通过同步协议执行
- 文档化为什么每个操作被允许
- 提供查询接口供 Dispatcher 使用

#### 2. Dispatcher 集成
**文件**: `backend/features/sync/src/im/hikaru/ruoyi/module/sync/service/SyncCommandDispatcher.kt`

```kotlin
fun dispatch(context: SyncCommandContext, command: SyncCommandEnvelope): SyncCommandDecision {
    // ✅ 第一步：检查白名单
    if (!whitelist.isAllowed(command.aggregateType, command.operation)) {
        return SyncCommandDecision.Rejected("SYNC_NOT_ALLOWED")
    }
    
    // 第二步：查找 Handler
    val handler = handlersByKey[key] 
        ?: return SyncCommandDecision.Rejected("UNSUPPORTED_COMMAND")
    
    // 第三步：执行
    return handler.handle(context, command)
}
```

**执行顺序：**
1. ✅ 白名单检查（最早）
2. ✅ Handler 查找
3. ✅ 业务逻辑执行

#### 3. 测试覆盖
**文件**: 
- `backend/features/sync/test/.../SyncCommandWhitelistTest.kt` — 白名单本身的测试
- `backend/features/sync/test/.../SyncCommandDispatcherTest.kt` — Dispatcher 集成测试

**测试场景：**
- ✅ 白名单操作可以正常分发
- ✅ 非白名单操作被拒绝并返回 `SYNC_NOT_ALLOWED`
- ✅ 白名单检查优先于 Handler 查找
- ✅ 所有白名单操作都有对应的 Contract 定义

### ✅ 客户端 (Apps)

#### 1. 错误识别
**文件**: 
- `apps/shared/src/feature/member/data/sync/MemberAddressOutboxHandler.kt`
- `apps/shared/src/feature/member/data/sync/MemberProfileOutboxHandler.kt`

```kotlin
SyncCommandOutcome.REJECTED -> {
    when (result.errorCode) {
        "SYNC_NOT_ALLOWED" -> OutboxPushResult.Rejected(
            error = DataError.Local.UNKNOWN,
            detail = "SYNC_NOT_ALLOWED: ${command.aggregateType}/${command.operation} not in server whitelist",
        )
        else -> OutboxPushResult.Rejected(
            error = DataError.Remote.BAD_REQUEST,
            detail = result.errorCode ?: "COMMAND_REJECTED",
        )
    }
}
```

**作用：**
- 识别 `SYNC_NOT_ALLOWED` 错误
- 标记为框架配置错误（`DataError.Local.UNKNOWN`），而非用户错误
- 提供清晰的诊断信息

#### 2. DI 清理
**文件**: `apps/shared/src/di/MemberModule.kt`

```kotlin
// ❌ 签到不再注册 OutboxCommandHandler — 已从同步白名单移除
// single<OutboxCommandHandler> { MemberSignInOutboxHandler(get()) }
```

**作用：**
- 移除已不在白名单的 Handler 注册
- 防止误用

### ✅ 文档

#### 1. 架构文档更新
**文件**: `docs/APP_API_AUTHORITY_MATRIX.md`

**新增内容：**
- 白名单机制说明
- 当前白名单列表
- 添加新操作的判断标准
- `SYNC_NOT_ALLOWED` 错误说明

#### 2. 白名单专项文档
**文件**: `docs/SYNC_WHITELIST.md`

**内容：**
- 为什么需要白名单
- 白名单实现细节
- 当前白名单和移除的操作
- 添加新操作的完整步骤
- 客户端错误处理指南
- 与 Handler 注册的区别

#### 3. 重构总结更新
**文件**: `docs/REFACTORING_SUMMARY.md`

记录白名单机制作为签到重构的一部分。

## 当前白名单

| Resource | Operation | 理由 | 文件 |
|----------|-----------|------|------|
| `member-address` | `create` | 个人数据管理，容忍延迟，冲突可解决 | ✅ Handler 已注册 |
| `member-address` | `update` | 个人数据管理，容忍延迟，冲突可解决 | ✅ Handler 已注册 |
| `member-address` | `delete` | 个人数据管理，容忍延迟，冲突可解决 | ✅ Handler 已注册 |
| `member-profile` | `update` | 昵称、头像等个人数据 | ✅ Handler 已注册 |

## 已移除的操作

| Resource | Operation | 移除原因 | 状态 |
|----------|-----------|---------|------|
| `member-sign-in` | `create` | 需要实时验证时间和唯一性 | ✅ Handler 已取消注册 |

## 保护机制

### 三层防护

1. **编译时** — Contract 显式定义允许的操作
2. **运行时（服务端）** — Dispatcher 白名单检查，拒绝非白名单操作
3. **运行时（客户端）** — Handler 识别 `SYNC_NOT_ALLOWED`，标记为配置错误

### 错误代码

| 错误码 | 含义 | 返回位置 |
|--------|------|---------|
| `SYNC_NOT_ALLOWED` | 操作不在白名单 | Dispatcher（白名单检查） |
| `UNSUPPORTED_COMMAND` | 没有对应的 Handler | Dispatcher（Handler 查找） |
| `COMMAND_REJECTED` | 业务逻辑拒绝 | Handler（业务验证） |

### 为什么是三个不同的错误？

- **`SYNC_NOT_ALLOWED`** → 框架设计决策：这个操作根本不适合离线同步
- **`UNSUPPORTED_COMMAND`** → 实现缺失：白名单有，但 Handler 没实现
- **`COMMAND_REJECTED`** → 业务规则：实现了但当前请求不满足业务条件

## 验证方式

### 运行后端测试

```bash
./gradlew :backend:features:sync:test --tests SyncCommandWhitelistTest
./gradlew :backend:features:sync:test --tests SyncCommandDispatcherTest
```

### 手动验证

1. **白名单操作（应该成功）**
   ```bash
   curl -X POST http://localhost:8080/app-api/sync/commands \
     -H "Authorization: Bearer ..." \
     -d '{"commands":[{"commandId":"test-1","aggregateType":"member-address","operation":"create",...}]}'
   ```

2. **非白名单操作（应该返回 SYNC_NOT_ALLOWED）**
   ```bash
   curl -X POST http://localhost:8080/app-api/sync/commands \
     -H "Authorization: Bearer ..." \
     -d '{"commands":[{"commandId":"test-2","aggregateType":"member-sign-in","operation":"create",...}]}'
   ```
   
   **预期响应：**
   ```json
   {
     "results": [{
       "commandId": "test-2",
       "outcome": "REJECTED",
       "errorCode": "SYNC_NOT_ALLOWED"
     }]
   }
   ```

## 未来扩展

### 添加新操作到白名单

1. **评估是否符合标准**
   - ✅ 个人数据管理
   - ✅ 容忍 7 天延迟
   - ✅ 冲突可人工解决
   - ❌ 不涉及外部系统
   - ❌ 不需要实时验证

2. **实现步骤**
   - 在 `MemberSyncContracts.kt` 定义协议
   - 实现 `SyncCommandHandler`
   - 添加到 `SyncCommandWhitelist`
   - 编写测试
   - 更新文档

3. **反例（不应该加入）**
   - 支付、短信、文件上传
   - 签到、抽奖、投票
   - 密码、验证码修改
   - 积分扣减、库存操作

## 总结

### ✅ 完成的工作

1. **服务端保护** — Dispatcher 白名单检查
2. **客户端识别** — Handler 处理 `SYNC_NOT_ALLOWED`
3. **测试覆盖** — 白名单和 Dispatcher 集成测试
4. **文档完善** — 架构文档 + 专项文档

### 🎯 核心价值

1. **防止误用** — 开发者不能随意添加不适合的同步操作
2. **强制审查** — 每个同步操作都必须显式列入白名单
3. **清晰文档** — 白名单本身就是"什么可以离线"的权威文档
4. **运行时保护** — 即使客户端错误实现，服务端也会拒绝

### 📋 维护建议

- **定期审查白名单** — 移除不再适用的操作
- **新增操作时严格评估** — 默认不加，除非明确符合标准
- **保持文档同步** — 白名单变更时更新所有相关文档

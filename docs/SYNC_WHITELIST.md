# Sync 白名单机制

## 为什么需要白名单？

离线优先架构虽然提升了用户体验，但**不是所有操作都适合离线排队**。为了防止开发者错误地将不适合的操作加入同步，我们在服务端加入了**显式白名单检查**。

## 白名单实现

### 服务端检查

位置：`backend/features/sync/src/im/hikaru/ruoyi/module/sync/service/SyncCommandWhitelist.kt`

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

    fun isAllowed(aggregateType: String, operation: String): Boolean {
        return (aggregateType to operation) in allowedOperations
    }
}
```

### Dispatcher 集成

`SyncCommandDispatcher` 在分发命令前先检查白名单：

```kotlin
fun dispatch(context: SyncCommandContext, command: SyncCommandEnvelope): SyncCommandDecision {
    // ✅ 先检查白名单
    if (!whitelist.isAllowed(command.aggregateType, command.operation)) {
        return SyncCommandDecision.Rejected("SYNC_NOT_ALLOWED")
    }
    
    // 继续正常分发
    val handler = handlersByKey[key] ?: return SyncCommandDecision.Rejected("UNSUPPORTED_COMMAND")
    return handler.handle(context, command)
}
```

## 当前白名单

| Resource | Operation | 理由 |
|----------|-----------|------|
| `member-address` | `create` | 个人地址管理，容忍延迟，冲突可解决 |
| `member-address` | `update` | 个人地址管理，容忍延迟，冲突可解决 |
| `member-address` | `delete` | 个人地址管理，容忍延迟，冲突可解决 |
| `member-profile` | `update` | 昵称、头像等个人数据 |

## 已移除的操作

| Resource | Operation | 移除原因 |
|----------|-----------|---------|
| `member-sign-in` | `create` | 需要实时验证时间和唯一性，必须在线执行 |

## 添加新操作到白名单

### 判断标准

**✅ 可以列入白名单：**
1. **个人数据管理** — 地址、收藏、笔记、草稿、偏好设置
2. **容忍延迟** — 7 天内同步不影响业务语义
3. **冲突可解决** — 用户可以通过 KeepLocal/UseServer 人工决策
4. **无外部依赖** — 不涉及支付、短信、社交授权等外部系统

**❌ 禁止列入白名单：**
1. **防作弊/防重放** — 签到、抽奖、投票、兑换
2. **涉及库存/配额** — 积分扣减、限量商品购买
3. **安全敏感** — 密码、验证码、手机号修改
4. **外部系统** — 支付、短信、文件上传
5. **实时验证** — 时间窗口、GPS 位置、实名认证

### 操作步骤

1. **在 `MemberSyncContracts.kt` 定义协议**
   ```kotlin
   object MyFeatureSyncContract {
       const val RESOURCE = "my-feature"
       const val CREATE = "create"
       val OPERATIONS: Set<String> = setOf(CREATE)
   }
   ```

2. **实现 `SyncCommandHandler`**
   ```kotlin
   @Service
   class MyFeatureSyncCommandHandler : SyncCommandHandler {
       override val keys = setOf(
           SyncCommandHandlerKey(MyFeatureSyncContract.RESOURCE, MyFeatureSyncContract.CREATE)
       )
       
       override fun handle(context: SyncCommandContext, command: SyncCommandEnvelope): SyncCommandDecision {
           // 实现业务逻辑
       }
   }
   ```

3. **添加到白名单**
   ```kotlin
   // 在 SyncCommandWhitelist.kt 里
   private val allowedOperations: Set<Pair<String, String>> = setOf(
       // ...
       MyFeatureSyncContract.RESOURCE to MyFeatureSyncContract.CREATE,  // ← 新增
   )
   ```

4. **编写测试**
   ```kotlin
   @Test
   fun `新功能操作在白名单中`() {
       assertTrue(whitelist.isAllowed(MyFeatureSyncContract.RESOURCE, MyFeatureSyncContract.CREATE))
   }
   ```

5. **更新文档** — 在 `APP_API_AUTHORITY_MATRIX.md` 的白名单部分添加说明

## 客户端处理

客户端收到 `SYNC_NOT_ALLOWED` 错误时的处理：

```kotlin
// Repository 层
suspend fun myOperation(): MyOutcome {
    // ...写入 Outbox
    
    // 同步时收到 SYNC_NOT_ALLOWED
    return when (result.errorCode) {
        "SYNC_NOT_ALLOWED" -> {
            // 这是框架设计错误，不是用户错误
            MyOutcome.Failed(DataError.Local.UNKNOWN)
            // 建议：开发阶段应该抛出异常，提醒开发者修正
        }
        else -> // 其他错误处理
    }
}
```

**注意：** 生产环境不应该出现 `SYNC_NOT_ALLOWED`。这个错误表示：
- 要么是开发者错误地使用了 Outbox 模式
- 要么是客户端版本和服务端白名单不匹配

## 与 Handler 注册的区别

| 维度 | Handler 注册 | 白名单检查 |
|------|-------------|-----------|
| 时机 | Spring 启动时 | 每次命令执行前 |
| 目的 | 知道怎么处理 | 是否允许处理 |
| 错误 | `UNSUPPORTED_COMMAND` | `SYNC_NOT_ALLOWED` |
| 含义 | 没有对应的处理器 | 操作不适合离线同步 |

**签到为例：**
- ✅ 有 `MemberSignInSyncCommandHandler` — 知道怎么处理
- ❌ 不在白名单 — 不允许通过同步协议执行
- ✅ 有在线 API `/member/sign-in/record/create` — 必须直接调用

## 验证

运行测试确认白名单正确：

```bash
./gradlew :backend:features:sync:test --tests SyncCommandWhitelistTest
```

## 总结

**白名单机制的价值：**

1. ✅ **强制审查** — 每个同步操作都必须显式列入白名单
2. ✅ **防止误用** — 即使 Handler 存在，不在白名单也无法执行
3. ✅ **清晰文档** — 白名单本身就是"什么可以离线"的权威文档
4. ✅ **运行时保护** — 即使客户端错误实现，服务端也会拒绝

**最佳实践：**
- 默认不加白名单，除非明确符合四个判断标准
- 白名单文件的注释说明每个操作为什么被允许
- 定期审查白名单，移除不再适用的操作

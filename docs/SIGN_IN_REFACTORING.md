# Sign-In Refactoring: 从离线优先改为在线命令

## 问题描述

签到功能之前错误地使用了离线优先架构（`OUTBOX_IMMEDIATE`），存在以下问题：

1. **时间验证不可靠** — 客户端使用 `Asia/Shanghai` 时区判断跨日，但防作弊应该由服务端执行
2. **用户体验误导** — 用户看到"签到成功"，但服务端可能拒绝（同日重复、跨日等）
3. **架构不匹配** — 签到需要实时验证（时间、位置、唯一性），不适合离线排队

## 修正方案

### 修正后的架构

签到从 `OUTBOX_IMMEDIATE` 改为 `ONLINE_COMMAND`：

| 维度 | 修正前（错误） | 修正后（正确） |
|------|---------------|---------------|
| 模式 | `OUTBOX_IMMEDIATE` | `ONLINE_COMMAND` |
| 客户端行为 | 先写本地 + Outbox，后台同步 | 直接调用服务端，等待结果 |
| 用户反馈 | 立即显示"签到成功" | 等待服务端确认后才显示成功 |
| 失败处理 | 后台拒绝，用户已看到成功 | 服务端拒绝，用户看到具体错误 |
| 时间验证 | 客户端判断 `Asia/Shanghai` | 服务端判断，防跨日作弊 |
| 唯一性保证 | 客户端预检，服务端仍可能拒绝 | 服务端原子判断同日唯一 |

## 代码变更

### 1. 修改 Domain 接口

**文件**: `apps/shared/src/feature/member/domain/MemberBenefitsRepositories.kt`

```diff
 interface MemberSignInRepository {
     fun observeConfigs(): Flow<List<MemberSignInConfig>>
     fun observeSummary(): Flow<MemberSignInSummary?>
     fun observeRecords(): Flow<List<MemberSignInRecord>>
-    fun observeCommandState(): Flow<MemberSignInCommandState>
     
     suspend fun refresh(...): MemberSignInRefreshOutcome
-    suspend fun queueSignIn(): MemberSignInWriteOutcome
-    suspend fun dismissRejected(commandId: String): MemberSignInDismissOutcome
+    suspend fun signIn(): MemberSignInWriteOutcome
 }

 sealed interface MemberSignInWriteOutcome {
-    data object Queued : MemberSignInWriteOutcome
-    data object AlreadyPending : MemberSignInWriteOutcome
+    data class Success(val summary: MemberSignInSummary) : MemberSignInWriteOutcome
     data object AlreadySigned : MemberSignInWriteOutcome
     data class Failed(val error: DataError) : MemberSignInWriteOutcome
 }

-// 删除这些 Outbox 相关的模型
-data class MemberSignInCommandState(...)
-data class MemberSignInRejectedCommand(...)
-sealed interface MemberSignInDismissOutcome { ... }
```

### 2. 修改 Remote Gateway

**文件**: `apps/shared/src/feature/member/data/remote/MemberBenefitsRemoteDataSource.kt`

```diff
 interface MemberSignInRemoteGateway {
     suspend fun signInConfigs(): List<MemberSignInConfigResponse>
     suspend fun signInSummary(): MemberSignInSummaryResponse
     suspend fun signInRecordPage(pageNo: Int, pageSize: Int): MemberSignInRecordPage
+    suspend fun createSignIn(): MemberSignInSummaryResponse
 }

 class MemberBenefitsRemoteDataSource(...) : MemberSignInRemoteGateway {
+    override suspend fun createSignIn(): MemberSignInSummaryResponse = client
+        .post(url("/app-api/member/sign-in/record/create"))
+        .requireApiData()
 }
```

### 3. 重构 Repository 实现

**文件**: `apps/shared/src/feature/member/data/MemberSignInRepositoryImpl.kt`

```diff
 class MemberSignInRepositoryImpl(
     private val configDao: MemberSignInConfigDao,
     private val recordDao: MemberSignInRecordDao,
     private val summaryDao: MemberSignInSummaryDao,
     private val remote: MemberSignInRemoteGateway,
     private val tenantState: AppTenantState,
     private val sessionManager: AppSessionManager,
-    private val localWriteTransaction: LocalWriteTransaction,  // ❌ 删除
-    private val outboxDao: OutboxCommandDao,                   // ❌ 删除
-    private val clock: AppClock,                               // ❌ 删除
 ) : MemberSignInRepository {

-    override suspend fun queueSignIn(): MemberSignInWriteOutcome {
+    override suspend fun signIn(): MemberSignInWriteOutcome {
         val key = currentUserKey()
             ?: return MemberSignInWriteOutcome.Failed(...)
         
+        // ✅ 检查本地缓存，避免无谓请求
         if (summaryDao.get(key.tenantId, key.userId)?.todaySignIn == true) {
             return MemberSignInWriteOutcome.AlreadySigned
         }
         
-        // ❌ 旧代码：写入 Outbox，后台同步
-        return try {
-            localWriteTransaction.commitLatest(
-                scope = OutboxScope(key.tenantId, key.userId),
-                command = NewOutboxCommand(
-                    aggregateType = MEMBER_SIGN_IN_RESOURCE,
-                    operation = MEMBER_SIGN_IN_CREATE,
-                    payload = Json.encodeToString(...)
-                )
-            ) { ... }
-            MemberSignInWriteOutcome.Queued
-        } catch { ... }
         
+        // ✅ 新代码：直接调用服务端，等待结果
+        return try {
+            val summaryResponse = remote.createSignIn()
+            val summaryEntity = summaryResponse.toEntity(key.tenantId, key.userId)
+            
+            // ✅ 服务端确认后才缓存
+            summaryDao.upsert(summaryEntity)
+            
+            MemberSignInWriteOutcome.Success(summaryEntity.toDomain())
+        } catch (failure: Exception) {
+            val error = failure.toDataError()
+            if (error == DataError.Remote.CONFLICT) {
+                MemberSignInWriteOutcome.AlreadySigned
+            } else {
+                MemberSignInWriteOutcome.Failed(error)
+            }
+        }
     }
 }
```

### 4. 需要删除的文件

以下 Outbox 相关文件不再需要（如果没有其他功能依赖）：

- `apps/shared/src/feature/member/data/sync/MemberSignInOutboxHandler.kt`
- `apps/shared/src/feature/member/data/sync/MemberSignInSyncModels.kt`
- `apps/shared/src/feature/member/data/sync/MemberSignInSyncPullHandler.kt`

**注意**: 在删除前确认这些文件没有被其他模块引用。

## 文档变更

### 1. APP_API_AUTHORITY_MATRIX.md

```diff
 | API | 模式 | 本地权威 |
 | --- | --- | --- |
 | GET /member/sign-in/config/list | CACHED_READ | member_sign_in_configs |
 | GET /member/sign-in/record/get-summary | CACHED_READ | member_sign_in_summaries |
-| POST /member/sign-in/record/create | OUTBOX_IMMEDIATE（已启用） | 先持久化 member-sign-in/create 并立即同步；Asia/Shanghai 跨日命令确定性拒绝；同日唯一奖励；CRUD 仍可在线调用 |
+| POST /member/sign-in/record/create | ONLINE_COMMAND | 必须在线执行；服务端验证时间（防跨日作弊）、GPS位置（如有）和同日唯一性；确认后刷新本地缓存 |
 | GET /member/sign-in/record/page | CACHED_READ | member_sign_in_records |
```

### 2. APP_API_CATALOG.md

```diff
-| POST | `/app-api/member/sign-in/record/create` | Member 登录 | P3，待 outbox |
+| POST | `/app-api/member/sign-in/record/create` | Member 登录 | **P3，在线命令已接入，服务端实时验证时间和唯一性** |
```

### 3. CLIENT_ARCHITECTURE.md

在 Phase D 章节更新：

```diff
-地址、资料和签到已经采用已验证模式；后续只将其扩展到满足接入门禁的普通业务写入。
+地址和资料已经采用离线优先模式验证完成；签到已修正为在线命令模式。后续只将离线优先扩展到
+满足接入门禁的普通业务写入。
```

## 判断标准（为未来开发参考）

### 必须使用 `ONLINE_COMMAND` 的场景：

- ✅ **防作弊/防重放** — 签到、抽奖、投票、兑换
- ✅ **涉及库存/配额** — 积分兑换、限量商品
- ✅ **安全敏感** — 密码、验证码、支付
- ✅ **外部系统** — 支付、短信、文件上传
- ✅ **需要实时验证** — 时间窗口、GPS位置、实名认证

### 可以使用 `OUTBOX_DEFERRED` 的场景：

- ✅ **个人数据管理** — 地址、收藏、笔记、资料
- ✅ **容忍延迟的操作** — 点赞、评论草稿
- ✅ **冲突易解决且低风险** — 用户配置、偏好设置

## 验证清单

- [x] Domain 接口修改：删除 Outbox 相关方法
- [x] Remote Gateway 增加：`createSignIn()` 方法
- [x] Repository 重构：移除 `LocalWriteTransaction` 和 `OutboxCommandDao` 依赖
- [x] 文档更新：`APP_API_AUTHORITY_MATRIX.md`
- [x] 文档更新：`APP_API_CATALOG.md`
- [x] 文档更新：`CLIENT_ARCHITECTURE.md`
- [ ] 删除或注释 Outbox Handler 文件（待确认无其他依赖）
- [ ] 更新 ViewModel 调用方式（从 `queueSignIn()` 改为 `signIn()`）
- [ ] 更新 UI 反馈文案（从"签到排队中"改为"签到中..."）
- [ ] 编译验证：确保没有编译错误
- [ ] 测试验证：服务端拒绝时用户看到正确错误提示

## 影响范围

- **后端**: 无需修改（已有 `/app-api/member/sign-in/record/create` 接口）
- **客户端 Repository**: 已完成重构
- **客户端 ViewModel**: 需要更新调用方式和结果处理
- **客户端 UI**: 需要更新 loading 状态和错误提示
- **同步模块**: Outbox Handler 可以删除

## 总结

此次修正将签到从"伪离线优先"改为真正的"在线命令"模式，确保：

1. ✅ 时间验证由服务端执行，防止跨日作弊
2. ✅ 用户只在服务端确认后才看到"签到成功"
3. ✅ 错误提示准确（同日重复、时间无效等）
4. ✅ 架构清晰：签到不再使用 Outbox 和同步引擎
5. ✅ 代码简化：删除不必要的冲突解决、重试逻辑

这是一个典型的架构修正案例，展示了如何区分"适合离线"和"必须在线"的业务场景。

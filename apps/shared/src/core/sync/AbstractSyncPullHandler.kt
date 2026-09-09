package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.contracts.sync.SyncChange
import im.hikaru.ruoyi.contracts.sync.SyncChangeOperation
import kotlinx.serialization.json.Json

/**
 * 抽象 Sync Pull Handler 基类，提取公共的下行同步逻辑。
 *
 * 子类需实现：
 * - [resource]: 资源标识
 * - [fetchCurrent]: 获取当前本地实体
 * - [shouldSkipDueToVersion]: 判断是否因版本号跳过
 * - [applyUpsert]: 应用 UPSERT 变更
 * - [applyDelete]: 应用 DELETE 变更
 * - [fetchSnapshot]: 获取完整快照
 * - [applySnapshot]: 应用快照到本地数据库
 *
 * 基类统一处理：
 * - Active commands 冲突检测
 * - 版本号比较和跳过逻辑
 * - prepareReset 的通用框架
 * - JSON 解析和错误处理
 */
abstract class AbstractSyncPullHandler(
    protected val outboxDao: OutboxCommandDao,
) : SyncPullHandler {

    protected val json = Json { ignoreUnknownKeys = true }

    final override suspend fun apply(scope: OutboxScope, change: SyncChange): Boolean {
        // 如果有未完成的 outbox commands，跳过这个变更
        if (hasActiveCommands(scope, change)) {
            return false
        }

        val current = fetchCurrent(scope, change)

        // 如果本地版本更新，跳过这个变更
        if (current != null && shouldSkipDueToVersion(current, change.aggregateVersion)) {
            return true
        }

        return when (change.operation) {
            SyncChangeOperation.UPSERT -> applyUpsert(scope, change, current)
            SyncChangeOperation.DELETE -> applyDelete(scope, change)
        }
    }

    final override suspend fun prepareReset(scope: OutboxScope): PreparedSyncReset {
        // 检查是否有未完成的 outbox commands
        val activeCount = outboxDao.countActiveForType(
            tenantId = scope.tenantId,
            userId = scope.userId,
            aggregateType = resource,
        )
        if (activeCount > 0) {
            return PreparedSyncReset { false }
        }

        // 预先获取快照（在事务外）
        val snapshot = fetchSnapshot(scope)

        // 返回一个函数，将在事务内应用快照
        return PreparedSyncReset {
            applySnapshot(scope, snapshot)
            true
        }
    }

    /**
     * 检查是否有未完成的 outbox commands 会阻塞这个变更。
     * 默认检查整个资源类型，子类可覆盖以提供更精确的检查。
     */
    protected open suspend fun hasActiveCommands(scope: OutboxScope, change: SyncChange): Boolean {
        val count = outboxDao.countActiveForAggregate(
            tenantId = scope.tenantId,
            userId = scope.userId,
            aggregateType = resource,
            aggregateId = change.aggregateId,
        )
        return count > 0
    }

    /**
     * 获取当前本地实体。
     *
     * @param scope 同步范围（租户+用户）
     * @param change 服务器变更
     * @return 本地实体，如果不存在返回 null
     */
    protected abstract suspend fun fetchCurrent(scope: OutboxScope, change: SyncChange): Any?

    /**
     * 判断是否因版本号跳过这个变更。
     *
     * @param current 当前本地实体
     * @param changeVersion 服务器变更的版本号
     * @return 如果本地版本更新返回 true
     */
    protected abstract fun shouldSkipDueToVersion(current: Any, changeVersion: Long): Boolean

    /**
     * 应用 UPSERT 变更到本地数据库。
     *
     * @param scope 同步范围（租户+用户）
     * @param change 服务器变更
     * @param current 当前本地实体（可能为 null）
     * @return 是否成功应用
     */
    protected abstract suspend fun applyUpsert(scope: OutboxScope, change: SyncChange, current: Any?): Boolean

    /**
     * 应用 DELETE 变更到本地数据库。
     *
     * @param scope 同步范围（租户+用户）
     * @param change 服务器变更
     * @return 是否成功应用
     */
    protected abstract suspend fun applyDelete(scope: OutboxScope, change: SyncChange): Boolean

    /**
     * 获取完整快照（在事务外调用）。
     *
     * @param scope 同步范围（租户+用户）
     * @return 快照数据（具体类型由子类定义）
     */
    protected abstract suspend fun fetchSnapshot(scope: OutboxScope): Any

    /**
     * 应用快照到本地数据库（在事务内调用）。
     *
     * @param scope 同步范围（租户+用户）
     * @param snapshot fetchSnapshot 返回的快照数据
     */
    protected abstract suspend fun applySnapshot(scope: OutboxScope, snapshot: Any)

    /**
     * 抛出 invalid change 异常。
     */
    protected fun invalidChange(): Nothing {
        throw DataException(
            DataError.Validation(ValidationReason.INVALID_RESPONSE),
            "Sync change is invalid or incomplete",
        )
    }

    /**
     * 抛出 invalid snapshot 异常。
     */
    protected fun invalidSnapshot(): Nothing {
        throw DataException(
            DataError.Validation(ValidationReason.INVALID_RESPONSE),
            "Sync snapshot is invalid or incomplete",
        )
    }
}

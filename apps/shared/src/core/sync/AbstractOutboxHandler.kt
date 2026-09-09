package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.sync.remote.SyncRemoteGateway
import im.hikaru.ruoyi.contracts.sync.SyncCommand
import im.hikaru.ruoyi.contracts.sync.SyncCommandBatchRequest
import im.hikaru.ruoyi.contracts.sync.SyncCommandOutcome
import im.hikaru.ruoyi.contracts.sync.SyncCommandResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * 抽象 Outbox Handler 基类，提取公共的推送逻辑。
 *
 * 子类只需实现：
 * - [aggregateType]: 聚合类型标识
 * - [supportedOperations]: 支持的操作集合
 * - [handleApplied]: 验证服务器 APPLIED 响应并返回 Completed 结果
 * - [applyCompleted]: 将成功结果应用到本地数据库（可选）
 *
 * 基类统一处理：
 * - JSON 解析
 * - 构建和提交 sync command
 * - 响应验证（commandId 匹配）
 * - CONFLICT/REJECTED 通用转换
 * - SYNC_NOT_ALLOWED 特殊处理
 */
abstract class AbstractOutboxHandler(
    protected val remote: SyncRemoteGateway,
) : OutboxCommandHandler {

    protected val json = Json { ignoreUnknownKeys = true }

    /** 聚合类型，如 "member-address" */
    abstract val aggregateType: String

    /** 支持的操作集合，如 setOf("create", "update", "delete") */
    abstract val supportedOperations: Set<String>

    final override fun supports(command: OutboxCommand): Boolean =
        command.aggregateType == aggregateType && command.operation in supportedOperations

    /**
     * 验证 command 是否有效（可选）。
     * 子类可覆盖以提供自定义验证逻辑。
     */
    protected open fun validateCommand(command: OutboxCommand): Boolean = true

    final override suspend fun push(command: OutboxCommand): OutboxPushResult {
        if (!validateCommand(command)) {
            return OutboxPushResult.Rejected(
                error = DataError.Local.SYNC_COMMAND_INVALID,
                detail = "Command validation failed",
            )
        }

        val payload = parsePayload(command) ?: return invalidPayload()

        val syncCommand = SyncCommand(
            commandId = command.commandId,
            aggregateType = command.aggregateType,
            aggregateId = command.aggregateId,
            operation = command.operation,
            payload = payload,
            baseVersion = command.baseVersion,
        )

        val response = remote.submit(
            SyncCommandBatchRequest(commands = listOf(syncCommand))
        )

        val result = response.results.firstOrNull()
        if (result == null || result.commandId != command.commandId) {
            return invalidReceipt()
        }

        return when (result.outcome) {
            SyncCommandOutcome.APPLIED -> handleApplied(command, result)
            SyncCommandOutcome.CONFLICT -> handleConflict(command, result)
            SyncCommandOutcome.REJECTED -> handleRejected(command, result)
        }
    }

    /**
     * 解析 outbox command 的 payload 为 JSON 对象。
     */
    protected open fun parsePayload(command: OutboxCommand): JsonObject? =
        runCatching {
            json.parseToJsonElement(command.payload).jsonObject
        }.getOrNull()

    /**
     * 处理 APPLIED 响应。
     * 子类需验证响应并返回 Completed 结果。
     *
     * @param command 原始 outbox command
     * @param result 服务器响应结果
     * @return Completed 结果或错误结果
     */
    protected abstract fun handleApplied(
        command: OutboxCommand,
        result: SyncCommandResult,
    ): OutboxPushResult

    /**
     * 处理 CONFLICT 响应，默认返回通用冲突结果。
     */
    protected open fun handleConflict(
        command: OutboxCommand,
        result: SyncCommandResult,
    ): OutboxPushResult.Conflict =
        OutboxPushResult.Conflict(
            error = DataError.Remote.SYNC_CONFLICT,
            detail = "Version conflict for ${command.aggregateType} ${command.aggregateId}",
            serverVersion = result.serverVersion,
            serverPayload = result.serverPayload?.toString(),
        )

    /**
     * 处理 REJECTED 响应。
     * SYNC_NOT_ALLOWED 返回 Rejected（开发期配置错误）。
     */
    protected open fun handleRejected(
        command: OutboxCommand,
        result: SyncCommandResult,
    ): OutboxPushResult.Rejected =
        OutboxPushResult.Rejected(
            error = if (result.errorCode == "SYNC_NOT_ALLOWED") {
                DataError.Remote.SYNC_NOT_ALLOWED
            } else {
                DataError.Remote.SYNC_REJECTED
            },
            detail = result.errorCode ?: "Unknown rejection reason",
        )

    /**
     * Payload 解析失败时的错误结果。
     */
    protected fun invalidPayload(): OutboxPushResult.Rejected =
        OutboxPushResult.Rejected(
            error = DataError.Local.SYNC_COMMAND_INVALID,
            detail = "Invalid JSON payload",
        )

    /**
     * 服务器响应验证失败时的错误结果。
     */
    protected fun invalidReceipt(): OutboxPushResult.Rejected =
        OutboxPushResult.Rejected(
            error = DataError.Local.SYNC_RECEIPT_INVALID,
            detail = "Invalid server response: commandId mismatch or missing result",
        )
}

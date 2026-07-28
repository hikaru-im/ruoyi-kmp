package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import kotlin.random.Random

class DefaultCommandIdGenerator(
    private val clock: AppClock,
) : CommandIdGenerator {
    override fun nextId(): String {
        val randomPart = Random.nextBytes(12).joinToString(separator = "") { byte ->
            byte.toUByte().toString(16).padStart(2, '0')
        }
        return "${clock.nowMillis()}-$randomPart"
    }
}

class OutboxCommandFactory(
    private val clock: AppClock,
    private val commandIdGenerator: CommandIdGenerator,
) {
    fun create(
        scope: OutboxScope,
        command: NewOutboxCommand,
    ): OutboxCommandEntity {
        require(command.aggregateType.isNotBlank()) { "aggregateType must not be blank" }
        require(command.operation.isNotBlank()) { "operation must not be blank" }
        val now = clock.nowMillis()
        return OutboxCommandEntity(
            commandId = commandIdGenerator.nextId(),
            tenantId = scope.tenantId,
            userId = scope.userId,
            aggregateType = command.aggregateType,
            aggregateId = command.aggregateId,
            operation = command.operation,
            payload = command.payload,
            baseVersion = command.baseVersion,
            status = OutboxStatus.Pending.storageValue,
            retryCount = 0,
            nextRetryAt = now,
            lastError = null,
            createdAt = now,
            updatedAt = now,
        )
    }
}

class ExponentialBackoff(
    private val baseDelayMillis: Long = 2_000,
    private val maxDelayMillis: Long = 5 * 60_000,
) {
    init {
        require(baseDelayMillis > 0)
        require(maxDelayMillis >= baseDelayMillis)
    }

    fun delayMillis(retryCount: Int): Long {
        val exponent = retryCount.coerceIn(0, 20)
        var delay = baseDelayMillis
        repeat(exponent) {
            delay = (delay * 2).coerceAtMost(maxDelayMillis)
        }
        return delay
    }
}

package im.hikaru.ruoyi.client.core.sync

data class OutboxCommand(
    val commandId: String,
    val tenantId: Long,
    val userId: Long,
    val aggregateType: String,
    val aggregateId: String?,
    val operation: String,
    val payload: String,
    val baseVersion: Long?,
    val status: OutboxStatus,
    val retryCount: Int,
    val nextRetryAt: Long,
    val lastError: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

data class NewOutboxCommand(
    val aggregateType: String,
    val aggregateId: String? = null,
    val operation: String,
    val payload: String,
    val baseVersion: Long? = null,
)

data class OutboxScope(
    val tenantId: Long,
    val userId: Long,
)

data class OutboxSummary(
    val pending: Long = 0,
    val running: Long = 0,
    val retrying: Long = 0,
    val rejected: Long = 0,
    val conflicted: Long = 0,
) {
    val hasUnfinishedCommands: Boolean
        get() = pending + running + retrying > 0
}

enum class OutboxStatus(val storageValue: String) {
    Pending("PENDING"),
    Running("RUNNING"),
    Retry("RETRY"),
    Rejected("REJECTED"),
    Conflict("CONFLICT"),
    Resolved("RESOLVED"),
    Completed("COMPLETED"),
    ;

    companion object {
        fun fromStorage(value: String): OutboxStatus = entries.firstOrNull { it.storageValue == value }
            ?: error("Unknown outbox status: $value")
    }
}

fun interface AppClock {
    fun nowMillis(): Long
}

fun interface CommandIdGenerator {
    fun nextId(): String
}

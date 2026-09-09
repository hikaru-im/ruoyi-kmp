package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.client.core.error.DataError

interface ScheduledSyncRunner {
    suspend fun runScheduledSync(timeoutMillis: Long = DEFAULT_SCHEDULED_SYNC_TIMEOUT_MILLIS): ScheduledSyncOutcome
}

sealed interface ScheduledSyncOutcome {
    data class Completed(val result: SyncRunResult?) : ScheduledSyncOutcome
    data object Skipped : ScheduledSyncOutcome
    data object TimedOut : ScheduledSyncOutcome
    data class Failed(val error: DataError) : ScheduledSyncOutcome {
        val shouldRetry: Boolean get() = error.isRetryableScheduledSyncFailure()
    }
}

const val DEFAULT_SCHEDULED_SYNC_TIMEOUT_MILLIS: Long = 2 * 60_000L

private fun DataError.isRetryableScheduledSyncFailure(): Boolean = when (this) {
    DataError.Remote.REQUEST_TIMEOUT,
    DataError.Remote.TOO_MANY_REQUESTS,
    DataError.Remote.NO_INTERNET,
    DataError.Remote.SERVER_ERROR,
    DataError.Remote.SERVICE_UNAVAILABLE,
    DataError.Remote.UNKNOWN,
    DataError.Connection.NOT_CONNECTED,
    DataError.Connection.MESSAGE_SEND_FAILED,
    DataError.Unknown,
    -> true

    is DataError.Api,
    is DataError.Validation,
    is DataError.Local,
    DataError.Remote.BAD_REQUEST,
    DataError.Remote.UNAUTHORIZED,
    DataError.Remote.FORBIDDEN,
    DataError.Remote.NOT_FOUND,
    DataError.Remote.CONFLICT,
    DataError.Remote.SYNC_CONFLICT,
    DataError.Remote.SYNC_NOT_ALLOWED,
    DataError.Remote.SYNC_REJECTED,
    DataError.Remote.PAYLOAD_TOO_LARGE,
    DataError.Remote.SERIALIZATION,
    DataError.Local.SYNC_COMMAND_INVALID,
    DataError.Local.SYNC_RECEIPT_INVALID,
    -> false
}

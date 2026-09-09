package im.hikaru.ruoyi.client.core.error

/**
 * Stable errors exposed by the data boundary.  Technical exceptions and wire response
 * objects must not leak into domain or presentation code.
 */
sealed interface DataError {
    enum class Remote : DataError {
        BAD_REQUEST,
        REQUEST_TIMEOUT,
        UNAUTHORIZED,
        FORBIDDEN,
        NOT_FOUND,
        CONFLICT,
        TOO_MANY_REQUESTS,
        NO_INTERNET,
        PAYLOAD_TOO_LARGE,
        SYNC_CONFLICT,
        SYNC_NOT_ALLOWED,
        SYNC_REJECTED,
        SERVER_ERROR,
        SERVICE_UNAVAILABLE,
        SERIALIZATION,
        UNKNOWN,
    }

    enum class Local : DataError {
        DISK_FULL,
        NOT_FOUND,
        SYNC_COMMAND_INVALID,
        SYNC_RECEIPT_INVALID,
        UNKNOWN,
    }

    enum class Connection : DataError {
        NOT_CONNECTED,
        MESSAGE_SEND_FAILED,
    }

    /** A successful HTTP response carrying an application-level error code. */
    data class Api(
        val code: Int?,
        val serverMessage: String? = null,
    ) : DataError

    data class Validation(
        val reason: ValidationReason,
    ) : DataError

    data object Unknown : DataError
}

enum class ValidationReason {
    TENANT_REQUIRED,
    AUTHENTICATION_REQUIRED,
    USER_REQUIRED,
    INVALID_RESPONSE,
    INVALID_ARGUMENT,
}

/** Stable, non-localized text for logs and persisted sync diagnostics only. */
fun DataError.diagnosticCode(): String = when (this) {
    is DataError.Api -> "api.${code ?: "unknown"}"
    is DataError.Validation -> "validation.${reason.name}"
    is DataError.Remote -> "remote.$name"
    is DataError.Local -> "local.$name"
    is DataError.Connection -> "connection.$name"
    DataError.Unknown -> "unknown"
}

open class DataException(
    val error: DataError,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message ?: error.diagnosticCode(), cause)

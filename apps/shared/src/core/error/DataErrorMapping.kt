package im.hikaru.ruoyi.client.core.error

import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/**
 * Converts infrastructure exceptions to the small error vocabulary used by repositories.
 * Cancellation is deliberately rethrown so structured concurrency keeps working.
 */
fun Throwable.toDataError(): DataError {
    if (this is CancellationException) throw this
    return when (this) {
        is DataException -> error
        is HttpRequestTimeoutException -> DataError.Remote.REQUEST_TIMEOUT
        is UnresolvedAddressException -> DataError.Remote.NO_INTERNET
        is SerializationException,
        is NoTransformationFoundException,
        -> DataError.Remote.SERIALIZATION
        else -> classifyByCauseChain()
    }
}

private fun Throwable.classifyByCauseChain(): DataError {
    val failures = generateSequence(this as Throwable?) { it.cause }.toList()
    val typeNames = failures.mapNotNull { it::class.simpleName }
    val messages = failures.mapNotNull { it.message }

    if (typeNames.any { it in timeoutExceptionNames }) {
        return DataError.Remote.REQUEST_TIMEOUT
    }
    if (typeNames.any { it in networkExceptionNames } || messages.any(String::looksLikeNetworkFailure)) {
        return DataError.Remote.NO_INTERNET
    }
    if (messages.any(String::looksLikeDiskFull)) {
        return DataError.Local.DISK_FULL
    }
    if (typeNames.any { it.contains("SQLite") || it.contains("Room") }) {
        return DataError.Local.UNKNOWN
    }
    return DataError.Remote.UNKNOWN
}

private fun String.looksLikeNetworkFailure(): Boolean =
    contains("Failed to fetch", ignoreCase = true) ||
        contains("Network is unreachable", ignoreCase = true) ||
        contains("Unable to resolve host", ignoreCase = true) ||
        contains("Network request failed", ignoreCase = true)

private fun String.looksLikeDiskFull(): Boolean =
    contains("SQLITE_FULL", ignoreCase = true) ||
        contains("database or disk is full", ignoreCase = true) ||
        contains("no space left on device", ignoreCase = true)

private val timeoutExceptionNames = setOf(
    "SocketTimeoutException",
    "ConnectTimeoutException",
)

private val networkExceptionNames = setOf(
    "UnknownHostException",
    "ConnectException",
    "NoRouteToHostException",
)

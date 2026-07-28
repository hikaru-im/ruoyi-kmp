package im.hikaru.ruoyi.client.core.network

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.Result as DataResult
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.contracts.common.ApiResult
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse

@PublishedApi
internal fun <T> ApiResult<T>.requireData(): T {
    requireSuccess()
    return data ?: throw AppApiException(
        code = code,
        message = msg ?: "API response did not include data",
        error = DataError.Validation(ValidationReason.INVALID_RESPONSE),
    )
}

internal fun <T> ApiResult<T>.requireSuccess() {
    if (!isSuccess) {
        throw AppApiException(
            code = code,
            message = msg ?: "App API request failed",
            error = DataError.Api(code, msg),
        )
    }
}

internal fun <T> ApiResult<T>.toDataResult(): DataResult<T, DataError> {
    if (!isSuccess) return DataResult.Failure(DataError.Api(code, msg))
    val value = data ?: return DataResult.Failure(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
    )
    return DataResult.Success(value)
}

/** Decode an App API envelope after mapping non-2xx HTTP responses to stable data errors. */
internal suspend inline fun <reified T> HttpResponse.requireApiData(): T {
    val statusCode = status.value
    if (statusCode !in 200..299) {
        throw AppApiException(
            code = statusCode,
            message = "HTTP request failed with status $statusCode",
            error = statusCode.toDataError(),
        )
    }
    return body<ApiResult<T>>().requireData()
}

@PublishedApi
internal fun Int.toDataError(): DataError = when (this) {
    400 -> DataError.Remote.BAD_REQUEST
    401 -> DataError.Remote.UNAUTHORIZED
    403 -> DataError.Remote.FORBIDDEN
    404 -> DataError.Remote.NOT_FOUND
    408 -> DataError.Remote.REQUEST_TIMEOUT
    409 -> DataError.Remote.CONFLICT
    413 -> DataError.Remote.PAYLOAD_TOO_LARGE
    429 -> DataError.Remote.TOO_MANY_REQUESTS
    in 500..599 -> when (this) {
        503 -> DataError.Remote.SERVICE_UNAVAILABLE
        else -> DataError.Remote.SERVER_ERROR
    }
    else -> DataError.Remote.UNKNOWN
}

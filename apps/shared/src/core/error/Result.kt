package im.hikaru.ruoyi.client.core.error

/** Lightweight result used at data and domain boundaries. */
sealed interface Result<out D, out E : DataError> {
    data class Success<out D>(val data: D) : Result<D, Nothing>

    data class Failure<out E : DataError>(val error: E) : Result<Nothing, E>
}

inline fun <T, E : DataError, R> Result<T, E>.map(map: (T) -> R): Result<R, E> = when (this) {
    is Result.Failure -> Result.Failure(error)
    is Result.Success -> Result.Success(map(data))
}

inline fun <T, E : DataError> Result<T, E>.onSuccess(action: (T) -> Unit): Result<T, E> = when (this) {
    is Result.Failure -> this
    is Result.Success -> {
        action(data)
        this
    }
}

inline fun <T, E : DataError> Result<T, E>.onFailure(action: (E) -> Unit): Result<T, E> = when (this) {
    is Result.Failure -> {
        action(error)
        this
    }
    is Result.Success -> this
}

fun <T, E : DataError> Result<T, E>.asEmptyResult(): EmptyResult<E> = map { }

typealias EmptyResult<E> = Result<Unit, E>


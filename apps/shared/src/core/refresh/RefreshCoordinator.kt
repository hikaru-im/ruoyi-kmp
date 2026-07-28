package im.hikaru.ruoyi.client.core.refresh

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock

fun interface RefreshClock {
    fun nowMillis(): Long
}

sealed interface RefreshAttempt<out T> {
    data class Updated<out T>(val value: T) : RefreshAttempt<T>

    data object Skipped : RefreshAttempt<Nothing>
}

/**
 * Serializes refreshes per cache key and records a successful refresh timestamp. Calls for
 * different tenants/users remain independent; concurrent calls for the same key collapse into
 * one operation and the followers observe [RefreshAttempt.Skipped].
 */
class KeyedRefreshCoordinator<K>(
    private val clock: RefreshClock = RefreshClock { Clock.System.now().toEpochMilliseconds() },
) {
    private class Entry {
        var lastSuccessfulAt: Long? = null
        var inFlight: CompletableDeferred<Unit>? = null
    }

    private val entriesMutex = Mutex()
    private val entries = mutableMapOf<K, Entry>()

    suspend fun <T> run(
        key: K,
        force: Boolean = false,
        ttlMillis: Long,
        operation: suspend () -> T,
    ): RefreshAttempt<T> {
        require(ttlMillis >= 0) { "ttlMillis must not be negative" }

        val decision = entriesMutex.withLock {
            val entry = entries.getOrPut(key) { Entry() }
            entry.inFlight?.let { return@withLock RefreshDecision.Await(it) }

            val now = clock.nowMillis()
            val lastSuccessfulAt = entry.lastSuccessfulAt
            val isFresh = !force && lastSuccessfulAt != null &&
                now >= lastSuccessfulAt && now - lastSuccessfulAt < ttlMillis
            if (isFresh) {
                return@withLock RefreshDecision.Skip
            }

            val completion = CompletableDeferred<Unit>()
            entry.inFlight = completion
            RefreshDecision.Execute(entry, completion)
        }

        return when (decision) {
            is RefreshDecision.Await -> {
                decision.completion.await()
                RefreshAttempt.Skipped
            }

            is RefreshDecision.Execute -> execute(
                entry = decision.entry,
                completion = decision.completion,
                operation = operation,
            )

            RefreshDecision.Skip -> RefreshAttempt.Skipped
        }
    }

    private suspend fun <T> execute(
        entry: Entry,
        completion: CompletableDeferred<Unit>,
        operation: suspend () -> T,
    ): RefreshAttempt<T> {
        try {
            val value = operation()
            entriesMutex.withLock {
                entry.lastSuccessfulAt = clock.nowMillis()
                if (entry.inFlight === completion) entry.inFlight = null
            }
            completion.complete(Unit)
            return RefreshAttempt.Updated(value)
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                entriesMutex.withLock {
                    if (entry.inFlight === completion) entry.inFlight = null
                }
                completion.completeExceptionally(failure)
            }
            throw failure
        }
    }

    suspend fun invalidate(key: K) {
        entriesMutex.withLock { entries[key]?.lastSuccessfulAt = null }
    }

    suspend fun clear() {
        entriesMutex.withLock {
            entries.entries.removeAll { (_, entry) ->
                if (entry.inFlight == null) true else {
                    entry.lastSuccessfulAt = null
                    false
                }
            }
        }
    }

    private sealed interface RefreshDecision {
        data class Await(val completion: CompletableDeferred<Unit>) : RefreshDecision

        data class Execute(
            val entry: Entry,
            val completion: CompletableDeferred<Unit>,
        ) : RefreshDecision

        data object Skip : RefreshDecision
    }
}

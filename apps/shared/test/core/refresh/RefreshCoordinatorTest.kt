package im.hikaru.ruoyi.client.core.refresh

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class RefreshCoordinatorTest {
    @Test
    fun skipsFreshKeyAndForceBypassesTtl() = runBlocking {
        val clock = FakeRefreshClock()
        val coordinator = KeyedRefreshCoordinator<String>(clock)
        var calls = 0

        val first = coordinator.run("profile", ttlMillis = 1_000) { ++calls }
        val second = coordinator.run("profile", ttlMillis = 1_000) { ++calls }
        val forced = coordinator.run("profile", force = true, ttlMillis = 1_000) { ++calls }

        assertIs<RefreshAttempt.Updated<Int>>(first)
        assertIs<RefreshAttempt.Skipped>(second)
        assertIs<RefreshAttempt.Updated<Int>>(forced)
        assertEquals(2, calls)
    }

    @Test
    fun concurrentCallsForSameKeyShareOneRefresh() = runBlocking {
        val coordinator = KeyedRefreshCoordinator<String>()
        val operationStarted = CompletableDeferred<Unit>()
        val releaseOperation = CompletableDeferred<Unit>()
        var calls = 0

        val first = async {
            coordinator.run("levels", ttlMillis = 60_000) {
                calls += 1
                operationStarted.complete(Unit)
                releaseOperation.await()
            }
        }
        operationStarted.await()
        val second = async {
            coordinator.run("levels", ttlMillis = 60_000) { calls += 1 }
        }
        yield()
        releaseOperation.complete(Unit)

        assertIs<RefreshAttempt.Updated<Unit>>(first.await())
        assertIs<RefreshAttempt.Skipped>(second.await())
        assertEquals(1, calls)
    }

    @Test
    fun concurrentForcedCallsShareOneRefresh() = runBlocking {
        val coordinator = KeyedRefreshCoordinator<String>()
        val operationStarted = CompletableDeferred<Unit>()
        val releaseOperation = CompletableDeferred<Unit>()
        var calls = 0

        val first = async {
            coordinator.run("profile", force = true, ttlMillis = 60_000) {
                calls += 1
                operationStarted.complete(Unit)
                releaseOperation.await()
            }
        }
        operationStarted.await()
        val second = async {
            coordinator.run("profile", force = true, ttlMillis = 60_000) { calls += 1 }
        }
        yield()
        releaseOperation.complete(Unit)

        assertIs<RefreshAttempt.Updated<Unit>>(first.await())
        assertIs<RefreshAttempt.Skipped>(second.await())
        assertEquals(1, calls)
    }

    @Test
    fun concurrentCallsObserveTheSameFailureAndDoNotMarkKeyFresh() = runBlocking {
        supervisorScope {
            val coordinator = KeyedRefreshCoordinator<String>()
            val operationStarted = CompletableDeferred<Unit>()
            val releaseOperation = CompletableDeferred<Unit>()
            var calls = 0

            val first = async {
                coordinator.run("levels", ttlMillis = 60_000) {
                    calls += 1
                    operationStarted.complete(Unit)
                    releaseOperation.await()
                    error("refresh failed")
                }
            }
            operationStarted.await()
            val second = async {
                coordinator.run("levels", ttlMillis = 60_000) { calls += 1 }
            }
            yield()
            releaseOperation.complete(Unit)

            assertFailsWith<IllegalStateException> { first.await() }
            assertFailsWith<IllegalStateException> { second.await() }
            assertEquals(1, calls)

            assertIs<RefreshAttempt.Updated<Int>>(
                coordinator.run("levels", ttlMillis = 60_000) { ++calls },
            )
            assertEquals(2, calls)
        }
    }

    @Test
    fun leaderCancellationReleasesWaitersAndAllowsRetry() = runBlocking {
        supervisorScope {
            val coordinator = KeyedRefreshCoordinator<String>()
            val operationStarted = CompletableDeferred<Unit>()

            val first = async {
                coordinator.run("profile", ttlMillis = 60_000) {
                    operationStarted.complete(Unit)
                    awaitCancellation()
                }
            }
            operationStarted.await()
            val second = async {
                coordinator.run("profile", ttlMillis = 60_000) { error("must not run") }
            }
            yield()
            first.cancel(CancellationException("test cancellation"))

            assertFailsWith<CancellationException> { first.await() }
            assertFailsWith<CancellationException> { second.await() }
            assertIs<RefreshAttempt.Updated<Int>>(
                coordinator.run("profile", ttlMillis = 60_000) { 1 },
            )
        }
        Unit
    }
}

private class FakeRefreshClock : RefreshClock {
    var now: Long = 1_000

    override fun nowMillis(): Long = now
}

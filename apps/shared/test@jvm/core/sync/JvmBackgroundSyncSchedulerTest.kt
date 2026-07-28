package im.hikaru.ruoyi.client.core.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class JvmBackgroundSyncSchedulerTest {
    @Test
    fun startsOnceRunsPeriodicallyAndStopsCleanly() = runTest {
        val runner = CountingScheduledSyncRunner()
        val scheduler = JvmBackgroundSyncScheduler(
            syncRunner = runner,
            applicationScope = backgroundScope,
            intervalMillis = 1_000,
        )

        scheduler.start()
        scheduler.start()
        runCurrent()
        advanceTimeBy(999)
        runCurrent()
        assertEquals(0, runner.runCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, runner.runCount)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2, runner.runCount)

        scheduler.stop()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(2, runner.runCount)
    }
}

private class CountingScheduledSyncRunner : ScheduledSyncRunner {
    var runCount: Int = 0
        private set

    override suspend fun runScheduledSync(timeoutMillis: Long): ScheduledSyncOutcome {
        runCount += 1
        return ScheduledSyncOutcome.Completed(result = null)
    }
}

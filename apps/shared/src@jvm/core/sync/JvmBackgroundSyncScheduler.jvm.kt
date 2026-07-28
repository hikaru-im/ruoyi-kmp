package im.hikaru.ruoyi.client.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class JvmBackgroundSyncScheduler(
    private val syncRunner: ScheduledSyncRunner,
    private val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val intervalMillis: Long = DEFAULT_JVM_SYNC_INTERVAL_MILLIS,
) {
    private var job: Job? = null

    init {
        require(intervalMillis > 0)
    }

    fun start() {
        if (job?.isActive == true) return
        job = applicationScope.launch {
            while (isActive) {
                delay(intervalMillis)
                try {
                    syncRunner.runScheduledSync()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

const val DEFAULT_JVM_SYNC_INTERVAL_MILLIS: Long = 15 * 60_000L

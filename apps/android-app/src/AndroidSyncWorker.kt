package im.hikaru.ruoyi.app

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncOutcome
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncRunner
import java.util.concurrent.TimeUnit

internal class AndroidSyncWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
    private val syncRunner: ScheduledSyncRunner,
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result = when (val outcome = syncRunner.runScheduledSync()) {
        is ScheduledSyncOutcome.Completed,
        ScheduledSyncOutcome.Skipped,
        -> Result.success()

        ScheduledSyncOutcome.TimedOut -> Result.retry()
        is ScheduledSyncOutcome.Failed -> if (outcome.shouldRetry) Result.retry() else Result.success()
    }
}

internal class AndroidSyncWorkerFactory(
    private val syncRunner: () -> ScheduledSyncRunner,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = if (workerClassName == AndroidSyncWorker::class.java.name) {
        AndroidSyncWorker(appContext, workerParameters, syncRunner())
    } else {
        null
    }
}

internal object AndroidSyncWorkScheduler {
    private const val UNIQUE_PERIODIC_WORK_NAME = "ruoyi-app-sync"
    private const val UNIQUE_PUSH_WORK_NAME = "ruoyi-app-sync-push"
    private const val REPEAT_INTERVAL_MINUTES = 15L

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequest.Builder(
            AndroidSyncWorker::class.java,
            REPEAT_INTERVAL_MINUTES,
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun scheduleImmediate(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_PUSH_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            createImmediateSyncWorkRequest(),
        )
    }
}

internal fun createImmediateSyncWorkRequest(): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<AndroidSyncWorker>()
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build(),
        )
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build()

internal fun createWorkManagerConfiguration(
    workerFactory: WorkerFactory,
): Configuration = Configuration.Builder()
    .setWorkerFactory(workerFactory)
    .build()

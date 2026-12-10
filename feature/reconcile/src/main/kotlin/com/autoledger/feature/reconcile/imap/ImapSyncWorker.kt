package com.autoledger.feature.reconcile.imap

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * 本地定时 IMAP 对账邮件拉取 Worker（WorkManager）：
 * 仅在联网时运行，失败后自动退避重试。
 */
@HiltWorker
class ImapSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncClient: ImapEmailSyncClient,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val outcome = syncClient.syncNow()
        return outcome.fold(
            onSuccess = { summary ->
                Result.success(
                    workDataOf(
                        KEY_FETCHED to summary.messagesFetched,
                        KEY_CREATED to summary.createdCount,
                        KEY_MERGED to summary.mergedCount,
                        KEY_SETTLED to summary.settledPreAuthCount,
                    )
                )
            },
            onFailure = { err ->
                if (runAttemptCount < 3) Result.retry() else Result.failure(workDataOf(KEY_ERROR to (err.message ?: "IMAP sync failed")))
            },
        )
    }

    companion object {
        const val UNIQUE_PERIODIC_WORK_NAME = "autoledger_imap_periodic_sync"
        const val KEY_FETCHED = "fetched"
        const val KEY_CREATED = "created"
        const val KEY_MERGED = "merged"
        const val KEY_SETTLED = "settled"
        const val KEY_ERROR = "error"

        fun schedulePeriodic(context: Context, intervalHours: Long = 6L) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<ImapSyncWorker>(
                repeatInterval = intervalHours.coerceAtLeast(1L),
                repeatIntervalTimeUnit = TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        }

        fun enqueueOneTimeNow(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<ImapSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}

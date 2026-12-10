package com.autoledger.feature.ui.backup

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class WebDavBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val backupClient: WebDavBackupClient,
    private val configStore: WebDavConfigStore,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!configStore.loadConfig().enabled) return Result.success()
        return backupClient.uploadEncryptedBackup().fold(
            onSuccess = { fileName -> Result.success(workDataOf("file" to fileName)) },
            onFailure = { err ->
                if (runAttemptCount < 3) Result.retry() else Result.failure(workDataOf("error" to (err.message ?: "backup failed")))
            },
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "autoledger_webdav_periodic_backup"

        fun schedulePeriodic(context: Context, intervalHours: Long = 24L) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build()
            val req = PeriodicWorkRequestBuilder<WebDavBackupWorker>(
                repeatInterval = intervalHours.coerceAtLeast(6L),
                repeatIntervalTimeUnit = TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}

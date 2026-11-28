package com.maniramesh.beacon.internal.upload

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.maniramesh.beacon.Beacon
import com.maniramesh.beacon.UploadResult
import com.maniramesh.beacon.internal.pipeline.UploadScheduler
import java.util.concurrent.TimeUnit

/**
 * Drains the queue in the background. WorkManager waits for a network
 * connection, survives process death and backs off on failure, so uploads
 * eventually go out even if the app is killed right after an event.
 */
internal class UploadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Beacon is initialised in Application.onCreate, which runs before any worker.
        val pipeline = Beacon.pipelineOrNull() ?: return Result.success()

        return when (pipeline.uploadPending()) {
            UploadResult.Success, is UploadResult.Rejected -> Result.success()
            // Events stay on disk either way; giving up here only stops this chain of retries.
            UploadResult.Retry -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}

internal class WorkManagerUploadScheduler(context: Context) : UploadScheduler {

    private val appContext = context.applicationContext

    override fun scheduleUpload() {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()

        // KEEP: if an upload is already pending or running it will drain the
        // whole queue anyway, including events added after it was scheduled.
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val UNIQUE_WORK_NAME = "beacon-upload"
        const val BACKOFF_SECONDS = 30L
    }
}

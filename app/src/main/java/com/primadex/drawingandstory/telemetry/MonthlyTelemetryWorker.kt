package com.primadex.drawingandstory.telemetry

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager job checking every 12h whether a month has ended
 * (or is on the final night of the month) and automatically pushing queued
 * monthly analytics, device metrics, and error/crash logs to MongoDB.
 */
class MonthlyTelemetryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val forceNow = inputData.getBoolean(KEY_FORCE_NOW, false)
        val pending = InkMotionTelemetry.getBucketsReadyToUpload(applicationContext, forceCurrentMonth = forceNow)
        if (pending.isEmpty()) return@withContext Result.success()

        var allOk = true
        for (bucket in pending) {
            val ok = MongoLogUploader.uploadBucket(bucket)
            if (ok) {
                InkMotionTelemetry.markMonthUploaded(applicationContext, bucket.monthKey)
            } else {
                allOk = false
            }
        }
        if (allOk) Result.success() else Result.retry()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "inkmotion_monthly_log_sync"
        private const val ONETIME_WORK_NAME = "inkmotion_monthly_log_sync_now"
        private const val KEY_FORCE_NOW = "force_now"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<MonthlyTelemetryWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun syncNow(context: Context, forceCurrentMonth: Boolean = true) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<MonthlyTelemetryWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_FORCE_NOW to forceCurrentMonth))
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                ONETIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}

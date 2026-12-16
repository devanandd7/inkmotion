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
        val syncProfileOnly = inputData.getBoolean(KEY_SYNC_PROFILE_ONLY, false)
        if (syncProfileOnly) {
            val uid = inputData.getString(KEY_CLERK_UID).orEmpty()
            if (uid.isBlank()) return@withContext Result.success()
            val ok = MongoLogUploader.upsertUserProfile(
                context = applicationContext,
                clerkUserId = uid,
                email = inputData.getString(KEY_CLERK_EMAIL),
                phoneNumber = inputData.getString(KEY_CLERK_PHONE),
                fullName = inputData.getString(KEY_CLERK_NAME),
                username = inputData.getString(KEY_CLERK_USERNAME),
                imageUrl = inputData.getString(KEY_CLERK_IMAGE),
                authMethod = inputData.getString(KEY_CLERK_AUTH_METHOD)
            )
            return@withContext if (ok) Result.success() else Result.retry()
        }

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
        private const val USER_PROFILE_WORK_NAME = "inkmotion_user_profile_sync"
        private const val KEY_FORCE_NOW = "force_now"
        private const val KEY_SYNC_PROFILE_ONLY = "sync_profile_only"
        private const val KEY_CLERK_UID = "clerk_uid"
        private const val KEY_CLERK_EMAIL = "clerk_email"
        private const val KEY_CLERK_PHONE = "clerk_phone"
        private const val KEY_CLERK_NAME = "clerk_name"
        private const val KEY_CLERK_USERNAME = "clerk_username"
        private const val KEY_CLERK_IMAGE = "clerk_image"
        private const val KEY_CLERK_AUTH_METHOD = "clerk_auth_method"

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

        fun syncUserProfileNow(
            context: Context,
            clerkUserId: String,
            email: String?,
            phoneNumber: String?,
            fullName: String?,
            username: String?,
            imageUrl: String?,
            authMethod: String?
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<MonthlyTelemetryWorker>()
                .setConstraints(constraints)
                .setInputData(
                    workDataOf(
                        KEY_SYNC_PROFILE_ONLY to true,
                        KEY_CLERK_UID to clerkUserId,
                        KEY_CLERK_EMAIL to email,
                        KEY_CLERK_PHONE to phoneNumber,
                        KEY_CLERK_NAME to fullName,
                        KEY_CLERK_USERNAME to username,
                        KEY_CLERK_IMAGE to imageUrl,
                        KEY_CLERK_AUTH_METHOD to authMethod
                    )
                )
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                USER_PROFILE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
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

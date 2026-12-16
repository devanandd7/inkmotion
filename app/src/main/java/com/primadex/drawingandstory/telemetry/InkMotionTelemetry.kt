package com.primadex.drawingandstory.telemetry

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.primadex.drawingandstory.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class BatterySnapshot(
    val timestampMs: Long,
    val percentage: Int,
    val isCharging: Boolean
)

data class BrightnessSnapshot(
    val timestampMs: Long,
    val level255: Int,
    val percent: Int
)

data class LocationSnapshot(
    val status: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val provider: String? = null,
    val timezone: String,
    val locale: String,
    val capturedAtMs: Long
)

data class FilePermissionSnapshot(
    val sdkInt: Int,
    val hasManageExternalStorage: Boolean,
    val hasReadMediaVideo: Boolean,
    val hasWriteExternalStorage: Boolean,
    val scopedMediaStoreReady: Boolean
)

data class FileSavingStats(
    val exportAttempts: Int = 0,
    val exportSuccesses: Int = 0,
    val exportFailures: Int = 0,
    val totalBytesSaved: Long = 0L,
    val totalExportDurationMs: Long = 0L
) {
    val savingSuccessRatePercent: Double
        get() = if (exportAttempts <= 0) 0.0 else (exportSuccesses * 100.0) / exportAttempts
    val avgExportDurationMs: Long
        get() = if (exportSuccesses <= 0) 0L else totalExportDurationMs / exportSuccesses
}

data class AppWorkingStats(
    val videosGenerated: Int = 0,
    val chatReplies: Int = 0,
    val demosLoaded: Int = 0,
    val retriesCount: Int = 0,
    val queryEditsCount: Int = 0,
    val totalGenerationLatencyMs: Long = 0L,
    val generationLatencySamples: Int = 0
) {
    val avgGenerationLatencyMs: Long
        get() = if (generationLatencySamples <= 0) 0L else totalGenerationLatencyMs / generationLatencySamples
}

data class ActivityEvent(
    val timestampMs: Long,
    val action: String,
    val details: String
)

data class ErrorCrashEvent(
    val timestampMs: Long,
    val isFatalCrash: Boolean,
    val source: String,
    val message: String,
    val stackTraceSnippet: String? = null
)

data class MonthlyTelemetryBucket(
    val monthKey: String,
    val installId: String,
    val clerkUserId: String? = null,
    val clerkUserEmail: String? = null,
    val clerkPhoneNumber: String? = null,
    val clerkFullName: String? = null,
    val clerkUsername: String? = null,
    val clerkImageUrl: String? = null,
    val authMethod: String? = null,
    val appVersionName: String,
    val appVersionCode: Int,
    val deviceModel: String,
    val androidVersion: String,
    val appOpenTimesMs: List<Long> = emptyList(),
    val appCloseTimesMs: List<Long> = emptyList(),
    val sessionCount: Int = 0,
    val totalOpenDurationMs: Long = 0L,
    val batterySamples: List<BatterySnapshot> = emptyList(),
    val brightnessSamples: List<BrightnessSnapshot> = emptyList(),
    val latestLocation: LocationSnapshot? = null,
    val latestFilePermissions: FilePermissionSnapshot? = null,
    val fileSavingStats: FileSavingStats = FileSavingStats(),
    val appWorkingStats: AppWorkingStats = AppWorkingStats(),
    val activityLogs: List<ActivityEvent> = emptyList(),
    val errorAndCrashLogs: List<ErrorCrashEvent> = emptyList(),
    val uploaded: Boolean = false,
    val uploadedAtMs: Long? = null
)

/**
 * Thread-safe persistent monthly analytics, environment, working metrics, and crash store.
 * Buffers events per `yyyy-MM` locally in `filesDir/inkmotion_monthly_telemetry_v1.json`
 * and flushes completed months (end-of-month) to MongoDB via [MonthlyTelemetryWorker].
 */
object InkMotionTelemetry {

    private const val PREFS_NAME = "inkmotion_telemetry_prefs"
    private const val KEY_INSTALL_ID = "install_id"
    private const val KEY_PENDING_CRASH = "pending_fatal_crash_json"
    private const val KEY_CLERK_UID = "clerk_user_id"
    private const val KEY_CLERK_EMAIL = "clerk_user_email"
    private const val KEY_CLERK_PHONE = "clerk_user_phone"
    private const val KEY_CLERK_NAME = "clerk_user_name"
    private const val KEY_CLERK_USERNAME = "clerk_user_username"
    private const val KEY_CLERK_IMAGE = "clerk_user_image"
    private const val KEY_CLERK_AUTH_METHOD = "clerk_auth_method"
    private const val FILE_NAME = "inkmotion_monthly_telemetry_v1.json"

    private val lock = Any()
    private val gson: Gson = GsonBuilder().create()

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var activeSessionStartMs: Long = 0L
    @Volatile
    private var crashHandlerInstalled: Boolean = false

    fun init(context: Context) {
        appContext = context.applicationContext
        flushPendingCrashFromPrefs(context.applicationContext)
    }

    fun getInstallId(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_INSTALL_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_INSTALL_ID, it).apply()
        }
    }

    fun updateSignedInUser(
        userId: String?,
        email: String?,
        phoneNumber: String? = null,
        fullName: String? = null,
        username: String? = null,
        imageUrl: String? = null,
        authMethod: String? = null
    ) {
        val ctx = appContext ?: return
        synchronized(lock) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_CLERK_UID, userId)
                .putString(KEY_CLERK_EMAIL, email)
                .putString(KEY_CLERK_PHONE, phoneNumber)
                .putString(KEY_CLERK_NAME, fullName)
                .putString(KEY_CLERK_USERNAME, username)
                .putString(KEY_CLERK_IMAGE, imageUrl)
                .putString(KEY_CLERK_AUTH_METHOD, authMethod)
                .apply()
            val buckets = loadBucketsLocked(ctx).toMutableMap()
            val mKey = currentMonthKey()
            val cur = buckets[mKey] ?: newBucketLocked(ctx, mKey)
            buckets[mKey] = cur.copy(
                clerkUserId = userId ?: cur.clerkUserId,
                clerkUserEmail = email ?: cur.clerkUserEmail,
                clerkPhoneNumber = phoneNumber ?: cur.clerkPhoneNumber,
                clerkFullName = fullName ?: cur.clerkFullName,
                clerkUsername = username ?: cur.clerkUsername,
                clerkImageUrl = imageUrl ?: cur.clerkImageUrl,
                authMethod = authMethod ?: cur.authMethod
            )
            saveBucketsLocked(ctx, buckets)
        }
    }

    fun installCrashHandler(context: Context) {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val ctx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val event = ErrorCrashEvent(
                    timestampMs = System.currentTimeMillis(),
                    isFatalCrash = true,
                    source = "UncaughtException:${thread.name}",
                    message = throwable.message ?: throwable.javaClass.simpleName,
                    stackTraceSnippet = throwable.stackTraceToString().take(1500)
                )
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PENDING_CRASH, gson.toJson(event))
                    .commit()
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun onAppForeground() {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        activeSessionStartMs = now
        val battery = captureBattery(ctx, now)
        val brightness = captureBrightness(ctx, now)
        val location = captureLocation(ctx, now)
        val perms = captureFilePermissions(ctx)

        mutateCurrentBucket(ctx) { b ->
            b.copy(
                appOpenTimesMs = (b.appOpenTimesMs + now).takeLast(300),
                sessionCount = b.sessionCount + 1,
                batterySamples = (b.batterySamples + battery).takeLast(200),
                brightnessSamples = (b.brightnessSamples + brightness).takeLast(200),
                latestLocation = location,
                latestFilePermissions = perms,
                activityLogs = (b.activityLogs + ActivityEvent(now, "app_open", "battery=${battery.percentage}%, brightness=${brightness.percent}%")).takeLast(450)
            )
        }
    }

    fun onAppBackground() {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        val start = activeSessionStartMs
        val duration = if (start in 1 until now) now - start else 0L
        activeSessionStartMs = 0L

        mutateCurrentBucket(ctx) { b ->
            b.copy(
                appCloseTimesMs = (b.appCloseTimesMs + now).takeLast(300),
                totalOpenDurationMs = b.totalOpenDurationMs + duration,
                activityLogs = (b.activityLogs + ActivityEvent(now, "app_close", "durationMs=$duration")).takeLast(450)
            )
        }
    }

    fun trackActivity(action: String, details: String = "") {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        mutateCurrentBucket(ctx) { b ->
            b.copy(
                activityLogs = (b.activityLogs + ActivityEvent(now, action, details.take(240))).takeLast(450)
            )
        }
    }

    fun trackWorkingGeneration(
        isVideo: Boolean,
        latencyMs: Long,
        modelId: String,
        isDemo: Boolean = false
    ) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        mutateCurrentBucket(ctx) { b ->
            val w = b.appWorkingStats
            val updatedW = w.copy(
                videosGenerated = w.videosGenerated + if (isVideo && !isDemo) 1 else 0,
                chatReplies = w.chatReplies + if (!isVideo && !isDemo) 1 else 0,
                demosLoaded = w.demosLoaded + if (isDemo) 1 else 0,
                totalGenerationLatencyMs = w.totalGenerationLatencyMs + if (!isDemo) latencyMs.coerceAtLeast(0L) else 0L,
                generationLatencySamples = w.generationLatencySamples + if (!isDemo) 1 else 0
            )
            val label = when {
                isDemo -> "demo_loaded"
                isVideo -> "video_generated"
                else -> "chat_replied"
            }
            b.copy(
                appWorkingStats = updatedW,
                activityLogs = (b.activityLogs + ActivityEvent(now, label, "model=$modelId, latencyMs=$latencyMs")).takeLast(450)
            )
        }
    }

    fun trackRetryOrEdit(isEdit: Boolean) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        mutateCurrentBucket(ctx) { b ->
            val w = b.appWorkingStats
            b.copy(
                appWorkingStats = w.copy(
                    retriesCount = w.retriesCount + if (!isEdit) 1 else 0,
                    queryEditsCount = w.queryEditsCount + if (isEdit) 1 else 0
                ),
                activityLogs = (b.activityLogs + ActivityEvent(now, if (isEdit) "query_edited" else "retry_clicked", "")).takeLast(450)
            )
        }
    }

    fun trackFileSaveAttempt(success: Boolean, bytesSaved: Long, exportDurationMs: Long, details: String = "") {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        mutateCurrentBucket(ctx) { b ->
            val fs = b.fileSavingStats
            val updated = fs.copy(
                exportAttempts = fs.exportAttempts + 1,
                exportSuccesses = fs.exportSuccesses + if (success) 1 else 0,
                exportFailures = fs.exportFailures + if (!success) 1 else 0,
                totalBytesSaved = fs.totalBytesSaved + if (success) bytesSaved.coerceAtLeast(0L) else 0L,
                totalExportDurationMs = fs.totalExportDurationMs + if (success) exportDurationMs.coerceAtLeast(0L) else 0L
            )
            b.copy(
                fileSavingStats = updated,
                latestFilePermissions = captureFilePermissions(ctx),
                activityLogs = (b.activityLogs + ActivityEvent(now, "video_exported", "success=$success, bytes=$bytesSaved, $details")).takeLast(450)
            )
        }
    }

    fun trackError(source: String, message: String, throwable: Throwable? = null) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        val ev = ErrorCrashEvent(
            timestampMs = now,
            isFatalCrash = false,
            source = source.take(80),
            message = message.take(400),
            stackTraceSnippet = throwable?.stackTraceToString()?.take(800)
        )
        mutateCurrentBucket(ctx) { b ->
            b.copy(
                errorAndCrashLogs = (b.errorAndCrashLogs + ev).takeLast(120)
            )
        }
    }

    fun getCurrentMonthSummary(context: Context): Pair<Int, Int> {
        synchronized(lock) {
            val buckets = loadBucketsLocked(context.applicationContext)
            val cur = buckets[currentMonthKey()]
            val events = cur?.activityLogs?.size ?: 0
            val errors = cur?.errorAndCrashLogs?.size ?: 0
            return events to errors
        }
    }

    fun getBucketsReadyToUpload(context: Context, forceCurrentMonth: Boolean = false): List<MonthlyTelemetryBucket> {
        val ctx = context.applicationContext
        val nowCal = Calendar.getInstance()
        val curMonth = currentMonthKey(nowCal.timeInMillis)
        val isLastDayEndOfMonth = nowCal.get(Calendar.DAY_OF_MONTH) == nowCal.getActualMaximum(Calendar.DAY_OF_MONTH) &&
            nowCal.get(Calendar.HOUR_OF_DAY) >= 21

        synchronized(lock) {
            val buckets = loadBucketsLocked(ctx)
            return buckets.values.filter { bucket ->
                !bucket.uploaded && (
                    bucket.monthKey < curMonth ||
                        (bucket.monthKey == curMonth && (isLastDayEndOfMonth || forceCurrentMonth))
                    )
            }
        }
    }

    fun markMonthUploaded(context: Context, monthKey: String) {
        val ctx = context.applicationContext
        synchronized(lock) {
            val buckets = loadBucketsLocked(ctx).toMutableMap()
            val curMonth = currentMonthKey()
            val target = buckets[monthKey]
            if (target != null) {
                if (monthKey < curMonth) {
                    // Past completed month uploaded cleanly; remove stale raw buffer
                    buckets.remove(monthKey)
                } else {
                    buckets[monthKey] = target.copy(uploaded = true, uploadedAtMs = System.currentTimeMillis())
                }
                saveBucketsLocked(ctx, buckets)
            }
        }
    }

    private fun flushPendingCrashFromPrefs(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PENDING_CRASH, null) ?: return
        prefs.edit().remove(KEY_PENDING_CRASH).apply()
        val crash = runCatching { gson.fromJson(raw, ErrorCrashEvent::class.java) }.getOrNull() ?: return
        mutateCurrentBucket(ctx) { b ->
            b.copy(errorAndCrashLogs = (b.errorAndCrashLogs + crash).takeLast(120))
        }
    }

    private fun mutateCurrentBucket(ctx: Context, transform: (MonthlyTelemetryBucket) -> MonthlyTelemetryBucket) {
        synchronized(lock) {
            val buckets = loadBucketsLocked(ctx).toMutableMap()
            val mKey = currentMonthKey()
            val current = buckets[mKey] ?: newBucketLocked(ctx, mKey)
            buckets[mKey] = transform(current)
            saveBucketsLocked(ctx, buckets)
        }
    }

    private fun newBucketLocked(ctx: Context, monthKey: String): MonthlyTelemetryBucket {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val installId = prefs.getString(KEY_INSTALL_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_INSTALL_ID, it).apply()
        }
        val uid = prefs.getString(KEY_CLERK_UID, null)
        val email = prefs.getString(KEY_CLERK_EMAIL, null)
        val phone = prefs.getString(KEY_CLERK_PHONE, null)
        val name = prefs.getString(KEY_CLERK_NAME, null)
        val username = prefs.getString(KEY_CLERK_USERNAME, null)
        val img = prefs.getString(KEY_CLERK_IMAGE, null)
        val authMethod = prefs.getString(KEY_CLERK_AUTH_METHOD, null)
        return MonthlyTelemetryBucket(
            monthKey = monthKey,
            installId = installId,
            clerkUserId = uid,
            clerkUserEmail = email,
            clerkPhoneNumber = phone,
            clerkFullName = name,
            clerkUsername = username,
            clerkImageUrl = img,
            authMethod = authMethod,
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    private fun loadBucketsLocked(ctx: Context): Map<String, MonthlyTelemetryBucket> {
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return emptyMap()
        return runCatching {
            val type = object : TypeToken<Map<String, MonthlyTelemetryBucket>>() {}.type
            gson.fromJson<Map<String, MonthlyTelemetryBucket>>(file.readText(), type) ?: emptyMap()
        }.getOrDefault(emptyMap())
    }

    private fun saveBucketsLocked(ctx: Context, buckets: Map<String, MonthlyTelemetryBucket>) {
        val file = File(ctx.filesDir, FILE_NAME)
        runCatching { file.writeText(gson.toJson(buckets)) }
    }

    private fun currentMonthKey(ts: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM", Locale.US).format(Date(ts))
    }

    private fun captureBattery(ctx: Context, now: Long): BatterySnapshot {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pctFromBm = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        val intent = runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pctFromIntent = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return BatterySnapshot(
            timestampMs = now,
            percentage = pctFromBm ?: pctFromIntent,
            isCharging = isCharging
        )
    }

    private fun captureBrightness(ctx: Context, now: Long): BrightnessSnapshot {
        val level = runCatching {
            Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        }.getOrDefault(-1)
        val pct = if (level in 0..255) ((level * 100f) / 255f).toInt() else -1
        return BrightnessSnapshot(timestampMs = now, level255 = level, percent = pct)
    }

    private fun captureLocation(ctx: Context, now: Long): LocationSnapshot {
        val tz = TimeZone.getDefault().id
        val localeStr = Locale.getDefault().toLanguageTag()
        val hasCoarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasCoarse && !hasFine) {
            return LocationSnapshot(
                status = "permission_not_granted",
                timezone = tz,
                locale = localeStr,
                capturedAtMs = now
            )
        }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val loc: Location? = runCatching {
            listOfNotNull(
                if (hasFine) lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null,
                lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
                lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            ).maxByOrNull { it.time }
        }.getOrNull()
        return if (loc != null) {
            LocationSnapshot(
                status = "ok",
                latitude = loc.latitude,
                longitude = loc.longitude,
                accuracyMeters = loc.accuracy,
                provider = loc.provider,
                timezone = tz,
                locale = localeStr,
                capturedAtMs = now
            )
        } else {
            LocationSnapshot(
                status = "unavailable",
                timezone = tz,
                locale = localeStr,
                capturedAtMs = now
            )
        }
    }

    private fun captureFilePermissions(ctx: Context): FilePermissionSnapshot {
        val manageAll = Environment.isExternalStorageManager()
        val readMediaVideo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        } else true
        val writeExt = ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return FilePermissionSnapshot(
            sdkInt = Build.VERSION.SDK_INT,
            hasManageExternalStorage = manageAll,
            hasReadMediaVideo = readMediaVideo,
            hasWriteExternalStorage = writeExt,
            scopedMediaStoreReady = true
        )
    }
}

package com.primadex.drawingandstory.telemetry

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.client.MongoClients
import com.mongodb.client.model.ReplaceOptions
import com.primadex.drawingandstory.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bson.Document
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Uploads end-of-month telemetry documents to MongoDB Atlas (`MONGODB_CLUSTER_INKMOTION_LOG_URL`).
 * Automatically resolves `mongodb+srv://` SRV and TXT records via DNS-over-HTTPS (`dns.google`)
 * to a standard `mongodb://` seed list so Android avoids missing `javax.naming` JNDI classes.
 */
object MongoLogUploader {

    private const val TAG = "MongoLogUploader"
    private val gson = Gson()
    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    const val SCHEMA_VERSION = 1
    const val DATABASE_NAME = "inkmotion_analytics"
    const val COLLECTION_MONTHLY_LOGS = "monthly_logs"
    const val COLLECTION_USER_PROFILES = "user_profiles"

    /**
     * Builds the canonical MongoDB Schema v1 document for `inkmotion_analytics.monthly_logs`.
     * Designed for product analytics, feature prioritization, crash triage, and storage/saving optimization.
     */
    fun buildMonthlyLogDocument(bucket: MonthlyTelemetryBucket): Document {
        val docId = "${bucket.installId}_${bucket.monthKey}"
        val rawParsed = Document.parse(gson.toJson(bucket))

        val avgSessionDurationMs = if (bucket.sessionCount > 0) {
            bucket.totalOpenDurationMs / bucket.sessionCount
        } else 0L

        val batteryAvgPct = bucket.batterySamples
            .map { it.percentage }
            .filter { it in 0..100 }
            .let { list -> if (list.isEmpty()) -1 else list.sum() / list.size }

        val brightnessAvgPct = bucket.brightnessSamples
            .map { it.percent }
            .filter { it in 0..100 }
            .let { list -> if (list.isEmpty()) -1 else list.sum() / list.size }

        return Document("_id", docId)
            .append("schemaVersion", SCHEMA_VERSION)
            .append("monthKey", bucket.monthKey)
            .append(
                "identity",
                Document("installId", bucket.installId)
                    .append("clerkUserId", bucket.clerkUserId)
                    .append("clerkUserEmail", bucket.clerkUserEmail)
                    .append("clerkPhoneNumber", bucket.clerkPhoneNumber)
                    .append("clerkFullName", bucket.clerkFullName)
                    .append("authMethod", bucket.authMethod)
            )
            .append(
                "device",
                Document("deviceModel", bucket.deviceModel)
                    .append("androidVersion", bucket.androidVersion)
                    .append("appVersionName", bucket.appVersionName)
                    .append("appVersionCode", bucket.appVersionCode)
            )
            .append(
                "sessionMetrics",
                Document("sessionCount", bucket.sessionCount)
                    .append("totalOpenDurationMs", bucket.totalOpenDurationMs)
                    .append("avgSessionDurationMs", avgSessionDurationMs)
                    .append("appOpenTimesMs", rawParsed["appOpenTimesMs"])
                    .append("appCloseTimesMs", rawParsed["appCloseTimesMs"])
            )
            .append(
                "environment",
                Document("avgBatteryPercent", batteryAvgPct)
                    .append("avgBrightnessPercent", brightnessAvgPct)
                    .append("batterySamples", rawParsed["batterySamples"])
                    .append("brightnessSamples", rawParsed["brightnessSamples"])
                    .append("latestLocation", rawParsed["latestLocation"])
            )
            .append(
                "storageAndPermissions",
                Document("filePermissions", rawParsed["latestFilePermissions"])
                    .append(
                        "fileSavingStats",
                        (rawParsed["fileSavingStats"] as? Document ?: Document())
                            .append("savingSuccessRatePercent", bucket.fileSavingStats.savingSuccessRatePercent)
                            .append("avgExportDurationMs", bucket.fileSavingStats.avgExportDurationMs)
                    )
            )
            .append(
                "appWorkingStats",
                (rawParsed["appWorkingStats"] as? Document ?: Document())
                    .append("avgGenerationLatencyMs", bucket.appWorkingStats.avgGenerationLatencyMs)
            )
            .append("activityLogs", rawParsed["activityLogs"])
            .append("errorAndCrashLogs", rawParsed["errorAndCrashLogs"])
            .append("syncedAtMs", System.currentTimeMillis())
    }

    fun buildUserProfileDocument(
        clerkUserId: String,
        email: String?,
        phoneNumber: String? = null,
        fullName: String?,
        username: String? = null,
        imageUrl: String? = null,
        authMethod: String? = null,
        installId: String,
        deviceModel: String,
        androidVersion: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        appVersionName: String = BuildConfig.VERSION_NAME
    ): Document {
        val now = System.currentTimeMillis()
        return Document("_id", clerkUserId)
            .append("schemaVersion", SCHEMA_VERSION)
            .append("clerkUserId", clerkUserId)
            .append("email", email)
            .append("phoneNumber", phoneNumber)
            .append("fullName", fullName)
            .append("username", username)
            .append("imageUrl", imageUrl)
            .append("authMethod", authMethod)
            .append("lastInstallId", installId)
            .append("deviceModel", deviceModel)
            .append("androidVersion", androidVersion)
            .append("appVersionName", appVersionName)
            .append("platform", "android")
            .append("lastLoginAtMs", now)
            .append("updatedAtMs", now)
    }

    /**
     * Immediately persists the signed-in Clerk user account into `inkmotion_analytics.user_profiles`.
     * Called right after login and also retried via [MonthlyTelemetryWorker] if offline at login time.
     */
    fun upsertUserProfile(
        context: Context,
        clerkUserId: String,
        email: String?,
        phoneNumber: String?,
        fullName: String?,
        username: String?,
        imageUrl: String?,
        authMethod: String?
    ): Boolean {
        val rawUri = BuildConfig.MONGODB_CLUSTER_INKMOTION_LOG_URL.trim()
        if (rawUri.isBlank() || clerkUserId.isBlank()) {
            Log.w(TAG, "Skipping user profile sync: Mongo URL or clerkUserId missing")
            return false
        }
        val resolvedUri = try {
            resolveConnectionString(rawUri)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed expanding MongoDB SRV URI via DoH for user profile", t)
            InkMotionTelemetry.trackError("MongoUserProfileSync", "DoH resolve failed: ${t.message}", t)
            return false
        }
        var client: com.mongodb.client.MongoClient? = null
        return try {
            val connStr = ConnectionString(resolvedUri)
            val settings = MongoClientSettings.builder()
                .applyConnectionString(connStr)
                .applyToClusterSettings { it.serverSelectionTimeout(12, TimeUnit.SECONDS) }
                .applyToSocketSettings {
                    it.connectTimeout(12, TimeUnit.SECONDS)
                    it.readTimeout(15, TimeUnit.SECONDS)
                }
                .build()
            client = MongoClients.create(settings)
            val dbName = connStr.database?.takeIf { it.isNotBlank() } ?: DATABASE_NAME
            val db = client.getDatabase(dbName)
            val profileDoc = buildUserProfileDocument(
                clerkUserId = clerkUserId,
                email = email,
                phoneNumber = phoneNumber,
                fullName = fullName,
                username = username,
                imageUrl = imageUrl,
                authMethod = authMethod,
                installId = InkMotionTelemetry.getInstallId(context),
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
            )
            db.getCollection(COLLECTION_USER_PROFILES).replaceOne(
                Document("_id", clerkUserId),
                profileDoc,
                ReplaceOptions().upsert(true)
            )
            InkMotionTelemetry.trackActivity("user_profile_db_synced", "uid=$clerkUserId, method=${authMethod ?: "clerk"}")
            Log.i(TAG, "Synced user account record to MongoDB user_profiles: $clerkUserId")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "MongoDB user profile sync failed", t)
            InkMotionTelemetry.trackError("MongoUserProfileSync", t.message ?: "profile upsert failed", t)
            false
        } finally {
            runCatching { client?.close() }
        }
    }

    fun resolveConnectionString(rawUri: String): String {
        return if (rawUri.startsWith("mongodb+srv://", ignoreCase = true)) {
            expandSrvUriViaDoh(rawUri)
        } else {
            rawUri
        }
    }

    fun uploadBucket(bucket: MonthlyTelemetryBucket): Boolean {
        val rawUri = BuildConfig.MONGODB_CLUSTER_INKMOTION_LOG_URL.trim()
        if (rawUri.isBlank()) {
            Log.w(TAG, "MONGODB_CLUSTER_INKMOTION_LOG_URL not configured in .env")
            return false
        }

        val resolvedUri = try {
            resolveConnectionString(rawUri)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed expanding MongoDB SRV URI via DoH", t)
            return false
        }

        var client: com.mongodb.client.MongoClient? = null
        return try {
            val connStr = ConnectionString(resolvedUri)
            val settings = MongoClientSettings.builder()
                .applyConnectionString(connStr)
                .applyToClusterSettings { it.serverSelectionTimeout(12, TimeUnit.SECONDS) }
                .applyToSocketSettings {
                    it.connectTimeout(12, TimeUnit.SECONDS)
                    it.readTimeout(15, TimeUnit.SECONDS)
                }
                .build()

            client = MongoClients.create(settings)
            val dbName = connStr.database?.takeIf { it.isNotBlank() } ?: DATABASE_NAME
            val db = client.getDatabase(dbName)
            val col = db.getCollection(COLLECTION_MONTHLY_LOGS)

            val doc = buildMonthlyLogDocument(bucket)
            val docId = doc.getString("_id")
            col.replaceOne(Document("_id", docId), doc, ReplaceOptions().upsert(true))

            if (!bucket.clerkUserId.isNullOrBlank()) {
                val profileDoc = buildUserProfileDocument(
                    clerkUserId = bucket.clerkUserId,
                    email = bucket.clerkUserEmail,
                    phoneNumber = bucket.clerkPhoneNumber,
                    fullName = bucket.clerkFullName,
                    username = bucket.clerkUsername,
                    imageUrl = bucket.clerkImageUrl,
                    authMethod = bucket.authMethod,
                    installId = bucket.installId,
                    deviceModel = bucket.deviceModel,
                    androidVersion = bucket.androidVersion,
                    appVersionName = bucket.appVersionName
                )
                db.getCollection(COLLECTION_USER_PROFILES).replaceOne(
                    Document("_id", bucket.clerkUserId),
                    profileDoc,
                    ReplaceOptions().upsert(true)
                )
            }

            Log.i(TAG, "Uploaded monthly log bucket ${bucket.monthKey} (${bucket.activityLogs.size} events)")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "MongoDB monthly log upload failed", t)
            false
        } finally {
            runCatching { client?.close() }
        }
    }

    /**
     * Converts `mongodb+srv://[user:pass@]host[/db][?query]` into `mongodb://[user:pass@]seed1:port,seed2:port[/db]?ssl=true&...`
     * using Google Public DNS-over-HTTPS JSON API (`dns.google/resolve`).
     */
    internal fun expandSrvUriViaDoh(srvUri: String): String {
        val afterScheme = srvUri.removePrefix("mongodb+srv://")
        val authorityAndRest = afterScheme.split("/", limit = 2)
        val authority = authorityAndRest[0]
        val pathAndQuery = if (authorityAndRest.size > 1) authorityAndRest[1] else ""

        val atIdx = authority.lastIndexOf('@')
        val credentials = if (atIdx >= 0) authority.substring(0, atIdx + 1) else ""
        val hostOnly = (if (atIdx >= 0) authority.substring(atIdx + 1) else authority)
            .substringBefore(':')

        val pathPart = pathAndQuery.substringBefore('?')
        val queryPart = if (pathAndQuery.contains('?')) pathAndQuery.substringAfter('?') else ""

        val srvSeeds = queryDohSrv("_mongodb._tcp.$hostOnly")
        require(srvSeeds.isNotEmpty()) { "No SRV seeds returned for _mongodb._tcp.$hostOnly" }

        val txtOptions = queryDohTxt(hostOnly)
        val mergedParams = linkedMapOf<String, String>("ssl" to "true")
        listOf(txtOptions, queryPart).forEach { qs ->
            qs.split('&').forEach { kv ->
                if (kv.contains('=')) {
                    val k = kv.substringBefore('=').trim()
                    val v = kv.substringAfter('=').trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        mergedParams[k] = v
                    }
                }
            }
        }
        val mergedQuery = mergedParams.entries.joinToString("&") { "${it.key}=${it.value}" }

        val dbSuffix = if (pathPart.isNotBlank()) "/$pathPart" else "/"
        return "mongodb://$credentials${srvSeeds.joinToString(",")}$dbSuffix?$mergedQuery"
    }

    private fun queryDohSrv(name: String): List<String> {
        val enc = URLEncoder.encode(name, "UTF-8")
        val req = Request.Builder()
            .url("https://dns.google/resolve?name=$enc&type=SRV")
            .build()
        dohClient.newCall(req).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful || body.isBlank()) return emptyList()
            val rootObj = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return emptyList()
            val arr = rootObj.getAsJsonArray("Answer") ?: return emptyList()
            val seeds = mutableListOf<String>()
            for (el in arr) {
                val data = el.takeIf { it.isJsonObject }?.asJsonObject?.get("data")?.asString.orEmpty().trim()
                // SRV format: priority weight port target
                val parts = data.split(Regex("\\s+"))
                if (parts.size >= 4) {
                    val port = parts[2]
                    val target = parts[3].trimEnd('.')
                    if (target.isNotBlank()) seeds.add("$target:$port")
                }
            }
            return seeds
        }
    }

    private fun queryDohTxt(name: String): String {
        val enc = URLEncoder.encode(name, "UTF-8")
        val req = Request.Builder()
            .url("https://dns.google/resolve?name=$enc&type=TXT")
            .build()
        return runCatching {
            dohClient.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful || body.isBlank()) return@use ""
                val rootObj = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return@use ""
                val arr = rootObj.getAsJsonArray("Answer") ?: return@use ""
                buildString {
                    for (el in arr) {
                        val txt = el.takeIf { it.isJsonObject }?.asJsonObject?.get("data")?.asString.orEmpty()
                            .replace("\"", "")
                            .trim()
                        if (txt.isNotBlank()) {
                            if (isNotEmpty()) append('&')
                            append(txt)
                        }
                    }
                }
            }
        }.getOrDefault("")
    }
}

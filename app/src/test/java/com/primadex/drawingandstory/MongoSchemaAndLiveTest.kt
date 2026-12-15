package com.primadex.drawingandstory

import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.client.MongoClients
import com.mongodb.client.model.ReplaceOptions
import com.primadex.drawingandstory.story.AI_MODELS
import com.primadex.drawingandstory.story.LocalLlmManager
import com.primadex.drawingandstory.telemetry.ActivityEvent
import com.primadex.drawingandstory.telemetry.AppWorkingStats
import com.primadex.drawingandstory.telemetry.BatterySnapshot
import com.primadex.drawingandstory.telemetry.BrightnessSnapshot
import com.primadex.drawingandstory.telemetry.ErrorCrashEvent
import com.primadex.drawingandstory.telemetry.FilePermissionSnapshot
import com.primadex.drawingandstory.telemetry.FileSavingStats
import com.primadex.drawingandstory.telemetry.LocationSnapshot
import com.primadex.drawingandstory.telemetry.MongoLogUploader
import com.primadex.drawingandstory.telemetry.MonthlyTelemetryBucket
import org.bson.Document
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class MongoSchemaAndLiveTest {

    @Test
    fun aiModelsContainOnlyDeepSeekFlashAndGemma4E2B() {
        assertEquals(listOf("deepseek-flash", "gemma4-e2b-local"), AI_MODELS.map { it.id })
        assertTrue(LocalLlmManager.DEFAULT_GEMMA4_E2B_URL.startsWith("https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/"))
    }

    @Test
    fun schemaBuilderProducesAllTelemetrySectionsAndMetrics() {
        val sample = MonthlyTelemetryBucket(
            monthKey = "2026-12",
            installId = "test-install-uuid",
            clerkUserId = "user_test_123",
            clerkUserEmail = "test@example.com",
            appVersionName = "1.0",
            appVersionCode = 1,
            deviceModel = "TestDevice",
            androidVersion = "Android 16 (API 37)",
            appOpenTimesMs = listOf(1000L, 5000L),
            appCloseTimesMs = listOf(3000L, 9000L),
            sessionCount = 2,
            totalOpenDurationMs = 6000L,
            batterySamples = listOf(BatterySnapshot(1000L, 80, false), BatterySnapshot(5000L, 60, true)),
            brightnessSamples = listOf(BrightnessSnapshot(1000L, 128, 50), BrightnessSnapshot(5000L, 255, 100)),
            latestLocation = LocationSnapshot("permission_not_granted", timezone = "Asia/Kolkata", locale = "en-IN", capturedAtMs = 5000L),
            latestFilePermissions = FilePermissionSnapshot(37, false, true, false, true),
            fileSavingStats = FileSavingStats(exportAttempts = 5, exportSuccesses = 4, exportFailures = 1, totalBytesSaved = 4_000_000L, totalExportDurationMs = 8_000L),
            appWorkingStats = AppWorkingStats(videosGenerated = 3, chatReplies = 2, demosLoaded = 1, retriesCount = 1, queryEditsCount = 1, totalGenerationLatencyMs = 9_000L, generationLatencySamples = 3),
            activityLogs = listOf(ActivityEvent(1000L, "app_open", "battery=80%")),
            errorAndCrashLogs = listOf(ErrorCrashEvent(2000L, false, "VideoExport", "Test non-fatal"))
        )

        val doc = MongoLogUploader.buildMonthlyLogDocument(sample)
        assertEquals("test-install-uuid_2026-12", doc.getString("_id"))
        assertEquals(MongoLogUploader.SCHEMA_VERSION, doc.getInteger("schemaVersion"))

        val session = doc["sessionMetrics"] as Document
        assertEquals(2, session.getInteger("sessionCount"))
        assertEquals(3000L, session.getLong("avgSessionDurationMs"))

        val env = doc["environment"] as Document
        assertEquals(70, env.getInteger("avgBatteryPercent"))
        assertEquals(75, env.getInteger("avgBrightnessPercent"))

        val storage = doc["storageAndPermissions"] as Document
        val saving = storage["fileSavingStats"] as Document
        assertEquals(80.0, saving.getDouble("savingSuccessRatePercent"), 0.01)
        assertEquals(2000L, saving.getLong("avgExportDurationMs"))

        val working = doc["appWorkingStats"] as Document
        assertEquals(3000L, working.getLong("avgGenerationLatencyMs"))

        val profileDoc = MongoLogUploader.buildUserProfileDocument(
            clerkUserId = "user_test_123",
            email = "test@example.com",
            fullName = "Test Creator",
            installId = "test-install-uuid",
            deviceModel = "TestDevice"
        )
        assertEquals("user_test_123", profileDoc.getString("_id"))
        assertEquals("android", profileDoc.getString("platform"))
    }

    @Test
    fun liveMongoAtlasSchemaRoundtrip() {
        val rawUri = BuildConfig.MONGODB_CLUSTER_INKMOTION_LOG_URL.trim()
        if (rawUri.isBlank()) {
            // Skip live Atlas check if URL not present in environment
            return
        }

        val resolved = MongoLogUploader.resolveConnectionString(rawUri)
        assertFalse("SRV URI should expand via DoH to standard mongodb://", resolved.startsWith("mongodb+srv://"))
        assertTrue(resolved.startsWith("mongodb://"))

        val connStr = ConnectionString(resolved)
        val settings = MongoClientSettings.builder()
            .applyConnectionString(connStr)
            .applyToClusterSettings { it.serverSelectionTimeout(12, TimeUnit.SECONDS) }
            .applyToSocketSettings {
                it.connectTimeout(12, TimeUnit.SECONDS)
                it.readTimeout(15, TimeUnit.SECONDS)
            }
            .build()

        val testId = "__schema_probe_2026_12"
        val bucket = MonthlyTelemetryBucket(
            monthKey = "2026-12",
            installId = "__schema_probe",
            clerkUserId = "__schema_probe_user",
            clerkUserEmail = "probe@inkmotion.test",
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            deviceModel = "UnitTestRunner",
            androidVersion = "JVM",
            sessionCount = 1,
            totalOpenDurationMs = 1500L,
            fileSavingStats = FileSavingStats(1, 1, 0, 1024L, 500L),
            appWorkingStats = AppWorkingStats(videosGenerated = 1, totalGenerationLatencyMs = 800L, generationLatencySamples = 1)
        )

        MongoClients.create(settings).use { client ->
            val dbName = connStr.database?.takeIf { it.isNotBlank() } ?: MongoLogUploader.DATABASE_NAME
            val db = client.getDatabase(dbName)
            val logsCol = db.getCollection(MongoLogUploader.COLLECTION_MONTHLY_LOGS)
            val profilesCol = db.getCollection(MongoLogUploader.COLLECTION_USER_PROFILES)

            val logDoc = MongoLogUploader.buildMonthlyLogDocument(bucket).apply { put("_id", testId) }
            val profileDoc = MongoLogUploader.buildUserProfileDocument(
                clerkUserId = "__schema_probe_user",
                email = "probe@inkmotion.test",
                fullName = "Schema Probe",
                installId = "__schema_probe",
                deviceModel = "UnitTestRunner"
            )

            logsCol.replaceOne(Document("_id", testId), logDoc, ReplaceOptions().upsert(true))
            profilesCol.replaceOne(Document("_id", "__schema_probe_user"), profileDoc, ReplaceOptions().upsert(true))

            val fetchedLog = logsCol.find(Document("_id", testId)).first()
            val fetchedProfile = profilesCol.find(Document("_id", "__schema_probe_user")).first()
            assertNotNull("Expected probe doc back from Atlas monthly_logs", fetchedLog)
            assertNotNull("Expected probe doc back from Atlas user_profiles", fetchedProfile)
            assertEquals(MongoLogUploader.SCHEMA_VERSION, fetchedLog?.getInteger("schemaVersion"))
            assertEquals("android", fetchedProfile?.getString("platform"))

            // Clean up synthetic test docs so production DB stays clean
            logsCol.deleteOne(Document("_id", testId))
            profilesCol.deleteOne(Document("_id", "__schema_probe_user"))
        }
    }
}

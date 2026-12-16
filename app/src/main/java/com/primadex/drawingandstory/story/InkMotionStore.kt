package com.primadex.drawingandstory.story

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.primadex.drawingandstory.export.PiperVoice
import java.io.File

enum class InputMode(val label: String) {
    AUTO("Auto"),
    VIDEO("Video"),
    CHAT("Chat")
}

data class StudioSettings(
    val selectedModelId: String = AI_MODELS.first().id,
    val selectedVoice: PiperVoice = PiperVoice.EN_FEMALE,
    val selectedDuration: DurationPreset = DurationPreset.S180,
    val customDurationMinutes: Int = 5,
    val speedMultiplier: Float = 1f,
    val autoPlayMuted: Boolean = true,
    val inputMode: InputMode = InputMode.AUTO
)

data class SavedChatSession(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val entries: List<ChatEntry>
)

data class CreationRecord(
    val id: String,
    val title: String,
    val prompt: String,
    val modelLabel: String,
    val voiceId: String,
    val createdAtMs: Long,
    val story: Story
)

data class PendingQueryTask(
    val id: Long = System.nanoTime(),
    val text: String,
    val attachedFileName: String? = null,
    val attachedFileContent: String? = null,
    val inputMode: InputMode = InputMode.AUTO,
    val editUserEntryId: Long? = null,
    val retryEntryId: Long? = null,
    val convertEntryId: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Persists user studio settings, chat sessions, and dedicated generated video creations locally.
 */
class InkMotionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("inkmotion_studio_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val sessionsFile = File(appContext.filesDir, "inkmotion_sessions_v1.json")
    private val creationsFile = File(appContext.filesDir, "inkmotion_creations_v1.json")
    private val pendingQueueFile = File(appContext.filesDir, "inkmotion_pending_queue_v1.json")

    fun loadSettings(): StudioSettings {
        val modelId = prefs.getString("selected_model_id", AI_MODELS.first().id)
            ?.takeIf { id -> AI_MODELS.any { it.id == id } } ?: AI_MODELS.first().id
        val voiceName = prefs.getString("selected_voice", PiperVoice.EN_FEMALE.name)
        val voice = runCatching { PiperVoice.valueOf(voiceName ?: "") }.getOrDefault(PiperVoice.EN_FEMALE)
        val durName = prefs.getString("selected_duration", DurationPreset.S180.name)
        val dur = runCatching { DurationPreset.valueOf(durName ?: "") }.getOrDefault(DurationPreset.S180)
        val customMin = prefs.getInt("custom_duration_minutes", 5).coerceIn(3, 30)
        val speed = prefs.getFloat("speed_multiplier", 1f).let { if (it in listOf(1f, 1.5f, 2f)) it else 1f }
        val muted = prefs.getBoolean("auto_play_muted", true)
        val modeName = prefs.getString("input_mode", InputMode.AUTO.name)
        val mode = runCatching { InputMode.valueOf(modeName ?: "") }.getOrDefault(InputMode.AUTO)
        return StudioSettings(
            selectedModelId = modelId,
            selectedVoice = voice,
            selectedDuration = dur,
            customDurationMinutes = customMin,
            speedMultiplier = speed,
            autoPlayMuted = muted,
            inputMode = mode
        )
    }

    fun saveSettings(settings: StudioSettings) {
        prefs.edit()
            .putString("selected_model_id", settings.selectedModelId)
            .putString("selected_voice", settings.selectedVoice.name)
            .putString("selected_duration", settings.selectedDuration.name)
            .putInt("custom_duration_minutes", settings.customDurationMinutes.coerceIn(3, 30))
            .putFloat("speed_multiplier", settings.speedMultiplier)
            .putBoolean("auto_play_muted", settings.autoPlayMuted)
            .putString("input_mode", settings.inputMode.name)
            .apply()
    }

    fun loadSessions(): List<SavedChatSession> {
        if (!sessionsFile.exists()) return emptyList()
        return try {
            val json = sessionsFile.readText()
            val type = object : TypeToken<List<SavedChatSession>>() {}.type
            gson.fromJson<List<SavedChatSession>>(json, type)?.take(30) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveSessions(sessions: List<SavedChatSession>) {
        try {
            sessionsFile.writeText(gson.toJson(sessions.take(30)))
        } catch (_: Exception) {}
    }

    fun loadCreations(): List<CreationRecord> {
        if (!creationsFile.exists()) return emptyList()
        return try {
            val json = creationsFile.readText()
            val type = object : TypeToken<List<CreationRecord>>() {}.type
            gson.fromJson<List<CreationRecord>>(json, type)?.take(40) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCreations(creations: List<CreationRecord>) {
        try {
            creationsFile.writeText(gson.toJson(creations.take(40)))
        } catch (_: Exception) {}
    }

    fun loadPendingQueue(): List<PendingQueryTask> {
        if (!pendingQueueFile.exists()) return emptyList()
        return try {
            val json = pendingQueueFile.readText()
            val type = object : TypeToken<List<PendingQueryTask>>() {}.type
            gson.fromJson<List<PendingQueryTask>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun savePendingQueue(queue: List<PendingQueryTask>) {
        try {
            if (queue.isEmpty()) {
                pendingQueueFile.delete()
            } else {
                pendingQueueFile.writeText(gson.toJson(queue.take(10)))
            }
        } catch (_: Exception) {}
    }
}

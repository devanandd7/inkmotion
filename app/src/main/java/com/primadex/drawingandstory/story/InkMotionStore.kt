package com.primadex.drawingandstory.story

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.primadex.drawingandstory.export.PiperVoice
import java.io.File

data class StudioSettings(
    val selectedModelId: String = AI_MODELS.first().id,
    val selectedVoice: PiperVoice = PiperVoice.EN_FEMALE,
    val selectedDuration: DurationPreset = DurationPreset.S60,
    val speedMultiplier: Float = 1f,
    val autoPlayMuted: Boolean = true
)

data class SavedChatSession(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val entries: List<ChatEntry>
)

/**
 * Persists user studio settings in SharedPreferences and chat/video sessions in internal storage.
 */
class InkMotionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("inkmotion_studio_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val sessionsFile = File(appContext.filesDir, "inkmotion_sessions_v1.json")

    fun loadSettings(): StudioSettings {
        val modelId = prefs.getString("selected_model_id", AI_MODELS.first().id)
            ?.takeIf { id -> AI_MODELS.any { it.id == id } } ?: AI_MODELS.first().id
        val voiceName = prefs.getString("selected_voice", PiperVoice.EN_FEMALE.name)
        val voice = runCatching { PiperVoice.valueOf(voiceName ?: "") }.getOrDefault(PiperVoice.EN_FEMALE)
        val durName = prefs.getString("selected_duration", DurationPreset.S60.name)
        val dur = runCatching { DurationPreset.valueOf(durName ?: "") }.getOrDefault(DurationPreset.S60)
        val speed = prefs.getFloat("speed_multiplier", 1f).let { if (it in listOf(1f, 1.5f, 2f)) it else 1f }
        val muted = prefs.getBoolean("auto_play_muted", true)
        return StudioSettings(
            selectedModelId = modelId,
            selectedVoice = voice,
            selectedDuration = dur,
            speedMultiplier = speed,
            autoPlayMuted = muted
        )
    }

    fun saveSettings(settings: StudioSettings) {
        prefs.edit()
            .putString("selected_model_id", settings.selectedModelId)
            .putString("selected_voice", settings.selectedVoice.name)
            .putString("selected_duration", settings.selectedDuration.name)
            .putFloat("speed_multiplier", settings.speedMultiplier)
            .putBoolean("auto_play_muted", settings.autoPlayMuted)
            .apply()
    }

    fun loadSessions(): List<SavedChatSession> {
        if (!sessionsFile.exists()) return emptyList()
        return try {
            val json = sessionsFile.readText()
            val type = object : TypeToken<List<SavedChatSession>>() {}.type
            gson.fromJson<List<SavedChatSession>>(json, type)?.take(25) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveSessions(sessions: List<SavedChatSession>) {
        try {
            val trimmed = sessions.take(25)
            sessionsFile.writeText(gson.toJson(trimmed))
        } catch (_: Exception) {}
    }
}

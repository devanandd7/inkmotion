package com.primadex.drawingandstory.story

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.primadex.drawingandstory.export.PiperVoice
import com.primadex.drawingandstory.export.TtsLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.UUID
import java.util.concurrent.TimeUnit

data class AiModelOption(
    val id: String,
    val name: String,
    val description: String,
    val badge: String
)

val AI_MODELS = listOf(
    AiModelOption(
        id = "spark-4b",
        name = "Spark 4B",
        description = "Fastest generation for quick storyboards (~10 tok/s)",
        badge = "FAST"
    ),
    AiModelOption(
        id = "gemma-12b",
        name = "Gemma 12B",
        description = "Balanced depth, clear teaching flow & structure",
        badge = "BALANCED"
    ),
    AiModelOption(
        id = "mimo-9b",
        name = "MiMo 9B",
        description = "Rich creative storytelling & detailed scenes",
        badge = "CREATIVE"
    )
)

enum class DurationPreset(
    val seconds: Int,
    val label: String,
    val minScenes: Int,
    val maxScenes: Int,
    val targetWords: Int
) {
    S30(30, "30s", 4, 5, 85),
    S60(60, "1m", 6, 7, 160),
    S90(90, "1.5m", 7, 9, 235),
    S120(120, "2m", 9, 11, 315),
    S180(180, "3m", 11, 13, 450)
}

data class ChatEntry(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String,
    val modelLabel: String? = null,
    val attachedFileName: String? = null,
    val voiceId: String? = null,
    val story: Story? = null,
    val isError: Boolean = false
)

const val AI_BASE_URL = "https://devanandutkarsh7--llm-hub-hub-web.us-east.modal.run/"

data class StoryboardState(
    val sessionId: String = UUID.randomUUID().toString(),
    val sessions: List<SavedChatSession> = emptyList(),
    val currentStory: Story? = null,
    val isLoading: Boolean = false,
    val loadingStatus: String = "",
    val error: String? = null,
    val selectedModel: String = AI_MODELS.first().id,
    val selectedVoice: PiperVoice = PiperVoice.EN_FEMALE,
    val selectedDuration: DurationPreset = DurationPreset.S60,
    val speedMultiplier: Float = 1f,
    val autoPlayMuted: Boolean = true,
    val attachedFileName: String? = null,
    val attachedFileContent: String? = null,
    val lastTopic: String = "",
    val chatFeed: List<ChatEntry> = emptyList()
)

class StoryboardViewModel(application: Application) : AndroidViewModel(application) {

    private val store = InkMotionStore(application)
    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<StoryboardState> = _state.asStateFlow()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(360, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val service: AiService = Retrofit.Builder()
        .baseUrl(AI_BASE_URL)
        .client(httpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(AiService::class.java)

    private fun loadInitialState(): StoryboardState {
        val settings = store.loadSettings()
        val sessions = store.loadSessions()
        val latest = sessions.firstOrNull()
        return StoryboardState(
            sessionId = latest?.id ?: UUID.randomUUID().toString(),
            sessions = sessions,
            currentStory = latest?.entries?.lastOrNull { it.story != null }?.story,
            selectedModel = settings.selectedModelId,
            selectedVoice = settings.selectedVoice,
            selectedDuration = settings.selectedDuration,
            speedMultiplier = settings.speedMultiplier,
            autoPlayMuted = settings.autoPlayMuted,
            chatFeed = latest?.entries ?: emptyList()
        )
    }

    private fun persistSettings() {
        val s = _state.value
        store.saveSettings(
            StudioSettings(
                selectedModelId = s.selectedModel,
                selectedVoice = s.selectedVoice,
                selectedDuration = s.selectedDuration,
                speedMultiplier = s.speedMultiplier,
                autoPlayMuted = s.autoPlayMuted
            )
        )
    }

    private fun persistCurrentSession() {
        val s = _state.value
        if (s.chatFeed.isEmpty()) return
        val firstPrompt = s.chatFeed.firstOrNull { it.isUser }?.text
            ?: s.currentStory?.title
            ?: "Whiteboard Video"
        val title = firstPrompt.lineSequence().firstOrNull()?.take(42)?.ifBlank { "Whiteboard Video" } ?: "Whiteboard Video"
        val updated = SavedChatSession(
            id = s.sessionId,
            title = title,
            updatedAtMs = System.currentTimeMillis(),
            entries = s.chatFeed
        )
        val merged = (listOf(updated) + s.sessions.filter { it.id != s.sessionId }).take(25)
        _state.update { it.copy(sessions = merged) }
        store.saveSessions(merged)
    }

    fun selectModel(modelId: String) {
        _state.update { it.copy(selectedModel = modelId, error = null) }
        persistSettings()
    }

    fun selectVoice(voice: PiperVoice) {
        _state.update { it.copy(selectedVoice = voice, error = null) }
        persistSettings()
    }

    fun selectDuration(preset: DurationPreset) {
        _state.update { it.copy(selectedDuration = preset, error = null) }
        persistSettings()
    }

    fun setSpeedMultiplier(speed: Float) {
        _state.update { it.copy(speedMultiplier = speed) }
        persistSettings()
    }

    fun setAutoPlayMuted(muted: Boolean) {
        _state.update { it.copy(autoPlayMuted = muted) }
        persistSettings()
    }

    fun startNewChat() {
        _state.update {
            it.copy(
                sessionId = UUID.randomUUID().toString(),
                currentStory = null,
                chatFeed = emptyList(),
                error = null,
                attachedFileName = null,
                attachedFileContent = null
            )
        }
    }

    fun loadSession(session: SavedChatSession) {
        _state.update {
            it.copy(
                sessionId = session.id,
                chatFeed = session.entries,
                currentStory = session.entries.lastOrNull { e -> e.story != null }?.story,
                error = null
            )
        }
    }

    fun deleteSession(sessionId: String) {
        val remaining = _state.value.sessions.filter { it.id != sessionId }
        store.saveSessions(remaining)
        _state.update { s ->
            if (s.sessionId == sessionId) {
                val next = remaining.firstOrNull()
                s.copy(
                    sessions = remaining,
                    sessionId = next?.id ?: UUID.randomUUID().toString(),
                    chatFeed = next?.entries ?: emptyList(),
                    currentStory = next?.entries?.lastOrNull { it.story != null }?.story
                )
            } else {
                s.copy(sessions = remaining)
            }
        }
    }

    fun attachFile(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            var name = "script.txt"
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = cursor.getString(idx) ?: name
                }
            }
            val rawText = try {
                resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    reader.readText().take(9000).trim()
                }.orEmpty()
            } catch (_: Exception) {
                ""
            }
            if (rawText.isNotEmpty()) {
                _state.update { it.copy(attachedFileName = name, attachedFileContent = rawText, error = null) }
            } else {
                _state.update { it.copy(error = "Could not read text from $name. Please attach a .txt, .md, or script file.") }
            }
        }
    }

    fun clearAttachment() {
        _state.update { it.copy(attachedFileName = null, attachedFileContent = null) }
    }

    fun loadDemoStory() {
        val voice = _state.value.selectedVoice
        val demo = if (voice.language == TtsLanguage.HINDI) buildHindiDemoStory() else buildEnglishDemoStory()
        val userEntry = ChatEntry(isUser = true, text = "Demo: ${demo.title}")
        val assistantEntry = ChatEntry(
            isUser = false,
            text = "Your video is ready!",
            modelLabel = "Demo",
            voiceId = voice.id,
            story = demo
        )
        _state.update { s ->
            s.copy(
                currentStory = demo,
                isLoading = false,
                error = null,
                lastTopic = demo.title,
                chatFeed = s.chatFeed + userEntry + assistantEntry
            )
        }
        persistCurrentSession()
    }

    fun generateStory(topicOrScript: String) {
        val typed = topicOrScript.trim()
        val fileContent = _state.value.attachedFileContent?.trim().orEmpty()
        val fileName = _state.value.attachedFileName

        if (typed.isEmpty() && fileContent.isEmpty()) {
            _state.update { it.copy(error = "Please enter a topic, paste a script, or upload a file.") }
            return
        }

        val combinedInput = buildString {
            if (typed.isNotEmpty()) append(typed)
            if (fileContent.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Uploaded Script/File (${fileName ?: "file"}):\n")
                append(fileContent)
            }
        }

        val displayUserText = typed.ifEmpty { "Animate uploaded file: ${fileName ?: "script"}" }

        val snapshot = _state.value
        val modelOpt = AI_MODELS.firstOrNull { it.id == snapshot.selectedModel } ?: AI_MODELS.first()
        val voice = snapshot.selectedVoice
        val duration = snapshot.selectedDuration

        _state.update { s ->
            s.copy(
                isLoading = true,
                loadingStatus = "Generating ${duration.label} script with ${modelOpt.name}...",
                error = null,
                lastTopic = displayUserText,
                attachedFileName = null,
                attachedFileContent = null,
                chatFeed = s.chatFeed + ChatEntry(
                    isUser = true,
                    text = displayUserText,
                    attachedFileName = fileName
                )
            )
        }
        persistCurrentSession()

        viewModelScope.launch {
            try {
                val systemPrompt = buildSystemPrompt(voice.language, duration)
                val userPrompt = buildString {
                    append("Topic or Script Input:\n")
                    append(combinedInput)
                    append("\n\nRequirements:\n")
                    append("- Target spoken duration: ${duration.seconds} seconds (strictly between 30s and 180s).\n")
                    append("- Create ${duration.minScenes} to ${duration.maxScenes} structured scenes.\n")
                    append("- Total narration words across all scenes: ~${duration.targetWords} words.\n")
                    append("- Output valid JSON only.")
                }

                val maxTok = when (duration) {
                    DurationPreset.S30 -> 1300
                    DurationPreset.S60 -> 1800
                    DurationPreset.S90 -> 2400
                    DurationPreset.S120 -> 3000
                    DurationPreset.S180 -> 3600
                }

                val request = AiRequest(
                    model = modelOpt.id,
                    messages = listOf(
                        Message("system", systemPrompt),
                        Message("user", userPrompt)
                    ),
                    temperature = 0.5,
                    maxTokens = maxTok
                )

                val response = withContext(Dispatchers.IO) { service.generateStory(request) }
                val raw = response.choices.firstOrNull()?.message?.content?.trim().orEmpty()
                if (raw.isEmpty()) throw IllegalStateException("AI returned an empty response.")

                _state.update { it.copy(loadingStatus = "Building Iconify whiteboard video...") }

                val parsed = withContext(Dispatchers.Default) {
                    parseAndStructureStory(raw, displayUserText, voice.language, duration)
                } ?: throw IllegalStateException("Could not parse AI storyboard JSON.")

                _state.update { s ->
                    s.copy(
                        currentStory = parsed,
                        isLoading = false,
                        loadingStatus = "",
                        error = null,
                        chatFeed = s.chatFeed + ChatEntry(
                            isUser = false,
                            text = "Your video is ready!",
                            modelLabel = modelOpt.name,
                            voiceId = voice.id,
                            story = parsed
                        )
                    )
                }
                persistCurrentSession()
            } catch (e: Exception) {
                val msg = e.message ?: "Network error while contacting LLM Hub."
                _state.update { s ->
                    s.copy(
                        isLoading = false,
                        loadingStatus = "",
                        error = msg,
                        chatFeed = s.chatFeed + ChatEntry(
                            isUser = false,
                            text = "Generation failed: $msg",
                            modelLabel = modelOpt.name,
                            isError = true
                        )
                    )
                }
                persistCurrentSession()
            }
        }
    }

    private fun buildSystemPrompt(language: TtsLanguage, duration: DurationPreset): String {
        val narrationLangRule = if (language == TtsLanguage.HINDI) {
            "Write every scene's 'narration' in natural, clear Hindi (Devanagari script) suitable for Piper Hindi TTS. Keep whiteboard 'title' and short 'caption'/'text' in crisp uppercase English (2-6 words) so the stroke plotter draws cleanly."
        } else {
            "Write every scene's 'narration' in clear, engaging spoken English suitable for Piper TTS. Keep whiteboard 'title' and short 'caption'/'text' in crisp uppercase English (2-6 words)."
        }

        return """
            You are an expert educational whiteboard-animation director.
            Return STRICT JSON only (no markdown fences, no commentary).

            Schema:
            {
              "title": "Short Lesson Title",
              "scenes": [
                {
                  "name": "Scene Short Name",
                  "layout": "3-col-flow" | "2x2-grid" | "2-panel",
                  "title": "ALL CAPS SCENE HEADING",
                  "titleColor": "#2563EB",
                  "narration": "Spoken voiceover for this scene.",
                  "holdSec": 1.2,
                  "steps": [
                    {"icon": "sun", "caption": "1. STEP CAPTION", "color": "#D97706"}
                  ],
                  "cards": [
                    {"icon": "brain", "text": "KEY FACT OR CONCEPT", "color": "#1E293B"}
                  ],
                  "bottomText": "OPTIONAL SHORT TAKEAWAY"
                }
              ]
            }

            Rules:
            1. Organize the topic in a clear teaching arc: Hook -> Core Idea -> Step-by-Step Mechanism -> Real Example / Key Facts -> Summary.
            2. If the user provides a script or uploaded file, preserve every key point across structured scenes without losing details.
            3. Use "3-col-flow" with exactly 3 items in "steps", OR "2x2-grid" with exactly 4 items in "cards", OR "2-panel" with 2 items in "steps". Mix layouts across scenes.
            4. For every "icon", use simple concrete English nouns/keywords (e.g., "anatomical heart", "lungs", "brain", "sun", "rocket", "battery", "water wave", "microscope", "dna", "shield", "chart", "light bulb", "globe", "gear") so Iconify multicolor SVGs match accurately.
            5. $narrationLangRule
            6. Calibrate total spoken narration across all scenes to ~${duration.targetWords} words (${duration.minScenes}-${duration.maxScenes} scenes) so the final audio+video is between 30 seconds and 180 seconds.
        """.trimIndent()
    }

    private fun parseAndStructureStory(
        raw: String,
        topic: String,
        language: TtsLanguage,
        duration: DurationPreset
    ): Story? {
        val json = extractJson(raw) ?: return null
        val obj = try { JSONObject(json) } catch (_: Exception) { return null }
        val title = obj.optString("title", topic.take(42)).ifBlank { topic.take(42).ifBlank { "Whiteboard Lesson" } }
        val scenesArr = obj.optJSONArray("scenes") ?: return null
        val parsedScenes = mutableListOf<Scene>()
        val accentPalette = listOf("#2563EB", "#DC2626", "#059669", "#D97706", "#7C3AED", "#0284C7")

        for (i in 0 until scenesArr.length()) {
            val scObj = scenesArr.optJSONObject(i) ?: continue
            val sceneName = scObj.optString("name", "Scene ${i + 1}").ifBlank { "Scene ${i + 1}" }
            val layout = scObj.optString("layout", "3-col-flow").lowercase().trim()
            val sceneTitle = scObj.optString("title", sceneName).uppercase().take(44)
            val titleColor = sanitizeHex(scObj.optString("titleColor", accentPalette[i % accentPalette.size]))
            val narration = scObj.optString("narration", "").trim()
            val holdSec = scObj.optDouble("holdSec", 1.2).toFloat().let { if (it.isNaN()) 1.2f else it.coerceIn(0.8f, 2.8f) }
            val bottomText = scObj.optString("bottomText", "").trim().uppercase().take(68)

            val items = mutableListOf<StoryItem>()
            if (sceneTitle.isNotBlank()) {
                items.add(
                    StoryItem(
                        type = "text",
                        text = sceneTitle,
                        placement = "top",
                        size = "lg",
                        color = titleColor,
                        style = if (i % 2 == 0) "highlight" else "callout",
                        align = "center"
                    )
                )
            }

            val stepsArr = scObj.optJSONArray("steps")
            val cardsArr = scObj.optJSONArray("cards")
            val legacyItemsArr = scObj.optJSONArray("items")

            when {
                layout == "2x2-grid" && cardsArr != null && cardsArr.length() > 0 -> {
                    items.add(StoryItem(type = "grid-dividers"))
                    val count = minOf(4, cardsArr.length())
                    for (c in 0 until count) {
                        val card = cardsArr.optJSONObject(c) ?: continue
                        val q = c + 1
                        val iconKw = card.optString("icon", "light bulb").ifBlank { "light bulb" }
                        val cardText = card.optString("text", "").trim().uppercase().take(54)
                        val cardColor = sanitizeHex(card.optString("color", "#1E293B"))
                        items.add(StoryItem(type = "icon", icon = iconKw, label = iconKw, placement = "q$q-icon", color = accentPalette[c % accentPalette.size]))
                        if (cardText.isNotEmpty()) {
                            items.add(
                                StoryItem(
                                    type = "text",
                                    text = cardText,
                                    placement = "q$q-text",
                                    size = "sm",
                                    color = cardColor,
                                    style = if (c % 2 == 0) "handwritten" else "bold",
                                    align = "left"
                                )
                            )
                        }
                    }
                }
                stepsArr != null && stepsArr.length() >= 3 -> {
                    val count = minOf(3, stepsArr.length())
                    for (st in 0 until count) {
                        val step = stepsArr.optJSONObject(st) ?: continue
                        val colIdx = st + 1
                        val iconKw = step.optString("icon", "gear").ifBlank { "gear" }
                        val cap = step.optString("caption", step.optString("text", "")).trim().uppercase().take(42)
                        val col = sanitizeHex(step.optString("color", accentPalette[st % accentPalette.size]))
                        items.add(StoryItem(type = "icon", icon = iconKw, label = iconKw, placement = "c3-$colIdx-icon", color = col))
                        if (cap.isNotEmpty()) {
                            items.add(
                                StoryItem(
                                    type = "text",
                                    text = cap,
                                    placement = "c3-$colIdx-cap",
                                    size = "sm",
                                    color = col,
                                    style = if (st == 1) "handwritten" else "bold",
                                    align = "center"
                                )
                            )
                        }
                        if (st < count - 1) {
                            items.add(StoryItem(type = "arrow", placement = "c3-arrow-$colIdx", color = "#64748B"))
                        }
                    }
                    if (bottomText.isNotEmpty()) {
                        items.add(StoryItem(type = "text", text = bottomText, placement = "bottom", size = "sm", color = "#334155", style = "italic"))
                    }
                }
                stepsArr != null && stepsArr.length() in 1..2 -> {
                    val s1 = stepsArr.optJSONObject(0)
                    val s2 = if (stepsArr.length() > 1) stepsArr.optJSONObject(1) else null
                    val icon1 = s1?.optString("icon", "light bulb").orEmpty().ifBlank { "light bulb" }
                    items.add(StoryItem(type = "icon", icon = icon1, label = icon1, placement = "left", color = accentPalette[0]))
                    if (s2 != null) {
                        val icon2 = s2.optString("icon", "rocket").ifBlank { "rocket" }
                        items.add(StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"))
                        items.add(StoryItem(type = "icon", icon = icon2, label = icon2, placement = "right", color = accentPalette[2]))
                    } else {
                        val cap1 = s1?.optString("caption", "").orEmpty().uppercase()
                        if (cap1.isNotEmpty()) {
                            items.add(StoryItem(type = "text", text = cap1, placement = "right", size = "sm", color = "#1E293B", style = "handwritten"))
                        }
                    }
                    val combinedBottom = bottomText.ifEmpty {
                        listOfNotNull(
                            s1?.optString("caption", "")?.takeIf { it.isNotBlank() },
                            s2?.optString("caption", "")?.takeIf { it.isNotBlank() }
                        ).joinToString(" • ").uppercase().take(72)
                    }
                    if (combinedBottom.isNotEmpty()) {
                        items.add(StoryItem(type = "text", text = combinedBottom, placement = "bottom", size = "sm", color = "#334155", style = "italic"))
                    }
                }
                legacyItemsArr != null -> parseLegacyItems(legacyItemsArr, items)
                else -> {
                    items.add(StoryItem(type = "icon", icon = topic, label = sceneName, placement = "left", color = titleColor))
                    if (narration.isNotBlank()) {
                        items.add(StoryItem(type = "text", text = sceneName.uppercase(), placement = "right", size = "md", color = "#1E293B", style = "handwritten"))
                    }
                }
            }

            parsedScenes.add(Scene(name = sceneName, layout = layout, holdSec = holdSec, narration = narration, items = items))
        }

        if (parsedScenes.isEmpty()) return null
        val enforced = enforceDurationBounds(parsedScenes, minSec = 30f, maxSec = 180f)
        return Story(title = title, scenes = enforced, languageCode = language.code)
    }

    private fun parseLegacyItems(arr: JSONArray, out: MutableList<StoryItem>) {
        for (j in 0 until arr.length()) {
            val it = arr.optJSONObject(j) ?: continue
            val t = it.optString("type", "text")
            val pl = it.optString("placement", "center")
            if (t == "icon" || t == "character") {
                val kw = it.optString("icon", it.optString("character", "light bulb"))
                out.add(StoryItem(type = "icon", icon = kw, label = it.optString("label", kw), placement = pl))
            } else {
                val txt = it.optString("text", "").trim()
                if (txt.isNotEmpty()) {
                    out.add(StoryItem(type = "text", text = txt.uppercase(), placement = pl, size = it.optString("size", "md"), color = sanitizeHex(it.optString("color", "#1E293B"))))
                }
            }
        }
    }

    private fun enforceDurationBounds(scenes: List<Scene>, minSec: Float, maxSec: Float): List<Scene> {
        var current = scenes
        val estSec = current.sumOf { (estimatedSceneDurationUs(it) + 650_000L) } / 1_000_000f
        if (estSec < minSec) {
            val deficitPerScene = ((minSec - estSec) / current.size.coerceAtLeast(1)).coerceIn(0.5f, 4.0f)
            current = current.map { sc ->
                val baseDraw = (estimatedSceneDurationUs(sc) / 1_000_000f)
                sc.copy(holdSec = maxOf(sc.holdSec, baseDraw + deficitPerScene).coerceAtMost(8.0f))
            }
        } else if (estSec > maxSec) {
            val trimmed = mutableListOf<Scene>()
            var acc = 0f
            for (sc in current) {
                val d = (estimatedSceneDurationUs(sc) + 650_000L) / 1_000_000f
                if (trimmed.size >= 4 && acc + d > maxSec) break
                trimmed.add(sc.copy(holdSec = sc.holdSec.coerceAtMost(1.5f)))
                acc += d
            }
            current = trimmed
        }
        return current
    }

    private fun sanitizeHex(raw: String): String {
        val t = raw.trim()
        return if (Regex("^#[0-9a-fA-F]{6}$").matches(t)) t else "#1E293B"
    }

    private fun extractJson(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    private fun buildEnglishDemoStory(): Story = Story(
        title = "How the Human Heart Works",
        languageCode = "en",
        scenes = listOf(
            Scene(
                name = "The Nonstop Engine",
                layout = "2-panel",
                holdSec = 1.2f,
                narration = "Your heart is a tireless muscular pump, roughly the size of your fist, beating over one hundred thousand times every single day.",
                items = listOf(
                    StoryItem(type = "text", text = "HOW THE HUMAN HEART WORKS", placement = "top", size = "lg", color = "#DC2626", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:anatomical-heart", label = "anatomical heart", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:beating-heart", label = "beating heart", placement = "right"),
                    StoryItem(type = "text", text = "100,000 BEATS EVERY SINGLE DAY", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            ),
            Scene(
                name = "Circulation Loop",
                layout = "3-col-flow",
                holdSec = 1.2f,
                narration = "First, the right side receives oxygen-poor blood from your body and sends it straight to your lungs to pick up fresh oxygen.",
                items = listOf(
                    StoryItem(type = "text", text = "THE COMPLETE CIRCULATION LOOP", placement = "top", size = "lg", color = "#2563EB", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:drop-of-blood", label = "blood", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. RIGHT SIDE COLLECTS", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:lungs", label = "lungs", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. LUNGS ADD OXYGEN", placement = "c3-2-cap", size = "sm", color = "#0284C7", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:person-standing", label = "body", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. LEFT SIDE POWERS BODY", placement = "c3-3-cap", size = "sm", color = "#DC2626", style = "bold"),
                    StoryItem(type = "text", text = "OXYGEN RICH BLOOD FLOWS THROUGH ARTERIES", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "4-Chamber Design",
                layout = "2x2-grid",
                holdSec = 1.2f,
                narration = "Inside, four chambers and four one-way valves keep blood moving smoothly forward while electrical pulses from the pacemaker node set the rhythm.",
                items = listOf(
                    StoryItem(type = "text", text = "INSIDE THE 4-CHAMBER ENGINE", placement = "top", size = "lg", color = "#059669", style = "callout"),
                    StoryItem(type = "grid-dividers"),
                    StoryItem(type = "icon", icon = "openmoji:drop-of-blood", label = "blood", placement = "q1-icon"),
                    StoryItem(type = "text", text = "5 LITERS PUMPED EVERY MINUTE", placement = "q1-text", size = "sm", color = "#1E293B", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:high-voltage", label = "pulse", placement = "q2-icon"),
                    StoryItem(type = "text", text = "SA NODE FIRES ELECTRIC RHYTHM", placement = "q2-text", size = "sm", color = "#D97706", style = "bold", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:shield", label = "valves", placement = "q3-icon"),
                    StoryItem(type = "text", text = "4 VALVES PREVENT BACKFLOW", placement = "q3-text", size = "sm", color = "#059669", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:anatomical-heart", label = "heart", placement = "q4-icon"),
                    StoryItem(type = "text", text = "FEEDS EVERY ORGAN AND CELL", placement = "q4-text", size = "sm", color = "#DC2626", style = "bold", align = "left")
                )
            ),
            Scene(
                name = "Healthy Heart Recap",
                layout = "3-col-flow",
                holdSec = 1.4f,
                narration = "Regular exercise, balanced nutrition, and deep sleep keep this incredible biological engine strong for a lifetime.",
                items = listOf(
                    StoryItem(type = "text", text = "KEEP YOUR HEART STRONG", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:person-running", label = "exercise", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. DAILY MOVEMENT", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:red-apple", label = "nutrition", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. CLEAN NUTRITION", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:sleeping-face", label = "rest", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. RESTFUL SLEEP", placement = "c3-3-cap", size = "sm", color = "#7C3AED", style = "bold"),
                    StoryItem(type = "text", text = "ONE HEART WORKING 24/7 FOR YOU", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            )
        )
    )

    private fun buildHindiDemoStory(): Story = Story(
        title = "मानव हृदय कैसे काम करता है",
        languageCode = "hi",
        scenes = listOf(
            Scene(
                name = "हृदय का इंजन",
                layout = "2-panel",
                holdSec = 1.2f,
                narration = "हमारा हृदय एक शक्तिशाली मांसपेशी पंप है, जो बिना रुके हर दिन लगभग एक लाख बार धड़कता है।",
                items = listOf(
                    StoryItem(type = "text", text = "HOW THE HUMAN HEART WORKS", placement = "top", size = "lg", color = "#DC2626", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:anatomical-heart", label = "heart", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:beating-heart", label = "beating heart", placement = "right"),
                    StoryItem(type = "text", text = "100,000 BEATS EVERY DAY", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            ),
            Scene(
                name = "रक्त संचार चक्र",
                layout = "3-col-flow",
                holdSec = 1.2f,
                narration = "सबसे पहले दायाँ भाग शरीर से रक्त लेकर फेफड़ों में भेजता है, जहाँ रक्त को ताज़ा ऑक्सीजन मिलती है। इसके बाद बायाँ भाग इसे पूरे शरीर में पहुँचाता है।",
                items = listOf(
                    StoryItem(type = "text", text = "BLOOD CIRCULATION LOOP", placement = "top", size = "lg", color = "#2563EB", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:drop-of-blood", label = "blood", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. RIGHT SIDE PUMPS", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:lungs", label = "lungs", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. LUNGS ADD OXYGEN", placement = "c3-2-cap", size = "sm", color = "#0284C7", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:person-standing", label = "body", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. LEFT FEEDS BODY", placement = "c3-3-cap", size = "sm", color = "#DC2626", style = "bold"),
                    StoryItem(type = "text", text = "4 CHAMBERS KEEP BLOOD MOVING", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "हृदय के मुख्य तथ्य",
                layout = "2x2-grid",
                holdSec = 1.2f,
                narration = "हमारा दिल हर मिनट पाँच लीटर रक्त पंप करता है। इसके चार वाल्व रक्त को उल्टी दिशा में बहने से रोकते हैं।",
                items = listOf(
                    StoryItem(type = "text", text = "INSIDE THE 4 CHAMBERS", placement = "top", size = "lg", color = "#059669", style = "callout"),
                    StoryItem(type = "grid-dividers"),
                    StoryItem(type = "icon", icon = "openmoji:drop-of-blood", label = "blood", placement = "q1-icon"),
                    StoryItem(type = "text", text = "5 LITERS PER MINUTE", placement = "q1-text", size = "sm", color = "#1E293B", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:high-voltage", label = "pulse", placement = "q2-icon"),
                    StoryItem(type = "text", text = "ELECTRIC PULSE SIGNAL", placement = "q2-text", size = "sm", color = "#D97706", style = "bold", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:shield", label = "valves", placement = "q3-icon"),
                    StoryItem(type = "text", text = "4 ONE-WAY VALVES", placement = "q3-text", size = "sm", color = "#059669", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:anatomical-heart", label = "heart", placement = "q4-icon"),
                    StoryItem(type = "text", text = "NONSTOP ENERGY PUMP", placement = "q4-text", size = "sm", color = "#DC2626", style = "bold", align = "left")
                )
            ),
            Scene(
                name = "स्वस्थ जीवन",
                layout = "3-col-flow",
                holdSec = 1.4f,
                narration = "रोज़ाना व्यायाम, संतुलित आहार और अच्छी नींद आपके दिल को जीवन भर स्वस्थ और मज़बूत बनाए रखते हैं।",
                items = listOf(
                    StoryItem(type = "text", text = "KEEP YOUR HEART HEALTHY", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:person-running", label = "exercise", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. DAILY EXERCISE", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:red-apple", label = "food", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. HEALTHY FOOD", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:sleeping-face", label = "sleep", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. GOOD SLEEP", placement = "c3-3-cap", size = "sm", color = "#7C3AED", style = "bold"),
                    StoryItem(type = "text", text = "HEALTHY HEART, HAPPY LIFE", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            )
        )
    )
}

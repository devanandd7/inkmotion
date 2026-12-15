package com.primadex.drawingandstory.story

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.primadex.drawingandstory.BuildConfig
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
        id = "deepseek-flash",
        name = "DeepSeek Flash",
        description = "Ultra-fast cloud DeepSeek V4.1 Flash for rich structured scripts",
        badge = "FLASH"
    ),
    AiModelOption(
        id = "spark-4b",
        name = "Spark 4B",
        description = "Fast LLM Hub model (~10 tok/s)",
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

enum class DemoPreset(val title: String, val subtitle: String) {
    HISTORICAL_3M("History 3m: Lincoln", "3-min Historical Demo (Portraits, Maps & Timeline)"),
    PHOTOSYNTHESIS("Photosynthesis", "Bioicons + Chem Molecules + LaTeX Equation")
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
const val DEEPSEEK_BASE_URL = "https://api.deepseek.com/"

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

    private val hubService: AiService = Retrofit.Builder()
        .baseUrl(AI_BASE_URL)
        .client(httpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(AiService::class.java)

    private val deepSeekService: DeepSeekService = Retrofit.Builder()
        .baseUrl(DEEPSEEK_BASE_URL)
        .client(httpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(DeepSeekService::class.java)

    private fun loadInitialState(): StoryboardState {
        val settings = store.loadSettings()
        val sessions = store.loadSessions()
        val latest = sessions.firstOrNull()
        val defaultModel = if (settings.selectedModelId == "spark-4b" && BuildConfig.DEEPSEEK_API_KEY.isNotBlank()) {
            "deepseek-flash"
        } else settings.selectedModelId
        return StoryboardState(
            sessionId = latest?.id ?: UUID.randomUUID().toString(),
            sessions = sessions,
            currentStory = latest?.entries?.lastOrNull { it.story != null }?.story,
            selectedModel = defaultModel,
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
                    reader.readText().take(12000).trim()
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

    fun loadDemoStory(preset: DemoPreset = DemoPreset.HISTORICAL_3M) {
        val voice = _state.value.selectedVoice
        val demo = when (preset) {
            DemoPreset.HISTORICAL_3M ->
                if (voice.language == TtsLanguage.HINDI) buildHindiLincoln3MinDemo() else buildEnglishLincoln3MinDemo()
            DemoPreset.PHOTOSYNTHESIS ->
                if (voice.language == TtsLanguage.HINDI) buildHindiPhotosynthesisDemo() else buildEnglishPhotosynthesisDemo()
        }
        val userEntry = ChatEntry(isUser = true, text = "Demo: ${demo.title}")
        val assistantEntry = ChatEntry(
            isUser = false,
            text = "Your video is ready!",
            modelLabel = preset.title,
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
                    append("- Use smart domain visuals (portrait, map, bioicon, molecule, formula, timeline, icon) wherever appropriate.\n")
                    append("- Output valid JSON only.")
                }

                val isDeepSeek = modelOpt.id == "deepseek-flash"
                val maxTok = if (isDeepSeek) {
                    10000
                } else {
                    when (duration) {
                        DurationPreset.S30 -> 1500
                        DurationPreset.S60 -> 2100
                        DurationPreset.S90 -> 2800
                        DurationPreset.S120 -> 3500
                        DurationPreset.S180 -> 4400
                    }
                }

                val request = AiRequest(
                    model = modelOpt.id,
                    messages = listOf(
                        Message("system", systemPrompt),
                        Message("user", userPrompt)
                    ),
                    temperature = 0.5,
                    maxTokens = maxTok,
                    reasoningEffort = if (isDeepSeek) "low" else null
                )

                val response = withContext(Dispatchers.IO) {
                    if (isDeepSeek) {
                        val key = BuildConfig.DEEPSEEK_API_KEY
                        if (key.isBlank()) {
                            throw IllegalStateException("DEEPSEEK_API_KEY missing in .env file. Rebuild after adding it.")
                        }
                        deepSeekService.generateStory("Bearer $key", request)
                    } else {
                        hubService.generateStory(request)
                    }
                }

                val raw = response.choices.firstOrNull()?.message?.content?.trim().orEmpty()
                if (raw.isEmpty()) throw IllegalStateException("AI returned an empty response.")

                _state.update { it.copy(loadingStatus = "Resolving SVGs, maps & formulas...") }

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
                val msg = e.message ?: "Network error while contacting AI endpoint."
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
            "Write every scene's 'narration' in natural, clear Hindi (Devanagari script) suitable for Piper Hindi TTS. Keep whiteboard 'title' and short 'caption'/'text' in crisp uppercase English (2-6 words)."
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
                  "layout": "3-col-flow" | "2x2-grid" | "2-panel" | "wide-visual",
                  "title": "ALL CAPS SCENE HEADING",
                  "titleColor": "#2563EB",
                  "narration": "Spoken voiceover for this scene.",
                  "holdSec": 1.0,
                  "visual": {"type": "map"|"portrait"|"formula"|"timeline"|"molecule"|"bioicon"|"icon", "value": "...", "color": "#2563EB"},
                  "steps": [
                    {"type": "icon"|"portrait"|"map"|"bioicon"|"molecule"|"formula", "icon": "sun", "caption": "1. STEP CAPTION", "color": "#D97706"}
                  ],
                  "cards": [
                    {"type": "icon"|"bioicon"|"molecule", "icon": "brain", "text": "KEY FACT OR CONCEPT", "color": "#1E293B"}
                  ],
                  "bottomText": "OPTIONAL SHORT TAKEAWAY"
                }
              ]
            }

            Smart Visual Types (choose the most authentic visual for the subject!):
            - "portrait": For historical leaders/scientists (value = person full name, e.g. "Abraham Lincoln", "Albert Einstein", "Mahatma Gandhi").
            - "map": For history, geopolitics, geography (value = ISO codes or country names, e.g. "US", "IN", "FR,DE,GB", or "WORLD").
            - "timeline": For historical events & biographies (value = "1809:BORN|1860:PRESIDENT|1863:EMANCIPATION|1865:AMENDMENT", max 4-5 milestones).
            - "bioicon": For biology, anatomy, plants, cells (value = "chloroplast", "leaf", "mitochondria", "dna", "cell", "neuron", "dicotseedling").
            - "molecule": For chemistry structures (value = "glucose", "co2", "h2o", "o2", "ch4", "benzene", "ethanol").
            - "formula": For physics, math, chemistry equations in LaTeX (value = "6CO_2 + 6H_2O \\rightarrow C_6H_{12}O_6 + 6O_2" or "E = mc^2").
            - "icon": General multicolor Iconify icons (concrete English nouns like "anatomical heart", "rocket", "sun", "shield", "scale", "book", "chart").

            Rules:
            1. Structure the topic clearly: Hook -> Context/Core Idea -> Step-by-Step Mechanism/Timeline -> Key Facts/Equations -> Summary.
            2. If user supplies a script or uploaded file, preserve every key detail across scenes.
            3. Use "3-col-flow" (3 items in "steps"), "2x2-grid" (4 items in "cards"), "2-panel" (1-2 items in "steps"), or "wide-visual" (1 central "visual" like a formula, timeline, or map + "bottomText").
            4. $narrationLangRule
            5. Calibrate total narration across all scenes to ~${duration.targetWords} words (${duration.minScenes}-${duration.maxScenes} scenes) so final audio+video is between 30s and 180s.
        """.trimIndent()
    }

    private fun parseAndStructureStory(
        raw: String,
        topic: String,
        language: TtsLanguage,
        duration: DurationPreset
    ): Story? {
        val json = extractJson(raw) ?: salvageTruncatedJson(raw) ?: return null
        val obj = try { JSONObject(json) } catch (_: Exception) {
            salvageTruncatedJson(raw)?.let { salvaged ->
                try { JSONObject(salvaged) } catch (_: Exception) { null }
            } ?: return null
        }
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
            val holdSec = scObj.optDouble("holdSec", 1.0).toFloat().let { if (it.isNaN()) 1.0f else it.coerceIn(0.8f, 2.5f) }
            val bottomText = scObj.optString("bottomText", "").trim().uppercase().take(72)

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

            val visualObj = scObj.optJSONObject("visual")
            val stepsArr = scObj.optJSONArray("steps")
            val cardsArr = scObj.optJSONArray("cards")
            val legacyItemsArr = scObj.optJSONArray("items")

            when {
                layout == "wide-visual" && visualObj != null -> {
                    val vType = sanitizeVisualType(visualObj.optString("type", "icon"))
                    val vVal = visualObj.optString("value", visualObj.optString("icon", topic))
                    val vCol = sanitizeHex(visualObj.optString("color", titleColor))
                    if (vType == "portrait" && (vVal.contains("&") || vVal.contains(" vs ", ignoreCase = true) || vVal.contains(" and ", ignoreCase = true))) {
                        val parts = vVal.split(Regex("\\s*(?:&|\\bvs\\b|\\band\\b)\\s*", RegexOption.IGNORE_CASE))
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                        if (parts.size >= 2) {
                            items.add(buildDomainStoryItem("portrait", parts[0], "left", accentPalette[0]))
                            items.add(StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"))
                            items.add(buildDomainStoryItem("portrait", parts[1], "right", accentPalette[2]))
                        } else {
                            items.add(buildDomainStoryItem(vType, vVal, "mid-wide", vCol))
                        }
                    } else {
                        items.add(buildDomainStoryItem(vType, vVal, "mid-wide", vCol))
                    }
                    if (bottomText.isNotEmpty()) {
                        items.add(StoryItem(type = "text", text = bottomText, placement = "bottom", size = "sm", color = "#334155", style = "callout"))
                    }
                }
                layout == "2-panel" && visualObj != null && stepsArr != null && stepsArr.length() > 0 -> {
                    // When AI provides a main portrait/map/bioicon visual + caption steps, show visual on left and captions on right
                    val vType = sanitizeVisualType(visualObj.optString("type", "icon"))
                    val vVal = visualObj.optString("value", visualObj.optString("icon", topic))
                    val vCol = sanitizeHex(visualObj.optString("color", titleColor))
                    items.add(buildDomainStoryItem(vType, vVal, "left", vCol))
                    val summaryCaps = (0 until minOf(3, stepsArr.length()))
                        .mapNotNull { stepsArr.optJSONObject(it)?.optString("caption", "")?.trim()?.takeIf { c -> c.isNotEmpty() } }
                        .joinToString(" • ")
                        .uppercase()
                        .take(72)
                    if (summaryCaps.isNotEmpty()) {
                        items.add(StoryItem(type = "text", text = summaryCaps, placement = "right", size = "sm", color = "#1E293B", style = "handwritten", align = "left"))
                    }
                    if (bottomText.isNotEmpty()) {
                        items.add(StoryItem(type = "text", text = bottomText, placement = "bottom", size = "sm", color = "#334155", style = "callout"))
                    }
                }
                layout == "2x2-grid" && cardsArr != null && cardsArr.length() > 0 -> {
                    items.add(StoryItem(type = "grid-dividers"))
                    val count = minOf(4, cardsArr.length())
                    for (c in 0 until count) {
                        val card = cardsArr.optJSONObject(c) ?: continue
                        val q = c + 1
                        val cType = sanitizeVisualType(card.optString("type", "icon"))
                        val iconKw = card.optString("icon", card.optString("value", "light bulb")).ifBlank { "light bulb" }
                        val cardText = card.optString("text", "").trim().uppercase().take(54)
                        val cardColor = sanitizeHex(card.optString("color", "#1E293B"))
                        items.add(buildDomainStoryItem(cType, iconKw, "q$q-icon", accentPalette[c % accentPalette.size]))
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
                        val sType = sanitizeVisualType(step.optString("type", "icon"))
                        val iconKw = step.optString("icon", step.optString("value", "gear")).ifBlank { "gear" }
                        val cap = step.optString("caption", step.optString("text", "")).trim().uppercase().take(42)
                        val col = sanitizeHex(step.optString("color", accentPalette[st % accentPalette.size]))
                        items.add(buildDomainStoryItem(sType, iconKw, "c3-$colIdx-icon", col))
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
                    val t1 = sanitizeVisualType(s1?.optString("type", "icon") ?: "icon")
                    val v1 = s1?.optString("icon", s1.optString("value", "light bulb")).orEmpty().ifBlank { "light bulb" }
                    items.add(buildDomainStoryItem(t1, v1, "left", accentPalette[0]))
                    if (s2 != null) {
                        val t2 = sanitizeVisualType(s2.optString("type", "icon"))
                        val v2 = s2.optString("icon", s2.optString("value", "rocket")).ifBlank { "rocket" }
                        items.add(StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"))
                        items.add(buildDomainStoryItem(t2, v2, "right", accentPalette[2]))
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

    private fun sanitizeVisualType(raw: String): String {
        val t = raw.lowercase().trim()
        return if (t in setOf("icon", "portrait", "map", "bioicon", "molecule", "formula", "timeline")) t else "icon"
    }

    private fun buildDomainStoryItem(type: String, value: String, placement: String, color: String): StoryItem {
        return when (type) {
            "formula", "timeline", "molecule" -> StoryItem(type = type, text = value, label = value, placement = placement, color = color)
            else -> StoryItem(type = type, icon = value, label = value, placement = placement, color = color)
        }
    }

    private fun parseLegacyItems(arr: JSONArray, out: MutableList<StoryItem>) {
        for (j in 0 until arr.length()) {
            val it = arr.optJSONObject(j) ?: continue
            val t = it.optString("type", "text")
            val pl = it.optString("placement", "center")
            if (t in setOf("icon", "character", "portrait", "map", "bioicon")) {
                val kw = it.optString("icon", it.optString("character", "light bulb"))
                out.add(StoryItem(type = if (t == "character") "icon" else t, icon = kw, label = it.optString("label", kw), placement = pl))
            } else {
                val txt = it.optString("text", "").trim()
                if (txt.isNotEmpty()) {
                    out.add(StoryItem(type = t, text = txt, placement = pl, size = it.optString("size", "md"), color = sanitizeHex(it.optString("color", "#1E293B"))))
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
        val cleaned = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return cleaned.substring(start, end + 1)
    }

    private fun salvageTruncatedJson(raw: String): String? {
        val cleaned = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
        val scenesKey = cleaned.indexOf("\"scenes\"")
        if (scenesKey < 0) return null
        val arrStart = cleaned.indexOf('[', scenesKey)
        if (arrStart < 0) return null

        val completeObjects = mutableListOf<String>()
        var depth = 0
        var objStart = -1
        var inStr = false
        var esc = false
        for (i in (arrStart + 1) until cleaned.length) {
            val ch = cleaned[i]
            if (esc) { esc = false; continue }
            if (ch == '\\' && inStr) { esc = true; continue }
            if (ch == '"') { inStr = !inStr; continue }
            if (inStr) continue
            if (ch == '{') {
                if (depth == 0) objStart = i
                depth++
            } else if (ch == '}') {
                depth--
                if (depth == 0 && objStart >= 0) {
                    completeObjects.add(cleaned.substring(objStart, i + 1))
                    objStart = -1
                }
            }
        }
        if (completeObjects.isEmpty()) return null
        return "{\"title\":\"Whiteboard Story\",\"scenes\":[${completeObjects.joinToString(",")}]}"
    }

    // =========================================================================
    // DEMO 1: 3-MINUTE HISTORICAL DEMO (ABRAHAM LINCOLN — PORTRAITS, MAPS, TIMELINE)
    // =========================================================================

    private fun buildEnglishLincoln3MinDemo(): Story = Story(
        title = "Abraham Lincoln: Saving the Union",
        languageCode = "en",
        scenes = listOf(
            Scene(
                name = "Humble Log Cabin Roots",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "In eighteen oh nine, Abraham Lincoln was born in a single-room wooden log cabin in Kentucky. With less than a year of formal schooling, he taught himself by reading borrowed books beside a flickering fireplace every night.",
                items = listOf(
                    StoryItem(type = "text", text = "ABRAHAM LINCOLN (1809 - 1865)", placement = "top", size = "lg", color = "#1E293B", style = "highlight"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Abraham Lincoln", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:open-book", label = "self taught", placement = "right"),
                    StoryItem(type = "text", text = "BORN IN KENTUCKY • SELF-TAUGHT LAWYER", placement = "bottom", size = "sm", color = "#2563EB", style = "callout")
                )
            ),
            Scene(
                name = "Map of a Divided Nation",
                layout = "wide-visual",
                holdSec = 1.0f,
                narration = "By eighteen sixty, the United States stood on the brink of collapse. Northern industrial states wanted to stop the expansion of slavery, while eleven Southern states broke away to form the Confederacy.",
                items = listOf(
                    StoryItem(type = "text", text = "1860: A NATION DIVIDED IN TWO", placement = "top", size = "lg", color = "#DC2626", style = "highlight"),
                    StoryItem(type = "map", icon = "US", label = "United States Map", placement = "mid-wide", color = "#2563EB"),
                    StoryItem(type = "text", text = "UNION NORTH VS CONFEDERATE SOUTH", placement = "bottom", size = "sm", color = "#DC2626", style = "callout")
                )
            ),
            Scene(
                name = "The Election of 1860",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "Elected the sixteenth President of the United States, Lincoln entered the White House facing the greatest constitutional crisis in American history, determined to preserve democracy without compromise.",
                items = listOf(
                    StoryItem(type = "text", text = "16TH PRESIDENT OF THE UNITED STATES", placement = "top", size = "lg", color = "#2563EB", style = "callout"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Lincoln", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. ELECTED IN 1860", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:classical-building", label = "white house", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. FACED SECESSION", placement = "c3-2-cap", size = "sm", color = "#D97706", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:balance-scale", label = "constitution", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. DEFENDED THE UNION", placement = "c3-3-cap", size = "sm", color = "#059669", style = "bold"),
                    StoryItem(type = "text", text = "A HOUSE DIVIDED AGAINST ITSELF CANNOT STAND", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "Key Historical Timeline",
                layout = "wide-visual",
                holdSec = 1.0f,
                narration = "Across five intense years from eighteen sixty-one to eighteen sixty-five, Lincoln guided the nation from civil war onset through emancipation, Gettysburg, and total reunification.",
                items = listOf(
                    StoryItem(type = "text", text = "THE TIMELINE THAT CHANGED HISTORY", placement = "top", size = "lg", color = "#7C3AED", style = "highlight"),
                    StoryItem(type = "timeline", text = "1809:BORN|1861:CIVIL WAR|1863:EMANCIPATION|1865:13TH AMEND", placement = "mid-wide", color = "#2563EB"),
                    StoryItem(type = "text", text = "5 YEARS THAT REDEFINED FREEDOM AND DEMOCRACY", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            ),
            Scene(
                name = "Civil War Strategy",
                layout = "2x2-grid",
                holdSec = 1.0f,
                narration = "During the Civil War, Lincoln personally mastered military telegraph communications, appointed Ulysses S. Grant, enforced a naval blockade, and used railways to move Union troops rapidly across battlefields.",
                items = listOf(
                    StoryItem(type = "text", text = "LINCOLN'S WARTIME LEADERSHIP", placement = "top", size = "lg", color = "#D97706", style = "callout"),
                    StoryItem(type = "grid-dividers"),
                    StoryItem(type = "icon", icon = "openmoji:locomotive", label = "railways", placement = "q1-icon"),
                    StoryItem(type = "text", text = "RAILROADS MOVED UNION TROOPS", placement = "q1-text", size = "sm", color = "#1E293B", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:high-voltage", label = "telegraph", placement = "q2-icon"),
                    StoryItem(type = "text", text = "TELEGRAPH SENT REAL-TIME ORDERS", placement = "q2-text", size = "sm", color = "#2563EB", style = "bold", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:shield", label = "union", placement = "q3-icon"),
                    StoryItem(type = "text", text = "NAVAL BLOCKADE CUT SUPPLIES", placement = "q3-text", size = "sm", color = "#059669", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:compass", label = "strategy", placement = "q4-icon"),
                    StoryItem(type = "text", text = "APPOINTED GENERAL U.S. GRANT", placement = "q4-text", size = "sm", color = "#DC2626", style = "bold", align = "left")
                )
            ),
            Scene(
                name = "Emancipation Proclamation",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "On January first, eighteen sixty-three, Lincoln signed the historic Emancipation Proclamation. It declared millions of enslaved people forever free and transformed the war into a moral battle for human liberty.",
                items = listOf(
                    StoryItem(type = "text", text = "1863: EMANCIPATION PROCLAMATION", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:scroll", label = "decree", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. EXECUTIVE ORDER", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:broken-chain", label = "freedom", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. ENDED BONDAGE", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:dove", label = "liberty", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. MORAL PURPOSE", placement = "c3-3-cap", size = "sm", color = "#7C3AED", style = "bold"),
                    StoryItem(type = "text", text = "OVER 3.5 MILLION ENSLAVED PEOPLE DECLARED FREE", placement = "bottom", size = "sm", color = "#059669", style = "callout")
                )
            ),
            Scene(
                name = "Gettysburg Address",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "Months later at Gettysburg, Lincoln spoke for just two minutes, delivering two hundred and seventy-two words that redefined democracy as government of the people, by the people, and for the people.",
                items = listOf(
                    StoryItem(type = "text", text = "THE GETTYSBURG ADDRESS (1863)", placement = "top", size = "lg", color = "#2563EB", style = "highlight"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Lincoln", placement = "left"),
                    StoryItem(type = "text", text = "OF THE PEOPLE, BY THE PEOPLE, FOR THE PEOPLE", placement = "right", size = "md", color = "#1E293B", style = "callout"),
                    StoryItem(type = "text", text = "ONLY 272 WORDS • SPOKEN IN 2 MINUTES", placement = "bottom", size = "sm", color = "#64748B", style = "italic")
                )
            ),
            Scene(
                name = "13th Amendment & Unity",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "In eighteen sixty-five, Lincoln fought tirelessly to pass the Thirteenth Amendment through Congress, permanently abolishing slavery across the entire nation before the Civil War finally ended at Appomattox.",
                items = listOf(
                    StoryItem(type = "text", text = "1865: 13TH AMENDMENT & PEACE", placement = "top", size = "lg", color = "#059669", style = "callout"),
                    StoryItem(type = "icon", icon = "openmoji:classical-building", label = "congress", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. PASSED CONGRESS", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:check-mark-button", label = "law", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. ABOLISHED SLAVERY", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:handshake", label = "peace", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. NATION REUNITED", placement = "c3-3-cap", size = "sm", color = "#7C3AED", style = "bold"),
                    StoryItem(type = "text", text = "WITH MALICE TOWARD NONE, WITH CHARITY FOR ALL", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "Global Legacy",
                layout = "2-panel",
                holdSec = 1.2f,
                narration = "Though Lincoln's life was tragically cut short in April eighteen sixty-five, his courage saved the American republic and inspired democratic movements and human rights leaders all around the world.",
                items = listOf(
                    StoryItem(type = "text", text = "A LEGACY FELT AROUND THE WORLD", placement = "top", size = "lg", color = "#7C3AED", style = "highlight"),
                    StoryItem(type = "map", icon = "WORLD", label = "World Map", placement = "left", color = "#059669"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Abraham Lincoln", placement = "right"),
                    StoryItem(type = "text", text = "EQUALITY • UNITY • DEMOCRACY FOREVER", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            )
        )
    )

    private fun buildHindiLincoln3MinDemo(): Story = Story(
        title = "अब्राहम लिंकन: इतिहास का निर्णायक मोड़",
        languageCode = "hi",
        scenes = listOf(
            Scene(
                name = "साधारण बचपन",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "सन् अट्ठारह सौ नौ में अब्राहम लिंकन का जन्म केंटकी की एक छोटी लकड़ी की झोपड़ी में हुआ था। बहुत कम स्कूली शिक्षा के बावजूद, उन्होंने रात को आग की रोशनी में किताबें पढ़कर खुद को शिक्षित किया।",
                items = listOf(
                    StoryItem(type = "text", text = "ABRAHAM LINCOLN (1809 - 1865)", placement = "top", size = "lg", color = "#1E293B", style = "highlight"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Abraham Lincoln", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:open-book", label = "books", placement = "right"),
                    StoryItem(type = "text", text = "BORN IN KENTUCKY • SELF-TAUGHT LAWYER", placement = "bottom", size = "sm", color = "#2563EB", style = "callout")
                )
            ),
            Scene(
                name = "बँटा हुआ अमेरिका",
                layout = "wide-visual",
                holdSec = 1.0f,
                narration = "सन् अट्ठारह सौ साठ तक अमेरिका टूटने के कगार पर था। उत्तरी राज्य गुलामी को रोकना चाहते थे, जबकि ग्यारह दक्षिणी राज्यों ने अलग होकर अपना नया संघ बना लिया।",
                items = listOf(
                    StoryItem(type = "text", text = "1860: A NATION DIVIDED IN TWO", placement = "top", size = "lg", color = "#DC2626", style = "highlight"),
                    StoryItem(type = "map", icon = "US", label = "United States Map", placement = "mid-wide", color = "#2563EB"),
                    StoryItem(type = "text", text = "UNION NORTH VS CONFEDERATE SOUTH", placement = "bottom", size = "sm", color = "#DC2626", style = "callout")
                )
            ),
            Scene(
                name = "राष्ट्रपति पद और संकल्प",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "अमेरिका के सोलहवें राष्ट्रपति चुने जाने पर लिंकन के सामने सबसे बड़ा संवैधानिक संकट था। उन्होंने देश की एकता और लोकतंत्र को बचाने का अटल संकल्प लिया।",
                items = listOf(
                    StoryItem(type = "text", text = "16TH PRESIDENT OF THE UNITED STATES", placement = "top", size = "lg", color = "#2563EB", style = "callout"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Lincoln", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. ELECTED IN 1860", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:classical-building", label = "white house", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. FACED CRISIS", placement = "c3-2-cap", size = "sm", color = "#D97706", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:balance-scale", label = "law", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. SAVED THE UNION", placement = "c3-3-cap", size = "sm", color = "#059669", style = "bold"),
                    StoryItem(type = "text", text = "UNITY AND CONSTITUTION ABOVE ALL", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "ऐतिहासिक समयरेखा",
                layout = "wide-visual",
                holdSec = 1.0f,
                narration = "सन् अट्ठारह सौ इकसठ से अट्ठारह सौ पैंसठ के पाँच निर्णायक वर्षों में लिंकन ने गृहयुद्ध से लेकर मुक्ति घोषणा और तेरहवें संशोधन तक देश का नेतृत्व किया।",
                items = listOf(
                    StoryItem(type = "text", text = "THE TIMELINE THAT CHANGED HISTORY", placement = "top", size = "lg", color = "#7C3AED", style = "highlight"),
                    StoryItem(type = "timeline", text = "1809:BORN|1861:CIVIL WAR|1863:EMANCIPATION|1865:13TH AMEND", placement = "mid-wide", color = "#2563EB"),
                    StoryItem(type = "text", text = "5 YEARS THAT REDEFINED HUMAN FREEDOM", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            ),
            Scene(
                name = "युद्ध रणनीति",
                layout = "2x2-grid",
                holdSec = 1.0f,
                narration = "गृहयुद्ध के दौरान लिंकन ने टेलीग्राफ से सीधे युद्ध आदेश भेजे, रेलवे से सैनिकों की तेज़ आवाजाही सुनिश्चित की, समुद्री नाकाबंदी की और जनरल ग्रांट को कमान सौंपी।",
                items = listOf(
                    StoryItem(type = "text", text = "LINCOLN'S WARTIME LEADERSHIP", placement = "top", size = "lg", color = "#D97706", style = "callout"),
                    StoryItem(type = "grid-dividers"),
                    StoryItem(type = "icon", icon = "openmoji:locomotive", label = "railways", placement = "q1-icon"),
                    StoryItem(type = "text", text = "RAILROADS MOVED TROOPS FAST", placement = "q1-text", size = "sm", color = "#1E293B", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:high-voltage", label = "telegraph", placement = "q2-icon"),
                    StoryItem(type = "text", text = "TELEGRAPH SENT INSTANT ORDERS", placement = "q2-text", size = "sm", color = "#2563EB", style = "bold", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:shield", label = "blockade", placement = "q3-icon"),
                    StoryItem(type = "text", text = "NAVAL BLOCKADE STOPPED SUPPLIES", placement = "q3-text", size = "sm", color = "#059669", style = "handwritten", align = "left"),
                    StoryItem(type = "icon", icon = "openmoji:compass", label = "strategy", placement = "q4-icon"),
                    StoryItem(type = "text", text = "GENERAL GRANT LED VICTORY", placement = "q4-text", size = "sm", color = "#DC2626", style = "bold", align = "left")
                )
            ),
            Scene(
                name = "मुक्ति की घोषणा",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "एक जनवरी अट्ठारह सौ तिरसठ को लिंकन ने ऐतिहासिक मुक्ति घोषणा पर हस्ताक्षर किए। इससे लाखों गुलामों को आज़ादी मिली और युद्ध मानव स्वतंत्रता की लड़ाई बन गया।",
                items = listOf(
                    StoryItem(type = "text", text = "1863: EMANCIPATION PROCLAMATION", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:scroll", label = "decree", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. HISTORIC ORDER", placement = "c3-1-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:broken-chain", label = "freedom", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. ENDED SLAVERY", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "icon", icon = "openmoji:dove", label = "liberty", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. NEW FREEDOM", placement = "c3-3-cap", size = "sm", color = "#7C3AED", style = "bold"),
                    StoryItem(type = "text", text = "MILLIONS GAINED LIBERTY AND HOPE", placement = "bottom", size = "sm", color = "#059669", style = "callout")
                )
            ),
            Scene(
                name = "गेटिसबर्ग भाषण",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "गेटिसबर्ग में लिंकन ने केवल दो मिनट और दो सौ बहत्तर शब्दों का अमर भाषण दिया, जिसने लोकतंत्र को जनता का, जनता के द्वारा और जनता के लिए शासन के रूप में परिभाषित किया।",
                items = listOf(
                    StoryItem(type = "text", text = "THE GETTYSBURG ADDRESS (1863)", placement = "top", size = "lg", color = "#2563EB", style = "highlight"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Lincoln", placement = "left"),
                    StoryItem(type = "text", text = "OF THE PEOPLE, BY THE PEOPLE, FOR THE PEOPLE", placement = "right", size = "md", color = "#1E293B", style = "callout"),
                    StoryItem(type = "text", text = "272 WORDS THAT INSPIRED THE WORLD", placement = "bottom", size = "sm", color = "#64748B", style = "italic")
                )
            ),
            Scene(
                name = "विश्वव्यापी विरासत",
                layout = "2-panel",
                holdSec = 1.2f,
                narration = "सन् अट्ठारह सौ पैंसठ में तेरहवें संशोधन से गुलामी सदा के लिए समाप्त हुई। लिंकन की सत्यनिष्ठा और साहस आज भी पूरी दुनिया के लोकतांत्रिक आंदोलनों को प्रेरित करते हैं।",
                items = listOf(
                    StoryItem(type = "text", text = "A LEGACY FELT AROUND THE WORLD", placement = "top", size = "lg", color = "#7C3AED", style = "highlight"),
                    StoryItem(type = "map", icon = "WORLD", label = "World Map", placement = "left", color = "#059669"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "portrait", icon = "Abraham Lincoln", label = "Abraham Lincoln", placement = "right"),
                    StoryItem(type = "text", text = "EQUALITY • UNITY • DEMOCRACY FOREVER", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            )
        )
    )

    // =========================================================================
    // DEMO 2: PHOTOSYNTHESIS (BIOICONS + CHEM MOLECULES + LATEX FORMULA)
    // =========================================================================

    private fun buildEnglishPhotosynthesisDemo(): Story = Story(
        title = "Photosynthesis: Sunlight into Life",
        languageCode = "en",
        scenes = listOf(
            Scene(
                name = "Nature's Solar Factory",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "Every green plant on Earth is a living solar power plant. Through photosynthesis, leaves capture sunlight, water, and carbon dioxide to create food and breathable oxygen.",
                items = listOf(
                    StoryItem(type = "text", text = "PHOTOSYNTHESIS: SUNLIGHT TO LIFE", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:sun", label = "sunlight", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. SOLAR ENERGY", placement = "c3-1-cap", size = "sm", color = "#D97706", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "leaf", label = "green leaf", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. GREEN LEAF", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "dicotseedling", label = "plant growth", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. GLUCOSE + OXYGEN", placement = "c3-3-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "text", text = "PLANTS CONVERT LIGHT INTO CHEMICAL ENERGY", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "Inside the Chloroplast",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "Zoom inside a plant cell and you will find tiny green organelles called chloroplasts. Their chlorophyll pigment absorbs red and blue light while reflecting green.",
                items = listOf(
                    StoryItem(type = "text", text = "INSIDE THE PLANT CELL & CHLOROPLAST", placement = "top", size = "lg", color = "#059669", style = "callout"),
                    StoryItem(type = "bioicon", icon = "simple_cell1", label = "plant cell", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "chloroplast", label = "chloroplast", placement = "right"),
                    StoryItem(type = "text", text = "CHLOROPHYLL TRAPS PHOTONS IN THYLAKOIDS", placement = "bottom", size = "sm", color = "#059669", style = "handwritten")
                )
            ),
            Scene(
                name = "The Chemical Equation",
                layout = "wide-visual",
                holdSec = 1.2f,
                narration = "Here is the master chemical equation of photosynthesis: six molecules of carbon dioxide combine with six molecules of water using light energy to form one glucose molecule and six oxygen molecules.",
                items = listOf(
                    StoryItem(type = "text", text = "THE MASTER CHEMICAL EQUATION", placement = "top", size = "lg", color = "#2563EB", style = "highlight"),
                    StoryItem(type = "formula", text = "6CO_2 + 6H_2O \\xrightarrow{\\text{Light}} C_6H_{12}O_6 + 6O_2", placement = "mid-wide", color = "#1E293B"),
                    StoryItem(type = "text", text = "CONSERVATION OF ATOMS IN EVERY REACTION", placement = "bottom", size = "sm", color = "#059669", style = "callout")
                )
            ),
            Scene(
                name = "Inputs: CO2 and Water",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "Roots pull water molecules upward through xylem tubes, while microscopic leaf pores called stomata breathe in carbon dioxide from the surrounding air.",
                items = listOf(
                    StoryItem(type = "text", text = "RAW MATERIALS: WATER & CO2", placement = "top", size = "lg", color = "#0284C7", style = "highlight"),
                    StoryItem(type = "molecule", text = "H2O", label = "Water H2O", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "molecule", text = "CO2", label = "Carbon Dioxide CO2", placement = "right"),
                    StoryItem(type = "text", text = "XYLEM BRINGS H2O • STOMATA ABSORB CO2", placement = "bottom", size = "sm", color = "#0284C7", style = "callout")
                )
            ),
            Scene(
                name = "Building Glucose Sugar",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "During the Calvin Cycle in the chloroplast stroma, ATP and NADPH energy molecules assemble carbon atoms into a six-carbon glucose ring that fuels plant growth.",
                items = listOf(
                    StoryItem(type = "text", text = "THE CALVIN CYCLE BUILDS GLUCOSE", placement = "top", size = "lg", color = "#D97706", style = "callout"),
                    StoryItem(type = "molecule", text = "glucose", label = "Glucose C6H12O6", placement = "left"),
                    StoryItem(type = "text", text = "C6H12O6 RING STORES SOLAR ENERGY IN CHEMICAL BONDS", placement = "right", size = "md", color = "#1E293B", style = "handwritten"),
                    StoryItem(type = "text", text = "POWERS GROWTH, FRUITS, AND ALL FOOD CHAINS", placement = "bottom", size = "sm", color = "#059669", style = "italic")
                )
            ),
            Scene(
                name = "Oxygen for Planet Earth",
                layout = "3-col-flow",
                holdSec = 1.2f,
                narration = "As a life-giving byproduct, plants release pure oxygen gas into the atmosphere, sustaining respiration in mitochondria across every animal and human on Earth.",
                items = listOf(
                    StoryItem(type = "text", text = "OXYGEN SUSTAINING ALL LIFE ON EARTH", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "molecule", text = "O2", label = "Oxygen O2", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. O2 RELEASED", placement = "c3-1-cap", size = "sm", color = "#DC2626", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "mitochondria", label = "mitochondria", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. CELLULAR ATP", placement = "c3-2-cap", size = "sm", color = "#D97706", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "map", icon = "WORLD", label = "Earth", placement = "c3-3-icon", color = "#059669"),
                    StoryItem(type = "text", text = "3. BREATHABLE PLANET", placement = "c3-3-cap", size = "sm", color = "#059669", style = "bold"),
                    StoryItem(type = "text", text = "EVERY BREATH WE TAKE BEGINS WITH A LEAF", placement = "bottom", size = "sm", color = "#1E293B", style = "callout")
                )
            )
        )
    )

    private fun buildHindiPhotosynthesisDemo(): Story = Story(
        title = "प्रकाश संश्लेषण: सूर्य से जीवन",
        languageCode = "hi",
        scenes = listOf(
            Scene(
                name = "प्रकृति की सौर फैक्ट्री",
                layout = "3-col-flow",
                holdSec = 1.0f,
                narration = "पृथ्वी पर हर हरा पौधा एक जीवित सोलर प्लांट है। प्रकाश संश्लेषण के ज़रिए पत्तियाँ सूर्य के प्रकाश, पानी और कार्बन डाइऑक्साइड से भोजन और ऑक्सीजन बनाती हैं।",
                items = listOf(
                    StoryItem(type = "text", text = "PHOTOSYNTHESIS: SUNLIGHT TO LIFE", placement = "top", size = "lg", color = "#059669", style = "highlight"),
                    StoryItem(type = "icon", icon = "openmoji:sun", label = "sun", placement = "c3-1-icon"),
                    StoryItem(type = "text", text = "1. SUNLIGHT", placement = "c3-1-cap", size = "sm", color = "#D97706", style = "bold"),
                    StoryItem(type = "arrow", placement = "c3-arrow-1", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "leaf", label = "leaf", placement = "c3-2-icon"),
                    StoryItem(type = "text", text = "2. GREEN LEAF", placement = "c3-2-cap", size = "sm", color = "#059669", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "dicotseedling", label = "plant", placement = "c3-3-icon"),
                    StoryItem(type = "text", text = "3. FOOD & OXYGEN", placement = "c3-3-cap", size = "sm", color = "#2563EB", style = "bold"),
                    StoryItem(type = "text", text = "LIGHT ENERGY TURNS INTO CHEMICAL FOOD", placement = "bottom", size = "sm", color = "#334155", style = "italic")
                )
            ),
            Scene(
                name = "क्लोरोप्लास्ट की दुनिया",
                layout = "2-panel",
                holdSec = 1.0f,
                narration = "पौधे की कोशिका के अंदर क्लोरोप्लास्ट नाम के सूक्ष्म अंग होते हैं। इनमें मौजूद क्लोरोफिल सूर्य की ऊर्जा को अवशोषित कर लेता है।",
                items = listOf(
                    StoryItem(type = "text", text = "INSIDE PLANT CELL & CHLOROPLAST", placement = "top", size = "lg", color = "#059669", style = "callout"),
                    StoryItem(type = "bioicon", icon = "simple_cell1", label = "cell", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "bioicon", icon = "chloroplast", label = "chloroplast", placement = "right"),
                    StoryItem(type = "text", text = "CHLOROPHYLL CAPTURES SOLAR PHOTONS", placement = "bottom", size = "sm", color = "#059669", style = "handwritten")
                )
            ),
            Scene(
                name = "रासायनिक समीकरण",
                layout = "wide-visual",
                holdSec = 1.2f,
                narration = "यह प्रकाश संश्लेषण का मुख्य रासायनिक समीकरण है: छह अणु कार्बन डाइऑक्साइड और छह अणु पानी, सूर्य के प्रकाश में मिलकर एक ग्लूकोज़ अणु और छह ऑक्सीजन अणु बनाते हैं।",
                items = listOf(
                    StoryItem(type = "text", text = "THE MASTER CHEMICAL EQUATION", placement = "top", size = "lg", color = "#2563EB", style = "highlight"),
                    StoryItem(type = "formula", text = "6CO_2 + 6H_2O \\xrightarrow{\\text{Light}} C_6H_{12}O_6 + 6O_2", placement = "mid-wide", color = "#1E293B"),
                    StoryItem(type = "text", text = "BALANCED CHEMICAL REACTION", placement = "bottom", size = "sm", color = "#059669", style = "callout")
                )
            ),
            Scene(
                name = "ग्लूकोज़ और ऑक्सीजन",
                layout = "2-panel",
                holdSec = 1.2f,
                narration = "कैल्विन चक्र में ग्लूकोज़ शर्करा की रिंग बनती है जो पौधे को ऊर्जा देती है, और जीवनदायिनी ऑक्सीजन गैस वायुमंडल में मुक्त हो जाती है।",
                items = listOf(
                    StoryItem(type = "text", text = "GLUCOSE ENERGY & PURE OXYGEN", placement = "top", size = "lg", color = "#D97706", style = "callout"),
                    StoryItem(type = "molecule", text = "glucose", label = "Glucose", placement = "left"),
                    StoryItem(type = "arrow", placement = "center-mid", color = "#64748B"),
                    StoryItem(type = "molecule", text = "O2", label = "Oxygen O2", placement = "right"),
                    StoryItem(type = "text", text = "FEEDS PLANTS & SUSTAINS EARTH'S AIR", placement = "bottom", size = "sm", color = "#059669", style = "callout")
                )
            )
        )
    )
}

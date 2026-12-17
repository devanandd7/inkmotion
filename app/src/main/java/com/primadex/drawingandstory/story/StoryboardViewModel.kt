package com.primadex.drawingandstory.story

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.primadex.drawingandstory.BuildConfig
import com.primadex.drawingandstory.auth.SupabaseAuthManager
import com.primadex.drawingandstory.export.PiperVoice
import com.primadex.drawingandstory.export.TtsLanguage
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
        description = "Cloud DeepSeek V4.1 • Requires Pro Video Pack (Free for Admin)",
        badge = "PRO"
    ),
    AiModelOption(
        id = "gemma4-e2b-local",
        name = "Gemma 4 E2B",
        description = "Offline on-device LiteRT-LM model (always free & unlimited)",
        badge = "FREE"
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
    S180(180, "3m", 11, 15, 435),
    S240(240, "4m", 14, 18, 580),
    S300(300, "5m", 16, 22, 725),
    S600(600, "10m", 24, 32, 1450),
    S900(900, "15m", 32, 44, 2175),
    S1800(1800, "30m", 60, 76, 4350),
    CUSTOM(300, "Custom", 11, 76, 725)
}

data class DurationTargetSpec(
    val seconds: Int,
    val label: String,
    val targetWords: Int,
    val chaptersCount: Int,
    val scenesPerChapter: Int,
    val wordsPerScene: Int,
    val format: String
)

fun targetSpecFor(
    modelId: String,
    preset: DurationPreset,
    customMinutes: Int = 5
): DurationTargetSpec {
    if (modelId == "gemma4-e2b-local") {
        return DurationTargetSpec(
            seconds = 60,
            label = "1m",
            targetWords = 150,
            chaptersCount = 3,
            scenesPerChapter = 4,
            wordsPerScene = 25,
            format = "short"
        )
    }
    val mins = if (preset == DurationPreset.CUSTOM) {
        customMinutes.coerceIn(3, 30)
    } else {
        (preset.seconds / 60).coerceIn(3, 30)
    }
    val chaptersCount = when {
        mins <= 3 -> 3
        mins <= 5 -> 4
        mins <= 10 -> 6
        mins <= 15 -> 8
        mins <= 22 -> 10
        else -> 12
    }
    val scenesPerChapter = when {
        mins <= 15 -> 4
        else -> 5
    }
    val totalWords = mins * 145
    val totalChapterScenes = (chaptersCount * scenesPerChapter).coerceAtLeast(1)
    val wordsPerScene = (totalWords / totalChapterScenes).coerceIn(35, 95)
    return DurationTargetSpec(
        seconds = mins * 60,
        label = if (preset == DurationPreset.CUSTOM) "Custom ${mins}m" else "${mins}m",
        targetWords = totalWords,
        chaptersCount = chaptersCount,
        scenesPerChapter = scenesPerChapter,
        wordsPerScene = wordsPerScene,
        format = if (mins >= 6) "long" else "standard"
    )
}

fun allowedDurationsForModel(modelId: String): List<DurationPreset> =
    if (modelId == "gemma4-e2b-local") {
        listOf(DurationPreset.S60)
    } else {
        listOf(
            DurationPreset.S180,
            DurationPreset.S300,
            DurationPreset.S600,
            DurationPreset.S900,
            DurationPreset.S1800,
            DurationPreset.CUSTOM
        )
    }

fun coerceDurationForModel(modelId: String, requested: DurationPreset): DurationPreset =
    if (modelId == "gemma4-e2b-local") {
        DurationPreset.S60
    } else if (requested == DurationPreset.CUSTOM || requested.seconds in 180..1800) {
        requested
    } else {
        DurationPreset.S180
    }

enum class DemoPreset(val title: String, val subtitle: String) {
    HISTORICAL_3M("History 3m: Lincoln", "3-min Historical Demo (Portraits, Maps & Timeline)"),
    HISTORICAL_3M_V2("History 3m: Lincoln (v2)", "14-scene expanded version — compare with Demo 1"),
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
    val isError: Boolean = false,
    val sourcePrompt: String? = null
)

const val DEEPSEEK_BASE_URL = "https://api.deepseek.com/"

data class StoryboardState(
    val sessionId: String = UUID.randomUUID().toString(),
    val sessions: List<SavedChatSession> = emptyList(),
    val creations: List<CreationRecord> = emptyList(),
    val currentStory: Story? = null,
    val isLoading: Boolean = false,
    val isGeneratingVideo: Boolean = true,
    val loadingStatus: String = "",
    val error: String? = null,
    val selectedModel: String = "gemma4-e2b-local",
    val selectedVoice: PiperVoice = PiperVoice.EN_FEMALE,
    val selectedDuration: DurationPreset = DurationPreset.S180,
    val customDurationMinutes: Int = 5,
    val inputMode: InputMode = InputMode.AUTO,
    val speedMultiplier: Float = 1f,
    val autoPlayMuted: Boolean = true,
    val attachedFileName: String? = null,
    val attachedFileContent: String? = null,
    val lastTopic: String = "",
    val chatFeed: List<ChatEntry> = emptyList(),
    val pendingQueue: List<PendingQueryTask> = emptyList(),
    val paywallReason: String? = null
)

class SubscriptionRequiredException(message: String) : IllegalStateException(message)

class StoryboardViewModel(application: Application) : AndroidViewModel(application) {

    private val store = InkMotionStore(application)
    private val localLlm = LocalLlmManager(application)
    val localModelState: StateFlow<LocalModelState> = localLlm.state

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<StoryboardState> = _state.asStateFlow()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(360, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val deepSeekService: DeepSeekService = Retrofit.Builder()
        .baseUrl(DEEPSEEK_BASE_URL)
        .client(httpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(DeepSeekService::class.java)

    private val proxyService: InkMotionProxyService? by lazy {
        val raw = BuildConfig.INKMOTION_API_BASE_URL.trim()
        if (raw.isBlank()) null
        else {
            val normalized = if (raw.endsWith("/")) raw else "$raw/"
            Retrofit.Builder()
                .baseUrl(normalized)
                .client(httpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(InkMotionProxyService::class.java)
        }
    }

    fun clearPaywallReason() {
        _state.update { it.copy(paywallReason = null) }
    }

    private suspend fun executeCloudDeepSeek(request: AiRequest): AiResponse {
        val proxy = proxyService
        if (proxy != null) {
            val user = SupabaseAuthManager.ensureFreshSession()
                ?: throw IllegalStateException("Please sign in to use Cloud DeepSeek.")
            val response = try {
                withContext(Dispatchers.IO) {
                    proxy.generateViaProxy("Bearer ${user.accessToken}", request)
                }
            } catch (httpEx: retrofit2.HttpException) {
                if (httpEx.code() == 402) {
                    val rawErr = runCatching { httpEx.response()?.errorBody()?.string() }.getOrNull().orEmpty()
                    val parsedMsg = runCatching {
                        org.json.JSONObject(rawErr).optString("error").takeIf { it.isNotBlank() }
                    }.getOrNull() ?: "Subscription required to use Cloud DeepSeek. Offline Gemma 4 E2B is free."
                    throw SubscriptionRequiredException(parsedMsg)
                }
                throw httpEx
            }
            response.inkMotionMeta?.secondsBalance?.let { bal ->
                SupabaseAuthManager.updateSecondsLocally(bal)
            }
            return response
        }

        val key = BuildConfig.DEEPSEEK_API_KEY
        if (key.isBlank()) {
            throw IllegalStateException("Configure INKMOTION_API_BASE_URL or DEEPSEEK_API_KEY in .env.")
        }
        return withContext(Dispatchers.IO) {
            deepSeekService.generateStory("Bearer $key", request)
        }
    }

    private suspend fun settleProxyGeneration(
        generationId: String,
        status: String,
        error: String? = null
    ) {
        val proxy = proxyService ?: return
        val user = SupabaseAuthManager.ensureFreshSession() ?: return
        runCatching {
            val res = withContext(Dispatchers.IO) {
                proxy.settleGeneration(
                    "Bearer ${user.accessToken}",
                    AiSettleRequest(requestId = generationId, status = status, error = error)
                )
            }
            if (!res.isAdmin) {
                res.secondsBalance?.let { SupabaseAuthManager.updateSecondsLocally(it) }
            }
        }
    }

    private fun loadInitialState(): StoryboardState {
        val settings = store.loadSettings()
        val sessions = store.loadSessions()
        val creations = store.loadCreations()
        val pending = store.loadPendingQueue()
        val latest = sessions.firstOrNull()
        val validIds = AI_MODELS.map { it.id }.toSet()
        val defaultModel = if (settings.selectedModelId in validIds) {
            settings.selectedModelId
        } else {
            "gemma4-e2b-local"
        }
        return StoryboardState(
            sessionId = latest?.id ?: UUID.randomUUID().toString(),
            sessions = sessions,
            creations = creations,
            currentStory = latest?.entries?.lastOrNull { it.story != null }?.story,
            selectedModel = defaultModel,
            selectedVoice = settings.selectedVoice,
            selectedDuration = coerceDurationForModel(defaultModel, settings.selectedDuration),
            customDurationMinutes = settings.customDurationMinutes.coerceIn(3, 30),
            inputMode = settings.inputMode,
            speedMultiplier = settings.speedMultiplier,
            autoPlayMuted = settings.autoPlayMuted,
            chatFeed = latest?.entries ?: emptyList(),
            pendingQueue = pending
        )
    }

    private fun persistSettings() {
        val s = _state.value
        store.saveSettings(
            StudioSettings(
                selectedModelId = s.selectedModel,
                selectedVoice = s.selectedVoice,
                selectedDuration = s.selectedDuration,
                customDurationMinutes = s.customDurationMinutes,
                inputMode = s.inputMode,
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

    private fun recordCreation(
        prompt: String,
        modelLabel: String,
        voiceId: String,
        story: Story
    ) {
        val newRecord = CreationRecord(
            id = UUID.randomUUID().toString(),
            title = story.title,
            prompt = prompt,
            modelLabel = modelLabel,
            voiceId = voiceId,
            createdAtMs = System.currentTimeMillis(),
            story = story
        )
        val updated = (listOf(newRecord) + _state.value.creations).take(50)
        _state.update { it.copy(creations = updated) }
        store.saveCreations(updated)
    }

    fun selectModel(modelId: String) {
        val resolved = if (AI_MODELS.any { it.id == modelId }) modelId else "deepseek-flash"
        val adjustedDuration = coerceDurationForModel(resolved, _state.value.selectedDuration)
        _state.update { it.copy(selectedModel = resolved, selectedDuration = adjustedDuration, error = null) }
        InkMotionTelemetry.trackActivity("model_changed", "model=$resolved, duration=${adjustedDuration.label}")
        persistSettings()
    }

    fun startLocalModelDownload(urlOverride: String? = null) {
        localLlm.startDownload(urlOverride)
    }

    fun pauseLocalModelDownload() {
        localLlm.pauseOrCancelDownload()
    }

    fun importLocalModel(uri: Uri) {
        localLlm.importLocalModel(uri)
    }

    fun deleteLocalModel() {
        viewModelScope.launch { localLlm.deleteModel() }
    }

    fun unloadLocalModel() {
        viewModelScope.launch { localLlm.unloadEngine() }
    }

    fun selectVoice(voice: PiperVoice) {
        _state.update { it.copy(selectedVoice = voice, error = null) }
        InkMotionTelemetry.trackActivity("voice_changed", "voice=${voice.id}")
        persistSettings()
    }

    fun selectDuration(preset: DurationPreset) {
        val clamped = coerceDurationForModel(_state.value.selectedModel, preset)
        _state.update { it.copy(selectedDuration = clamped, error = null) }
        InkMotionTelemetry.trackActivity("duration_changed", "duration=${clamped.label}")
        persistSettings()
    }

    fun setCustomDurationMinutes(minutes: Int) {
        val clampedMins = minutes.coerceIn(3, 30)
        _state.update {
            it.copy(
                selectedDuration = DurationPreset.CUSTOM,
                customDurationMinutes = clampedMins,
                error = null
            )
        }
        InkMotionTelemetry.trackActivity("custom_duration_changed", "minutes=$clampedMins")
        persistSettings()
    }

    fun setInputMode(mode: InputMode) {
        _state.update { it.copy(inputMode = mode, error = null) }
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

    fun openCreation(creation: CreationRecord) {
        val voiceEntry = ChatEntry(
            isUser = true,
            text = creation.prompt.ifBlank { creation.title },
            sourcePrompt = creation.prompt.ifBlank { creation.title }
        )
        val videoEntry = ChatEntry(
            isUser = false,
            text = "Saved Creation • ${creation.story.scenes.size} scenes",
            modelLabel = creation.modelLabel,
            voiceId = creation.voiceId,
            story = creation.story,
            sourcePrompt = creation.prompt.ifBlank { creation.title }
        )
        _state.update { s ->
            s.copy(
                sessionId = UUID.randomUUID().toString(),
                currentStory = creation.story,
                lastTopic = creation.title,
                error = null,
                chatFeed = listOf(voiceEntry, videoEntry)
            )
        }
    }

    fun deleteCreation(creationId: String) {
        val remaining = _state.value.creations.filter { it.id != creationId }
        _state.update { it.copy(creations = remaining) }
        store.saveCreations(remaining)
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
                if (voice.language == TtsLanguage.HINDI) {
                    buildHindiLincoln3MinDemo()
                } else {
                    // Prefer the editable JSON asset (assets/demos/abraham_lincoln_story.json),
                    // fall back to the built-in Kotlin story if parsing fails.
                    loadBundledDemoStory("demos/abraham_lincoln_story.json") ?: buildEnglishLincoln3MinDemo()
                }
            DemoPreset.HISTORICAL_3M_V2 ->
                if (voice.language == TtsLanguage.HINDI) {
                    buildHindiLincoln3MinDemo()
                } else {
                    loadBundledDemoStory("demos/abraham_lincoln_story_2.json") ?: buildEnglishLincoln3MinDemo()
                }
            DemoPreset.PHOTOSYNTHESIS ->
                if (voice.language == TtsLanguage.HINDI) buildHindiPhotosynthesisDemo() else buildEnglishPhotosynthesisDemo()
        }
        val userEntry = ChatEntry(
            isUser = true,
            text = "Demo: ${demo.title}",
            sourcePrompt = demo.title
        )
        val assistantEntry = ChatEntry(
            isUser = false,
            text = "Your video is ready!",
            modelLabel = preset.title,
            voiceId = voice.id,
            story = demo,
            sourcePrompt = demo.title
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
        recordCreation(demo.title, preset.title, voice.id, demo)
        InkMotionTelemetry.trackWorkingGeneration(isVideo = true, latencyMs = 0L, modelId = preset.name, isDemo = true)
        persistCurrentSession()
    }

    fun queuePendingQuery(
        topicOrScript: String,
        editUserEntryId: Long? = null,
        retryEntryId: Long? = null,
        convertEntryId: Long? = null
    ) {
        val snapshot = _state.value
        val typed = topicOrScript.trim()
        val fileContent = snapshot.attachedFileContent?.trim()
        val fileName = snapshot.attachedFileName
        if (typed.isEmpty() && fileContent.isNullOrEmpty() && retryEntryId == null && convertEntryId == null) {
            _state.update { it.copy(error = "Please enter a message, topic, or upload a file.") }
            return
        }
        val task = PendingQueryTask(
            text = typed,
            attachedFileName = fileName,
            attachedFileContent = fileContent,
            inputMode = snapshot.inputMode,
            editUserEntryId = editUserEntryId,
            retryEntryId = retryEntryId,
            convertEntryId = convertEntryId
        )
        val updated = (snapshot.pendingQueue + task).takeLast(5)
        store.savePendingQueue(updated)
        _state.update {
            it.copy(
                pendingQueue = updated,
                attachedFileName = null,
                attachedFileContent = null,
                error = null
            )
        }
        InkMotionTelemetry.trackActivity("query_queued_for_auth", "len=${typed.length}")
    }

    fun clearPendingQueue() {
        store.savePendingQueue(emptyList())
        _state.update { it.copy(pendingQueue = emptyList()) }
    }

    fun flushPendingQueue() {
        val currentQueue = _state.value.pendingQueue
        if (currentQueue.isEmpty() || _state.value.isLoading) return

        // Execute the earliest task first; any extra queued items remain or get consumed cleanly
        val task = currentQueue.first()
        val remaining = currentQueue.drop(1)
        store.savePendingQueue(remaining)
        _state.update {
            it.copy(
                pendingQueue = remaining,
                inputMode = task.inputMode,
                attachedFileName = task.attachedFileName ?: it.attachedFileName,
                attachedFileContent = task.attachedFileContent ?: it.attachedFileContent
            )
        }

        when {
            task.retryEntryId != null -> {
                val entry = _state.value.chatFeed.firstOrNull { it.id == task.retryEntryId }
                if (entry != null) retryEntry(entry) else sendMessage(task.text)
            }
            task.convertEntryId != null -> {
                val entry = _state.value.chatFeed.firstOrNull { it.id == task.convertEntryId }
                if (entry != null) convertTextToVideo(entry) else sendMessage(task.text)
            }
            task.editUserEntryId != null -> {
                editAndRegenerate(task.editUserEntryId, task.text)
            }
            else -> {
                sendMessage(task.text)
            }
        }
    }

    fun generateStory(topicOrScript: String) {
        sendMessage(topicOrScript)
    }

    fun sendMessage(topicOrScript: String) {
        val typed = topicOrScript.trim()
        val fileContent = _state.value.attachedFileContent?.trim().orEmpty()
        val fileName = _state.value.attachedFileName

        if (typed.isEmpty() && fileContent.isEmpty()) {
            _state.update { it.copy(error = "Please enter a message, topic, or upload a file.") }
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
        val generateVideo = shouldGenerateVideo(typed, fileContent.isNotEmpty(), snapshot.inputMode)

        _state.update { s ->
            s.copy(
                isLoading = true,
                isGeneratingVideo = generateVideo,
                loadingStatus = if (generateVideo) {
                    "Generating ${duration.label} script with ${modelOpt.name}..."
                } else {
                    "Thinking with ${modelOpt.name}..."
                },
                error = null,
                lastTopic = displayUserText,
                attachedFileName = null,
                attachedFileContent = null,
                chatFeed = s.chatFeed + ChatEntry(
                    isUser = true,
                    text = displayUserText,
                    attachedFileName = fileName,
                    sourcePrompt = combinedInput
                )
            )
        }
        InkMotionTelemetry.trackActivity(
            "prompt_sent",
            "mode=${snapshot.inputMode.name}, video=$generateVideo, model=${modelOpt.id}, voice=${voice.id}, dur=${duration.label}"
        )
        persistCurrentSession()

        if (generateVideo) {
            launchVideoGeneration(
                combinedInput = combinedInput,
                displayUserText = displayUserText,
                modelOpt = modelOpt,
                voice = voice,
                duration = duration,
                replaceEntryId = null
            )
        } else {
            launchChatReply(
                combinedInput = combinedInput,
                modelOpt = modelOpt,
                voice = voice,
                replaceEntryId = null
            )
        }
    }

    fun retryEntry(entry: ChatEntry) {
        if (_state.value.isLoading) return
        InkMotionTelemetry.trackRetryOrEdit(isEdit = false)
        val feed = _state.value.chatFeed
        val idx = feed.indexOfFirst { it.id == entry.id }
        val precedingUser = if (idx > 0) {
            feed.subList(0, idx).lastOrNull { it.isUser }
        } else {
            feed.lastOrNull { it.isUser }
        }
        val prompt = entry.sourcePrompt
            ?: precedingUser?.sourcePrompt
            ?: precedingUser?.text
            ?: _state.value.lastTopic
        if (prompt.isBlank()) return

        val snapshot = _state.value
        val modelOpt = AI_MODELS.firstOrNull { it.id == snapshot.selectedModel } ?: AI_MODELS.first()
        val voice = snapshot.selectedVoice
        val duration = snapshot.selectedDuration
        val shouldVideo = entry.story != null || entry.isError ||
            shouldGenerateVideo(prompt, hasAttachment = false, mode = snapshot.inputMode)

        _state.update { s ->
            s.copy(
                isLoading = true,
                isGeneratingVideo = shouldVideo,
                loadingStatus = if (shouldVideo) {
                    "Regenerating ${duration.label} video with ${modelOpt.name}..."
                } else {
                    "Retrying chat with ${modelOpt.name}..."
                },
                error = null
            )
        }

        if (shouldVideo) {
            launchVideoGeneration(
                combinedInput = prompt,
                displayUserText = precedingUser?.text ?: prompt,
                modelOpt = modelOpt,
                voice = voice,
                duration = duration,
                replaceEntryId = entry.id
            )
        } else {
            launchChatReply(
                combinedInput = prompt,
                modelOpt = modelOpt,
                voice = voice,
                replaceEntryId = entry.id
            )
        }
    }

    fun editAndRegenerate(userEntryId: Long, editedText: String) {
        val cleanText = editedText.trim()
        if (cleanText.isEmpty() || _state.value.isLoading) return
        InkMotionTelemetry.trackRetryOrEdit(isEdit = true)

        val feed = _state.value.chatFeed
        val idx = feed.indexOfFirst { it.id == userEntryId }
        if (idx < 0) {
            sendMessage(cleanText)
            return
        }

        val oldUser = feed[idx]
        val oldAssistant = feed.getOrNull(idx + 1)
        val trimmedPrefix = feed.take(idx)

        val snapshot = _state.value
        val modelOpt = AI_MODELS.firstOrNull { it.id == snapshot.selectedModel } ?: AI_MODELS.first()
        val voice = snapshot.selectedVoice
        val duration = snapshot.selectedDuration
        val generateVideo = when (snapshot.inputMode) {
            InputMode.VIDEO -> true
            InputMode.CHAT -> false
            InputMode.AUTO -> shouldGenerateVideo(cleanText, oldUser.attachedFileName != null, InputMode.AUTO) ||
                (oldAssistant?.story != null && !cleanText.endsWith("?"))
        }

        val updatedUserEntry = oldUser.copy(
            text = cleanText,
            sourcePrompt = cleanText
        )

        _state.update { s ->
            s.copy(
                isLoading = true,
                isGeneratingVideo = generateVideo,
                loadingStatus = if (generateVideo) {
                    "Generating ${duration.label} script with ${modelOpt.name}..."
                } else {
                    "Thinking with ${modelOpt.name}..."
                },
                error = null,
                lastTopic = cleanText,
                chatFeed = trimmedPrefix + updatedUserEntry
            )
        }
        persistCurrentSession()

        if (generateVideo) {
            launchVideoGeneration(
                combinedInput = cleanText,
                displayUserText = cleanText,
                modelOpt = modelOpt,
                voice = voice,
                duration = duration,
                replaceEntryId = null
            )
        } else {
            launchChatReply(
                combinedInput = cleanText,
                modelOpt = modelOpt,
                voice = voice,
                replaceEntryId = null
            )
        }
    }

    fun convertTextToVideo(assistantEntry: ChatEntry) {
        if (_state.value.isLoading) return
        val feed = _state.value.chatFeed
        val idx = feed.indexOfFirst { it.id == assistantEntry.id }
        val precedingUser = if (idx > 0) feed.subList(0, idx).lastOrNull { it.isUser } else null
        val topic = precedingUser?.text ?: assistantEntry.sourcePrompt ?: "Whiteboard Explainer"
        val combined = buildString {
            append("Topic: ").append(topic)
            append("\n\nReference Notes:\n").append(assistantEntry.text.take(2500))
        }
        val snapshot = _state.value
        val modelOpt = AI_MODELS.firstOrNull { it.id == snapshot.selectedModel } ?: AI_MODELS.first()
        val voice = snapshot.selectedVoice
        val duration = snapshot.selectedDuration

        _state.update { s ->
            s.copy(
                isLoading = true,
                isGeneratingVideo = true,
                loadingStatus = "Creating ${duration.label} video from chat...",
                error = null,
                chatFeed = s.chatFeed + ChatEntry(
                    isUser = true,
                    text = "Create whiteboard video: $topic",
                    sourcePrompt = combined
                )
            )
        }
        persistCurrentSession()

        launchVideoGeneration(
            combinedInput = combined,
            displayUserText = topic,
            modelOpt = modelOpt,
            voice = voice,
            duration = duration,
            replaceEntryId = null
        )
    }

    private fun shouldGenerateVideo(typed: String, hasAttachment: Boolean, mode: InputMode): Boolean {
        if (hasAttachment) return true
        return when (mode) {
            InputMode.VIDEO -> true
            InputMode.CHAT -> false
            InputMode.AUTO -> {
                val lower = typed.lowercase().trim()
                val explicitVideoKeywords = listOf(
                    "video", "animate", "animation", "whiteboard", "storyboard",
                    "reel", "shorts", "bnao", "banao", "banado", "bana do",
                    "create video", "make video", "generate video", "draw "
                )
                if (explicitVideoKeywords.any { lower.contains(it) }) return true

                val greetingOrChatStarters = listOf(
                    "hi", "hello", "hey", "hlo", "hy", "namaste", "thanks", "thank you",
                    "ok", "okay", "good", "can you", "kya ", "kya?", "who are you",
                    "what can you", "help me", "chat", "tell me", "why ", "how are"
                )
                val isShortGreeting = lower.length <= 22 && greetingOrChatStarters.any { lower == it || lower.startsWith("$it ") }
                val isQuestion = lower.endsWith("?") || lower.startsWith("what ") ||
                    lower.startsWith("why ") || lower.startsWith("who ") ||
                    lower.startsWith("can ") || lower.startsWith("kaise ") || lower.startsWith("kya ")

                !(isShortGreeting || isQuestion)
            }
        }
    }

    private suspend fun invokeModelText(
        modelOpt: AiModelOption,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.5,
        maxTokens: Int = 4500,
        actionType: String = "story",
        requestId: String = UUID.randomUUID().toString(),
        videoSeconds: Int? = null
    ): String {
        return if (modelOpt.id == "gemma4-e2b-local") {
            localLlm.generateText(systemPrompt, userPrompt, temperature = temperature)
        } else {
            val request = AiRequest(
                model = modelOpt.id,
                messages = listOf(
                    Message("system", systemPrompt),
                    Message("user", userPrompt)
                ),
                temperature = temperature,
                maxTokens = maxTokens,
                reasoningEffort = null,
                actionType = actionType,
                durationPreset = _state.value.selectedDuration.label,
                videoSeconds = videoSeconds,
                requestId = requestId
            )
            val response = executeCloudDeepSeek(request)
            val content = response.choices.firstOrNull()?.message?.content?.trim().orEmpty()
            if (content.isBlank()) {
                android.util.Log.w("StoryboardVM", "DeepSeek returned empty content for model=${modelOpt.id}")
            }
            content
        }
    }

    private fun launchVideoGeneration(
        combinedInput: String,
        displayUserText: String,
        modelOpt: AiModelOption,
        voice: PiperVoice,
        duration: DurationPreset,
        replaceEntryId: Long?
    ) {
        viewModelScope.launch {
            val startedMs = System.currentTimeMillis()
            val generationId = UUID.randomUUID().toString()
            val isLocal = modelOpt.id == "gemma4-e2b-local"
            val effectiveDuration = coerceDurationForModel(modelOpt.id, duration)
            val targetSpec = targetSpecFor(modelOpt.id, effectiveDuration, _state.value.customDurationMinutes)
            var reservedStarted = false
            try {
                // Pre-flight subscription check on non-admin Cloud DeepSeek (even if wallet is null/0s)
                if (!isLocal && proxyService != null) {
                    val authSt = SupabaseAuthManager.state.value
                    val requiredSec = maxOf(authSt.minVideoChargeSeconds, targetSpec.seconds.toLong())
                    val bal = authSt.wallet?.secondsBalance ?: 0L
                    if (!authSt.isAdmin && bal < requiredSec) {
                        throw SubscriptionRequiredException(
                            "Cloud DeepSeek requires ${requiredSec}s (${(requiredSec + 59) / 60} min) of Pro Video quota. You have ${bal}s. Subscribe or switch to free offline Gemma 4 E2B."
                        )
                    }
                }

                // Stage 1: Rs 0 Fact Grounding (Wikipedia REST API; skips for conceptual/motivational)
                _state.update { it.copy(loadingStatus = "Stage 1/3: Grounding facts...") }
                val grounded = withContext(Dispatchers.IO) {
                    FactGrounder.groundTopic(
                        topic = displayUserText,
                        lang = if (voice.language == TtsLanguage.HINDI) "hi" else "en"
                    )
                }

                val parsed: Story = if (isLocal) {
                    // Local Gemma 4 E2B LiteRT-LM Skill: new conversation per call, temp 0.4, validate & retry once with error
                    _state.update { it.copy(loadingStatus = "Stage 2/3: Planning 3-chapter outline (Gemma 4 E2B)...") }
                    val (oSys1, oUser1) = StorytellingPipeline.buildLocalGemmaOutlinePrompts(
                        topicOrScript = combinedInput,
                        language = voice.language,
                        grounded = grounded
                    )
                    val oRaw1 = runCatching {
                        invokeModelText(modelOpt, oSys1, oUser1, temperature = 0.4, maxTokens = 1024)
                    }.getOrDefault("")
                    var (outline, oErr) = StorytellingPipeline.parseAndValidateLocalOutline(oRaw1)
                    if (outline == null && oErr != null) {
                        _state.update { it.copy(loadingStatus = "Stage 2/3: Refining outline JSON (Gemma 4 E2B)...") }
                        val (oSys2, oUser2) = StorytellingPipeline.buildLocalGemmaOutlinePrompts(
                            topicOrScript = combinedInput,
                            language = voice.language,
                            grounded = grounded,
                            validationError = oErr
                        )
                        val oRaw2 = runCatching {
                            invokeModelText(modelOpt, oSys2, oUser2, temperature = 0.35, maxTokens = 1024)
                        }.getOrDefault("")
                        outline = StorytellingPipeline.parseAndValidateLocalOutline(oRaw2).first
                    }
                    val finalOutline = outline ?: StorytellingPipeline.fallbackLocalOutline(displayUserText, voice.language)

                    // Chunk grounded facts so each chapter gets only its own relevant facts slice
                    val factSlices = if (grounded.facts.isNotEmpty()) {
                        val perCh = maxOf(1, (grounded.facts.size + 2) / 3)
                        grounded.facts.chunked(perCh)
                    } else emptyList()

                    val chapterScenesList = finalOutline.chapters.mapIndexed { chIdx, chTitle ->
                        val chFacts = factSlices.getOrElse(chIdx) { grounded.facts.take(2) }
                        _state.update {
                            it.copy(loadingStatus = "Stage 3/3: Directing chapter ${chIdx + 1}/3 (Gemma 4 E2B)...")
                        }
                        val (cSys1, cUser1) = StorytellingPipeline.buildLocalGemmaChapterPrompts(
                            title = finalOutline.title,
                            chapterIndex = chIdx,
                            chapterTitle = chTitle,
                            language = voice.language,
                            chapterFacts = chFacts
                        )
                        val cRaw1 = runCatching {
                            invokeModelText(modelOpt, cSys1, cUser1, temperature = 0.4, maxTokens = 2048)
                        }.getOrDefault("")
                        var (chScenes, cErr) = StorytellingPipeline.parseAndValidateLocalChapter(cRaw1)
                        if (chScenes == null && cErr != null) {
                            _state.update {
                                it.copy(loadingStatus = "Stage 3/3: Retrying chapter ${chIdx + 1}/3 JSON...")
                            }
                            val (cSys2, cUser2) = StorytellingPipeline.buildLocalGemmaChapterPrompts(
                                title = finalOutline.title,
                                chapterIndex = chIdx,
                                chapterTitle = chTitle,
                                language = voice.language,
                                chapterFacts = chFacts,
                                validationError = cErr
                            )
                            val cRaw2 = runCatching {
                                invokeModelText(modelOpt, cSys2, cUser2, temperature = 0.35, maxTokens = 2048)
                            }.getOrDefault("")
                            chScenes = StorytellingPipeline.parseAndValidateLocalChapter(cRaw2).first
                        }
                        chScenes ?: StorytellingPipeline.fallbackLocalChapter(chTitle, voice.language)
                    }

                    _state.update { it.copy(loadingStatus = "Assembling roadmap, cues & fluent-emoji visuals...") }
                    withContext(Dispatchers.Default) {
                        StorytellingPipeline.compileLocalGemmaStory(
                            outline = finalOutline,
                            chaptersScenes = chapterScenesList,
                            grounded = grounded,
                            language = voice.language
                        )
                    }
                } else {
                    // DeepSeek Full Multi-Stage Storytelling Skill (`whiteboard-video-storytelling`) scaled up to 30m
                    _state.update {
                        it.copy(loadingStatus = "Stage 2/3: Planning ${targetSpec.chaptersCount}-chapter outline (${targetSpec.label})...")
                    }
                    val (outlineSys, outlineUser) = StorytellingPipeline.buildOutlinePrompts(
                        topicOrScript = combinedInput,
                        language = voice.language,
                        target = targetSpec,
                        grounded = grounded
                    )
                    var outlineRaw = runCatching {
                        reservedStarted = true
                        invokeModelText(
                            modelOpt = modelOpt,
                            systemPrompt = outlineSys,
                            userPrompt = outlineUser,
                            temperature = 0.45,
                            maxTokens = 4096,
                            actionType = "video_outline",
                            requestId = generationId,
                            videoSeconds = targetSpec.seconds
                        )
                    }.onFailure { err ->
                        if (err is SubscriptionRequiredException) throw err
                        android.util.Log.e("StoryboardVM", "DeepSeek outline pass 1 failed", err)
                        InkMotionTelemetry.trackError("DeepSeekOutline", err.message ?: "outline pass 1 error", err)
                    }.getOrDefault("")
                    var blueprint = StorytellingPipeline.parseOutline(outlineRaw, displayUserText, targetSpec, voice.language)
                    if (blueprint == null) {
                        _state.update {
                            it.copy(loadingStatus = "Stage 2/3: Retrying outline JSON (${modelOpt.name})...")
                        }
                        outlineRaw = runCatching {
                            invokeModelText(
                                modelOpt = modelOpt,
                                systemPrompt = outlineSys,
                                userPrompt = "$outlineUser\n\nIMPORTANT: Return ONLY valid raw JSON matching the exact schema.",
                                temperature = 0.3,
                                maxTokens = 4096,
                                actionType = "video_chapter",
                                requestId = generationId,
                                videoSeconds = targetSpec.seconds
                            )
                        }.onFailure { err ->
                            if (err is SubscriptionRequiredException) throw err
                            android.util.Log.e("StoryboardVM", "DeepSeek outline pass 2 failed", err)
                        }.getOrDefault("")
                        blueprint = StorytellingPipeline.parseOutline(outlineRaw, displayUserText, targetSpec, voice.language)
                    }

                    if (blueprint != null) {
                        val wordsPerChapter = (targetSpec.targetWords / blueprint.chapters.size.coerceAtLeast(1)).coerceIn(90, 520)
                        val minWordsAccept = (wordsPerChapter * 0.62).toInt()
                        val chapterJsons = MutableList(blueprint.chapters.size) { "" }

                        // Generate in waves of 4 parallel calls so 3m..30m (3..12 chapters) runs quickly without throttling
                        val waves = blueprint.chapters.chunked(4)
                        waves.forEachIndexed { waveIdx, waveChapters ->
                            val firstNum = waveIdx * 4 + 1
                            val lastNum = firstNum + waveChapters.size - 1
                            _state.update {
                                it.copy(
                                    loadingStatus = "Stage 3/3: Directing chapters $firstNum-$lastNum/${blueprint.chapters.size} (${targetSpec.label})..."
                                )
                            }
                            coroutineScope {
                                waveChapters.map { ch ->
                                    async {
                                        val (chSys, chUser) = StorytellingPipeline.buildChapterExpansionPrompts(
                                            blueprint, ch, combinedInput, voice.language, targetSpec, grounded
                                        )
                                        var rawCh = runCatching {
                                            invokeModelText(
                                                modelOpt = modelOpt,
                                                systemPrompt = chSys,
                                                userPrompt = chUser,
                                                temperature = 0.5,
                                                maxTokens = 8192,
                                                actionType = "video_chapter",
                                                requestId = generationId,
                                                videoSeconds = targetSpec.seconds
                                            )
                                        }.onFailure { err ->
                                            if (err is SubscriptionRequiredException) throw err
                                            android.util.Log.e("StoryboardVM", "Chapter ${ch.index + 1} failed", err)
                                            InkMotionTelemetry.trackError("DeepSeekChapter", "ch=${ch.index + 1}: ${err.message}", err)
                                        }.getOrDefault("")

                                        var parsedCh = StorytellingPipeline.parseChapterSceneObjectsOrNull(
                                            raw = rawCh,
                                            chapter = ch,
                                            grounded = grounded,
                                            scenesPerChapter = targetSpec.scenesPerChapter
                                        )
                                        val actualWords = parsedCh?.sumOf { StorytellingPipeline.countWords(it.narration) } ?: 0
                                        if (parsedCh == null || actualWords < minWordsAccept) {
                                            val wordsPerSceneHint = (wordsPerChapter / targetSpec.scenesPerChapter.coerceAtLeast(1)).coerceAtLeast(18)
                                            val gapHint = if (parsedCh == null) {
                                                "Previous response failed JSON parsing. Return strict JSON object with 'scenes' array of ${targetSpec.scenesPerChapter} scenes following the LAYOUT PLAN exactly (InkMotion V2 style: ALL CAPS headline title, short bold captions, bottomText callout, 2-4 crisp spoken sentences per scene)."
                                            } else {
                                                "Previous narration only had $actualWords words across ${parsedCh.size} scenes, which is too short. Write ALL ${targetSpec.scenesPerChapter} InkMotion V2 scenes following the LAYOUT PLAN exactly, totaling ~$wordsPerChapter spoken words (~$wordsPerSceneHint crisp words per scene, 2-4 short punchy sentences each)."
                                            }
                                            val (retrySys, retryUser) = StorytellingPipeline.buildChapterExpansionPrompts(
                                                blueprint, ch, combinedInput, voice.language, targetSpec, grounded, continuationHint = gapHint
                                            )
                                            val retryRaw = runCatching {
                                                invokeModelText(
                                                    modelOpt = modelOpt,
                                                    systemPrompt = retrySys,
                                                    userPrompt = retryUser,
                                                    temperature = 0.45,
                                                    maxTokens = 8192,
                                                    actionType = "video_chapter",
                                                    requestId = generationId,
                                                    videoSeconds = targetSpec.seconds
                                                )
                                            }.getOrDefault("")
                                            val retryParsed = StorytellingPipeline.parseChapterSceneObjectsOrNull(
                                                raw = retryRaw,
                                                chapter = ch,
                                                grounded = grounded,
                                                scenesPerChapter = targetSpec.scenesPerChapter
                                            )
                                            val retryWords = retryParsed?.sumOf { StorytellingPipeline.countWords(it.narration) } ?: 0
                                            if (retryParsed != null && retryWords > actualWords) {
                                                rawCh = retryRaw
                                            }
                                        }
                                        chapterJsons[ch.index] = rawCh
                                    }
                                }.awaitAll()
                            }
                        }

                        _state.update { it.copy(loadingStatus = "Assembling ${blueprint.chapters.size}-chapter storyboard & visuals...") }
                        withContext(Dispatchers.Default) {
                            StorytellingPipeline.compileMultiStageStory(
                                blueprint = blueprint,
                                chapterJsons = chapterJsons,
                                grounded = grounded,
                                language = voice.language,
                                duration = effectiveDuration,
                                scenesPerChapter = targetSpec.scenesPerChapter
                            )
                        }
                    } else {
                        // Fallback single-shot storyboard generation if outline blueprint failed
                        _state.update { it.copy(loadingStatus = "Generating storyboard with ${modelOpt.name}...") }
                        val systemPrompt = buildSystemPrompt(voice.language, effectiveDuration)
                        val userPrompt = buildString {
                            append("Topic or Script Input:\n")
                            append(combinedInput)
                            append("\n\nRequirements:\n")
                            append("- Target spoken duration: ${targetSpec.seconds} seconds (~${targetSpec.targetWords} spoken words).\n")
                            append("- Create ${effectiveDuration.minScenes} to ${effectiveDuration.maxScenes} structured scenes with multi-sentence narration.\n")
                            append("- Use smart domain visuals (portrait, map, bioicon, molecule, formula, timeline, icon) wherever appropriate.\n")
                            append("- Output valid JSON only.")
                        }
                        val raw = invokeModelText(
                            modelOpt = modelOpt,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            temperature = 0.5,
                            maxTokens = 12000,
                            actionType = "video_chapter",
                            requestId = generationId,
                            videoSeconds = targetSpec.seconds
                        )
                        if (raw.isEmpty()) throw IllegalStateException("AI returned an empty response.")
                        _state.update { it.copy(loadingStatus = "Resolving SVGs, maps & formulas...") }
                        withContext(Dispatchers.Default) {
                            parseAndStructureStory(raw, displayUserText, voice.language, effectiveDuration)
                        } ?: throw IllegalStateException("Could not parse AI storyboard JSON.")
                    }
                }

                val resultEntry = ChatEntry(
                    isUser = false,
                    text = "Your video is ready!",
                    modelLabel = modelOpt.name,
                    voiceId = voice.id,
                    story = parsed,
                    sourcePrompt = combinedInput
                )

                _state.update { s ->
                    val nextFeed = if (replaceEntryId != null && s.chatFeed.any { it.id == replaceEntryId }) {
                        s.chatFeed.map { if (it.id == replaceEntryId) resultEntry else it }
                    } else {
                        s.chatFeed + resultEntry
                    }
                    s.copy(
                        currentStory = parsed,
                        isLoading = false,
                        loadingStatus = "",
                        error = null,
                        chatFeed = nextFeed
                    )
                }
                if (!isLocal && reservedStarted) {
                    settleProxyGeneration(generationId, "success")
                }
                recordCreation(displayUserText, modelOpt.name, voice.id, parsed)
                InkMotionTelemetry.trackWorkingGeneration(
                    isVideo = true,
                    latencyMs = System.currentTimeMillis() - startedMs,
                    modelId = modelOpt.id
                )
                persistCurrentSession()
            } catch (subEx: SubscriptionRequiredException) {
                _state.update { s ->
                    s.copy(
                        isLoading = false,
                        loadingStatus = "",
                        error = null,
                        paywallReason = subEx.message ?: "Subscription required for Cloud DeepSeek."
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Network error while contacting AI endpoint."
                if (!isLocal && reservedStarted) {
                    settleProxyGeneration(generationId, "failed", msg)
                }
                InkMotionTelemetry.trackError("VideoGeneration:${modelOpt.id}", msg, e)
                val errorEntry = ChatEntry(
                    isUser = false,
                    text = "Generation failed: $msg",
                    modelLabel = modelOpt.name,
                    isError = true,
                    sourcePrompt = combinedInput
                )
                _state.update { s ->
                    val nextFeed = if (replaceEntryId != null && s.chatFeed.any { it.id == replaceEntryId }) {
                        s.chatFeed.map { if (it.id == replaceEntryId) errorEntry else it }
                    } else {
                        s.chatFeed + errorEntry
                    }
                    s.copy(
                        isLoading = false,
                        loadingStatus = "",
                        error = msg,
                        chatFeed = nextFeed
                    )
                }
                persistCurrentSession()
            }
        }
    }

    private fun launchChatReply(
        combinedInput: String,
        modelOpt: AiModelOption,
        voice: PiperVoice,
        replaceEntryId: Long?
    ) {
        viewModelScope.launch {
            val startedMs = System.currentTimeMillis()
            try {
                val historyMsgs = _state.value.chatFeed
                    .filter { !it.isError && it.story == null && it.id != replaceEntryId }
                    .takeLast(8)
                    .map { Message(if (it.isUser) "user" else "assistant", it.text) }

                val langHint = if (voice.language == TtsLanguage.HINDI) {
                    "Reply naturally in clear Hindi or Hinglish/English matching the user's language."
                } else {
                    "Reply concisely and clearly in plain conversational text."
                }
                val chatSystem = """
                    You are InkMotion AI Assistant inside a whiteboard video studio app.
                    Users can chat with you directly OR ask you to generate whiteboard explainer videos with Piper TTS (English/Hindi), portraits, maps, formulas, and icons.
                    $langHint
                    Keep responses helpful, structured, and under 180 words unless the user asks for detail.
                """.trimIndent()

                val isLocal = modelOpt.id == "gemma4-e2b-local"
                if (!isLocal && proxyService != null) {
                    val authSt = SupabaseAuthManager.state.value
                    val bal = authSt.wallet?.secondsBalance ?: 0L
                    if (!authSt.isAdmin && bal < 15L) {
                        throw SubscriptionRequiredException(
                            "Cloud DeepSeek chat requires an active Pro Video Pack. Subscribe or switch to free offline Gemma 4 E2B."
                        )
                    }
                }
                val reply = if (isLocal) {
                    _state.update { it.copy(loadingStatus = "Chatting with Gemma 4 E2B offline...") }
                    localLlm.generateText(chatSystem, combinedInput, temperature = 0.65)
                } else {
                    val messages = listOf(Message("system", chatSystem)) +
                        (if (historyMsgs.isNotEmpty() && historyMsgs.last().role == "user") historyMsgs
                        else historyMsgs + Message("user", combinedInput))

                    val request = AiRequest(
                        model = modelOpt.id,
                        messages = messages,
                        temperature = 0.65,
                        maxTokens = 2500,
                        reasoningEffort = "low",
                        actionType = "chat",
                        requestId = UUID.randomUUID().toString()
                    )
                    val response = executeCloudDeepSeek(request)
                    response.choices.firstOrNull()?.message?.content?.trim().orEmpty()
                }
                    .ifBlank { null }
                    ?: throw IllegalStateException("AI returned an empty reply.")

                val assistantEntry = ChatEntry(
                    isUser = false,
                    text = reply,
                    modelLabel = modelOpt.name,
                    sourcePrompt = combinedInput
                )

                _state.update { s ->
                    val nextFeed = if (replaceEntryId != null && s.chatFeed.any { it.id == replaceEntryId }) {
                        s.chatFeed.map { if (it.id == replaceEntryId) assistantEntry else it }
                    } else {
                        s.chatFeed + assistantEntry
                    }
                    s.copy(
                        isLoading = false,
                        loadingStatus = "",
                        error = null,
                        chatFeed = nextFeed
                    )
                }
                InkMotionTelemetry.trackWorkingGeneration(
                    isVideo = false,
                    latencyMs = System.currentTimeMillis() - startedMs,
                    modelId = modelOpt.id
                )
                persistCurrentSession()
            } catch (subEx: SubscriptionRequiredException) {
                _state.update { s ->
                    s.copy(
                        isLoading = false,
                        loadingStatus = "",
                        error = null,
                        paywallReason = subEx.message ?: "Subscription required for Cloud DeepSeek."
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Network error while contacting AI endpoint."
                InkMotionTelemetry.trackError("ChatReply:${modelOpt.id}", msg, e)
                val errorEntry = ChatEntry(
                    isUser = false,
                    text = "Reply failed: $msg",
                    modelLabel = modelOpt.name,
                    isError = true,
                    sourcePrompt = combinedInput
                )
                _state.update { s ->
                    val nextFeed = if (replaceEntryId != null && s.chatFeed.any { it.id == replaceEntryId }) {
                        s.chatFeed.map { if (it.id == replaceEntryId) errorEntry else it }
                    } else {
                        s.chatFeed + errorEntry
                    }
                    s.copy(
                        isLoading = false,
                        loadingStatus = "",
                        error = msg,
                        chatFeed = nextFeed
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
            You are an expert educational whiteboard-animation director using the InkMotion V2 storyboard style.
            Return STRICT JSON only (no markdown fences, no commentary).

            INKMOTION V2 STYLE:
            - Each scene: ONE short ALL CAPS headline in "title" (2-5 words), ONE short ALL CAPS "bottomText" takeaway (2-6 words), short 2-4 WORD ALL CAPS captions.
            - Narration: crisp, punchy, spoken-word sentences (2-4 short sentences per scene). Spell out numbers for TTS ("eighteen sixty-three").
            - Rotate layouts: "3-col-flow" -> "2-panel" -> "2x2-grid" -> "wide-visual" — NEVER repeat the same layout twice in a row.
            - End with a "wide-visual" Timeline Recap scene (timeline item + bottomText) and a "2-panel" Your Turn reflection scene (openmoji:thinking-face left, question on right, call-to-action bottomText).

            Schema:
            {
              "title": "Short Lesson Title",
              "scenes": [
                {
                  "name": "Scene Short Name",
                  "layout": "3-col-flow" | "2-panel" | "2x2-grid" | "wide-visual",
                  "title": "2-5 WORD ALL CAPS HEADLINE",
                  "titleColor": "#2563EB",
                  "narration": "2-4 crisp spoken sentences for this scene.",
                  "holdSec": 0.4,
                  "visual": {"type": "photo"|"portrait"|"icon"|"map"|"formula"|"timeline"|"molecule"|"bioicon", "value": "...", "label": "short lowercase descriptor"},
                  "steps": [
                    {"type": "icon"|"photo"|"portrait"|"bioicon"|"molecule"|"number", "icon": "sun", "label": "short lowercase descriptor", "caption": "2-4 WORD CAPTION"}
                  ],
                  "cards": [
                    {"type": "icon"|"photo"|"bioicon"|"molecule", "icon": "brain", "label": "short lowercase descriptor", "text": "2-4 WORD CAPTION"}
                  ],
                  "bottomText": "2-6 WORD ALL CAPS TAKEAWAY"
                }
              ]
            }

            Layout playbook (the app draws arrows, grid lines and all caption/callout/arrow colours automatically — do NOT output colour fields for them):
            - "3-col-flow": exactly 3 items in "steps" (visual + bold caption each) + "bottomText".
            - "2x2-grid": exactly 4 items in "cards" (icon + bold caption each), no "bottomText".
            - "2-panel": "visual" left + ONE step whose "caption" is the right-side callout (max 44 chars) + "bottomText".
            - "wide-visual": ONE central "visual" (map/timeline/photo/formula/molecule/bioicon) + "bottomText".

            Smart Visual Types (choose the most authentic visual for the subject!):
            - "photo": Real Wikimedia photo (value = clear Wikipedia article title / Commons File: title, e.g. "White House", "Fort Sumter").
            - "portrait": For historical leaders/scientists (value = person full name, e.g. "Abraham Lincoln", "Albert Einstein", "Mahatma Gandhi").
            - "map": For history, geopolitics, geography (value = ISO codes or country names, e.g. "US", "IN", "FR,DE,GB", or "WORLD").
            - "timeline": For historical events & biographies (value = "1809:BORN|1860:PRESIDENT|1863:EMANCIPATION|1865:AMENDMENT", max 4-5 milestones).
            - "bioicon": For biology, anatomy, plants, cells (value = "chloroplast", "leaf", "mitochondria", "dna", "cell", "neuron", "dicotseedling").
            - "molecule": For chemistry structures (value = "glucose", "co2", "h2o", "o2", "ch4", "benzene", "ethanol").
            - "formula": For physics, math, chemistry equations in LaTeX (value = "6CO_2 + 6H_2O \\rightarrow C_6H_{12}O_6 + 6O_2" or "E = mc^2").
            - "icon": General multicolor Iconify icons (concrete English nouns like "anatomical heart", "rocket", "sun", "shield", "scale", "book", "chart").

            Rules:
            1. Structure the topic clearly: Hook -> Context/Core Idea -> Step-by-Step Mechanism/Timeline -> Key Facts/Equations -> Timeline Recap -> Your Turn.
            2. If user supplies a script or uploaded file, preserve every key detail across scenes.
            3. Use "3-col-flow", "2x2-grid", "2-panel", or "wide-visual" as described above.
            4. Set ONLY "titleColor" per scene from ["#2563EB", "#DC2626", "#059669", "#7C3AED", "#D97706"] and vary it between scenes. Do NOT output any other colour fields, ids, anim, camera, beats or highlight markers.
            5. $narrationLangRule
            6. Calibrate total narration across all scenes to ~${duration.targetWords} words (${duration.minScenes}-${duration.maxScenes} scenes) so final audio+video is between 30s and 180s.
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
        val accentPalette = listOf("#2563EB", "#DC2626", "#059669", "#7C3AED", "#D97706")
        val colCaptionPalette = listOf("#2563EB", "#059669", "#7C3AED")
        val gridCaptionPalette = listOf("#2563EB", "#059669", "#1E293B", "#DC2626")

        fun v2Text(text: String, placement: String, size: String, style: String, color: String, align: String = "center"): StoryItem =
            StoryItem(type = "text", text = text, placement = placement, size = size, color = color, style = style, align = align, anim = null)

        for (i in 0 until scenesArr.length()) {
            val scObj = scenesArr.optJSONObject(i) ?: continue
            val sceneName = scObj.optString("name", "Scene ${i + 1}").ifBlank { "Scene ${i + 1}" }
            val layout = scObj.optString("layout", "3-col-flow").lowercase().trim()
            val sceneTitle = StorytellingPipeline.safeWordPrefix(scObj.optString("title", sceneName).trim().uppercase(), 38)
            val titleColor = sanitizeAccentHex(scObj.optString("titleColor", ""), accentPalette[i % accentPalette.size])
            val narration = scObj.optString("narration", "").trim()
            val holdSec = scObj.optDouble("holdSec", 0.4).toFloat().let { if (it.isNaN()) 0.4f else it.coerceIn(0.4f, 1.5f) }
            val bottomText = StorytellingPipeline.safeWordPrefix(scObj.optString("bottomText", "").trim().uppercase(), 48)

            val items = mutableListOf<StoryItem>()
            if (sceneTitle.isNotBlank()) {
                items.add(v2Text(sceneTitle, "top", "lg", "highlight", titleColor))
            }

            val visualObj = scObj.optJSONObject("visual")
            val stepsArr = scObj.optJSONArray("steps")
            val cardsArr = scObj.optJSONArray("cards")
            val legacyItemsArr = scObj.optJSONArray("items")

            when {
                layout == "wide-visual" && visualObj != null -> {
                    val vType = sanitizeVisualType(visualObj.optString("type", "icon"))
                    val vVal = visualObj.optString("value", visualObj.optString("icon", topic))
                    items.add(buildDomainStoryItem(vType, vVal, "mid-wide", v2VisualColor(vType), visualObj.optString("label", "")))
                    if (bottomText.isNotEmpty()) {
                        items.add(v2Text(bottomText, "bottom", "sm", "callout", titleColor))
                    }
                }
                layout == "2-panel" && visualObj != null && stepsArr != null && stepsArr.length() > 0 -> {
                    // V2 2-panel: visual (left) -> arrow -> right callout (#1E293B md) -> bottom callout (title colour)
                    val vType = sanitizeVisualType(visualObj.optString("type", "icon"))
                    val vVal = visualObj.optString("value", visualObj.optString("icon", topic))
                    items.add(buildDomainStoryItem(vType, vVal, "left", v2VisualColor(vType), visualObj.optString("label", "")))
                    items.add(StoryItem(type = "arrow", placement = "center-mid", color = "#64748B", anim = null))
                    val summaryCaps = StorytellingPipeline.safeWordPrefix(
                        (0 until minOf(3, stepsArr.length()))
                            .mapNotNull { stepsArr.optJSONObject(it)?.optString("caption", "")?.trim()?.takeIf { c -> c.isNotEmpty() } }
                            .joinToString(" ")
                            .uppercase(),
                        48
                    )
                    if (summaryCaps.isNotEmpty()) {
                        items.add(v2Text(summaryCaps, "right", "md", "callout", "#1E293B"))
                    }
                    if (bottomText.isNotEmpty()) {
                        items.add(v2Text(bottomText, "bottom", "sm", "callout", titleColor))
                    }
                }
                layout == "2x2-grid" && cardsArr != null && cardsArr.length() > 0 -> {
                    items.add(StoryItem(type = "grid-dividers", anim = null))
                    val count = minOf(4, cardsArr.length())
                    for (c in 0 until count) {
                        val card = cardsArr.optJSONObject(c) ?: continue
                        val q = c + 1
                        val cType = sanitizeVisualType(card.optString("type", "icon"))
                        val iconKw = card.optString("icon", card.optString("value", "light bulb")).ifBlank { "light bulb" }
                        val cardText = StorytellingPipeline.safeWordPrefix(card.optString("text", "").trim().uppercase(), 28)
                        val cardColor = gridCaptionPalette[c % gridCaptionPalette.size]
                        items.add(buildDomainStoryItem(cType, iconKw, "q$q-icon", v2VisualColor(cType), card.optString("label", "")))
                        if (cardText.isNotEmpty()) {
                            items.add(v2Text(cardText, "q$q-text", "sm", "bold", cardColor, align = "left"))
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
                        val cap = StorytellingPipeline.safeWordPrefix(step.optString("caption", step.optString("text", "")).trim().uppercase(), 26)
                        val col = colCaptionPalette[st % colCaptionPalette.size]
                        items.add(buildDomainStoryItem(sType, iconKw, "c3-$colIdx-icon", v2VisualColor(sType), step.optString("label", "")))
                        if (cap.isNotEmpty()) {
                            items.add(v2Text(cap, "c3-$colIdx-cap", "sm", "bold", col))
                        }
                        if (st < count - 1) {
                            items.add(StoryItem(type = "arrow", placement = "c3-arrow-$colIdx", color = "#64748B", anim = null))
                        }
                    }
                    // V2 3-col-flow bottom callout is always slate (#1E293B)
                    if (bottomText.isNotEmpty()) {
                        items.add(v2Text(bottomText, "bottom", "sm", "callout", "#1E293B"))
                    }
                }
                stepsArr != null && stepsArr.length() in 1..2 -> {
                    val s1 = stepsArr.optJSONObject(0)
                    val s2 = if (stepsArr.length() > 1) stepsArr.optJSONObject(1) else null
                    val t1 = sanitizeVisualType(s1?.optString("type", "icon") ?: "icon")
                    val v1 = s1?.optString("icon", s1.optString("value", "light bulb")).orEmpty().ifBlank { "light bulb" }
                    if (s2 != null) {
                        val t2 = sanitizeVisualType(s2.optString("type", "icon"))
                        val v2 = s2.optString("icon", s2.optString("value", "rocket")).ifBlank { "rocket" }
                        items.add(buildDomainStoryItem(t1, v1, "left", v2VisualColor(t1), s1?.optString("label", "").orEmpty()))
                        items.add(StoryItem(type = "arrow", placement = "center-mid", color = "#64748B", anim = null))
                        items.add(buildDomainStoryItem(t2, v2, "right", v2VisualColor(t2), s2.optString("label", "")))
                        val combinedBottom = bottomText.ifEmpty {
                            StorytellingPipeline.safeWordPrefix(
                                listOfNotNull(
                                    s1?.optString("caption", "")?.takeIf { it.isNotBlank() },
                                    s2.optString("caption", "").takeIf { it.isNotBlank() }
                                ).joinToString(" • ").uppercase(),
                                48
                            )
                        }
                        if (combinedBottom.isNotEmpty()) {
                            items.add(v2Text(combinedBottom, "bottom", "sm", "callout", titleColor))
                        }
                    } else {
                        items.add(buildDomainStoryItem(t1, v1, "left", v2VisualColor(t1), s1?.optString("label", "").orEmpty()))
                        items.add(StoryItem(type = "arrow", placement = "center-mid", color = "#64748B", anim = null))
                        val cap1 = StorytellingPipeline.safeWordPrefix(s1?.optString("caption", "").orEmpty().uppercase(), 48)
                        if (cap1.isNotEmpty()) {
                            items.add(v2Text(cap1, "right", "md", "callout", "#1E293B"))
                        }
                        val combinedBottom = bottomText.ifEmpty { cap1 }
                        if (combinedBottom.isNotEmpty()) {
                            items.add(v2Text(combinedBottom, "bottom", "sm", "callout", titleColor))
                        }
                    }
                }
                legacyItemsArr != null -> parseLegacyItems(legacyItemsArr, items)
                else -> {
                    items.add(StoryItem(type = "icon", icon = topic, label = "", placement = "left", anim = null))
                    if (narration.isNotBlank()) {
                        items.add(v2Text(sceneName.uppercase(), "right", "md", "callout", "#1E293B"))
                    }
                }
            }

            parsedScenes.add(
                Scene(
                    name = sceneName,
                    layout = layout,
                    holdSec = holdSec,
                    narration = narration,
                    items = items.map { it.toV2CleanItem() },
                    id = null,
                    chapterIndex = null,
                    template = null,
                    camera = null,
                    beats = null,
                    facts = null
                )
            )
        }

        if (parsedScenes.isEmpty()) return null
        val enforced = enforceDurationBounds(parsedScenes, minSec = 30f, maxSec = 180f)
        return Story(title = title, scenes = enforced, languageCode = language.code)
    }

    private fun sanitizeVisualType(raw: String): String {
        val t = raw.lowercase().trim()
        return if (t in setOf("icon", "photo", "portrait", "map", "bioicon", "molecule", "formula", "timeline")) t else "icon"
    }

    private fun sanitizeAccentHex(raw: String, fallback: String): String {
        val t = raw.trim().uppercase()
        return if (t in setOf("#2563EB", "#DC2626", "#059669", "#7C3AED", "#D97706")) t else fallback
    }

    /** V2 colour rule: icons/photos/portraits have no colour; map & timeline are always #2563EB. */
    private fun v2VisualColor(type: String): String? = if (type == "map" || type == "timeline") "#2563EB" else null

    private fun buildDomainStoryItem(type: String, value: String, placement: String, color: String?, label: String = ""): StoryItem {
        val fallbackLabel = when (type) {
            "portrait", "photo", "map" -> value.trim()
            else -> value.substringAfter(':').replace('-', ' ').trim()
        }.take(28)
        val lbl = label.trim().take(28).ifBlank { fallbackLabel }
        return when (type) {
            "formula", "timeline", "molecule" -> StoryItem(type = type, text = value, label = lbl, placement = placement, color = color, anim = null)
            else -> StoryItem(type = type, icon = value, label = lbl, placement = placement, color = color, anim = null)
        }
    }

    /** Matches the v2 demo JSON: non-text items omit style/align; centred text omits align. */
    private fun StoryItem.toV2CleanItem(): StoryItem =
        if (type == "text") {
            copy(id = null, anim = null, align = if (align == "left") "left" else null)
        } else {
            copy(id = null, anim = null, style = null, align = null)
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

    private fun loadBundledDemoStory(assetPath: String): Story? = runCatching {
        val ctx: Context = getApplication<Application>().applicationContext
        val raw = ctx.assets.open(assetPath).bufferedReader().use { it.readText() }
        val parsed = Gson().fromJson(raw, Story::class.java) ?: return null
        normalizeStory(parsed)
    }.getOrNull()

    /** Gson bypasses Kotlin constructor defaults for missing JSON fields — normalize to safe values. */
    private fun normalizeStory(story: Story): Story {
        val cleanScenes = story.scenes.orEmpty().map { sc ->
            sc.copy(
                name = (sc.name as String?) ?: "Scene",
                layout = (sc.layout as String?) ?: "3-col-flow",
                narration = (sc.narration as String?) ?: "",
                items = sc.items.orEmpty().map { it.normalizedItem() },
                camera = sc.camera ?: CameraDirective()
            )
        }
        return story.copy(
            title = (story.title as String?) ?: "InkMotion Demo",
            languageCode = (story.languageCode as String?) ?: "en",
            format = story.format ?: "standard",
            theme = story.theme ?: "dot_grid",
            scenes = cleanScenes,
            toc = story.toc ?: emptyList(),
            facts = story.facts ?: emptyList(),
            credits = story.credits ?: emptyList()
        )
    }

    private fun StoryItem.normalizedItem(): StoryItem = copy(
        type = (type as String?) ?: "text",
        placement = (placement as String?) ?: "center",
        style = (style as String?) ?: "marker",
        align = (align as String?) ?: "center",
        anim = anim ?: "hand_draw"
    )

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
                    StoryItem(type = "photo", icon = "White House", label = "white house", placement = "c3-2-icon", color = "#2563EB"),
                    StoryItem(type = "text", text = "2. FACED SECESSION", placement = "c3-2-cap", size = "sm", color = "#D97706", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "photo", icon = "United States Constitution", label = "constitution", placement = "c3-3-icon", color = "#059669"),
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
                    StoryItem(type = "photo", icon = "Emancipation Proclamation", label = "decree", placement = "c3-1-icon", color = "#2563EB"),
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
                    StoryItem(type = "photo", icon = "United States Capitol", label = "congress", placement = "c3-1-icon", color = "#2563EB"),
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
                    StoryItem(type = "photo", icon = "White House", label = "white house", placement = "c3-2-icon", color = "#2563EB"),
                    StoryItem(type = "text", text = "2. FACED CRISIS", placement = "c3-2-cap", size = "sm", color = "#D97706", style = "handwritten"),
                    StoryItem(type = "arrow", placement = "c3-arrow-2", color = "#64748B"),
                    StoryItem(type = "photo", icon = "United States Constitution", label = "law", placement = "c3-3-icon", color = "#059669"),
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
                    StoryItem(type = "photo", icon = "Emancipation Proclamation", label = "decree", placement = "c3-1-icon", color = "#2563EB"),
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

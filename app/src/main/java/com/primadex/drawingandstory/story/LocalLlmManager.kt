
package com.primadex.drawingandstory.story

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

enum class LocalModelStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PAUSED,
    IMPORTING,
    READY,
    ERROR
}

data class LocalModelState(
    val status: LocalModelStatus = LocalModelStatus.NOT_DOWNLOADED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = LocalLlmManager.EXPECTED_MODEL_BYTES,
    val speedMbps: Float = 0f,
    val backendLabel: String = "Auto (GPU/CPU)",
    val customUrl: String = LocalLlmManager.DEFAULT_GEMMA4_E2B_URL,
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

/**
 * Manages the user-downloaded Gemma 4 E2B quantized LiteRT-LM model (`gemma-4-E2B-it.litertlm`):
 * - Verified open Hugging Face URL (`litert-community/gemma-4-E2B-it-litert-lm`) with Range resume
 * - Also supports importing a user-provided `.litertlm` file or custom mirror URL
 * - Lazy GPU -> CPU fallback LiteRT-LM Engine inference with safe memory unload
 */
class LocalLlmManager(context: Context) {

    companion object {
        private const val TAG = "LocalLlmManager"
        const val DEFAULT_GEMMA4_E2B_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
        const val MODEL_FILE_NAME = "gemma-4-E2B-it.litertlm"
        const val EXPECTED_MODEL_BYTES = 2_481_831_936L
        private const val MIN_VALID_BYTES = 100L * 1024L * 1024L
        private const val PREFS_NAME = "inkmotion_local_llm_prefs"
        private const val KEY_CUSTOM_URL = "custom_model_url"
    }

    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val modelFile = File(modelsDir, MODEL_FILE_NAME)
    private val partFile = File(modelsDir, "$MODEL_FILE_NAME.part")

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineMutex = Mutex()
    private var engine: Engine? = null
    private var activeBackend: String = ""

    private var transferJob: Job? = null
    @Volatile
    private var activeCall: Call? = null

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<LocalModelState> = _state.asStateFlow()

    private fun loadInitialState(): LocalModelState {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedUrl = prefs.getString(KEY_CUSTOM_URL, DEFAULT_GEMMA4_E2B_URL) ?: DEFAULT_GEMMA4_E2B_URL
        if (isValidModelFile(modelFile)) {
            return LocalModelState(
                status = LocalModelStatus.READY,
                downloadedBytes = modelFile.length(),
                totalBytes = modelFile.length(),
                customUrl = savedUrl
            )
        }
        val partial = if (partFile.exists()) partFile.length() else 0L
        return LocalModelState(
            status = if (partial > 0L) LocalModelStatus.PAUSED else LocalModelStatus.NOT_DOWNLOADED,
            downloadedBytes = partial,
            totalBytes = EXPECTED_MODEL_BYTES,
            customUrl = savedUrl
        )
    }

    fun isModelReady(): Boolean = isValidModelFile(modelFile)

    fun startDownload(urlOverride: String? = null) {
        if (transferJob?.isActive == true) return
        val targetUrl = (urlOverride ?: _state.value.customUrl).trim()
            .ifBlank { DEFAULT_GEMMA4_E2B_URL }
        if (!targetUrl.startsWith("https://") && !targetUrl.startsWith("http://")) {
            _state.update { it.copy(status = LocalModelStatus.ERROR, error = "Invalid model URL (must start with https://)") }
            return
        }

        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_CUSTOM_URL, targetUrl)
            .apply()

        transferJob = ioScope.launch {
            try {
                modelsDir.mkdirs()
                val existingBytes = if (partFile.exists()) partFile.length() else 0L
                val remainingEstimate = (EXPECTED_MODEL_BYTES - existingBytes).coerceAtLeast(0L)
                val freeBytes = runCatching { StatFs(modelsDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
                if (freeBytes < remainingEstimate + 200L * 1024L * 1024L) {
                    val freeGb = freeBytes / (1024.0 * 1024.0 * 1024.0)
                    _state.update {
                        it.copy(
                            status = LocalModelStatus.ERROR,
                            error = String.format("Not enough storage (%.2f GB free; ~2.5 GB needed).", freeGb)
                        )
                    }
                    return@launch
                }

                _state.update {
                    it.copy(
                        status = LocalModelStatus.DOWNLOADING,
                        downloadedBytes = existingBytes,
                        customUrl = targetUrl,
                        speedMbps = 0f,
                        error = null
                    )
                }
                InkMotionTelemetry.trackActivity("local_model_download_started", "resumeBytes=$existingBytes")

                val reqBuilder = Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", "InkMotionAndroid/1.0")
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }

                val call = downloadClient.newCall(reqBuilder.build())
                activeCall = call
                call.execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IllegalStateException("Server returned HTTP ${resp.code}")
                    }
                    val appendMode = resp.code == 206 && existingBytes > 0L
                    val contentLen = resp.body.contentLength()
                    val totalSize = when {
                        appendMode && contentLen > 0L -> existingBytes + contentLen
                        contentLen > 0L -> contentLen
                        else -> EXPECTED_MODEL_BYTES
                    }
                    var writtenTotal = if (appendMode) existingBytes else 0L
                    if (!appendMode && partFile.exists()) {
                        partFile.delete()
                    }

                    resp.body.byteStream().use { input ->
                        FileOutputStream(partFile, appendMode).use { output ->
                            val buf = ByteArray(128 * 1024)
                            var windowStartMs = System.currentTimeMillis()
                            var windowBytes = 0L

                            while (isActive) {
                                val read = input.read(buf)
                                if (read == -1) break
                                output.write(buf, 0, read)
                                writtenTotal += read
                                windowBytes += read

                                val now = System.currentTimeMillis()
                                val elapsedMs = now - windowStartMs
                                if (elapsedMs >= 350L) {
                                    val mbps = (windowBytes.toFloat() / (1024f * 1024f)) / (elapsedMs / 1000f)
                                    _state.update {
                                        it.copy(
                                            status = LocalModelStatus.DOWNLOADING,
                                            downloadedBytes = writtenTotal,
                                            totalBytes = totalSize,
                                            speedMbps = mbps
                                        )
                                    }
                                    windowStartMs = now
                                    windowBytes = 0L
                                }
                            }
                            output.flush()
                        }
                    }

                    if (!isActive) {
                        _state.update {
                            it.copy(
                                status = LocalModelStatus.PAUSED,
                                downloadedBytes = if (partFile.exists()) partFile.length() else 0L,
                                speedMbps = 0f
                            )
                        }
                        return@launch
                    }

                    if (!isValidModelFile(partFile)) {
                        partFile.delete()
                        throw IllegalStateException("Downloaded file is not a valid LITERTLM model.")
                    }

                    if (modelFile.exists()) modelFile.delete()
                    if (!partFile.renameTo(modelFile)) {
                        partFile.copyTo(modelFile, overwrite = true)
                        partFile.delete()
                    }

                    _state.update {
                        it.copy(
                            status = LocalModelStatus.READY,
                            downloadedBytes = modelFile.length(),
                            totalBytes = modelFile.length(),
                            speedMbps = 0f,
                            error = null
                        )
                    }
                    InkMotionTelemetry.trackActivity("local_model_download_completed", "bytes=${modelFile.length()}")
                }
            } catch (ce: CancellationException) {
                val cur = if (partFile.exists()) partFile.length() else 0L
                _state.update {
                    it.copy(
                        status = if (cur > 0L) LocalModelStatus.PAUSED else LocalModelStatus.NOT_DOWNLOADED,
                        downloadedBytes = cur,
                        speedMbps = 0f
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Local model download failed", t)
                val msg = t.message ?: "Download error"
                InkMotionTelemetry.trackError("LocalModelDownload", msg, t)
                val cur = if (partFile.exists()) partFile.length() else 0L
                _state.update {
                    it.copy(
                        status = LocalModelStatus.ERROR,
                        downloadedBytes = cur,
                        speedMbps = 0f,
                        error = msg
                    )
                }
            } finally {
                activeCall = null
            }
        }
    }

    fun pauseOrCancelDownload() {
        runCatching { activeCall?.cancel() }
        transferJob?.cancel()
        transferJob = null
        val cur = if (partFile.exists()) partFile.length() else 0L
        _state.update {
            it.copy(
                status = if (cur > 0L) LocalModelStatus.PAUSED else LocalModelStatus.NOT_DOWNLOADED,
                downloadedBytes = cur,
                speedMbps = 0f,
                error = null
            )
        }
    }

    fun importLocalModel(uri: Uri) {
        if (transferJob?.isActive == true) return
        transferJob = ioScope.launch {
            try {
                _state.update { it.copy(status = LocalModelStatus.IMPORTING, error = null, speedMbps = 0f) }
                val resolver = appContext.contentResolver
                if (partFile.exists()) partFile.delete()
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(128 * 1024)
                        var total = 0L
                        var lastUi = System.currentTimeMillis()
                        while (isActive) {
                            val r = input.read(buf)
                            if (r == -1) break
                            output.write(buf, 0, r)
                            total += r
                            val now = System.currentTimeMillis()
                            if (now - lastUi >= 350L) {
                                _state.update { it.copy(downloadedBytes = total, totalBytes = maxOf(total, EXPECTED_MODEL_BYTES)) }
                                lastUi = now
                            }
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("Cannot open selected model file.")

                if (!isValidModelFile(partFile)) {
                    partFile.delete()
                    throw IllegalStateException("Selected file is not a valid Gemma 4 .litertlm file.")
                }
                if (modelFile.exists()) modelFile.delete()
                partFile.renameTo(modelFile)

                _state.update {
                    it.copy(
                        status = LocalModelStatus.READY,
                        downloadedBytes = modelFile.length(),
                        totalBytes = modelFile.length(),
                        error = null
                    )
                }
                InkMotionTelemetry.trackActivity("local_model_imported", "bytes=${modelFile.length()}")
            } catch (t: Throwable) {
                partFile.delete()
                val msg = t.message ?: "Import failed"
                InkMotionTelemetry.trackError("LocalModelImport", msg, t)
                _state.update {
                    it.copy(
                        status = LocalModelStatus.NOT_DOWNLOADED,
                        downloadedBytes = 0L,
                        error = msg
                    )
                }
            }
        }
    }

    suspend fun deleteModel() {
        pauseOrCancelDownload()
        unloadEngine()
        withContext(Dispatchers.IO) {
            runCatching { modelFile.delete() }
            runCatching { partFile.delete() }
        }
        _state.update {
            it.copy(
                status = LocalModelStatus.NOT_DOWNLOADED,
                downloadedBytes = 0L,
                totalBytes = EXPECTED_MODEL_BYTES,
                speedMbps = 0f,
                error = null
            )
        }
        InkMotionTelemetry.trackActivity("local_model_deleted", "")
    }

    suspend fun unloadEngine() = engineMutex.withLock {
        runCatching { engine?.close() }
        engine = null
        activeBackend = ""
    }

    suspend fun generateText(
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.55
    ): String = withContext(Dispatchers.IO) {
        if (!isValidModelFile(modelFile)) {
            throw IllegalStateException("Gemma 4 E2B model is not downloaded yet. Tap Download in the model bar first.")
        }

        engineMutex.withLock {
            val readyEngine = ensureEngineLocked()
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(systemPrompt),
                samplerConfig = SamplerConfig(
                    topK = 40,
                    topP = 0.95,
                    temperature = temperature
                )
            )
            readyEngine.createConversation(convConfig).use { conversation ->
                val sb = StringBuilder()
                conversation.sendMessageAsync(userPrompt).collect { chunk ->
                    sb.append(chunk.toString())
                }
                val result = sb.toString().trim()
                if (result.isEmpty()) {
                    throw IllegalStateException("Gemma 4 E2B returned an empty response.")
                }
                result
            }
        }
    }

    private fun ensureEngineLocked(): Engine {
        engine?.let { return it }

        Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
        val cacheDir = File(appContext.cacheDir, "litertlm_cache").apply { mkdirs() }

        // Prefer GPU (0.3s TTFT, ~676 MB CPU RAM), automatically fallback to CPU XNNPack if unavailable
        val attempts: List<Pair<String, Backend>> = listOf(
            "GPU" to Backend.GPU(),
            "CPU" to Backend.CPU()
        )
        var lastErr: Throwable? = null
        for ((label, backend) in attempts) {
            try {
                val cfg = EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = backend,
                    cacheDir = cacheDir.absolutePath
                )
                val instance = Engine(cfg)
                instance.initialize()
                engine = instance
                activeBackend = label
                _state.update { it.copy(backendLabel = label) }
                Log.i(TAG, "Initialized Gemma 4 E2B LiteRT-LM on $label")
                return instance
            } catch (t: Throwable) {
                Log.w(TAG, "Gemma 4 E2B init on $label failed, trying next backend", t)
                lastErr = t
            }
        }
        throw IllegalStateException("Could not initialize Gemma 4 E2B on GPU or CPU: ${lastErr?.message}", lastErr)
    }

    private fun isValidModelFile(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_VALID_BYTES) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(8)
                val read = raf.read(header)
                read == 8 && String(header, Charsets.US_ASCII) == "LITERTLM"
            }
        }.getOrDefault(false)
    }
}

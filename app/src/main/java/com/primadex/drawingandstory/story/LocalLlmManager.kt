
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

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
        private const val PARALLEL_CONNECTIONS = 10
        private const val SEGMENT_SIZE_BYTES = 24L * 1024L * 1024L
        private const val CHUNK_BUFFER_BYTES = 1024 * 1024
        private const val PREFS_NAME = "inkmotion_local_llm_prefs"
        private const val KEY_CUSTOM_URL = "custom_model_url"
    }

    private data class DownloadChunk(
        val index: Int,
        val start: Long,
        @Volatile var current: Long,
        val endInclusive: Long
    ) {
        val remaining: Long get() = (endInclusive - current + 1L).coerceAtLeast(0L)
        val completedBytes: Long get() = (current - start).coerceAtLeast(0L)
        val isDone: Boolean get() = current > endInclusive
    }

    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val modelFile = File(modelsDir, MODEL_FILE_NAME)
    private val partFile = File(modelsDir, "$MODEL_FILE_NAME.part")
    private val metaFile = File(modelsDir, "$MODEL_FILE_NAME.meta")

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineMutex = Mutex()
    private var engine: Engine? = null
    private var activeBackend: String = ""

    private var transferJob: Job? = null
    private val activeCalls: MutableList<Call> = Collections.synchronizedList(mutableListOf())
    private val metaWriteLock = Any()

    private val downloadClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1)) // Force distinct TCP sockets instead of HTTP/2 single-socket multiplexing
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            }
        )
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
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
        val (partialBytes, expectedTotal) = readSavedProgress()
        return LocalModelState(
            status = if (partialBytes > 0L) LocalModelStatus.PAUSED else LocalModelStatus.NOT_DOWNLOADED,
            downloadedBytes = partialBytes,
            totalBytes = expectedTotal,
            customUrl = savedUrl
        )
    }

    private fun readSavedProgress(): Pair<Long, Long> {
        val meta = loadChunkMeta()
        if (meta != null) {
            val (total, _, chunks) = meta
            val done = chunks.sumOf { it.completedBytes }
            return done to total
        }
        val partial = if (partFile.exists()) partFile.length() else 0L
        return partial to EXPECTED_MODEL_BYTES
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
                val (savedDone, savedTotal) = readSavedProgress()
                val remainingEstimate = (savedTotal - savedDone).coerceAtLeast(0L)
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
                        downloadedBytes = savedDone,
                        totalBytes = savedTotal,
                        customUrl = targetUrl,
                        speedMbps = 0f,
                        error = null
                    )
                }

                val downloadStartMs = System.currentTimeMillis()
                // Probe HTTP Range support + resolve final CDN endpoint (avoids redirect overhead on each stream)
                val probe = probeRemoteFile(targetUrl)
                Log.i(TAG, "Starting download: host=${probe.resolvedUrl.substringAfter("://").substringBefore('/')}, range=${probe.supportsRange}, total=${probe.totalBytes}, workers=$PARALLEL_CONNECTIONS")
                InkMotionTelemetry.trackActivity(
                    "local_model_download_started",
                    "supportsRange=${probe.supportsRange}, total=${probe.totalBytes}, workers=$PARALLEL_CONNECTIONS"
                )

                if (probe.supportsRange && probe.totalBytes > MIN_VALID_BYTES) {
                    downloadParallelChunks(probe.resolvedUrl, targetUrl, probe.totalBytes)
                } else {
                    downloadSingleStream(probe.resolvedUrl)
                }

                if (!isActive) {
                    val (curDone, curTotal) = readSavedProgress()
                    _state.update {
                        it.copy(
                            status = LocalModelStatus.PAUSED,
                            downloadedBytes = curDone,
                            totalBytes = curTotal,
                            speedMbps = 0f
                        )
                    }
                    return@launch
                }

                if (!isValidModelFile(partFile)) {
                    partFile.delete()
                    metaFile.delete()
                    throw IllegalStateException("Downloaded file is not a valid LITERTLM model.")
                }

                if (modelFile.exists()) modelFile.delete()
                if (!partFile.renameTo(modelFile)) {
                    partFile.copyTo(modelFile, overwrite = true)
                    partFile.delete()
                }
                metaFile.delete()

                val finalBytes = modelFile.length()
                val elapsedMs = (System.currentTimeMillis() - downloadStartMs).coerceAtLeast(1L)
                val avgMbps = ((finalBytes - savedDone).coerceAtLeast(0L).toFloat() / (1024f * 1024f)) / (elapsedMs / 1000f)
                Log.i(TAG, String.format("Completed model download: %d bytes in %.1fs (avg %.2f MB/s)", finalBytes, elapsedMs / 1000f, avgMbps))

                _state.update {
                    it.copy(
                        status = LocalModelStatus.READY,
                        downloadedBytes = finalBytes,
                        totalBytes = finalBytes,
                        speedMbps = 0f,
                        error = null
                    )
                }
                InkMotionTelemetry.trackActivity(
                    "local_model_download_completed",
                    String.format("bytes=%d, elapsedMs=%d, avgMBps=%.2f", finalBytes, elapsedMs, avgMbps)
                )
            } catch (ce: CancellationException) {
                val (curDone, curTotal) = readSavedProgress()
                _state.update {
                    it.copy(
                        status = if (curDone > 0L) LocalModelStatus.PAUSED else LocalModelStatus.NOT_DOWNLOADED,
                        downloadedBytes = curDone,
                        totalBytes = curTotal,
                        speedMbps = 0f
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Local model download failed", t)
                val msg = t.message ?: "Download error"
                InkMotionTelemetry.trackError("LocalModelDownload", msg, t)
                val (curDone, curTotal) = readSavedProgress()
                _state.update {
                    it.copy(
                        status = LocalModelStatus.ERROR,
                        downloadedBytes = curDone,
                        totalBytes = curTotal,
                        speedMbps = 0f,
                        error = msg
                    )
                }
            } finally {
                activeCalls.clear()
            }
        }
    }

    private data class RemoteProbe(
        val resolvedUrl: String,
        val totalBytes: Long,
        val supportsRange: Boolean
    )

    private fun probeRemoteFile(targetUrl: String): RemoteProbe {
        val req = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", "InkMotionAndroid/1.0")
            .header("Range", "bytes=0-0")
            .build()
        val call = downloadClient.newCall(req)
        activeCalls.add(call)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    throw IllegalStateException("Server returned HTTP ${resp.code}")
                }
                val finalUrl = resp.request.url.toString()
                val contentRange = resp.header("Content-Range").orEmpty()
                val rangeTotal = Regex("/(\\d+)$").find(contentRange)?.groupValues?.get(1)?.toLongOrNull()
                val contentLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val total = rangeTotal ?: if (resp.code == 200 && contentLen > 0L) contentLen else EXPECTED_MODEL_BYTES
                val supportsRange = resp.code == 206 && rangeTotal != null && rangeTotal > 0L
                RemoteProbe(resolvedUrl = finalUrl, totalBytes = total, supportsRange = supportsRange)
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private suspend fun downloadParallelChunks(resolvedUrl: String, originalUrl: String, totalSize: Long) = coroutineScope {
        val savedMeta = loadChunkMeta()
        val chunks: MutableList<DownloadChunk> = if (
            savedMeta != null &&
            savedMeta.first == totalSize &&
            savedMeta.second == originalUrl &&
            partFile.exists() &&
            partFile.length() == totalSize
        ) {
            savedMeta.third.toMutableList()
        } else {
            // Preserve legacy sequential partial bytes if present
            val legacyDone = if (savedMeta == null && partFile.exists() && partFile.length() in 1L until totalSize) {
                partFile.length()
            } else 0L
            RandomAccessFile(partFile, "rw").use { raf -> raf.setLength(totalSize) }
            buildFreshChunks(totalSize, legacyDone).also {
                saveChunkMeta(totalSize, originalUrl, it)
            }
        }

        val initialDone = chunks.sumOf { it.completedBytes }
        val totalWritten = AtomicLong(initialDone)
        val windowBytes = AtomicLong(0L)
        val currentUrlRef = AtomicReference(resolvedUrl)

        // Background progress & meta persistence reporter
        val monitorJob = launch {
            var lastTick = System.currentTimeMillis()
            var lastSaveTick = lastTick
            while (isActive) {
                delay(260L)
                val now = System.currentTimeMillis()
                val elapsedMs = (now - lastTick).coerceAtLeast(1L)
                val bytesNow = windowBytes.getAndSet(0L)
                val mbps = (bytesNow.toFloat() / (1024f * 1024f)) / (elapsedMs / 1000f)
                val doneTotal = totalWritten.get().coerceAtMost(totalSize)
                _state.update {
                    it.copy(
                        status = LocalModelStatus.DOWNLOADING,
                        downloadedBytes = doneTotal,
                        totalBytes = totalSize,
                        speedMbps = mbps
                    )
                }
                lastTick = now
                if (now - lastSaveTick >= 2500L) {
                    saveChunkMeta(totalSize, originalUrl, chunks)
                    lastSaveTick = now
                }
            }
        }

        try {
            RandomAccessFile(partFile, "rw").use { raf ->
                val channel = raf.channel
                val activeChunks = chunks.filter { !it.isDone }
                val workQueue = Channel<DownloadChunk>(Channel.UNLIMITED)
                activeChunks.forEach { workQueue.trySend(it) }
                workQueue.close()

                val workerCount = minOf(PARALLEL_CONNECTIONS, activeChunks.size.coerceAtLeast(1))
                (0 until workerCount).map {
                    async(Dispatchers.IO) {
                        for (chunk in workQueue) {
                            downloadChunkRange(
                                urlRef = currentUrlRef,
                                originalUrl = originalUrl,
                                chunk = chunk,
                                channel = channel,
                                totalWritten = totalWritten,
                                windowBytes = windowBytes
                            )
                        }
                    }
                }.awaitAll()
            }
            saveChunkMeta(totalSize, originalUrl, chunks)
        } finally {
            monitorJob.cancel()
            saveChunkMeta(totalSize, originalUrl, chunks)
        }
    }

    private fun downloadChunkRange(
        urlRef: AtomicReference<String>,
        originalUrl: String,
        chunk: DownloadChunk,
        channel: FileChannel,
        totalWritten: AtomicLong,
        windowBytes: AtomicLong
    ) {
        var attempt = 0
        while (!chunk.isDone) {
            try {
                val startByte = chunk.current
                val endByte = chunk.endInclusive
                val req = Request.Builder()
                    .url(urlRef.get())
                    .header("User-Agent", "InkMotionAndroid/1.0")
                    .header("Range", "bytes=$startByte-$endByte")
                    .build()
                val call = downloadClient.newCall(req)
                activeCalls.add(call)
                try {
                    call.execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403 || resp.code == 410) {
                            // Refresh expiring signed CDN URL transparently
                            val refreshed = probeRemoteFile(originalUrl).resolvedUrl
                            urlRef.set(refreshed)
                            throw IllegalStateException("CDN URL refreshed after HTTP ${resp.code}")
                        }
                        if (resp.code != 206 && resp.code != 200) {
                            throw IllegalStateException("Chunk ${chunk.index} HTTP ${resp.code}")
                        }
                        resp.body.byteStream().use { input ->
                            val buf = ByteArray(CHUNK_BUFFER_BYTES)
                            var pos = startByte
                            while (pos <= endByte) {
                                val toRead = minOf(buf.size.toLong(), endByte - pos + 1L).toInt()
                                val read = input.read(buf, 0, toRead)
                                if (read == -1) break
                                val bb = ByteBuffer.wrap(buf, 0, read)
                                var writePos = pos
                                while (bb.hasRemaining()) {
                                    val w = channel.write(bb, writePos)
                                    writePos += w
                                }
                                pos += read
                                chunk.current = pos
                                totalWritten.addAndGet(read.toLong())
                                windowBytes.addAndGet(read.toLong())
                            }
                        }
                    }
                } finally {
                    activeCalls.remove(call)
                }
                if (!chunk.isDone) {
                    throw IllegalStateException("Chunk ${chunk.index} ended early at ${chunk.current}")
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                attempt++
                if (attempt >= 4) throw t
                Thread.sleep(450L * attempt)
            }
        }
    }

    private suspend fun downloadSingleStream(targetUrl: String) = withContext(Dispatchers.IO) {
        metaFile.delete()
        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", "InkMotionAndroid/1.0")
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }
        val call = downloadClient.newCall(reqBuilder.build())
        activeCalls.add(call)
        try {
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
                        val buf = ByteArray(CHUNK_BUFFER_BYTES)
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
                            if (elapsedMs >= 300L) {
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
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun buildFreshChunks(totalSize: Long, alreadyDoneBytes: Long): MutableList<DownloadChunk> {
        val list = mutableListOf<DownloadChunk>()
        val clampedDone = alreadyDoneBytes.coerceIn(0L, totalSize)
        if (clampedDone > 0L) {
            list.add(DownloadChunk(0, 0L, clampedDone, clampedDone - 1L))
        }
        var cursor = clampedDone
        while (cursor < totalSize) {
            val end = minOf(totalSize - 1L, cursor + SEGMENT_SIZE_BYTES - 1L)
            list.add(DownloadChunk(list.size, cursor, cursor, end))
            cursor = end + 1L
        }
        return list
    }

    private fun saveChunkMeta(totalSize: Long, url: String, chunks: List<DownloadChunk>) {
        synchronized(metaWriteLock) {
            val lines = buildString {
                append(totalSize).append('\n')
                append(url).append('\n')
                chunks.forEach { c ->
                    append(c.index).append('|').append(c.start).append('|').append(c.current).append('|').append(c.endInclusive).append('\n')
                }
            }
            runCatching { metaFile.writeText(lines) }
        }
    }

    private fun loadChunkMeta(): Triple<Long, String, List<DownloadChunk>>? {
        if (!metaFile.exists()) return null
        return synchronized(metaWriteLock) {
            runCatching {
                val lines = metaFile.readLines()
                if (lines.size < 3) return@runCatching null
                val total = lines[0].trim().toLong()
                val url = lines[1].trim()
                val chunks = lines.drop(2).mapNotNull { line ->
                    val p = line.split('|')
                    if (p.size == 4) {
                        DownloadChunk(p[0].toInt(), p[1].toLong(), p[2].toLong(), p[3].toLong())
                    } else null
                }
                if (chunks.isEmpty()) null else Triple(total, url, chunks)
            }.getOrNull()
        }
    }

    fun pauseOrCancelDownload() {
        val snapshot = synchronized(activeCalls) { activeCalls.toList() }
        snapshot.forEach { runCatching { it.cancel() } }
        activeCalls.clear()
        transferJob?.cancel()
        transferJob = null
        val (curDone, curTotal) = readSavedProgress()
        _state.update {
            it.copy(
                status = if (curDone > 0L) LocalModelStatus.PAUSED else LocalModelStatus.NOT_DOWNLOADED,
                downloadedBytes = curDone,
                totalBytes = curTotal,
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
                if (metaFile.exists()) metaFile.delete()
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
                metaFile.delete()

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
            runCatching { metaFile.delete() }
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

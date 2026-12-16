package com.primadex.drawingandstory.export

import android.content.Context
import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.util.LruCache
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class TtsLanguage(val code: String, val label: String) {
    ENGLISH("en", "English"),
    HINDI("hi", "Hindi")
}

enum class VoiceGender(val label: String) {
    FEMALE("Female"),
    MALE("Male")
}

enum class PiperVoice(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val language: TtsLanguage,
    val gender: VoiceGender,
    val assetDir: String
) {
    EN_FEMALE(
        id = "en_female",
        displayName = "Amy (English Female)",
        shortLabel = "EN Female",
        language = TtsLanguage.ENGLISH,
        gender = VoiceGender.FEMALE,
        assetDir = "piper/en_female"
    ),
    EN_MALE(
        id = "en_male",
        displayName = "Ryan (English Male)",
        shortLabel = "EN Male",
        language = TtsLanguage.ENGLISH,
        gender = VoiceGender.MALE,
        assetDir = "piper/en_male"
    ),
    HI_FEMALE(
        id = "hi_female",
        displayName = "Priyamvada (Hindi Female)",
        shortLabel = "HI Female",
        language = TtsLanguage.HINDI,
        gender = VoiceGender.FEMALE,
        assetDir = "piper/hi_female"
    ),
    HI_MALE(
        id = "hi_male",
        displayName = "Pratham (Hindi Male)",
        shortLabel = "HI Male",
        language = TtsLanguage.HINDI,
        gender = VoiceGender.MALE,
        assetDir = "piper/hi_male"
    )
}

/** Shared in-memory PCM cache across preview & MP4 export so synthesized scenes aren't recomputed. */
object PiperAudioCache {
    // Up to ~28 MB of synthesized 16-bit mono PCM
    private val cache = object : LruCache<String, PcmData>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: PcmData): Int = value.data.size.coerceAtLeast(1)
    }

    fun key(voice: PiperVoice, text: String, speed: Float): String =
        "${voice.id}|${String.format(Locale.US, "%.2f", speed)}|${text.trim()}"

    fun get(voice: PiperVoice, text: String, speed: Float): PcmData? =
        cache.get(key(voice, text, speed))

    fun put(voice: PiperVoice, text: String, speed: Float, pcm: PcmData) {
        cache.put(key(voice, text, speed), pcm)
    }
}

/**
 * Process-wide serialized owner of the native sherpa-onnx OfflineTts instance.
 * Keeping native model lifetime here prevents UI `DisposableEffect.onDispose` from
 * calling `OfflineTts.free()` while another coroutine is mid-`generate()` (which
 * otherwise triggers `FORTIFY: pthread_mutex_lock called on a destroyed mutex`).
 */
private object SharedPiperEngine {
    val mutex = Mutex()
    private var loadedVoice: PiperVoice? = null
    private var offlineTts: OfflineTts? = null

    suspend fun ensureEngine(appContext: Context, voice: PiperVoice): OfflineTts? = mutex.withLock {
        ensureEngineLocked(appContext, voice)
    }

    suspend fun synthesizeChunk(
        appContext: Context,
        voice: PiperVoice,
        chunk: String,
        speed: Float
    ): Pair<Int, FloatArray>? = mutex.withLock {
        val engine = ensureEngineLocked(appContext, voice) ?: return@withLock null
        val sampleRate = engine.sampleRate().coerceAtLeast(16000)
        val generated = engine.generate(text = chunk, sid = 0, speed = speed.coerceIn(0.6f, 1.8f))
        sampleRate to generated.samples
    }

    private fun ensureEngineLocked(appContext: Context, voice: PiperVoice): OfflineTts? {
        if (loadedVoice == voice && offlineTts != null) return offlineTts

        return try {
            val piperRoot = File(appContext.filesDir, "piper")
            val espeakDir = File(piperRoot, "espeak-ng-data")
            val espeakReady = File(espeakDir, ".ready")
            if (!espeakReady.exists()) {
                copyAssetDir(appContext.assets, "piper/espeak-ng-data", espeakDir)
                espeakReady.writeText("ok")
            }

            val voiceDir = File(piperRoot, voice.id)
            val modelFile = File(voiceDir, "model.onnx")
            val tokensFile = File(voiceDir, "tokens.txt")
            val voiceReady = File(voiceDir, ".ready")
            if (!voiceReady.exists() || !modelFile.exists() || !tokensFile.exists()) {
                voiceDir.mkdirs()
                copyAssetFile(appContext.assets, "${voice.assetDir}/model.onnx", modelFile)
                copyAssetFile(appContext.assets, "${voice.assetDir}/tokens.txt", tokensFile)
                voiceReady.writeText("ok")
            }

            if (!modelFile.exists() || !tokensFile.exists()) {
                Log.w("PiperTTS", "Bundled Piper files missing for ${voice.id}")
                return null
            }

            offlineTts?.free()
            offlineTts = null
            loadedVoice = null

            val vitsConfig = OfflineTtsVitsModelConfig(
                model = modelFile.absolutePath,
                tokens = tokensFile.absolutePath,
                lexicon = "",
                dataDir = espeakDir.absolutePath,
                noiseScale = 0.667f,
                noiseScaleW = 0.8f,
                lengthScale = 1.0f
            )
            val modelConfig = OfflineTtsModelConfig(
                vits = vitsConfig,
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                debug = false,
                provider = "cpu"
            )
            val ttsConfig = OfflineTtsConfig(
                model = modelConfig,
                maxNumSentences = 2,
                silenceScale = 0.2f
            )
            val instance = OfflineTts(assetManager = null, config = ttsConfig)
            offlineTts = instance
            loadedVoice = voice
            instance
        } catch (t: Throwable) {
            Log.e("PiperTTS", "Failed to initialize Piper voice ${voice.id}", t)
            null
        }
    }

    private fun copyAssetDir(assets: AssetManager, assetPath: String, destDir: File) {
        val list = assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            copyAssetFile(assets, assetPath, destDir)
            return
        }
        destDir.mkdirs()
        for (child in list) {
            copyAssetDir(assets, "$assetPath/$child", File(destDir, child))
        }
    }

    private fun copyAssetFile(assets: AssetManager, assetPath: String, destFile: File) {
        destFile.parentFile?.mkdirs()
        assets.open(assetPath).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
    }
}

/**
 * Chunked Offline Piper TTS Engine (via sherpa-onnx) supporting 4 bundled voices:
 * English Male/Female & Hindi Male/Female, with exact-duration PCM playback,
 * Audio-Completion Gate tracking (`isSpeaking`), and Android system TTS fallback.
 */
class TtsManager(context: Context) {

    private val appContext = context.applicationContext
    private val isShutdown = AtomicBoolean(false)

    private val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private val stopRequested = AtomicBoolean(false)
    private val playGeneration = AtomicLong(0L)

    @Volatile
    var isSpeaking: Boolean = false
        private set

    // System TTS fallback if native Piper fails to load on an unsupported ABI
    private var fallbackTts: TextToSpeech? = null
    @Volatile
    private var fallbackReady = false
    private val fallbackLock = Object()

    private fun ensureFallbackInit(language: TtsLanguage): Boolean {
        if (isShutdown.get()) return false
        if (fallbackTts == null) {
            fallbackTts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    fallbackReady = true
                }
                synchronized(fallbackLock) { fallbackLock.notifyAll() }
            }
        }
        if (!fallbackReady) {
            val deadline = System.currentTimeMillis() + 5000L
            synchronized(fallbackLock) {
                while (!fallbackReady) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    try { fallbackLock.wait(left) } catch (_: InterruptedException) { break }
                }
            }
        }
        if (fallbackReady) {
            val locale = if (language == TtsLanguage.HINDI) Locale.forLanguageTag("hi-IN") else Locale.US
            fallbackTts?.setLanguage(locale)
        }
        return fallbackReady
    }

    suspend fun preloadVoice(voice: PiperVoice): Boolean = withContext(Dispatchers.IO) {
        if (isShutdown.get()) return@withContext false
        SharedPiperEngine.ensureEngine(appContext, voice) != null
    }

    /**
     * Splits text into natural sentence & clause segments so Piper measures exact per-beat timings.
     */
    fun chunkText(rawText: String, maxChunkChars: Int = 68): List<String> {
        val cleaned = rawText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()

        val sentences = cleaned.split(Regex("(?<=[.!?।\\n])\\s+"))
        val chunks = mutableListOf<String>()
        for (sentence in sentences) {
            val s = sentence.trim()
            if (s.isEmpty()) continue
            if (s.length <= maxChunkChars) {
                chunks.add(s)
                continue
            }
            val clauses = s.split(Regex("(?<=[,;:\u2014-])\\s+"))
            var buf = StringBuilder()
            for (clause in clauses) {
                val c = clause.trim()
                if (c.isEmpty()) continue
                if (buf.isNotEmpty() && buf.length + 1 + c.length > maxChunkChars) {
                    chunks.add(buf.toString().trim())
                    buf = StringBuilder(c)
                } else {
                    if (buf.isNotEmpty()) buf.append(' ')
                    buf.append(c)
                }
            }
            if (buf.isNotEmpty()) chunks.add(buf.toString().trim())
        }
        return chunks
    }

    /**
     * Plays pre-synthesized PCM to completion via AudioTrack and keeps `isSpeaking == true`
     * until the hardware finishes playing all audio frames (preventing early scene cuts).
     * Returns the actual audio playback speed applied by AudioTrack.
     */
    fun playPcm(pcm: PcmData, requestedSpeed: Float = 1.0f, startOffsetUs: Long = 0L): Float {
        stop()
        val gen = playGeneration.incrementAndGet()
        stopRequested.set(false)
        isSpeaking = true

        val clampedSpeed = requestedSpeed.coerceIn(0.75f, 2.0f)
        val totalFrames = pcm.frameCount
        if (totalFrames <= 0 || pcm.data.isEmpty()) {
            isSpeaking = false
            return clampedSpeed
        }

        val startFrame = ((startOffsetUs.coerceAtLeast(0L) * pcm.sampleRate) / 1_000_000L)
            .toInt()
            .coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
        val remainingFrames = (totalFrames - startFrame).coerceAtLeast(0)
        val startByteOffset = (startFrame * pcm.channels * pcm.bytesPerSample).coerceIn(0, pcm.data.size)
        if (remainingFrames <= 0 || startByteOffset >= pcm.data.size) {
            isSpeaking = false
            return clampedSpeed
        }

        playJob = playbackScope.launch {
            val minBuf = AudioTrack.getMinBufferSize(
                pcm.sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(pcm.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            activeTrack = track
            try {
                if (clampedSpeed != 1.0f) {
                    try {
                        track.playbackParams = PlaybackParams().setSpeed(clampedSpeed).setPitch(1.0f)
                    } catch (_: Exception) {}
                }
                track.play()

                var offset = startByteOffset
                val data = pcm.data
                while (offset < data.size && isActive && !stopRequested.get()) {
                    val toWrite = minOf(4096, data.size - offset)
                    val written = track.write(data, offset, toWrite)
                    if (written <= 0) break
                    offset += written
                }

                // Wait until the hardware finishes draining all remaining audio frames
                val remainingUs = remainingFrames * 1_000_000L / pcm.sampleRate
                val expectedMs = ((remainingUs / 1000L) / clampedSpeed).toLong() + 1200L
                val deadline = System.currentTimeMillis() + expectedMs
                while (isActive && !stopRequested.get() && System.currentTimeMillis() < deadline) {
                    val head = try { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL } catch (_: Exception) { remainingFrames.toLong() }
                    if (head >= remainingFrames - 64) break
                    delay(25L)
                }
            } catch (t: Throwable) {
                Log.e("PiperTTS", "PCM playback error", t)
            } finally {
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                        track.flush()
                    }
                    track.stop()
                } catch (_: Exception) {}
                try { track.release() } catch (_: Exception) {}
                if (activeTrack === track) activeTrack = null
                if (playGeneration.get() == gen) {
                    isSpeaking = false
                }
            }
        }
        return clampedSpeed
    }

    /**
     * Synthesizes full text into 16-bit mono PCM using chunking + PiperAudioCache.
     * Falls back to Android system TextToSpeech -> WAV if Piper is unavailable.
     */
    suspend fun synthesizeToPcm(
        text: String,
        voice: PiperVoice,
        speed: Float = 1.0f,
        cacheDir: File
    ): PcmData? = withContext(Dispatchers.Default) {
        if (isShutdown.get()) return@withContext null
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext null

        PiperAudioCache.get(voice, clean, speed)?.let { return@withContext it }

        val chunks = chunkText(clean)
        if (chunks.isEmpty()) return@withContext null

        var detectedSampleRate = 22050
        val out = ByteArrayOutputStream()
        val timings = mutableListOf<TtsSegmentTiming>()
        var piperFailed = false

        for ((idx, chunk) in chunks.withIndex()) {
            if (!isActive || isShutdown.get()) return@withContext null
            val res = try {
                SharedPiperEngine.synthesizeChunk(appContext, voice, chunk, speed)
            } catch (t: Throwable) {
                Log.e("PiperTTS", "Native synthesizeChunk failed", t)
                null
            }
            if (res == null) {
                piperFailed = true
                break
            }
            val (sr, samples) = res
            detectedSampleRate = sr
            val pcm = floatsToPcm16(samples)
            if (pcm.isNotEmpty()) {
                val startUs = (out.size().toLong() * 1_000_000L) / (sr * 2L)
                out.write(pcm)
                val endUs = (out.size().toLong() * 1_000_000L) / (sr * 2L)
                timings.add(TtsSegmentTiming(text = chunk, startUs = startUs, endUs = endUs))
                if (idx < chunks.lastIndex) {
                    val gapBytes = ByteArray(((sr * 0.09f).toInt()) * 2)
                    out.write(gapBytes)
                }
            }
        }

        if (!piperFailed) {
            val all = out.toByteArray()
            if (all.isNotEmpty()) {
                val result = PcmData(
                    sampleRate = detectedSampleRate,
                    channels = 1,
                    bytesPerSample = 2,
                    data = all,
                    segmentTimings = timings
                )
                PiperAudioCache.put(voice, clean, speed, result)
                return@withContext result
            }
        }

        // System TTS fallback
        if (isShutdown.get() || !ensureFallbackInit(voice.language)) return@withContext null
        val outFile = File(cacheDir, "fallback_tts_${System.currentTimeMillis()}.wav")
        val ok = synthesizeFallbackToFile(clean, outFile, speed)
        val parsed = if (ok) WavUtils.parseWav(outFile) else null
        outFile.delete()
        if (parsed != null) PiperAudioCache.put(voice, clean, speed, parsed)
        parsed
    }

    private fun synthesizeFallbackToFile(text: String, outputFile: File, speed: Float): Boolean {
        val tts = fallbackTts ?: return false
        if (outputFile.exists()) outputFile.delete()
        tts.setSpeechRate(speed.coerceIn(0.6f, 2.0f))
        val utteranceId = "fb_exp_${System.currentTimeMillis()}"
        var success = false
        val lock = Object()
        var done = false
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                success = true
                synchronized(lock) { done = true; lock.notifyAll() }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                synchronized(lock) { done = true; lock.notifyAll() }
            }
            override fun onError(id: String?, errorCode: Int) {
                synchronized(lock) { done = true; lock.notifyAll() }
            }
        })
        if (tts.synthesizeToFile(text, null, outputFile, utteranceId) != TextToSpeech.SUCCESS) {
            return false
        }
        synchronized(lock) {
            val deadline = System.currentTimeMillis() + 25_000L
            while (!done) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                try { lock.wait(left) } catch (_: InterruptedException) { break }
            }
        }
        return success && outputFile.exists() && outputFile.length() > 44
    }

    fun stop() {
        playGeneration.incrementAndGet()
        stopRequested.set(true)
        isSpeaking = false
        playJob?.cancel()
        playJob = null
        try {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        } catch (_: Exception) {}
        try { fallbackTts?.stop() } catch (_: Exception) {}
    }

    fun shutdown() {
        isShutdown.set(true)
        stop()
        playbackScope.cancel()
        try { fallbackTts?.stop(); fallbackTts?.shutdown() } catch (_: Exception) {}
        fallbackTts = null
    }

    private fun floatsToPcm16(samples: FloatArray): ByteArray {
        if (samples.isEmpty()) return ByteArray(0)
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val clamped = (s * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buf.putShort(clamped.toShort())
        }
        return buf.array()
    }
}

package com.primadex.drawingandstory.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.primadex.drawingandstory.story.Story
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class ExportState(
    val isExporting: Boolean = false,
    val progressMessage: String = "",
    val progressFraction: Float = 0f,
    val videoPath: String? = null,
    val videoUri: Uri? = null,
    val savedGalleryLabel: String? = null,
    val error: String? = null
)

class ExportViewModel : ViewModel() {
    private val _state = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private var ttsManager: TtsManager? = null

    fun initTts(context: Context) {
        if (ttsManager == null) {
            ttsManager = TtsManager(context.applicationContext)
        }
    }

    fun exportStory(
        context: Context,
        story: Story,
        voice: PiperVoice,
        speechSpeed: Float = 1.0f,
        onDone: (Boolean) -> Unit = {}
    ) {
        initTts(context)
        val manager = ttsManager ?: return

        viewModelScope.launch {
            val exportStartMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    isExporting = true,
                    progressMessage = "Initializing ${voice.shortLabel} Piper TTS...",
                    progressFraction = 0.04f,
                    error = null,
                    videoPath = null,
                    videoUri = null,
                    savedGalleryLabel = null
                )
            }
            try {
                val cacheDir = context.cacheDir
                val outFile = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir,
                    "inkmotion_${System.currentTimeMillis()}.mp4"
                )
                outFile.parentFile?.mkdirs()

                val scenePcms = mutableListOf<PcmData?>()
                val sceneCount = story.scenes.size.coerceAtLeast(1)

                for ((i, scene) in story.scenes.withIndex()) {
                    _state.update {
                        it.copy(
                            progressMessage = "Synthesizing ${voice.shortLabel} voice ${i + 1}/$sceneCount...",
                            progressFraction = 0.06f + 0.34f * ((i + 1).toFloat() / sceneCount)
                        )
                    }
                    val narration = scene.narration.trim()
                    val pcm = if (narration.isEmpty()) null
                    else manager.synthesizeToPcm(narration, voice, speechSpeed, cacheDir)
                    scenePcms.add(pcm)
                }

                val baseRate = scenePcms.firstOrNull { it != null }?.sampleRate ?: 22050
                val baseChannels = scenePcms.firstOrNull { it != null }?.channels ?: 1
                val holdTailUs = 650_000L
                val drawDurationsUs = mutableListOf<Long>()
                val totalDurationsUs = mutableListOf<Long>()
                val audioOut = ByteArrayOutputStream()
                var hasAudio = false

                for ((i, scene) in story.scenes.withIndex()) {
                    val pcm = scenePcms[i]
                    val drawUs: Long
                    if (pcm != null) {
                        drawUs = pcm.durationUs.coerceAtLeast(900_000L)
                        val converted = WavUtils.resampleTo(pcm, baseRate, baseChannels)
                        audioOut.write(converted)
                        hasAudio = true
                    } else {
                        val holdUs = (scene.holdSec * 1_000_000f).toLong().coerceIn(2_000_000L, 6_000_000L)
                        drawUs = holdUs
                        audioOut.write(WavUtils.silence(baseRate, baseChannels, drawUs))
                    }
                    audioOut.write(WavUtils.silence(baseRate, baseChannels, holdTailUs))
                    drawDurationsUs.add(drawUs)
                    totalDurationsUs.add(drawUs + holdTailUs)
                }

                val ttsMs = System.currentTimeMillis() - exportStartMs
                val videoDurSec = totalDurationsUs.sum() / 1_000_000.0
                android.util.Log.i(
                    "ExportViewModel",
                    "TTS complete for $sceneCount scenes (${String.format(java.util.Locale.US, "%.1f", videoDurSec)}s) in ${ttsMs}ms"
                )
                val combinedAudio = if (hasAudio) {
                    PcmData(baseRate, baseChannels, 2, audioOut.toByteArray())
                } else null

                _state.update {
                    it.copy(
                        progressMessage = "Building Iconify outline-fill strokes...",
                        progressFraction = 0.42f
                    )
                }

                val sceneTimings = scenePcms.map { it?.segmentTimings ?: emptyList() }
                val animation = withContext(Dispatchers.Default) {
                    StoryAnimation(
                        context = context.applicationContext,
                        story = story,
                        width = VideoExporter.WIDTH,
                        height = VideoExporter.HEIGHT,
                        sceneTotalDurationsUs = totalDurationsUs,
                        sceneDrawDurationsUs = drawDurationsUs,
                        sceneSegmentTimings = sceneTimings
                    )
                }

                val result = withContext(Dispatchers.IO) {
                    VideoExporter.exportAnimation(animation, combinedAudio, outFile) { msg ->
                        val pctMatch = Regex("(\\d+)%").find(msg)?.groupValues?.get(1)?.toIntOrNull()
                        val frac = if (pctMatch != null) 0.44f + 0.54f * (pctMatch / 100f) else _state.value.progressFraction
                        _state.update { it.copy(progressMessage = msg, progressFraction = frac) }
                    }
                }

                result.fold(
                    onSuccess = {
                        val (galleryLabel, mediaUri) = withContext(Dispatchers.IO) {
                            saveVideoToMovies(context, outFile)
                        }
                        _state.update {
                            it.copy(
                                isExporting = false,
                                progressFraction = 1f,
                                videoPath = outFile.absolutePath,
                                videoUri = mediaUri,
                                savedGalleryLabel = galleryLabel,
                                progressMessage = "Export complete"
                            )
                        }
                        InkMotionTelemetry.trackFileSaveAttempt(
                            success = mediaUri != null,
                            bytesSaved = outFile.length(),
                            exportDurationMs = System.currentTimeMillis() - exportStartMs,
                            details = "voice=${voice.id}, gallery=${galleryLabel ?: "app_files"}"
                        )
                        onDone(true)
                    },
                    onFailure = { e ->
                        val errMsg = e.message ?: "unknown error"
                        InkMotionTelemetry.trackFileSaveAttempt(
                            success = false,
                            bytesSaved = 0L,
                            exportDurationMs = System.currentTimeMillis() - exportStartMs,
                            details = "error=$errMsg"
                        )
                        InkMotionTelemetry.trackError("VideoExport", errMsg, e)
                        _state.update {
                            it.copy(
                                isExporting = false,
                                error = "Export failed: $errMsg"
                            )
                        }
                        onDone(false)
                    }
                )
            } catch (e: Exception) {
                val errMsg = e.message ?: "Export failed"
                InkMotionTelemetry.trackFileSaveAttempt(
                    success = false,
                    bytesSaved = 0L,
                    exportDurationMs = System.currentTimeMillis() - exportStartMs,
                    details = "exception=$errMsg"
                )
                InkMotionTelemetry.trackError("VideoExport", errMsg, e)
                _state.update { it.copy(isExporting = false, error = errMsg) }
                onDone(false)
            }
        }
    }

    private fun saveVideoToMovies(context: Context, videoFile: File): Pair<String?, Uri?> {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, videoFile.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/InkMotion")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null to null
            resolver.openOutputStream(uri)?.use { out ->
                videoFile.inputStream().use { inp -> inp.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Movies/InkMotion/${videoFile.name}" to uri
        } catch (_: Exception) {
            null to null
        }
    }

    fun clearExportNotice() {
        _state.update { it.copy(videoPath = null, videoUri = null, savedGalleryLabel = null, error = null) }
    }

    override fun onCleared() {
        super.onCleared()
        ttsManager?.shutdown()
    }
}

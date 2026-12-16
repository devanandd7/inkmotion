package com.primadex.drawingandstory.export

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import kotlin.math.ceil

/**
 * High-speed hardware-accelerated whiteboard MP4 exporter.
 *
 * Uses MediaCodec `COLOR_FormatSurface` + EGL14 GPU texture blitting with static-frame reuse
 * so 5-30 min videos encode at ~100-250+ FPS instead of slow per-pixel CPU YUV loops (~7 FPS),
 * with automatic CPU fallback if EGL surface encoding is unavailable on a device.
 */
object VideoExporter {

    private const val TAG = "VideoExporter"
    const val WIDTH = 1280
    const val HEIGHT = 720
    const val FPS = 24
    private const val VIDEO_BITRATE = 2_200_000
    private const val AUDIO_BITRATE = 128_000

    private class Sample(val data: ByteArray, val info: MediaCodec.BufferInfo)

    fun exportAnimation(
        animation: StoryAnimation,
        audio: PcmData?,
        outputFile: File,
        onProgress: (String) -> Unit = {}
    ): Result<Unit> {
        return try {
            if (outputFile.exists()) outputFile.delete()
            val surfaceOk = runCatching {
                encodeWithSurface(outputFile, animation, audio, onProgress)
            }.onFailure { err ->
                Log.w(TAG, "Hardware Surface encoder failed, falling back to optimized ByteBuffer YUV: ${err.message}", err)
                if (outputFile.exists()) outputFile.delete()
            }.isSuccess
            if (!surfaceOk) {
                encodeWithByteBufferFallback(outputFile, animation, audio, onProgress)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Video export failed", e)
            Result.failure(e)
        }
    }

    /**
     * Hardware GPU Surface + EGL14 path: ZERO CPU getPixels / RGB->YUV loops and static settled frames
     * skip both Canvas redraws AND GPU texture re-uploads.
     */
    private fun encodeWithSurface(
        outputFile: File,
        animation: StoryAnimation,
        audio: PcmData?,
        onProgress: (String) -> Unit
    ) {
        val encodeStartMs = System.currentTimeMillis()
        val totalDurationUs = animation.totalDurationUs.coerceAtLeast(1_000_000L)
        val totalVideoFrames = ceil(totalDurationUs * FPS / 1_000_000.0).toLong().coerceAtLeast(1L)

        val usableAudio = audio?.takeIf { it.channels in 1..2 && it.frameCount > 0 }
        val audioChannels = usableAudio?.channels ?: 0
        val audioBytesPerFrame = audioChannels * 2
        val maxAudioFrames = usableAudio?.frameCount ?: 0

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val audioCodec = if (usableAudio != null) {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, usableAudio.sampleRate, usableAudio.channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
                it.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
        } else null

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        var inputSurface: Surface? = null
        var eglHelper: EglTextureBlitter? = null

        try {
            videoCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = videoCodec.createInputSurface()
            eglHelper = EglTextureBlitter(inputSurface, WIDTH, HEIGHT)
            eglHelper.makeCurrent()
            videoCodec.start()
            audioCodec?.start()

            var videoTrack = -1
            var audioTrack = -1
            var muxerStarted = false
            val pending = mutableListOf<Pair<Int, Sample>>()

            var framesQueued = 0L
            var skippedRedraws = 0L
            var lastSceneIdx = -1
            var lastProgress = -1f
            var textureInitialized = false
            var videoEosSignaled = false
            var videoDone = false
            var audioEosQueued = false
            var audioDone = audioCodec == null
            var audioBytesFed = 0
            val chunkBytes = 8192
            var lastProgressUiMs = encodeStartMs

            fun maybeStartMuxer() {
                val ready = videoTrack >= 0 && (audioCodec == null || audioTrack >= 0)
                if (ready && !muxerStarted) {
                    muxer.start()
                    muxerStarted = true
                    pending.sortedBy { it.second.info.presentationTimeUs }.forEach { (track, sample) ->
                        muxer.writeSampleData(track, ByteBuffer.wrap(sample.data), sample.info)
                    }
                    pending.clear()
                }
            }

            fun handleOutput(which: Int, bufferId: Int, info: MediaCodec.BufferInfo, codec: MediaCodec): Boolean {
                val buffer = codec.getOutputBuffer(bufferId) ?: run {
                    codec.releaseOutputBuffer(bufferId, false)
                    return false
                }
                val data = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                buffer.get(data)
                val track = if (which == 0) videoTrack else audioTrack
                if (muxerStarted && track >= 0) {
                    muxer.writeSampleData(track, ByteBuffer.wrap(data), info)
                } else {
                    val copied = MediaCodec.BufferInfo().apply {
                        set(0, info.size, info.presentationTimeUs, info.flags)
                    }
                    pending.add(track to Sample(data, copied))
                }
                val isEos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(bufferId, false)
                return isEos
            }

            fun drainVideoOutputs() {
                val vInfo = MediaCodec.BufferInfo()
                var vOut = videoCodec.dequeueOutputBuffer(vInfo, 0)
                while (vOut != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (vOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (videoTrack < 0) {
                            videoTrack = muxer.addTrack(videoCodec.outputFormat)
                            maybeStartMuxer()
                        }
                    } else if (vOut >= 0) {
                        if (vInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            videoCodec.releaseOutputBuffer(vOut, false)
                        } else if (handleOutput(0, vOut, vInfo, videoCodec)) {
                            videoDone = true
                        }
                    }
                    if (videoDone) break
                    vOut = videoCodec.dequeueOutputBuffer(vInfo, 0)
                }
            }

            fun drainAudioOutputs() {
                if (audioCodec == null || audioDone) return
                val aInfo = MediaCodec.BufferInfo()
                var aOut = audioCodec.dequeueOutputBuffer(aInfo, 0)
                while (aOut != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (aOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (audioTrack < 0) {
                            audioTrack = muxer.addTrack(audioCodec.outputFormat)
                            maybeStartMuxer()
                        }
                    } else if (aOut >= 0) {
                        if (aInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            audioCodec.releaseOutputBuffer(aOut, false)
                        } else if (handleOutput(1, aOut, aInfo, audioCodec)) {
                            audioDone = true
                        }
                    }
                    if (audioDone) break
                    aOut = audioCodec.dequeueOutputBuffer(aInfo, 0)
                }
            }

            // Encode all AAC audio chunks quickly up front/interleaved so muxer starts immediately
            while (!(videoDone && audioDone)) {
                if (audioCodec != null && usableAudio != null && !audioEosQueued) {
                    var fedCount = 0
                    while (!audioEosQueued && fedCount < 8) {
                        val inIndex = audioCodec.dequeueInputBuffer(0)
                        if (inIndex < 0) break
                        val remainingFrames = maxAudioFrames - audioBytesFed / audioBytesPerFrame
                        val framesToSend = minOf(chunkBytes / audioBytesPerFrame, remainingFrames)
                        val inBuf = audioCodec.getInputBuffer(inIndex)!!
                        inBuf.clear()
                        var flags = 0
                        val byteCount = framesToSend * audioBytesPerFrame
                        if (framesToSend > 0) {
                            inBuf.put(usableAudio.data, audioBytesFed, byteCount)
                            audioBytesFed += byteCount
                        }
                        val pts = (audioBytesFed / audioBytesPerFrame) * 1_000_000L / usableAudio.sampleRate
                        if (audioBytesFed / audioBytesPerFrame >= maxAudioFrames) {
                            flags = MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            audioEosQueued = true
                        }
                        audioCodec.queueInputBuffer(inIndex, 0, byteCount, pts, flags)
                        fedCount++
                    }
                }
                drainAudioOutputs()

                if (!videoEosSignaled) {
                    val ptsUs = framesQueued * 1_000_000L / FPS
                    val frameTimeUs = ptsUs.coerceAtMost(totalDurationUs - 1)
                    val (scIdx, progress) = animation.sceneAndProgressAt(frameTimeUs)

                    val isStaticRepeat = textureInitialized &&
                        scIdx == lastSceneIdx &&
                        progress >= 1f &&
                        lastProgress >= 1f

                    if (!isStaticRepeat) {
                        animation.renderFrame(frameTimeUs, bitmap)
                        eglHelper.uploadBitmap(bitmap, firstUpload = !textureInitialized)
                        textureInitialized = true
                        lastSceneIdx = scIdx
                        lastProgress = progress
                    } else {
                        skippedRedraws++
                    }

                    eglHelper.drawAndSwap(ptsUs * 1000L)
                    framesQueued++

                    val now = System.currentTimeMillis()
                    if (framesQueued % 12L == 0L || now - lastProgressUiMs >= 450L) {
                        val elapsedSec = ((now - encodeStartMs).coerceAtLeast(1L)) / 1000.0
                        val fpsNow = framesQueued / elapsedSec
                        val pct = (framesQueued * 100 / totalVideoFrames).toInt().coerceIn(0, 100)
                        onProgress(String.format(Locale.US, "Saving MP4... %d%% (%.0f fps)", pct, fpsNow))
                        lastProgressUiMs = now
                    }

                    if (framesQueued >= totalVideoFrames) {
                        videoCodec.signalEndOfInputStream()
                        videoEosSignaled = true
                    }
                }
                drainVideoOutputs()
            }

            val totalEncodeMs = (System.currentTimeMillis() - encodeStartMs).coerceAtLeast(1L)
            val achievedFps = framesQueued * 1000.0 / totalEncodeMs
            val videoLenSec = totalDurationUs / 1_000_000.0
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "GPU Surface export done: videoSec=%.1fs frames=%d skippedStatic=%d encodeMs=%d avgFps=%.1f realtime=%.2fx bytes=%d",
                    videoLenSec, framesQueued, skippedRedraws, totalEncodeMs, achievedFps,
                    videoLenSec / (totalEncodeMs / 1000.0), outputFile.length()
                )
            )
            onProgress("Finalizing video...")
        } finally {
            bitmap.recycle()
            runCatching { eglHelper?.release() }
            runCatching { inputSurface?.release() }
            try { videoCodec.stop() } catch (_: Exception) {}
            try { videoCodec.release() } catch (_: Exception) {}
            try { audioCodec?.stop() } catch (_: Exception) {}
            try { audioCodec?.release() } catch (_: Exception) {}
            try { muxer.stop() } catch (_: Exception) {}
            try { muxer.release() } catch (_: Exception) {}
        }
    }

    /**
     * Minimal EGL14 + GLES20 fullscreen textured quad helper for hardware `MediaCodec.createInputSurface()`.
     */
    private class EglTextureBlitter(surface: Surface, width: Int, height: Int) {
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var programId = 0
        private var textureId = 0
        private var aPosLoc = 0
        private var aTexLoc = 0
        private val quadBuf: FloatBuffer

        init {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("eglGetDisplay failed")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw IllegalStateException("eglInitialize failed")
            }

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1, // EGL_RECORDABLE_ANDROID
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                throw IllegalStateException("eglChooseConfig failed")
            }
            val cfg = configs[0]!!

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("eglCreateContext failed")

            val surfAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, surface, surfAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("eglCreateWindowSurface failed")

            // Interleaved XY + UV coordinates (screen Y=+1 maps to bitmap row 0 v=0)
            val quadData = floatArrayOf(
                -1f, -1f, 0f, 1f,
                1f, -1f, 1f, 1f,
                -1f, 1f, 0f, 0f,
                1f, 1f, 1f, 0f
            )
            quadBuf = ByteBuffer.allocateDirect(quadData.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(quadData)
                    position(0)
                }

            makeCurrent()
            GLES20.glViewport(0, 0, width, height)
            initGlProgram()
        }

        fun makeCurrent() {
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw IllegalStateException("eglMakeCurrent failed")
            }
        }

        private fun initGlProgram() {
            val vsSrc = """
                attribute vec2 aPos;
                attribute vec2 aTex;
                varying vec2 vTex;
                void main() {
                    gl_Position = vec4(aPos, 0.0, 1.0);
                    vTex = aTex;
                }
            """.trimIndent()
            val fsSrc = """
                precision mediump float;
                varying vec2 vTex;
                uniform sampler2D uTex;
                void main() {
                    gl_FragColor = texture2D(uTex, vTex);
                }
            """.trimIndent()
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc)
            programId = GLES20.glCreateProgram().also { p ->
                GLES20.glAttachShader(p, vs)
                GLES20.glAttachShader(p, fs)
                GLES20.glLinkProgram(p)
            }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)

            aPosLoc = GLES20.glGetAttribLocation(programId, "aPos")
            aTexLoc = GLES20.glGetAttribLocation(programId, "aTex")

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            textureId = texIds[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        private fun compileShader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }

        fun uploadBitmap(bitmap: Bitmap, firstUpload: Boolean) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            if (firstUpload) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
            }
        }

        fun drawAndSwap(ptsNs: Long) {
            GLES20.glUseProgram(programId)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            quadBuf.position(0)
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuf)
            quadBuf.position(2)
            GLES20.glEnableVertexAttribArray(aTexLoc)
            GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        fun release() {
            if (textureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
                textureId = 0
            }
            if (programId != 0) {
                GLES20.glDeleteProgram(programId)
                programId = 0
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    /**
     * CPU fallback with cached static YUV frames & bulk row ByteArray writes (only used if EGL fails).
     */
    private fun encodeWithByteBufferFallback(
        outputFile: File,
        animation: StoryAnimation,
        audio: PcmData?,
        onProgress: (String) -> Unit
    ) {
        val encodeStartMs = System.currentTimeMillis()
        val totalDurationUs = animation.totalDurationUs.coerceAtLeast(1_000_000L)
        val totalVideoFrames = ceil(totalDurationUs * FPS / 1_000_000.0).toLong().coerceAtLeast(1L)

        val usableAudio = audio?.takeIf { it.channels in 1..2 && it.frameCount > 0 }
        val audioChannels = usableAudio?.channels ?: 0
        val audioBytesPerFrame = audioChannels * 2
        val maxAudioFrames = usableAudio?.frameCount ?: 0

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val audioCodec = if (usableAudio != null) {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, usableAudio.sampleRate, usableAudio.channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
                it.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
        } else null

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(WIDTH * HEIGHT)
        val yCache = ByteArray(WIDTH * HEIGHT)
        val uCache = ByteArray((WIDTH / 2) * (HEIGHT / 2))
        val vCache = ByteArray((WIDTH / 2) * (HEIGHT / 2))

        try {
            videoCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoCodec.start()
            audioCodec?.start()

            var videoTrack = -1
            var audioTrack = -1
            var muxerStarted = false
            val pending = mutableListOf<Pair<Int, Sample>>()

            var framesQueued = 0L
            var lastSceneIdx = -1
            var lastProgress = -1f
            var yuvValid = false
            var videoEosQueued = false
            var videoDone = false
            var audioEosQueued = false
            var audioDone = audioCodec == null
            var audioBytesFed = 0
            val chunkBytes = 8192

            fun maybeStartMuxer() {
                val ready = videoTrack >= 0 && (audioCodec == null || audioTrack >= 0)
                if (ready && !muxerStarted) {
                    muxer.start()
                    muxerStarted = true
                    pending.sortedBy { it.second.info.presentationTimeUs }.forEach { (track, sample) ->
                        muxer.writeSampleData(track, ByteBuffer.wrap(sample.data), sample.info)
                    }
                    pending.clear()
                }
            }

            fun handleOutput(which: Int, bufferId: Int, info: MediaCodec.BufferInfo, codec: MediaCodec): Boolean {
                val buffer = codec.getOutputBuffer(bufferId) ?: run {
                    codec.releaseOutputBuffer(bufferId, false)
                    return false
                }
                val data = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                buffer.get(data)
                val track = if (which == 0) videoTrack else audioTrack
                if (muxerStarted && track >= 0) {
                    muxer.writeSampleData(track, ByteBuffer.wrap(data), info)
                } else {
                    val copied = MediaCodec.BufferInfo().apply {
                        set(0, info.size, info.presentationTimeUs, info.flags)
                    }
                    pending.add(track to Sample(data, copied))
                }
                val isEos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(bufferId, false)
                return isEos
            }

            while (!(videoDone && audioDone)) {
                if (!videoEosQueued) {
                    val inIndex = videoCodec.dequeueInputBuffer(2_000)
                    if (inIndex >= 0) {
                        val pts = framesQueued * 1_000_000L / FPS
                        val frameTimeUs = pts.coerceAtMost(totalDurationUs - 1)
                        val (scIdx, p) = animation.sceneAndProgressAt(frameTimeUs)
                        val isStaticRepeat = yuvValid && scIdx == lastSceneIdx && p >= 1f && lastProgress >= 1f
                        if (!isStaticRepeat) {
                            animation.renderFrame(frameTimeUs, bitmap)
                            bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                            rgbToYuvArrays(pixels, yCache, uCache, vCache)
                            yuvValid = true
                            lastSceneIdx = scIdx
                            lastProgress = p
                        }
                        copyYuvArraysToImage(videoCodec.getInputImage(inIndex), yCache, uCache, vCache)

                        val size = WIDTH * HEIGHT * 3 / 2
                        videoCodec.queueInputBuffer(inIndex, 0, size, pts, 0)
                        framesQueued++
                        if (framesQueued % 12L == 0L) {
                            val pct = (framesQueued * 100 / totalVideoFrames).toInt().coerceIn(0, 100)
                            onProgress("Saving MP4... $pct%")
                        }
                        if (framesQueued >= totalVideoFrames) {
                            val eosIndex = videoCodec.dequeueInputBuffer(10_000)
                            if (eosIndex >= 0) {
                                videoCodec.queueInputBuffer(
                                    eosIndex, 0, 0,
                                    framesQueued * 1_000_000L / FPS,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                videoEosQueued = true
                            }
                        }
                    }
                }

                if (audioCodec != null && usableAudio != null && !audioEosQueued) {
                    val inIndex = audioCodec.dequeueInputBuffer(1_000)
                    if (inIndex >= 0) {
                        val remainingFrames = maxAudioFrames - audioBytesFed / audioBytesPerFrame
                        val framesToSend = minOf(chunkBytes / audioBytesPerFrame, remainingFrames)
                        val inBuf = audioCodec.getInputBuffer(inIndex)!!
                        inBuf.clear()
                        var flags = 0
                        val byteCount = framesToSend * audioBytesPerFrame
                        if (framesToSend > 0) {
                            inBuf.put(usableAudio.data, audioBytesFed, byteCount)
                            audioBytesFed += byteCount
                        }
                        val pts = (audioBytesFed / audioBytesPerFrame) * 1_000_000L / usableAudio.sampleRate
                        if (audioBytesFed / audioBytesPerFrame >= maxAudioFrames) {
                            flags = MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            audioEosQueued = true
                        }
                        audioCodec.queueInputBuffer(inIndex, 0, byteCount, pts, flags)
                    }
                }

                val vInfo = MediaCodec.BufferInfo()
                var vOut = videoCodec.dequeueOutputBuffer(vInfo, 0)
                while (vOut != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (vOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (videoTrack < 0) {
                            videoTrack = muxer.addTrack(videoCodec.outputFormat)
                            maybeStartMuxer()
                        }
                    } else if (vOut >= 0) {
                        if (vInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            videoCodec.releaseOutputBuffer(vOut, false)
                        } else if (handleOutput(0, vOut, vInfo, videoCodec)) {
                            videoDone = true
                        }
                    }
                    if (videoDone) break
                    vOut = videoCodec.dequeueOutputBuffer(vInfo, 0)
                }

                if (audioCodec != null && !audioDone) {
                    val aInfo = MediaCodec.BufferInfo()
                    var aOut = audioCodec.dequeueOutputBuffer(aInfo, 0)
                    while (aOut != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (aOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            if (audioTrack < 0) {
                                audioTrack = muxer.addTrack(audioCodec.outputFormat)
                                maybeStartMuxer()
                            }
                        } else if (aOut >= 0) {
                            if (aInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                audioCodec.releaseOutputBuffer(aOut, false)
                            } else if (handleOutput(1, aOut, aInfo, audioCodec)) {
                                audioDone = true
                            }
                        }
                        if (audioDone) break
                        aOut = audioCodec.dequeueOutputBuffer(aInfo, 0)
                    }
                }
            }
            val totalMs = (System.currentTimeMillis() - encodeStartMs).coerceAtLeast(1L)
            Log.i(TAG, "CPU fallback export done in ${totalMs}ms (${framesQueued} frames)")
            onProgress("Finalizing video...")
        } finally {
            bitmap.recycle()
            try { videoCodec.stop() } catch (_: Exception) {}
            try { videoCodec.release() } catch (_: Exception) {}
            try { audioCodec?.stop() } catch (_: Exception) {}
            try { audioCodec?.release() } catch (_: Exception) {}
            try { muxer.stop() } catch (_: Exception) {}
            try { muxer.release() } catch (_: Exception) {}
        }
    }

    private fun rgbToYuvArrays(pixels: IntArray, yOut: ByteArray, uOut: ByteArray, vOut: ByteArray) {
        for (row in 0 until HEIGHT) {
            val rowBase = row * WIDTH
            for (col in 0 until WIDTH) {
                val c = pixels[rowBase + col]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                yOut[rowBase + col] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte()
            }
        }
        val halfW = WIDTH / 2
        val halfH = HEIGHT / 2
        for (row in 0 until halfH) {
            val rowBase = row * 2 * WIDTH
            val uvRow = row * halfW
            for (col in 0 until halfW) {
                val c = pixels[rowBase + col * 2]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                uOut[uvRow + col] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                vOut[uvRow + col] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
            }
        }
    }

    private fun copyYuvArraysToImage(image: android.media.Image?, ySrc: ByteArray, uSrc: ByteArray, vSrc: ByteArray) {
        if (image == null) return
        val planes = image.planes
        val yBuf = planes[0].buffer
        val yRowStride = planes[0].rowStride
        val yPixelStride = planes[0].pixelStride
        if (yPixelStride == 1) {
            for (row in 0 until HEIGHT) {
                yBuf.position(row * yRowStride)
                yBuf.put(ySrc, row * WIDTH, WIDTH)
            }
        } else {
            for (row in 0 until HEIGHT) {
                val rowBase = row * WIDTH
                val yBase = row * yRowStride
                for (col in 0 until WIDTH) {
                    yBuf.put(yBase + col * yPixelStride, ySrc[rowBase + col])
                }
            }
        }
        if (planes.size >= 3) {
            val halfW = WIDTH / 2
            val halfH = HEIGHT / 2
            val uBuf = planes[1].buffer
            val uRowStride = planes[1].rowStride
            val uPixelStride = planes[1].pixelStride
            val vBuf = planes[2].buffer
            val vRowStride = planes[2].rowStride
            val vPixelStride = planes[2].pixelStride
            if (uPixelStride == 1 && vPixelStride == 1) {
                for (row in 0 until halfH) {
                    uBuf.position(row * uRowStride)
                    uBuf.put(uSrc, row * halfW, halfW)
                    vBuf.position(row * vRowStride)
                    vBuf.put(vSrc, row * halfW, halfW)
                }
            } else {
                for (row in 0 until halfH) {
                    val uvRow = row * halfW
                    val uBase = row * uRowStride
                    val vBase = row * vRowStride
                    for (col in 0 until halfW) {
                        uBuf.put(uBase + col * uPixelStride, uSrc[uvRow + col])
                        vBuf.put(vBase + col * vPixelStride, vSrc[uvRow + col])
                    }
                }
            }
        }
    }
}

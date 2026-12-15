package com.primadex.drawingandstory.export

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil

/**
 * Dependency-free whiteboard animation MP4 exporter.
 * Encodes rendered animation frames (H.264) and synced narration PCM (AAC) into one MP4.
 */
object VideoExporter {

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
            encode(outputFile, animation, audio, onProgress)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun encode(
        outputFile: File,
        animation: StoryAnimation,
        audio: PcmData?,
        onProgress: (String) -> Unit
    ) {
        val totalDurationUs = animation.totalDurationUs.coerceAtLeast(1_000_000L)
        val totalVideoFrames = ceil(totalDurationUs * FPS / 1_000_000.0).toLong().coerceAtLeast(1L)

        val usableAudio = audio?.takeIf { it.channels in 1..2 && it.frameCount > 0 }
        val audioChannels = usableAudio?.channels ?: 0
        val audioBytesPerFrame = audioChannels * 2
        val maxAudioFrames = if (usableAudio != null) usableAudio.frameCount else 0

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
        try {
            videoCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoCodec.start()
            audioCodec?.start()

            var videoTrack = -1
            var audioTrack = -1
            var muxerStarted = false
            val pending = mutableListOf<Pair<Int, Sample>>()

            var framesQueued = 0L
            var videoEosQueued = false
            var videoDone = false
            var audioEosQueued = false
            var audioDone = audioCodec == null
            var audioBytesFed = 0
            val chunkBytes = 2048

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
                // ---- Feed video frames ----
                if (!videoEosQueued) {
                    val inIndex = videoCodec.dequeueInputBuffer(5_000)
                    if (inIndex >= 0) {
                        val pts = framesQueued * 1_000_000L / FPS
                        val frameTimeUs = pts.coerceAtMost(totalDurationUs - 1)
                        animation.renderFrame(frameTimeUs, bitmap)
                        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                        fillYuvImage(videoCodec.getInputImage(inIndex), pixels)

                        val size = WIDTH * HEIGHT * 3 / 2
                        videoCodec.queueInputBuffer(inIndex, 0, size, pts, 0)
                        framesQueued++
                        if (framesQueued % 8L == 0L) {
                            val pct = (framesQueued * 100 / totalVideoFrames).toInt().coerceIn(0, 100)
                            onProgress("Rendering whiteboard animation... $pct%")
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

                // ---- Feed audio ----
                if (audioCodec != null && usableAudio != null && !audioEosQueued) {
                    val inIndex = audioCodec.dequeueInputBuffer(5_000)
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

                // ---- Drain video ----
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

                // ---- Drain audio ----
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

    private fun fillYuvImage(
        image: android.media.Image?,
        pixels: IntArray
    ) {
        if (image == null) return
        val planes = image.planes
        val yBuf = planes[0].buffer
        val yRowStride = planes[0].rowStride
        val yPixelStride = planes[0].pixelStride
        val hasUv = planes.size >= 3
        val uBuf = if (hasUv) planes[1].buffer else null
        val vBuf = if (hasUv) planes[2].buffer else null
        val uRowStride = if (hasUv) planes[1].rowStride else 0
        val uPixelStride = if (hasUv) planes[1].pixelStride else 0
        val vRowStride = if (hasUv) planes[2].rowStride else 0
        val vPixelStride = if (hasUv) planes[2].pixelStride else 0
        val halfW = WIDTH / 2
        val halfH = HEIGHT / 2

        for (row in 0 until HEIGHT) {
            val rowBase = row * WIDTH
            val yBase = row * yRowStride
            for (col in 0 until WIDTH) {
                val c = pixels[rowBase + col]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                val yi = yBase + col * yPixelStride
                if (yi < yBuf.limit()) yBuf.put(yi, y.coerceIn(0, 255).toByte())
            }
        }
        if (hasUv && uBuf != null && vBuf != null) {
            for (row in 0 until halfH) {
                val rowBase = row * 2 * WIDTH
                val uBase = row * uRowStride
                val vBase = row * vRowStride
                for (col in 0 until halfW) {
                    // sample top-left of each 2x2 block
                    val c = pixels[rowBase + col * 2]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val ui = uBase + col * uPixelStride
                    val vi = vBase + col * vPixelStride
                    if (ui < uBuf.limit()) uBuf.put(ui, u.coerceIn(0, 255).toByte())
                    if (vi < vBuf.limit()) vBuf.put(vi, v.coerceIn(0, 255).toByte())
                }
            }
        }
    }
}

package com.primadex.drawingandstory.export

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class TtsSegmentTiming(
    val text: String,
    val startUs: Long,
    val endUs: Long
)

data class PcmData(
    val sampleRate: Int,
    val channels: Int,
    val bytesPerSample: Int,
    val data: ByteArray,
    val segmentTimings: List<TtsSegmentTiming> = emptyList()
) {
    val frameCount: Int get() = if (channels <= 0 || bytesPerSample <= 0) 0 else data.size / (channels * bytesPerSample)
    val durationUs: Long get() = if (sampleRate <= 0) 0L else frameCount * 1_000_000L / sampleRate
}

object WavUtils {

    fun parseWav(file: File): PcmData? {
        return try {
            if (!file.exists() || file.length() < 44) return null
            val bytes = file.readBytes()
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
            if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null

            var pos = 12
            var sampleRate = 22050
            var channels = 1
            var bitsPerSample = 16
            var data: ByteArray? = null
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4, Charsets.US_ASCII)
                val size = buf.getInt(pos + 4)
                val body = pos + 8
                when (id) {
                    "fmt " -> {
                        if (body + 16 <= bytes.size) {
                            channels = buf.getShort(body + 2).toInt() and 0xFFFF
                            sampleRate = buf.getInt(body + 4)
                            bitsPerSample = buf.getShort(body + 14).toInt() and 0xFFFF
                        }
                    }
                    "data" -> {
                        val length = minOf(size, bytes.size - body).coerceAtLeast(0)
                        data = bytes.copyOfRange(body, body + length)
                    }
                }
                val advance = body + size + (size and 1)
                if (advance <= pos) break
                pos = advance
            }
            if (data == null || bitsPerSample != 16 || channels !in 1..2 || sampleRate <= 0) return null
            val frameBytes = channels * 2
            val usable = (data.size / frameBytes) * frameBytes
            if (usable <= 0) return null
            PcmData(sampleRate, channels, 2, if (usable == data.size) data else data.copyOf(usable))
        } catch (e: Exception) {
            null
        }
    }

    /** Simple linear resample + channel conversion to 16-bit PCM. */
    fun resampleTo(pcm: PcmData, targetRate: Int, targetChannels: Int): ByteArray {
        if (pcm.sampleRate == targetRate && pcm.channels == targetChannels) return pcm.data
        val srcFrames = pcm.frameCount
        if (srcFrames <= 0) return ByteArray(0)
        val outFrames = (srcFrames.toLong() * targetRate / pcm.sampleRate).toInt().coerceAtLeast(1)
        val out = ByteBuffer.allocate(outFrames * targetChannels * 2).order(ByteOrder.LITTLE_ENDIAN)
        val src = ByteBuffer.wrap(pcm.data).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until outFrames) {
            val srcFrame = ((i.toLong() * pcm.sampleRate) / targetRate).toInt().coerceIn(0, srcFrames - 1)
            for (ch in 0 until targetChannels) {
                val srcCh = if (pcm.channels == 1) 0 else minOf(ch, pcm.channels - 1)
                val sample = src.getShort((srcFrame * pcm.channels + srcCh) * 2)
                out.putShort(sample)
            }
        }
        return out.array()
    }

    fun silence(sampleRate: Int, channels: Int, durationUs: Long): ByteArray {
        val frames = (durationUs * sampleRate / 1_000_000L).toInt().coerceAtLeast(0)
        return ByteArray(frames * channels * 2)
    }
}

/** Human friendly duration like 12.4s */
fun Long.formatSeconds(): String = String.format(Locale.US, "%.1fs", this / 1_000_000.0)

package com.mutesee.data.download

import java.io.File
import java.io.RandomAccessFile

/**
 * Estimates the duration of a downloaded container from its header. Used to reject short
 * trial/preview streams that some platforms return for lossless requests.
 */
object AudioDuration {
    private val ADTS_SAMPLE_RATES = intArrayOf(
        96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350,
    )

    fun estimateMs(file: File, format: AudioFormat): Long = when (format) {
        AudioFormat.FLAC -> flacMs(file)
        AudioFormat.AAC -> adtsMs(file)
        else -> -1L
    }

    private fun flacMs(file: File): Long = runCatching {
        RandomAccessFile(file, "r").use { input ->
            val head = ByteArray(26)
            if (input.read(head) < 26) return -1L
            if (String(head, 0, 4, Charsets.ISO_8859_1) != "fLaC") return -1L
            val blockType = head[4].toInt() and 0x7F
            if (blockType != 0) return -1L
            val length = ((head[5].toInt() and 0xFF) shl 16) or
                ((head[6].toInt() and 0xFF) shl 8) or
                (head[7].toInt() and 0xFF)
            if (length < 34) return -1L
            // STREAMINFO starts at byte 8: 10 bytes of block/frame sizes, then 8 packed bytes.
            val b = 18
            val sampleRate = ((head[b].toLong() and 0xFF) shl 12) or
                ((head[b + 1].toLong() and 0xFF) shl 4) or
                ((head[b + 2].toLong() and 0xF0) shr 4)
            val totalSamples = ((head[b + 3].toLong() and 0x0F) shl 32) or
                ((head[b + 4].toLong() and 0xFF) shl 24) or
                ((head[b + 5].toLong() and 0xFF) shl 16) or
                ((head[b + 6].toLong() and 0xFF) shl 8) or
                (head[b + 7].toLong() and 0xFF)
            if (sampleRate <= 0 || totalSamples <= 0) -1L
            else totalSamples * 1000L / sampleRate
        }
    }.getOrDefault(-1L)

    private fun adtsMs(file: File): Long = runCatching {
        RandomAccessFile(file, "r").use { input ->
            val length = input.length()
            var offset = 0L
            var frames = 0L
            var sampleRate = 0
            val header = ByteArray(7)
            while (offset + 7 <= length && frames < 2_000_000) {
                input.seek(offset)
                if (input.read(header) < 7) break
                val b0 = header[0].toInt() and 0xFF
                val b1 = header[1].toInt() and 0xFF
                if (b0 != 0xFF || (b1 and 0xF0) != 0xF0 || ((b1 shr 1) and 0x03) != 0) break
                val b2 = header[2].toInt() and 0xFF
                val b3 = header[3].toInt() and 0xFF
                val b4 = header[4].toInt() and 0xFF
                val b5 = header[5].toInt() and 0xFF
                val rateIndex = (b2 shr 2) and 0x0F
                if (rateIndex !in ADTS_SAMPLE_RATES.indices) break
                if (sampleRate == 0) sampleRate = ADTS_SAMPLE_RATES[rateIndex]
                val frameLength = ((b3 and 0x03) shl 11) or (b4 shl 3) or ((b5 and 0xE0) shr 5)
                if (frameLength < 7) break
                frames++
                offset += frameLength
            }
            if (frames <= 0 || sampleRate <= 0) -1L
            else frames * 1024L * 1000L / sampleRate
        }
    }.getOrDefault(-1L)
}

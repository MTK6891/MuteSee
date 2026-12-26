package com.mutesee.data.download

import java.io.File

/** Container formats the downloader accepts after checking the file header. */
enum class AudioFormat(val extension: String, val mimeType: String) {
    FLAC("flac", "audio/flac"),
    MP3("mp3", "audio/mpeg"),
    M4A("m4a", "audio/mp4"),
    OGG("ogg", "audio/ogg"),
    WAV("wav", "audio/wav"),
    AAC("aac", "audio/aac"),
}

/**
 * Magic-number check for downloaded audio. A file that does not start with a known
 * container signature is rejected instead of being saved with an audio extension.
 */
object AudioMagic {
    private const val HEADER_SIZE = 16

    fun sniff(header: ByteArray): AudioFormat? {
        if (header.size < 4) return null
        fun ascii(offset: Int, text: String): Boolean {
            if (offset + text.length > header.size) return false
            return text.indices.all { header[offset + it].toInt().toChar() == text[it] }
        }
        return when {
            ascii(0, "fLaC") -> AudioFormat.FLAC
            ascii(0, "OggS") -> AudioFormat.OGG
            ascii(0, "RIFF") && ascii(8, "WAVE") -> AudioFormat.WAV
            ascii(4, "ftyp") -> AudioFormat.M4A
            ascii(0, "ID3") -> AudioFormat.MP3
            isMpegFrame(header[0], header[1], header[2]) -> AudioFormat.MP3
            isAdtsFrame(header[0], header[1]) -> AudioFormat.AAC
            else -> null
        }
    }

    fun sniff(file: File): AudioFormat? {
        if (!file.exists() || file.length() < 4) return null
        val buffer = ByteArray(HEADER_SIZE)
        val read = file.inputStream().use { it.read(buffer) }
        if (read <= 0) return null
        return sniff(buffer.copyOf(read))
    }

    /** ADTS AAC frame sync: twelve set bits followed by a zero layer field. */
    private fun isAdtsFrame(first: Byte, second: Byte): Boolean {
        val b0 = first.toInt() and 0xFF
        val b1 = second.toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xF6) != 0xF0) return false
        return ((b1 shr 1) and 0x03) == 0
    }

    /** MPEG audio frame sync with valid version, layer, bitrate and sample-rate bits. */
    private fun isMpegFrame(first: Byte, second: Byte, third: Byte): Boolean {
        val b0 = first.toInt() and 0xFF
        val b1 = second.toInt() and 0xFF
        val b2 = third.toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return false
        val version = (b1 shr 3) and 0x03
        val layer = (b1 shr 1) and 0x03
        val bitrate = (b2 shr 4) and 0x0F
        val sampleRate = (b2 shr 2) and 0x03
        return version != 0x01 && layer != 0 && bitrate in 1..14 && sampleRate != 0x03
    }
}

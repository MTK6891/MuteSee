package com.mutesee.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AudioMagicTest {
    @Test
    fun detectsSupportedSignatures() {
        assertEquals(AudioFormat.FLAC, AudioMagic.sniff("fLaC............".toByteArray()))
        assertEquals(AudioFormat.OGG, AudioMagic.sniff("OggS............".toByteArray()))
        assertEquals(AudioFormat.WAV, AudioMagic.sniff("RIFF0000WAVEfmt ".toByteArray()))
        assertEquals(AudioFormat.M4A, AudioMagic.sniff(byteArrayOf(0, 0, 0, 32) + "ftypM4A ".toByteArray()))
        assertEquals(AudioFormat.MP3, AudioMagic.sniff("ID3\u0004\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertEquals(
            AudioFormat.MP3,
            AudioMagic.sniff(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)),
        )
        assertEquals(
            AudioFormat.AAC,
            AudioMagic.sniff(byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50.toByte(), 0x40.toByte())),
        )
    }

    @Test
    fun rejectsHtmlOrShortInput() {
        assertNull(AudioMagic.sniff("<html><body>error</body>".toByteArray()))
        assertNull(AudioMagic.sniff(ByteArray(0)))
        assertNull(AudioMagic.sniff(byteArrayOf(1, 2, 3)))
        assertNull(AudioMagic.sniff(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x00, 0x00)))
    }

    @Test
    fun sniffsFileFromHeadBytes() {
        val dir = Files.createTempDirectory("mutesee-magic").toFile()
        try {
            val flac = File(dir, "a.bin").apply { writeBytes("fLaC00000000".toByteArray()) }
            assertEquals(AudioFormat.FLAC, AudioMagic.sniff(flac))
            val empty = File(dir, "empty.bin").apply { writeBytes(ByteArray(0)) }
            assertNull(AudioMagic.sniff(empty))
        } finally {
            dir.deleteRecursively()
        }
    }
}

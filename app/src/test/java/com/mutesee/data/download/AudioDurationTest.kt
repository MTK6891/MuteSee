package com.mutesee.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AudioDurationTest {
    @Test
    fun flacDurationFromStreamInfo() {
        val file = sample("sample.flac")
        try {
            val ms = AudioDuration.estimateMs(file, AudioFormat.FLAC)
            assertTrue("flac duration $ms", ms in 100L..250L)
            assertEquals(AudioFormat.FLAC, AudioMagic.sniff(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun aacDurationFromAdtsFrames() {
        val file = sample("sample.aac")
        try {
            val ms = AudioDuration.estimateMs(file, AudioFormat.AAC)
            assertTrue("aac duration $ms", ms in 120L..300L)
            assertEquals(AudioFormat.AAC, AudioMagic.sniff(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun unsupportedOrInvalidFormatsReturnUnknown() {
        val dir = Files.createTempDirectory("mutesee-duration").toFile()
        try {
            val mp3 = sample("sample.mp3")
            assertEquals(-1L, AudioDuration.estimateMs(mp3, AudioFormat.MP3))
            mp3.delete()
            val bogus = File(dir, "bogus.flac").apply { writeBytes(ByteArray(1024)) }
            assertEquals(-1L, AudioDuration.estimateMs(bogus, AudioFormat.FLAC))
            val empty = File(dir, "empty.aac").apply { writeBytes(ByteArray(0)) }
            assertEquals(-1L, AudioDuration.estimateMs(empty, AudioFormat.AAC))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun sample(resourceName: String): File {
        val dir = Files.createTempDirectory("mutesee-duration").toFile()
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("download_samples/$resourceName")) {
            "missing test resource $resourceName"
        }
        return stream.use { input ->
            File(dir, resourceName).also { file -> file.outputStream().use { input.copyTo(it) } }
        }
    }
}

package com.mutesee.data.download

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AudioTaggerTest {
    private val lyrics = "[00:01.00]故事的小黄花\n[00:01.00]The little yellow flower"

    @Test
    fun mp3GetsLyricsAndCover() = checkSample("sample.mp3", "mp3", expectLyrics = true)

    @Test
    fun flacGetsLyricsAndCover() = checkSample("sample.flac", "flac", expectLyrics = true)

    @Test
    fun m4aGetsLyricsAndCover() = checkSample("sample.m4a", "m4a", expectLyrics = true)

    @Test
    fun oggGetsLyricsAndCover() = checkSample("sample.ogg", "ogg", expectLyrics = true)

    @Test
    fun invalidFileReturnsErrorInsteadOfThrowing() {
        val dir = Files.createTempDirectory("mutesee-tag").toFile()
        try {
            val bogus = File(dir, "broken.mp3").apply { writeText("not an audio file") }
            val error = AudioTagger.write(bogus, "t", "a", "", lyrics, ByteArray(0))
            assertNotNull(error)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun checkSample(resourceName: String, extension: String, expectLyrics: Boolean) {
        val dir = Files.createTempDirectory("mutesee-tag").toFile()
        try {
            val sample = requireNotNull(javaClass.classLoader?.getResourceAsStream("download_samples/$resourceName")) {
                "missing test resource $resourceName"
            }
            val cover = requireNotNull(javaClass.classLoader?.getResourceAsStream("download_samples/cover.jpg"))
                .use { it.readBytes() }
            val file = File(dir, "song.$extension")
            sample.use { input -> file.outputStream().use { input.copyTo(it) } }
            val originalSize = file.length()

            val error = AudioTagger.write(file, "晴天", "周杰伦", "叶惠美", lyrics, cover)

            assertNull("tagging failed: $error", error)
            assertTrue("file shrank", file.length() >= originalSize)
            val audio = AudioFileIO.read(file)
            val tag = audio.tag
            assertEquals("晴天", tag.getFirst(FieldKey.TITLE))
            assertEquals("周杰伦", tag.getFirst(FieldKey.ARTIST))
            assertEquals("叶惠美", tag.getFirst(FieldKey.ALBUM))
            if (expectLyrics) {
                val stored = tag.getFirst(FieldKey.LYRICS)
                assertNotNull(stored)
                assertTrue(stored.contains("故事的小黄花"))
                assertTrue(stored.contains("yellow flower"))
            }
            val artwork = tag.getFirstArtwork()
            assertNotNull(artwork)
            assertTrue(artwork.binaryData.size > 100)
        } finally {
            dir.deleteRecursively()
        }
    }
}

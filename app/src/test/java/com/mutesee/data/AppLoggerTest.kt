package com.mutesee.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppLoggerTest {
    @Test
    fun sanitizerMasksCredentialsAndSecrets() {
        val raw = "GET https://x.test/api?token=abc123&q=hi HTTP/1.1\n" +
            "Cookie: sid=xyz; uid=1\n" +
            "Authorization: Bearer abc.def\n" +
            "password=hunter2"
        val clean = LogSanitizer.sanitize(raw)

        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("sid=xyz"))
        assertFalse(clean.contains("abc.def"))
        assertFalse(clean.contains("hunter2"))
        assertTrue(clean.contains("token=***"))
        assertTrue(clean.contains("q=hi"))
        assertTrue(clean.contains("Cookie: ***"))
        assertTrue(clean.contains("Authorization: ***"))
        assertTrue(clean.contains("password=***"))
    }

    @Test
    fun sanitizerKeepsOrdinaryLinksAndMasksUserPaths() {
        val url = "https://example.com/search?q=hello&page=2"
        assertEquals(url, LogSanitizer.sanitize(url))
        assertEquals(
            "open <storage>/song.mp3 failed",
            LogSanitizer.sanitize("open /storage/emulated/0/Music/Private/song.mp3 failed"),
        )
        assertEquals(
            "read <app>/image_1.jpg failed",
            LogSanitizer.sanitize("read /data/user/0/com.mutesee/files/recognize/image_1.jpg failed"),
        )
    }

    @Test
    fun sanitizerTruncatesRunawayMessages() {
        val clean = LogSanitizer.sanitize("x".repeat(5000))
        assertTrue(clean.length <= 2001)
        assertTrue(clean.endsWith("…"))
    }

    @Test
    fun ringBufferKeepsNewestLines() {
        val buffer = LogRingBuffer(3)
        buffer.add("one")
        buffer.add("two")
        buffer.add("three")
        buffer.add("four")

        assertEquals(listOf("two", "three", "four"), buffer.snapshot())
        assertEquals(3, buffer.size())
        buffer.clear()
        assertTrue(buffer.snapshot().isEmpty())
    }

    @Test
    fun rollingFileRotatesAndKeepsMaxFiles() {
        val dir = Files.createTempDirectory("mutesee-log-test").toFile()
        try {
            val log = RollingLogFile(dir, maxBytes = 20, maxFiles = 3)
            var last = ""
            for (index in 1..12) {
                last = "line-${"%04d".format(index)}"
                log.append(last)
            }

            val names = dir.listFiles().orEmpty().map { it.name }.filter { it.startsWith("app.log") }
            assertTrue("kept ${names.size} files", names.size <= 3)
            assertEquals(last, log.readAll().last())
            assertTrue(log.readAll().size <= 6)
            assertFalse(log.readAll().contains("line-0001"))

            log.clear()
            assertTrue(log.readAll().isEmpty())
            assertTrue(dir.listFiles().orEmpty().none { it.name.startsWith("app.log") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun exportedTextContainsHeaderAndLogs() {
        val text = LogExport.build(
            appName = "MuteSee",
            version = "0.1.0",
            androidRelease = "13",
            sdkInt = 33,
            device = "Test Model",
            exportedAt = 1_797_600_000_000L,
            logs = listOf("first line", "second line"),
        )

        assertTrue(text.contains("App: MuteSee 0.1.0"))
        assertTrue(text.contains("Android: 13 (SDK 33)"))
        assertTrue(text.contains("Device: Test Model"))
        assertTrue(text.contains("Exported: "))
        assertTrue(text.contains(LogExport.Divider))
        assertTrue(text.endsWith("first line\nsecond line\n"))
    }
}

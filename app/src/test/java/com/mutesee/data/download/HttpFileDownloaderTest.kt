package com.mutesee.data.download

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class HttpFileDownloaderTest {
    private suspend fun withServer(handler: (HttpExchange) -> Unit, block: suspend (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/audio") { exchange ->
            try {
                handler(exchange)
            } finally {
                runCatching { exchange.close() }
            }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/audio")
        } finally {
            server.stop(0)
        }
    }

    private fun sample(size: Int): ByteArray = ByteArray(size) { ((it * 7) % 251).toByte() }

    @Test
    fun fastTransferLimitsProgressAndStillDeliversFinalBytes() = runBlocking {
        val data = sample(8 * 1024 * 1024)
        val part = Files.createTempFile("mutesee-fast", ".part").toFile()
        try {
            withServer({ exchange ->
                exchange.sendResponseHeaders(200, data.size.toLong())
                exchange.responseBody.write(data)
            }) { base ->
                val seen = mutableListOf<Long>()
                val start = System.nanoTime()
                HttpFileDownloader().download(base, null, part) { seen += it.bytes }
                val elapsed = System.nanoTime() - start
                assertEquals(0L, seen.first())
                assertEquals(data.size.toLong(), seen.last())
                assertTrue(seen.zipWithNext().all { (a, b) -> a < b })
                assertTrue("events=${seen.size}", seen.size <= 2 + elapsed / 100_000_000L)
                assertArrayEquals(data, part.readBytes())
            }
        } finally {
            part.delete()
        }
    }

    @Test
    fun resumesTruncatedDownloadWithRangeAndReportsProgress() = runBlocking {
        val data = sample(300_000)
        val calls = AtomicInteger(0)
        val rangeSeen = AtomicReference<String?>(null)
        val dir = Files.createTempDirectory("mutesee-dl").toFile()
        val part = File(dir, "task.part")
        try {
            withServer({ exchange ->
                calls.incrementAndGet()
                val range = exchange.requestHeaders.getFirst("Range")
                if (range == null) {
                    exchange.sendResponseHeaders(200, data.size.toLong())
                    exchange.responseBody.write(data, 0, 40_000)
                    exchange.responseBody.flush()
                    exchange.close()
                } else {
                    rangeSeen.set(range)
                    val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                    exchange.responseHeaders.add("Content-Range", "bytes $start-${data.size - 1}/${data.size}")
                    exchange.sendResponseHeaders(206, (data.size - start).toLong())
                    exchange.responseBody.write(data, start, data.size - start)
                }
            }) { base ->
                val downloader = HttpFileDownloader()
                val first = runCatching { downloader.download(base, null, part) }
                assertTrue(first.isFailure)
                val error = first.exceptionOrNull() as DownloadException
                assertEquals(DownloadError.NETWORK, error.code)
                val partial = part.length()
                assertTrue("partial=$partial", partial in 1 until data.size.toLong())

                val seen = ArrayList<HttpFileDownloader.Progress>()
                val bytes = downloader.download(base, null, part) { seen += it }

                assertEquals(data.size.toLong(), bytes)
                assertArrayEquals(data, part.readBytes())
                assertEquals("bytes=$partial-", rangeSeen.get())
                assertEquals(2, calls.get())
                assertEquals(partial, seen.last().resumedFrom)
                assertEquals(data.size.toLong(), seen.last().totalBytes)
                assertEquals(data.size.toLong(), seen.last().bytes)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restartsFromZeroWhenServerIgnoresRange() = runBlocking {
        val data = sample(80_000)
        val dir = Files.createTempDirectory("mutesee-dl").toFile()
        val part = File(dir, "task.part").apply { writeBytes(ByteArray(5_000) { 9 }) }
        val firstResumedFrom = AtomicReference(-1L)
        try {
            withServer({ exchange ->
                exchange.sendResponseHeaders(200, data.size.toLong())
                exchange.responseBody.write(data)
            }) { base ->
                val downloader = HttpFileDownloader()
                val bytes = downloader.download(base, null, part) { progress ->
                    if (firstResumedFrom.get() < 0) firstResumedFrom.set(progress.resumedFrom)
                }
                assertEquals(data.size.toLong(), bytes)
                assertArrayEquals(data, part.readBytes())
                assertEquals(0L, firstResumedFrom.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restartsCleanlyOn416() = runBlocking {
        val data = sample(60_000)
        val dir = Files.createTempDirectory("mutesee-dl").toFile()
        val part = File(dir, "task.part").apply { writeBytes(ByteArray(9_000) { 3 }) }
        val calls = AtomicInteger(0)
        try {
            withServer({ exchange ->
                calls.incrementAndGet()
                val range = exchange.requestHeaders.getFirst("Range")
                if (range != null) {
                    exchange.sendResponseHeaders(416, -1)
                } else {
                    exchange.sendResponseHeaders(200, data.size.toLong())
                    exchange.responseBody.write(data)
                }
            }) { base ->
                val bytes = HttpFileDownloader().download(base, null, part)
                assertEquals(data.size.toLong(), bytes)
                assertArrayEquals(data, part.readBytes())
                assertEquals(2, calls.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun forbiddenReturnsStable403CodeAndForwardsHeaders() = runBlocking {
        val dir = Files.createTempDirectory("mutesee-dl").toFile()
        val part = File(dir, "task.part")
        val referer = AtomicReference<String?>(null)
        try {
            withServer({ exchange ->
                referer.set(exchange.requestHeaders.getFirst("Referer"))
                exchange.sendResponseHeaders(403, -1)
            }) { base ->
                val failure = runCatching {
                    HttpFileDownloader().download(
                        base,
                        headers = mapOf("Referer" to "https://music.example/"),
                        partFile = part,
                    )
                }
                val error = failure.exceptionOrNull() as DownloadException
                assertEquals(DownloadError.HTTP_403, error.code)
                assertEquals("https://music.example/", referer.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}

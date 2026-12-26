package com.mutesee.data.download

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Streams an audio URL into a local `.part` file. An existing part file is resumed with a
 * `Range: bytes=<done>-` request; servers that ignore Range or answer 416 restart cleanly.
 */
class HttpFileDownloader(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val userAgent: String = DEFAULT_USER_AGENT,
) {
    data class Progress(val bytes: Long, val totalBytes: Long, val resumedFrom: Long)

    /** Downloads into [partFile] and returns the final number of bytes on disk. */
    suspend fun download(
        url: String,
        headers: Map<String, String>?,
        partFile: File,
        onProgress: (Progress) -> Unit = {},
    ): Long = withContext(ioDispatcher) {
        var restartedAfter416 = false
        while (true) {
            val existing = if (partFile.exists()) partFile.length() else 0L
            val connection = try {
                open(url, headers, existing)
            } catch (e: IOException) {
                throw DownloadException(DownloadError.NETWORK, e.message ?: "network error", e)
            }
            // A blocking socket read isn't interrupted by coroutine cancellation, so close
            // the connection when the job is cancelled (pause/cancel) to stop promptly.
            val cancelHook = coroutineContext[Job]?.invokeOnCompletion {
                runCatching { connection.disconnect() }
            }
            try {
                val status = try {
                    connection.responseCode
                } catch (e: SocketTimeoutException) {
                    throw DownloadException(DownloadError.TIMEOUT, e.message ?: "timeout", e)
                } catch (e: IOException) {
                    throw DownloadException(DownloadError.NETWORK, e.message ?: "network error", e)
                }
                if (status == HttpURLConnection.HTTP_FORBIDDEN) {
                    throw DownloadException(DownloadError.HTTP_403, "HTTP 403")
                }
                if (status == 416 && existing > 0L && !restartedAfter416) {
                    partFile.delete()
                    restartedAfter416 = true
                    continue
                }
                if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_PARTIAL) {
                    throw DownloadException("HTTP_$status", "HTTP $status")
                }
                val resumed = status == HttpURLConnection.HTTP_PARTIAL && existing > 0L
                val total = if (status == HttpURLConnection.HTTP_PARTIAL) {
                    parseTotal(connection.getHeaderField("Content-Range"))
                } else {
                    connection.contentLengthLong
                }
                val startAt = if (resumed) existing else 0L
                if (!resumed) {
                    partFile.delete()
                }
                partFile.parentFile?.mkdirs()
                var written = startAt
                onProgress(Progress(written, total, startAt))
                var lastReportNanos = System.nanoTime()
                try {
                    connection.inputStream.use { input ->
                        FileOutputStream(partFile, resumed).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                output.write(buffer, 0, read)
                                written += read
                                // Each event copies the queue. Reserve completion for the final flush below.
                                val now = System.nanoTime()
                                if ((total <= 0 || written < total) && now - lastReportNanos >= PROGRESS_INTERVAL_NS) {
                                    lastReportNanos = now
                                    onProgress(Progress(written, total, startAt))
                                }
                            }
                            output.flush()
                        }
                    }
                } catch (e: DownloadException) {
                    throw e
                } catch (e: SocketTimeoutException) {
                    onProgress(Progress(partFile.length(), total, startAt))
                    throw DownloadException(DownloadError.TIMEOUT, e.message ?: "timeout", e)
                } catch (e: IOException) {
                    coroutineContext.ensureActive()
                    onProgress(Progress(partFile.length(), total, startAt))
                    throw DownloadException(DownloadError.NETWORK, e.message ?: "network error", e)
                }
                if (total > 0 && written < total) {
                    onProgress(Progress(written, total, startAt))
                    throw DownloadException(
                        DownloadError.NETWORK,
                        "connection closed at $written/$total bytes",
                    )
                }
                if (written <= 0L) {
                    throw DownloadException(DownloadError.EMPTY, "empty response")
                }
                onProgress(Progress(written, if (total > 0) total else written, startAt))
                return@withContext written
            } finally {
                cancelHook?.dispose()
                connection.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        0L
    }

    private fun open(url: String, headers: Map<String, String>?, existing: Long): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        headers?.forEach { (key, value) ->
            if (!key.equals("Range", ignoreCase = true) &&
                !key.equals("Host", ignoreCase = true) &&
                !key.equals("Accept-Encoding", ignoreCase = true)
            ) {
                connection.setRequestProperty(key, value)
            }
        }
        if (headers?.keys?.none { it.equals("User-Agent", ignoreCase = true) } != false) {
            connection.setRequestProperty("User-Agent", userAgent)
        }
        connection.setRequestProperty("Accept", "*/*")
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (existing > 0L) connection.setRequestProperty("Range", "bytes=$existing-")
        return connection
    }

    private fun parseTotal(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return -1L
        val total = contentRange.substringAfterLast('/', "").trim()
        return total.toLongOrNull() ?: -1L
    }

    companion object {
        private const val PROGRESS_INTERVAL_NS = 100_000_000L
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 30_000
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}

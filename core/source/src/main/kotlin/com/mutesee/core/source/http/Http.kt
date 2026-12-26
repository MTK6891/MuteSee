package com.mutesee.core.source.http

import com.mutesee.core.source.SourceException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.zip.GZIPInputStream

data class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val timeoutMs: Int = 15_000,
    /** Set false to read 3xx [HttpResponse.headers] Location instead of following it. */
    val followRedirects: Boolean = true,
)

data class HttpResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
)

interface HttpTransport {
    @Throws(SourceException::class)
    fun execute(request: HttpRequest): HttpResponse
}

/** Default transport backed by HttpURLConnection so the module stays dependency-free. */
class JvmHttpTransport : HttpTransport {
    override fun execute(request: HttpRequest): HttpResponse {
        val url = try {
            URL(request.url)
        } catch (e: Exception) {
            throw SourceException("Invalid URL: ${request.url}", code = "NETWORK", url = request.url, cause = e)
        }
        var connection: HttpURLConnection? = null
        try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = request.method
                connectTimeout = request.timeoutMs
                readTimeout = request.timeoutMs
                instanceFollowRedirects = request.followRedirects
                useCaches = false
                for ((k, v) in request.headers) setRequestProperty(k, v)
            }
            val body = request.body
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val rawStream: InputStream? = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = rawStream?.use { readAll(it, connection.contentEncoding) } ?: ByteArray(0)
            val responseHeaders = connection.headerFields
                .filterKeys { it != null }
                .mapValues { (_, values) -> values.joinToString(", ") }
            return HttpResponse(status, String(bytes, Charsets.UTF_8), responseHeaders)
        } catch (e: SocketTimeoutException) {
            throw SourceException("Request timeout: ${request.url}", code = "TIMEOUT", url = request.url, cause = e)
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException("Request failed: ${e.message}", code = "NETWORK", url = request.url, cause = e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun readAll(stream: InputStream, contentEncoding: String?): ByteArray {
        val input = if (contentEncoding?.contains("gzip", ignoreCase = true) == true) {
            GZIPInputStream(stream)
        } else {
            stream
        }
        input.use { ins ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }
}

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

data class JsonResponse(
    val status: Int,
    val text: String,
    val data: JsonElement?,
)

suspend fun fetchJson(transport: HttpTransport, request: HttpRequest): JsonResponse {
    val response = withContext(Dispatchers.IO) { transport.execute(request) }
    val text = response.body
    if (text.isBlank()) return JsonResponse(response.status, text, null)
    val parsed = try {
        json.parseToJsonElement(text)
    } catch (e: Exception) {
        throw SourceException(
            "Invalid JSON response (HTTP ${response.status})",
            code = "INVALID_JSON",
            status = response.status,
            url = request.url,
            cause = e,
        )
    }
    return JsonResponse(response.status, text, parsed)
}

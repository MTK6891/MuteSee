package com.mutesee.core.source.custom

import com.mutesee.core.source.QualityOption
import com.mutesee.core.source.ResolveResult
import com.mutesee.core.source.SearchResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.imports.formatSongDuration
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Escaping rules applied when substituting placeholders into a template. */
enum class TemplateMode { URL, HEADER, JSON, FORM }

/** Substitutes `{name}` placeholders with values from [vars]; unknown placeholders stay literal. */
object TemplateRenderer {
    private val PLACEHOLDER = Regex("\\{([A-Za-z_][A-Za-z0-9_.]*)\\}")

    fun render(template: String, vars: Map<String, String>, mode: TemplateMode): String =
        PLACEHOLDER.replace(template) { match ->
            val value = vars[match.groupValues[1]] ?: return@replace match.value
            when (mode) {
                TemplateMode.URL, TemplateMode.FORM -> encode(value)
                TemplateMode.HEADER -> value.replace("\r", "").replace("\n", "")
                TemplateMode.JSON -> escapeJson(value)
            }
        }

    /** Percent-encodes a value for URLs and form bodies (space becomes %20, not +). */
    fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Escapes a value for use inside a JSON string literal (quotes not added). */
    fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }
}

/**
 * Minimal JSON path evaluator for response mapping: dotted keys, `[index]` accessors, `$` for
 * the root and `|` separated alternatives where the first non-null value wins.
 */
object JsonPath {
    /** Resolves [path] against [root]; returns null when any segment is missing. */
    fun get(root: JsonElement, path: String): JsonElement? {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed == "$") return root
        for (alternative in trimmed.split('|')) {
            val value = resolveSingle(root, alternative.trim())
            if (value != null && value !is JsonNull) return value
        }
        return null
    }

    /** Text form of the value at [path] when it is a JSON primitive (numbers become digits). */
    fun string(root: JsonElement, path: String): String? = get(root, path)?.primitiveText()

    private fun resolveSingle(root: JsonElement, path: String): JsonElement? {
        if (path.isEmpty()) return null
        if (path == "$") return root
        var current: JsonElement = root
        for (segment in path.split('.')) {
            var name = segment
            var index: Int? = null
            val bracket = segment.indexOf('[')
            if (bracket >= 0) {
                name = segment.substring(0, bracket)
                val close = segment.indexOf(']', bracket)
                if (close < 0 || close != segment.length - 1) return null
                index = segment.substring(bracket + 1, close).toIntOrNull() ?: return null
            }
            if (name.isNotEmpty()) {
                val obj = current as? JsonObject ?: return null
                current = obj[name] ?: return null
            } else if (index == null) {
                return null
            }
            if (index != null) {
                val arr = current as? JsonArray ?: return null
                current = arr.getOrNull(index) ?: return null
            }
        }
        return current
    }
}

internal fun JsonElement.primitiveText(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

/** Executes a [CustomSourceConfig]'s search and resolve requests over [transport]. */
class CustomSourceClient(
    private val transport: HttpTransport,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {
    private val json = Json { isLenient = true }

    suspend fun search(config: CustomSourceConfig, keyword: String, page: Int): SearchResult {
        val vars = mapOf(
            "keyword" to keyword,
            "page" to page.toString(),
            "limit" to CustomSourceParser.DEFAULT_LIMIT.toString(),
        )
        val spec = config.search
        val root = request(config, spec.url, spec.method, spec.headers, spec.body, vars)
        val list = JsonPath.get(root, spec.listPath) as? JsonArray
            ?: throw SourceException(
                "listPath \"${spec.listPath}\" did not resolve to an array",
                code = "BAD_RESPONSE",
            )
        val qualities = config.levels.map { QualityOption(level = it.id, quality = it.name) }
        val items = list.mapNotNull { element -> parseSong(config, element, qualities) }
        return SearchResult(
            source = config.id,
            page = page,
            count = items.size,
            items = items,
            levels = config.levelIds(),
            method = "custom",
        )
    }

    suspend fun resolve(config: CustomSourceConfig, rid: String, level: String): ResolveResult {
        val vars = mapOf("rid" to rid, "level" to level)
        val spec = config.resolve
        val root = request(config, spec.url, spec.method, spec.headers, spec.body, vars)
        val url = JsonPath.string(root, spec.urlPath)?.trim().orEmpty()
        if (url.isEmpty()) {
            throw SourceException("urlPath \"${spec.urlPath}\" did not resolve to a URL", code = "BAD_RESPONSE")
        }
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            throw SourceException("Resolved URL is not http(s): ${url.take(80)}", code = "BAD_RESPONSE")
        }
        val declaredFormat = spec.formatPath.takeIf { it.isNotBlank() }
            ?.let { JsonPath.string(root, it) }?.trim().orEmpty()
        val format = declaredFormat.ifEmpty { formatFromUrl(url) }
        val headers = spec.headersPath.takeIf { it.isNotBlank() }
            ?.let { path -> (JsonPath.get(root, path) as? JsonObject) }
            ?.mapNotNull { (name, value) ->
                val text = value.primitiveText() ?: return@mapNotNull null
                if (text.isEmpty() || name.any { it == '\r' || it == '\n' || it == ':' }) null else name to text
            }
            ?.toMap()
            .orEmpty()
        val backupUrls = spec.backupUrlsPath.takeIf { it.isNotBlank() }
            ?.let { path -> JsonPath.get(root, path) as? JsonArray }
            ?.mapNotNull { it.primitiveText()?.takeIf { url -> url.isNotBlank() } }
            .orEmpty()
        return ResolveResult(
            source = config.id,
            rid = rid,
            level = level,
            url = url,
            backupUrls = backupUrls,
            headers = headers.takeIf { it.isNotEmpty() },
            format = format.ifEmpty { null },
            playbackMode = "direct",
            raw = root,
        )
    }

    private fun parseSong(
        config: CustomSourceConfig,
        element: JsonElement,
        qualities: List<QualityOption>,
    ): SongItem? {
        val obj = element as? JsonObject ?: return null
        val fields = config.search.fields
        val rid = JsonPath.string(obj, fields.rid)?.trim().orEmpty()
        val name = JsonPath.string(obj, fields.name)?.trim().orEmpty()
        if (rid.isEmpty() || name.isEmpty()) return null
        val artist = fields.artist.takeIf { it.isNotBlank() }
            ?.let { JsonPath.string(obj, it) }?.trim().orEmpty()
        val album = fields.album.takeIf { it.isNotBlank() }
            ?.let { JsonPath.string(obj, it) }?.trim().orEmpty()
        var cover = fields.cover.takeIf { it.isNotBlank() }
            ?.let { JsonPath.string(obj, it) }?.trim().orEmpty()
        if (cover.startsWith("//")) cover = "https:$cover"
        val seconds = fields.duration.takeIf { it.isNotBlank() }
            ?.let { parseDuration(JsonPath.get(obj, it)) }
        return SongItem(
            source = config.id,
            rid = rid,
            name = name,
            artist = artist,
            album = album,
            pic = cover,
            duration = formatSongDuration(seconds),
            durationSeconds = seconds,
            quality = qualities,
        )
    }

    private suspend fun request(
        config: CustomSourceConfig,
        urlTemplate: String,
        method: String,
        requestHeaders: Map<String, String>,
        bodyTemplate: String,
        vars: Map<String, String>,
    ): JsonElement {
        val url = TemplateRenderer.render(urlTemplate, vars, TemplateMode.URL)
        val headers = LinkedHashMap<String, String>()
        for ((name, value) in config.headers) {
            headers[name] = TemplateRenderer.render(value, vars, TemplateMode.HEADER)
        }
        for ((name, value) in requestHeaders) {
            headers[name] = TemplateRenderer.render(value, vars, TemplateMode.HEADER)
        }
        val upperMethod = method.uppercase(Locale.ROOT)
        val trimmedBody = bodyTemplate.trim()
        val body: String? = if (upperMethod == "POST" && trimmedBody.isNotEmpty()) {
            val mode = if (trimmedBody.startsWith("{") || trimmedBody.startsWith("[")) {
                TemplateMode.JSON
            } else {
                TemplateMode.FORM
            }
            TemplateRenderer.render(bodyTemplate, vars, mode)
        } else {
            null
        }
        if (body != null && headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
            headers["Content-Type"] = if (trimmedBody.startsWith("{") || trimmedBody.startsWith("[")) {
                "application/json"
            } else {
                "application/x-www-form-urlencoded"
            }
        }
        val response = try {
            withContext(Dispatchers.IO) {
                transport.execute(
                    HttpRequest(
                        url = url,
                        method = upperMethod,
                        headers = headers,
                        body = body,
                        timeoutMs = timeoutMs,
                    ),
                )
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            throw SourceException("Request failed: ${e.message}", code = "NETWORK", url = url, cause = e)
        }
        if (response.status !in 200..299) {
            val code = when (response.status) {
                401, 403 -> "AUTH"
                404 -> "NOT_FOUND"
                429 -> "RATE_LIMIT"
                in 500..599 -> "SERVER"
                else -> "HTTP_${response.status}"
            }
            throw SourceException(
                "Custom source HTTP ${response.status}",
                code = code,
                status = response.status,
                url = url,
            )
        }
        if (response.body.isBlank()) {
            throw SourceException("Empty response", code = "INVALID_JSON", status = response.status, url = url)
        }
        val parsed = try {
            json.parseToJsonElement(response.body)
        } catch (e: Exception) {
            throw SourceException("Response is not JSON", code = "INVALID_JSON", status = response.status, url = url, cause = e)
        }
        // Lenient parsing turns HTML error pages into bare strings; only JSON containers count.
        if (parsed !is JsonObject && parsed !is JsonArray) {
            throw SourceException("Response is not a JSON object or array", code = "INVALID_JSON", status = response.status, url = url)
        }
        return parsed
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 15_000

        internal fun parseDuration(element: JsonElement?): Double? {
            val text = element?.primitiveText()?.trim().orEmpty()
            if (text.isEmpty()) return null
            if (':' in text) {
                val parts = text.split(':')
                if (parts.size !in 2..3) return null
                val numbers = parts.map { it.toDoubleOrNull() ?: return null }
                val seconds = numbers.fold(0.0) { acc, value -> acc * 60 + value }
                return seconds.takeIf { it > 0.0 }
            }
            return text.toDoubleOrNull()?.takeIf { it > 0.0 }
        }

        internal fun formatFromUrl(url: String): String {
            val path = url.substringBefore('#').substringBefore('?').lowercase(Locale.ROOT)
            return when {
                path.endsWith(".flac") -> "flac"
                path.endsWith(".mp3") -> "mp3"
                path.endsWith(".m4a") || path.endsWith(".mp4") -> "m4a"
                path.endsWith(".ogg") || path.endsWith(".opus") -> "ogg"
                path.endsWith(".wav") -> "wav"
                path.endsWith(".aac") -> "aac"
                else -> ""
            }
        }
    }
}

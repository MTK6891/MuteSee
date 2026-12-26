package com.mutesee.core.source.custom

import com.mutesee.core.source.config.SourceConfig
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One selectable quality of a custom source, lowest to highest in config order. */
data class CustomSourceLevel(val id: String, val name: String)

/** Response field mapping for one item of a custom source's search list. */
data class CustomSourceFields(
    val rid: String = "",
    val name: String = "",
    val artist: String = "",
    val album: String = "",
    val cover: String = "",
    val duration: String = "",
)

data class CustomSearchSpec(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    val listPath: String = "$",
    val fields: CustomSourceFields,
)

data class CustomResolveSpec(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    val urlPath: String,
    val formatPath: String = "",
    val headersPath: String = "",
    val backupUrlsPath: String = "",
)

/** A user-imported declarative source (schema 1): search + direct-link resolve, nothing else. */
data class CustomSourceConfig(
    val schema: Int = 1,
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val levels: List<CustomSourceLevel>,
    val headers: Map<String, String> = emptyMap(),
    val search: CustomSearchSpec,
    val resolve: CustomResolveSpec,
) {
    fun levelIds(): List<String> = levels.map { it.id }

    fun levelLabels(): Map<String, String> = levels.associate { it.id to it.name }
}

/** One validation problem; [code] is localized by the app, [path] points into the JSON. */
data class CustomSourceIssue(
    val code: String,
    val path: String = "",
    val detail: String = "",
)

sealed interface CustomSourceParseResult {
    data class Valid(val config: CustomSourceConfig) : CustomSourceParseResult
    data class Invalid(val issues: List<CustomSourceIssue>) : CustomSourceParseResult
}

/**
 * Parses and validates a custom source JSON document. Never executes anything: URLs, headers
 * and bodies are templates with a fixed set of placeholders (see docs/CUSTOM_SOURCES.md).
 */
object CustomSourceParser {
    const val SUPPORTED_SCHEMA = 1
    const val MAX_JSON_CHARS = 65_536
    const val MAX_LEVELS = 8
    const val MAX_NAME_LENGTH = 32
    const val MAX_URL_LENGTH = 2048
    const val MAX_HEADER_LENGTH = 1024
    const val MAX_BODY_LENGTH = 8192
    const val MAX_HEADERS = 24
    const val MAX_LEVEL_NAME_LENGTH = 24
    const val MAX_PATH_LENGTH = 200
    const val DEFAULT_LIMIT = 30

    val ID_REGEX = Regex("^[a-z][a-z0-9_]{1,23}$")
    val LEVEL_ID_REGEX = Regex("^[a-z0-9][a-z0-9_]{0,23}$")
    private val PATH_SEGMENT = Regex("^[^\\s.\\[\\]]+(\\[[0-9]+\\])?$")

    /** Ids users may not take: built-in platforms and pseudo ids used by the app. */
    val RESERVED_IDS = setOf(
        "kw", "kg", "wy", "tx", "qs", "mg", "bili", "text", "all", "auto", "local", "custom", "import",
    )

    val SEARCH_PLACEHOLDERS = setOf("keyword", "page", "limit")
    val RESOLVE_PLACEHOLDERS = setOf("rid", "level")

    private val PLACEHOLDER = Regex("\\{([A-Za-z_][A-Za-z0-9_.]*)\\}")

    private val ROOT_KEYS = setOf(
        "schema", "id", "name", "description", "enabled", "levels", "headers", "search", "resolve",
    )
    private val SEARCH_KEYS = setOf("url", "method", "headers", "body", "listPath", "fields")
    private val FIELD_KEYS = setOf("rid", "name", "artist", "album", "cover", "duration")
    private val RESOLVE_KEYS = setOf(
        "url", "method", "headers", "body", "urlPath", "formatPath", "headersPath", "backupUrlsPath",
    )
    private val LEVEL_KEYS = setOf("id", "name")

    private val json = Json { isLenient = true }

    fun parse(jsonText: String): CustomSourceParseResult {
        val text = jsonText.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) return invalid(CustomSourceIssue("INVALID_JSON", detail = "empty"))
        if (text.length > MAX_JSON_CHARS) {
            return invalid(CustomSourceIssue("TOO_LARGE", detail = text.length.toString()))
        }
        val rootEl = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            return invalid(CustomSourceIssue("INVALID_JSON", detail = (e.message ?: "parse error").take(200)))
        }
        val root = rootEl as? JsonObject ?: return invalid(CustomSourceIssue("ROOT_NOT_OBJECT"))
        val issues = ArrayList<CustomSourceIssue>()

        // schema
        val schemaEl = root["schema"]
        if (schemaEl != null && schemaEl !is JsonNull) {
            val schema = (schemaEl as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
            if (schema == null) {
                issues += CustomSourceIssue("INVALID_TYPE", "schema", "number")
            } else if (schema != SUPPORTED_SCHEMA) {
                issues += CustomSourceIssue("UNSUPPORTED_SCHEMA", "schema", schema.toString())
            }
        }

        unknownKeys(root, ROOT_KEYS, "", issues)

        val id = readString(root, "id", "", issues, required = true)?.trim()
        if (!id.isNullOrEmpty()) {
            when {
                !ID_REGEX.matches(id) -> issues += CustomSourceIssue("INVALID_ID", "id", id)
                id in RESERVED_IDS -> issues += CustomSourceIssue("INVALID_ID", "id", id)
            }
        }
        val name = readString(root, "name", "", issues, required = true)?.trim()
        if (name != null && name.isNotEmpty()) {
            if (name.length > MAX_NAME_LENGTH) issues += CustomSourceIssue("INVALID_NAME", "name")
            if (name.any { it == '\n' || it == '\r' }) issues += CustomSourceIssue("INVALID_NAME", "name")
        }
        val enabled = when (val el = root["enabled"]) {
            null, is JsonNull -> true
            is JsonPrimitive -> when (el.content.lowercase(Locale.ROOT)) {
                "true" -> true
                "false" -> false
                else -> {
                    issues += CustomSourceIssue("INVALID_TYPE", "enabled", "boolean")
                    true
                }
            }
            else -> {
                issues += CustomSourceIssue("INVALID_TYPE", "enabled", "boolean")
                true
            }
        }
        val headers = readStringMap(root, "headers", "", issues)
        // Top-level headers are sent with every request, so they stay static.
        checkHeaderPlaceholders(headers, emptySet(), "headers", issues)

        val levels = parseLevels(root["levels"], issues)

        val search = parseSearch(root["search"], issues)
        val resolve = parseResolve(root["resolve"], issues)

        if (issues.isNotEmpty()) return CustomSourceParseResult.Invalid(issues)
        val finalId = id ?: return invalid(CustomSourceIssue("MISSING_FIELD", "id"))
        val finalName = name ?: return invalid(CustomSourceIssue("MISSING_FIELD", "name"))
        val finalSearch = search ?: return invalid(CustomSourceIssue("MISSING_FIELD", "search"))
        val finalResolve = resolve ?: return invalid(CustomSourceIssue("MISSING_FIELD", "resolve"))
        return CustomSourceParseResult.Valid(
            CustomSourceConfig(
                schema = SUPPORTED_SCHEMA,
                id = finalId,
                name = finalName,
                enabled = enabled,
                levels = levels,
                headers = headers,
                search = finalSearch,
                resolve = finalResolve,
            ),
        )
    }

    /** Convenience for loading stored configs; null when the text is no longer valid. */
    fun parseConfigOrNull(jsonText: String): CustomSourceConfig? =
        (parse(jsonText) as? CustomSourceParseResult.Valid)?.config

    private fun invalid(issue: CustomSourceIssue) = CustomSourceParseResult.Invalid(listOf(issue))

    // ---- levels ----

    private fun parseLevels(el: JsonElement?, issues: MutableList<CustomSourceIssue>): List<CustomSourceLevel> {
        if (el == null || el is JsonNull) {
            issues += CustomSourceIssue("MISSING_FIELD", "levels")
            return emptyList()
        }
        if (el !is JsonArray) {
            issues += CustomSourceIssue("INVALID_TYPE", "levels", "array")
            return emptyList()
        }
        if (el.isEmpty()) issues += CustomSourceIssue("INVALID_LEVELS", "levels", "empty")
        if (el.size > MAX_LEVELS) issues += CustomSourceIssue("INVALID_LEVELS", "levels", "too_many")
        val out = ArrayList<CustomSourceLevel>()
        val seen = HashSet<String>()
        el.forEachIndexed { index, item ->
            val p = "levels[$index]"
            val id: String?
            var levelName: String? = null
            when (item) {
                is JsonPrimitive -> {
                    id = if (item is JsonNull) null else item.content.trim()
                    if (id == null) issues += CustomSourceIssue("INVALID_TYPE", p, "string")
                }
                is JsonObject -> {
                    unknownKeys(item, LEVEL_KEYS, "$p.", issues)
                    id = readString(item, "id", p, issues, required = true)?.trim()
                    levelName = readString(item, "name", p, issues)?.trim()
                }
                else -> {
                    issues += CustomSourceIssue("INVALID_TYPE", p, "string|object")
                    id = null
                }
            }
            if (id == null) return@forEachIndexed
            if (!LEVEL_ID_REGEX.matches(id)) {
                issues += CustomSourceIssue("INVALID_LEVELS", "$p.id", id)
                return@forEachIndexed
            }
            if (!seen.add(id)) {
                issues += CustomSourceIssue("INVALID_LEVELS", "$p.id", "duplicate:$id")
                return@forEachIndexed
            }
            val label = levelName?.takeIf { it.isNotEmpty() }
                ?: SourceConfig.LEVEL_LABELS[id]
                ?: id
            if (label.length > MAX_LEVEL_NAME_LENGTH) {
                issues += CustomSourceIssue("INVALID_LEVELS", "$p.name", "too_long")
            }
            out += CustomSourceLevel(id = id, name = label)
        }
        return out
    }

    // ---- search ----

    private fun parseSearch(el: JsonElement?, issues: MutableList<CustomSourceIssue>): CustomSearchSpec? {
        if (el == null || el is JsonNull) {
            issues += CustomSourceIssue("MISSING_FIELD", "search")
            return null
        }
        if (el !is JsonObject) {
            issues += CustomSourceIssue("INVALID_TYPE", "search", "object")
            return null
        }
        unknownKeys(el, SEARCH_KEYS, "search.", issues)
        val url = readString(el, "url", "search", issues, required = true)?.trim()
        if (!url.isNullOrEmpty()) {
            validateUrl(url, "search.url", issues)
            checkPlaceholders(url, SEARCH_PLACEHOLDERS, "search.url", issues)
        }
        val method = readMethod(el, "search", issues)
        val headers = readStringMap(el, "headers", "search", issues)
        checkHeaderPlaceholders(headers, SEARCH_PLACEHOLDERS, "search.headers", issues)
        val body = readString(el, "body", "search", issues, maxLength = MAX_BODY_LENGTH) ?: ""
        if (method == "GET" && body.isNotBlank()) issues += CustomSourceIssue("BODY_NOT_ALLOWED", "search.body")

        val hasKeyword = url?.contains("{keyword}") == true || body.contains("{keyword}")
        if (!url.isNullOrEmpty() && !hasKeyword) {
            issues += CustomSourceIssue("MISSING_KEYWORD_PLACEHOLDER", "search")
        }

        var listPath = "$"
        val listPathRaw = readString(el, "listPath", "search", issues)
        if (listPathRaw != null) {
            if (listPathRaw.isBlank()) issues += CustomSourceIssue("MISSING_FIELD", "search.listPath")
            else listPath = validatePath(listPathRaw.trim(), "search.listPath", issues)
        }

        val fields = parseFields(el["fields"], issues)
        if (url.isNullOrEmpty() || fields == null) return null
        return CustomSearchSpec(
            url = url,
            method = method,
            headers = headers,
            body = body,
            listPath = listPath,
            fields = fields,
        )
    }

    private fun parseFields(el: JsonElement?, issues: MutableList<CustomSourceIssue>): CustomSourceFields? {
        if (el == null || el is JsonNull) {
            issues += CustomSourceIssue("MISSING_FIELD", "search.fields")
            return null
        }
        if (el !is JsonObject) {
            issues += CustomSourceIssue("INVALID_TYPE", "search.fields", "object")
            return null
        }
        unknownKeys(el, FIELD_KEYS, "search.fields.", issues)
        val rid = readPathField(el, "rid", required = true, issues)
        val name = readPathField(el, "name", required = true, issues)
        val artist = readPathField(el, "artist", required = false, issues).orEmpty()
        val album = readPathField(el, "album", required = false, issues).orEmpty()
        val cover = readPathField(el, "cover", required = false, issues).orEmpty()
        val duration = readPathField(el, "duration", required = false, issues).orEmpty()
        if (rid == null || name == null) return null
        return CustomSourceFields(
            rid = rid,
            name = name,
            artist = artist,
            album = album,
            cover = cover,
            duration = duration,
        )
    }

    private fun readPathField(
        obj: JsonObject,
        key: String,
        required: Boolean,
        issues: MutableList<CustomSourceIssue>,
    ): String? {
        val p = "search.fields.$key"
        val raw = readString(obj, key, "search.fields", issues, required = required) ?: return null
        if (raw.isBlank()) {
            if (required) issues += CustomSourceIssue("MISSING_FIELD", p)
            return null
        }
        return validatePath(raw.trim(), p, issues)
    }

    // ---- resolve ----

    private fun parseResolve(el: JsonElement?, issues: MutableList<CustomSourceIssue>): CustomResolveSpec? {
        if (el == null || el is JsonNull) {
            issues += CustomSourceIssue("MISSING_FIELD", "resolve")
            return null
        }
        if (el !is JsonObject) {
            issues += CustomSourceIssue("INVALID_TYPE", "resolve", "object")
            return null
        }
        unknownKeys(el, RESOLVE_KEYS, "resolve.", issues)
        val url = readString(el, "url", "resolve", issues, required = true)?.trim()
        if (!url.isNullOrEmpty()) {
            validateUrl(url, "resolve.url", issues)
            checkPlaceholders(url, RESOLVE_PLACEHOLDERS, "resolve.url", issues)
            if (!url.contains("{rid}")) issues += CustomSourceIssue("MISSING_RID_PLACEHOLDER", "resolve.url")
        }
        val method = readMethod(el, "resolve", issues)
        val headers = readStringMap(el, "headers", "resolve", issues)
        checkHeaderPlaceholders(headers, RESOLVE_PLACEHOLDERS, "resolve.headers", issues)
        val body = readString(el, "body", "resolve", issues, maxLength = MAX_BODY_LENGTH) ?: ""
        if (method == "GET" && body.isNotBlank()) issues += CustomSourceIssue("BODY_NOT_ALLOWED", "resolve.body")

        val urlPathRaw = readString(el, "urlPath", "resolve", issues, required = true)
        val urlPath = when {
            urlPathRaw == null -> null
            urlPathRaw.isBlank() -> {
                issues += CustomSourceIssue("MISSING_FIELD", "resolve.urlPath")
                null
            }
            else -> validatePath(urlPathRaw.trim(), "resolve.urlPath", issues)
        }
        val formatPath = readOptionalPath(el, "formatPath", issues)
        val headersPath = readOptionalPath(el, "headersPath", issues)
        val backupUrlsPath = readOptionalPath(el, "backupUrlsPath", issues)
        if (url.isNullOrEmpty() || urlPath == null) return null
        return CustomResolveSpec(
            url = url,
            method = method,
            headers = headers,
            body = body,
            urlPath = urlPath,
            formatPath = formatPath,
            headersPath = headersPath,
            backupUrlsPath = backupUrlsPath,
        )
    }

    private fun readOptionalPath(obj: JsonObject, key: String, issues: MutableList<CustomSourceIssue>): String {
        val raw = readString(obj, key, "resolve", issues) ?: return ""
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return validatePath(trimmed, "resolve.$key", issues)
    }

    // ---- shared readers ----

    private fun unknownKeys(obj: JsonObject, allowed: Set<String>, prefix: String, issues: MutableList<CustomSourceIssue>) {
        for (key in obj.keys) {
            if (key !in allowed) issues += CustomSourceIssue("UNKNOWN_FIELD", prefix + key)
        }
    }

    private fun readString(
        obj: JsonObject,
        key: String,
        prefix: String,
        issues: MutableList<CustomSourceIssue>,
        required: Boolean = false,
        maxLength: Int? = null,
    ): String? {
        val p = if (prefix.isEmpty()) key else "$prefix.$key"
        val el = obj[key]
        if (el == null || el is JsonNull) {
            if (required) issues += CustomSourceIssue("MISSING_FIELD", p)
            return null
        }
        val text = primitiveText(el)
        if (text == null) {
            issues += CustomSourceIssue("INVALID_TYPE", p, "string")
            return null
        }
        if (required && text.isBlank()) {
            issues += CustomSourceIssue("MISSING_FIELD", p)
            return null
        }
        if (maxLength != null && text.length > maxLength) {
            issues += CustomSourceIssue("TOO_LARGE", p, maxLength.toString())
            return null
        }
        return text
    }

    private fun readMethod(obj: JsonObject, prefix: String, issues: MutableList<CustomSourceIssue>): String {
        val raw = readString(obj, "method", prefix, issues)?.trim()
        if (raw.isNullOrEmpty()) return "GET"
        val method = raw.uppercase(Locale.ROOT)
        if (method != "GET" && method != "POST") {
            issues += CustomSourceIssue("INVALID_METHOD", "$prefix.method", raw)
            return "GET"
        }
        return method
    }

    private fun readStringMap(
        obj: JsonObject,
        key: String,
        prefix: String,
        issues: MutableList<CustomSourceIssue>,
    ): Map<String, String> {
        val p = if (prefix.isEmpty()) key else "$prefix.$key"
        val el = obj[key]
        if (el == null || el is JsonNull) return emptyMap()
        if (el !is JsonObject) {
            issues += CustomSourceIssue("INVALID_TYPE", p, "object")
            return emptyMap()
        }
        if (el.size > MAX_HEADERS) issues += CustomSourceIssue("TOO_LARGE", p, MAX_HEADERS.toString())
        val out = LinkedHashMap<String, String>()
        for ((name, value) in el) {
            val hp = "$p.$name"
            if (name.isBlank() || name.any { it == ':' || it == '\r' || it == '\n' || it.isWhitespace() }) {
                issues += CustomSourceIssue("INVALID_HEADER", hp)
                continue
            }
            val text = primitiveText(value)
            if (text == null) {
                issues += CustomSourceIssue("INVALID_TYPE", hp, "string")
                continue
            }
            if (text.length > MAX_HEADER_LENGTH) {
                issues += CustomSourceIssue("TOO_LARGE", hp, MAX_HEADER_LENGTH.toString())
                continue
            }
            if (text.any { it == '\r' || it == '\n' }) {
                issues += CustomSourceIssue("INVALID_HEADER", hp)
                continue
            }
            out[name] = text
        }
        return out
    }

    private fun validateUrl(url: String, p: String, issues: MutableList<CustomSourceIssue>) {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            issues += CustomSourceIssue("INVALID_URL", p)
        }
        if (url.any { it.isWhitespace() }) issues += CustomSourceIssue("INVALID_URL", p)
        if (url.length > MAX_URL_LENGTH) issues += CustomSourceIssue("TOO_LARGE", p, MAX_URL_LENGTH.toString())
    }

    private fun checkPlaceholders(
        template: String,
        allowed: Set<String>,
        p: String,
        issues: MutableList<CustomSourceIssue>,
    ) {
        for (match in PLACEHOLDER.findAll(template)) {
            val name = match.groupValues[1]
            if (name !in allowed) issues += CustomSourceIssue("UNKNOWN_PLACEHOLDER", p, name)
        }
    }

    private fun checkHeaderPlaceholders(
        headers: Map<String, String>,
        allowed: Set<String>,
        p: String,
        issues: MutableList<CustomSourceIssue>,
    ) {
        for ((name, value) in headers) {
            for (match in PLACEHOLDER.findAll(value)) {
                val placeholder = match.groupValues[1]
                if (placeholder !in allowed) {
                    issues += CustomSourceIssue("UNKNOWN_PLACEHOLDER", "$p.$name", placeholder)
                }
            }
        }
    }

    private fun validatePath(raw: String, p: String, issues: MutableList<CustomSourceIssue>): String {
        if (raw == "$") return raw
        val alternatives = raw.split('|').map { it.trim() }
        val bad = raw.isEmpty() || raw.length > MAX_PATH_LENGTH || alternatives.any { alternative ->
            alternative.isEmpty() || alternative == "$" && alternatives.size > 1 ||
                alternative.split('.').any { it.isEmpty() || !PATH_SEGMENT.matches(it) }
        }
        if (bad) issues += CustomSourceIssue("INVALID_PATH", p, raw.take(60))
        return raw
    }

    private fun primitiveText(el: JsonElement): String? =
        (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
}

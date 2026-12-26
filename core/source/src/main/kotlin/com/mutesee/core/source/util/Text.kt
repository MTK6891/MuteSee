package com.mutesee.core.source.util

import com.mutesee.core.source.SourceException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Encodes like JavaScript encodeURIComponent (RFC 3986). */
fun encodeUriComponent(value: String): String {
    val bytes = value.toByteArray(Charsets.UTF_8)
    val sb = StringBuilder(bytes.size * 2)
    val hex = "0123456789ABCDEF"
    for (b in bytes) {
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-_.!~*'()") {
            sb.append(ch)
        } else {
            sb.append('%')
            sb.append(hex[c shr 4])
            sb.append(hex[c and 15])
        }
    }
    return sb.toString()
}

fun md5Hex(text: String): String = digestHex("MD5", text.toByteArray(Charsets.UTF_8))

fun sha256Hex(text: String): String = digestHex("SHA-256", text.toByteArray(Charsets.UTF_8))

fun hmacSha256Hex(secret: String, text: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    return mac.doFinal(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

private fun digestHex(algorithm: String, bytes: ByteArray): String =
    MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }

private val entityRegex = Regex("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")

fun decodeHtmlEntities(input: String): String {
    if ('&' !in input) return input
    return entityRegex.replace(input) { m ->
        when (val token = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "nbsp" -> " "
            else -> when {
                token.startsWith("#x") || token.startsWith("#X") ->
                    token.substring(2).toIntOrNull(16)?.let { codePoint(it) } ?: m.value
                token.startsWith("#") ->
                    token.substring(1).toIntOrNull()?.let { codePoint(it) } ?: m.value
                else -> m.value
            }
        }
    }
}

private fun codePoint(cp: Int): String =
    if (cp in 0..0x10FFFF) String(Character.toChars(cp)) else ""

fun stripHtml(input: String): String = decodeHtmlEntities(input.replace(Regex("<[^>]*>"), "")).trim()

fun formatDuration(seconds: Double?): String {
    val raw = seconds ?: 0.0
    val s = Math.max(0L, Math.round(raw))
    val m = s / 60
    return "$m:${(s % 60).toString().padStart(2, '0')}"
}

fun parseClockDuration(text: String?): Long {
    if (text.isNullOrBlank()) return 0
    val parts = text.split(':').map { it.trim().toLongOrNull() ?: 0L }
    return parts.fold(0L) { acc, v -> acc * 60 + v }
}

fun formatBytes(n: Double): String {
    if (n <= 0.0) return "未知大小"
    val units = arrayOf("B", "KB", "MB", "GB")
    var i = 0
    var x = n
    while (x >= 1024 && i < units.size - 1) {
        x /= 1024
        i++
    }
    return String.format(Locale.US, "%.2f %s", x, units[i])
}

// ---- JSON helpers ----

fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

fun JsonElement?.primitiveContent(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

fun JsonObject?.str(key: String): String = this?.get(key)?.primitiveContent() ?: ""

fun JsonObject?.strOrNull(key: String): String? = this?.get(key)?.primitiveContent()

fun JsonObject?.num(key: String): Double? =
    this?.get(key)?.primitiveContent()?.toDoubleOrNull()

fun JsonObject?.long(key: String): Long? =
    this?.get(key)?.primitiveContent()?.toDoubleOrNull()?.let { Math.round(it) }

fun JsonObject?.int(key: String): Int? =
    this?.get(key)?.primitiveContent()?.toDoubleOrNull()?.toInt()

fun JsonObject?.bool(key: String): Boolean? =
    this?.get(key)?.let { el ->
        when (val c = el.primitiveContent()) {
            "true" -> true
            "false" -> false
            else -> if (c == null) null else (el is JsonPrimitive && el !is JsonNull)
        }
    }

fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

fun JsonObject?.arr(key: String): JsonArray? = this?.get(key) as? JsonArray

fun JsonObject?.has(key: String): Boolean = this?.containsKey(key) == true

fun JsonObject?.toJsonStringOrNull(): String? = this?.takeIf { it.isNotEmpty() }?.toString()

internal fun requireJsonObject(value: JsonElement?, context: String): JsonObject = value.asObject()
    ?: throw SourceException("Invalid JSON response: $context", code = "INVALID_JSON")

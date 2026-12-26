package com.mutesee.core.source.config

import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Runtime configuration for the built-in gateway-backed platforms (Kuwo, Kugou, NetEase,
 * QQ, Qishui, Migu). The public build ships with empty defaults; a user-imported encrypted
 * config fills these values at runtime so the APK never needs to be rebuilt when the
 * upstream gateway changes.
 */
data class GatewayConfig(
    val baseUrls: List<String> = emptyList(),
    val signSecret: String = "",
    val appId: String = SourceConfig.GATEWAY_APP_ID,
    val appVersion: String = SourceConfig.GATEWAY_APP_VERSION,
    val versionCode: String = SourceConfig.GATEWAY_VERSION_CODE,
    val packageName: String = SourceConfig.GATEWAY_PACKAGE,
    val resolvePath: String = SourceConfig.GATEWAY_RESOLVE_PATH,
    val txProxyBaseUrl: String = "",
    val qsProxyBaseUrl: String = "",
    val mgSignSalt: String = "",
    val mgDeviceId: String = "",
    val kid: String = "",
) {
    /** True when the gateway address list and signing secret are both present. */
    val gatewayReady: Boolean get() = signSecret.isNotBlank() && baseUrls.isNotEmpty()
}

/** Process-wide holder of the active [GatewayConfig]; read dynamically by the source engine. */
object GatewayConfigHolder {
    @Volatile
    private var current: GatewayConfig = GatewayConfig()

    fun get(): GatewayConfig = current

    fun set(config: GatewayConfig) {
        current = config
    }

    fun clear() {
        current = GatewayConfig()
    }
}

/** One validation problem; [code] is localized by the UI, [path] points into the JSON. */
data class GatewayConfigIssue(
    val code: String,
    val path: String = "",
    val detail: String = "",
)

sealed interface GatewayConfigParseResult {
    data class Valid(val config: GatewayConfig) : GatewayConfigParseResult
    data class Invalid(val issues: List<GatewayConfigIssue>) : GatewayConfigParseResult
}

/**
 * AES-256 keys used by encrypted gateway config envelopes. Each key is stored masked and
 * split into chunks, restored only at decrypt time. Keys are versioned by `kid` so a new
 * key can be added later without breaking older files.
 */
internal object GatewayConfigKeys {
    private val V1_PARTS = listOf(
        "dc4620e732bb44b3",
        "55016993c1a0eb1d",
        "84ebd725091c7746",
        "20d50f07c49fcbc3",
    )
    private const val SEED = 0x5B
    private const val STEP = 31

    fun keyFor(kid: String): ByteArray? {
        val hex = when (kid) {
            "v1" -> V1_PARTS.joinToString("")
            else -> return null
        }
        val masked = ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        return ByteArray(masked.size) { i ->
            (masked[i].toInt() xor ((i * STEP + SEED) and 0xFF)).toByte()
        }
    }
}

/** Minimal Base64 codec so the source module stays free of Android-only APIs. */
internal object GatewayBase64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun decode(input: String): ByteArray? {
        val s = input.trim().trimEnd('=')
        if (s.isEmpty() || s.length % 4 == 1) return null
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in s) {
            if (c == '\n' || c == '\r' || c == ' ' || c == '\t') continue
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            sb.append(ALPHABET[b0 shr 2])
            sb.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 shr 4)])
            sb.append(if (i + 1 < bytes.size) ALPHABET[((b1 and 0x0F) shl 2) or (b2 shr 6)] else '=')
            sb.append(if (i + 2 < bytes.size) ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }
}

/**
 * Parses the plaintext gateway config that is carried inside an encrypted envelope.
 * Format: `{"schema":1,"kind":"mutesee_gateway","gateway":{...},"proxies":{...},"migu":{...}}`.
 */
object GatewayConfigParser {
    const val SUPPORTED_SCHEMA = 1
    const val PLAIN_KIND = "mutesee_gateway"
    const val MAX_JSON_CHARS = 65_536
    const val MAX_URLS = 16
    private const val MAX_URL_LENGTH = 2048

    private val json = Json { isLenient = true }
    private val ROOT_KEYS = setOf("schema", "kind", "name", "description", "gateway", "proxies", "migu")
    private val GATEWAY_KEYS = setOf("baseUrls", "signSecret", "appId", "appVersion", "versionCode", "package", "resolvePath")
    private val PROXY_KEYS = setOf("tx", "qs")
    private val MIGU_KEYS = setOf("signSalt", "deviceId")

    fun parse(jsonText: String): GatewayConfigParseResult {
        val text = jsonText.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) return invalid("INVALID_JSON", detail = "empty")
        if (text.length > MAX_JSON_CHARS) return invalid("TOO_LARGE", detail = text.length.toString())
        val rootEl = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            return invalid("INVALID_JSON", detail = (e.message ?: "parse error").take(120))
        }
        val root = rootEl as? JsonObject ?: return invalid("ROOT_NOT_OBJECT")
        val issues = ArrayList<GatewayConfigIssue>()

        val schemaEl = root["schema"]
        if (schemaEl != null && schemaEl !is JsonNull) {
            val schema = (schemaEl as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.toIntOrNull()
            if (schema == null) issues += GatewayConfigIssue("INVALID_TYPE", "schema", "number")
            else if (schema != SUPPORTED_SCHEMA) issues += GatewayConfigIssue("UNSUPPORTED_SCHEMA", "schema", schema.toString())
        }
        val kind = primitiveString(root["kind"])
        if (kind != null && kind.isNotBlank() && kind.trim() != PLAIN_KIND) {
            issues += GatewayConfigIssue("WRONG_KIND", "kind", kind.trim())
        }
        for (key in root.keys) if (key !in ROOT_KEYS) issues += GatewayConfigIssue("UNKNOWN_FIELD", key)
        for (key in listOf("name", "description")) {
            val el = root[key]
            if (el != null && el !is JsonNull && primitiveString(el) == null) {
                issues += GatewayConfigIssue("INVALID_TYPE", key, "string")
            }
        }

        var baseUrls: List<String> = emptyList()
        var signSecret = ""
        var appId = SourceConfig.GATEWAY_APP_ID
        var appVersion = SourceConfig.GATEWAY_APP_VERSION
        var versionCode = SourceConfig.GATEWAY_VERSION_CODE
        var packageName = SourceConfig.GATEWAY_PACKAGE
        var resolvePath = SourceConfig.GATEWAY_RESOLVE_PATH

        val gwEl = root["gateway"]
        if (gwEl == null || gwEl is JsonNull) {
            issues += GatewayConfigIssue("MISSING_FIELD", "gateway")
        } else if (gwEl !is JsonObject) {
            issues += GatewayConfigIssue("INVALID_TYPE", "gateway", "object")
        } else {
            for (key in gwEl.keys) if (key !in GATEWAY_KEYS) issues += GatewayConfigIssue("UNKNOWN_FIELD", "gateway.$key")
            baseUrls = parseBaseUrls(gwEl["baseUrls"], issues)
            signSecret = requiredString(gwEl, "signSecret", "gateway", issues)
            appId = optionalString(gwEl, "appId", "gateway", appId, issues)
            appVersion = optionalString(gwEl, "appVersion", "gateway", appVersion, issues)
            versionCode = optionalString(gwEl, "versionCode", "gateway", versionCode, issues)
            packageName = optionalString(gwEl, "package", "gateway", packageName, issues)
            val path = optionalString(gwEl, "resolvePath", "gateway", resolvePath, issues)
            if (path.isNotEmpty()) {
                if (!path.startsWith("/") || path.any { it.isWhitespace() }) {
                    issues += GatewayConfigIssue("INVALID_URL", "gateway.resolvePath", path.take(80))
                } else {
                    resolvePath = path
                }
            }
        }

        var txProxy = ""
        var qsProxy = ""
        val proxiesEl = root["proxies"]
        if (proxiesEl != null && proxiesEl !is JsonNull) {
            if (proxiesEl !is JsonObject) {
                issues += GatewayConfigIssue("INVALID_TYPE", "proxies", "object")
            } else {
                for (key in proxiesEl.keys) if (key !in PROXY_KEYS) issues += GatewayConfigIssue("UNKNOWN_FIELD", "proxies.$key")
                txProxy = optionalUrl(proxiesEl, "tx", "proxies", issues)
                qsProxy = optionalUrl(proxiesEl, "qs", "proxies", issues)
            }
        }

        var mgSalt = ""
        var mgDevice = ""
        val miguEl = root["migu"]
        if (miguEl != null && miguEl !is JsonNull) {
            if (miguEl !is JsonObject) {
                issues += GatewayConfigIssue("INVALID_TYPE", "migu", "object")
            } else {
                for (key in miguEl.keys) if (key !in MIGU_KEYS) issues += GatewayConfigIssue("UNKNOWN_FIELD", "migu.$key")
                mgSalt = optionalString(miguEl, "signSalt", "migu", "", issues)
                mgDevice = optionalString(miguEl, "deviceId", "migu", "", issues)
            }
        }

        if (issues.isNotEmpty()) return GatewayConfigParseResult.Invalid(issues)
        return GatewayConfigParseResult.Valid(
            GatewayConfig(
                baseUrls = baseUrls,
                signSecret = signSecret,
                appId = appId,
                appVersion = appVersion,
                versionCode = versionCode,
                packageName = packageName,
                resolvePath = resolvePath,
                txProxyBaseUrl = txProxy,
                qsProxyBaseUrl = qsProxy,
                mgSignSalt = mgSalt,
                mgDeviceId = mgDevice,
            ),
        )
    }

    private fun invalid(code: String, path: String = "", detail: String = "") =
        GatewayConfigParseResult.Invalid(listOf(GatewayConfigIssue(code, path, detail)))

    private fun primitiveString(el: Any?): String? =
        (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun isHttpUrl(s: String): Boolean =
        (s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)) &&
            s.none { it.isWhitespace() }

    private fun parseBaseUrls(el: Any?, issues: MutableList<GatewayConfigIssue>): List<String> {
        if (el == null || el is JsonNull) {
            issues += GatewayConfigIssue("MISSING_FIELD", "gateway.baseUrls")
            return emptyList()
        }
        if (el !is JsonArray) {
            issues += GatewayConfigIssue("INVALID_TYPE", "gateway.baseUrls", "array")
            return emptyList()
        }
        if (el.isEmpty()) {
            issues += GatewayConfigIssue("MISSING_FIELD", "gateway.baseUrls")
            return emptyList()
        }
        if (el.size > MAX_URLS) issues += GatewayConfigIssue("TOO_LARGE", "gateway.baseUrls", MAX_URLS.toString())
        val out = ArrayList<String>()
        el.forEachIndexed { index, item ->
            val p = "gateway.baseUrls[$index]"
            val s = primitiveString(item)?.trim()
            when {
                s == null -> issues += GatewayConfigIssue("INVALID_TYPE", p, "string")
                s.isEmpty() -> issues += GatewayConfigIssue("MISSING_FIELD", p)
                !isHttpUrl(s) || s.length > MAX_URL_LENGTH -> issues += GatewayConfigIssue("INVALID_URL", p, s.take(80))
                else -> out += s.trimEnd('/')
            }
        }
        return out
    }

    private fun requiredString(obj: JsonObject, key: String, prefix: String, issues: MutableList<GatewayConfigIssue>): String {
        val p = "$prefix.$key"
        val el = obj[key]
        if (el == null || el is JsonNull) {
            issues += GatewayConfigIssue("MISSING_FIELD", p)
            return ""
        }
        val s = primitiveString(el)
        if (s == null) {
            issues += GatewayConfigIssue("INVALID_TYPE", p, "string")
            return ""
        }
        val t = s.trim()
        if (t.isEmpty()) {
            issues += GatewayConfigIssue("MISSING_FIELD", p)
            return ""
        }
        return t
    }

    private fun optionalString(
        obj: JsonObject,
        key: String,
        prefix: String,
        default: String,
        issues: MutableList<GatewayConfigIssue>,
    ): String {
        val el = obj[key] ?: return default
        if (el is JsonNull) return default
        val s = primitiveString(el)
        if (s == null) {
            issues += GatewayConfigIssue("INVALID_TYPE", "$prefix.$key", "string")
            return default
        }
        val t = s.trim()
        return if (t.isEmpty()) default else t
    }

    private fun optionalUrl(
        obj: JsonObject,
        key: String,
        prefix: String,
        issues: MutableList<GatewayConfigIssue>,
    ): String {
        val p = "$prefix.$key"
        val el = obj[key] ?: return ""
        if (el is JsonNull) return ""
        val s = primitiveString(el)
        if (s == null) {
            issues += GatewayConfigIssue("INVALID_TYPE", p, "string")
            return ""
        }
        val t = s.trim()
        if (t.isEmpty()) return ""
        if (!isHttpUrl(t) || t.length > MAX_URL_LENGTH) {
            issues += GatewayConfigIssue("INVALID_URL", p, t.take(80))
            return ""
        }
        return t.trimEnd('/')
    }
}

/**
 * Decodes an encrypted gateway config envelope:
 * `{"schema":1,"kind":"mutesee_gateway_enc","kid":"v1","iv":"<base64>","data":"<base64>"}`.
 * The payload is AES-256-GCM encrypted with `kid` as additional authenticated data; the
 * ciphertext carries its 16-byte authentication tag, so any tampering fails closed.
 */
object GatewayConfigCodec {
    const val KIND = "mutesee_gateway_enc"
    const val SUPPORTED_SCHEMA = 1
    const val MAX_JSON_CHARS = 65_536
    private const val GCM_TAG_BITS = 128
    private const val IV_LENGTH = 12
    private const val TAG_LENGTH = 16
    private val ENVELOPE_KEYS = setOf("schema", "kind", "kid", "iv", "data")
    private val json = Json { isLenient = true }

    fun decode(jsonText: String): GatewayConfigParseResult {
        val text = jsonText.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) return invalid("INVALID_JSON", detail = "empty")
        if (text.length > MAX_JSON_CHARS) return invalid("TOO_LARGE", detail = text.length.toString())
        val rootEl = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            return invalid("INVALID_JSON", detail = (e.message ?: "parse error").take(120))
        }
        val obj = rootEl as? JsonObject ?: return invalid("ROOT_NOT_OBJECT")
        val issues = ArrayList<GatewayConfigIssue>()

        val schemaEl = obj["schema"]
        if (schemaEl != null && schemaEl !is JsonNull) {
            val schema = (schemaEl as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.toIntOrNull()
            if (schema == null) issues += GatewayConfigIssue("INVALID_TYPE", "schema", "number")
            else if (schema != SUPPORTED_SCHEMA) issues += GatewayConfigIssue("UNSUPPORTED_SCHEMA", "schema", schema.toString())
        }
        val kind = primitive(obj["kind"])
        if (kind == null) {
            issues += GatewayConfigIssue("WRONG_KIND", "kind", "")
        } else if (kind.trim() != KIND) {
            issues += GatewayConfigIssue("WRONG_KIND", "kind", kind.trim())
        }
        for (key in obj.keys) if (key !in ENVELOPE_KEYS) issues += GatewayConfigIssue("UNKNOWN_FIELD", key)
        val kid = primitive(obj["kid"])?.trim()
        val ivText = primitive(obj["iv"])?.trim()
        val dataText = primitive(obj["data"])?.trim()
        if (kid.isNullOrEmpty()) issues += GatewayConfigIssue("MISSING_FIELD", "kid")
        if (ivText.isNullOrEmpty()) issues += GatewayConfigIssue("MISSING_FIELD", "iv")
        if (dataText.isNullOrEmpty()) issues += GatewayConfigIssue("MISSING_FIELD", "data")
        if (issues.isNotEmpty()) return GatewayConfigParseResult.Invalid(issues)

        val key = GatewayConfigKeys.keyFor(kid!!) ?: return invalid("UNKNOWN_KEY", "kid", kid)
        val iv = GatewayBase64.decode(ivText!!) ?: return invalid("INVALID_IV", "iv")
        if (iv.size != IV_LENGTH) return invalid("INVALID_IV", "iv")
        val data = GatewayBase64.decode(dataText!!) ?: return invalid("INVALID_DATA", "data")
        if (data.size <= TAG_LENGTH) return invalid("INVALID_DATA", "data")

        val plainBytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(kid.toByteArray(Charsets.UTF_8))
            cipher.doFinal(data)
        } catch (e: Exception) {
            return invalid("DECRYPT_FAILED")
        }
        val plainText = String(plainBytes, Charsets.UTF_8)
        return when (val parsed = GatewayConfigParser.parse(plainText)) {
            is GatewayConfigParseResult.Valid -> GatewayConfigParseResult.Valid(parsed.config.copy(kid = kid))
            is GatewayConfigParseResult.Invalid -> parsed
        }
    }

    /** Builds an encrypted envelope from plaintext JSON. Used by tests and tooling. */
    fun encode(plainText: String, key: ByteArray, kid: String = "v1"): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(IV_LENGTH)
        java.security.SecureRandom().nextBytes(iv)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(kid.toByteArray(Charsets.UTF_8))
        val sealed = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val data = GatewayBase64.encode(sealed)
        val ivText = GatewayBase64.encode(iv)
        return buildString {
            append("{\"schema\":1,\"kind\":\"").append(KIND).append("\",\"kid\":\"").append(kid)
            append("\",\"iv\":\"").append(ivText).append("\",\"data\":\"").append(data).append("\"}")
        }
    }

    private fun invalid(code: String, path: String = "", detail: String = "") =
        GatewayConfigParseResult.Invalid(listOf(GatewayConfigIssue(code, path, detail)))

    private fun primitive(el: Any?): String? =
        (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
}

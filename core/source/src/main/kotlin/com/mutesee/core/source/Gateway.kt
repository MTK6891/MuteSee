package com.mutesee.core.source

import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.http.fetchJson
import com.mutesee.core.source.util.hmacSha256Hex
import com.mutesee.core.source.util.primitiveContent
import com.mutesee.core.source.util.sha256Hex
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.net.URI
import java.security.SecureRandom

object GatewayAuth {
    private val secureRandom = SecureRandom()

    @Volatile
    private var cachedDeviceId: String? = null

    fun randomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun defaultDeviceId(): String {
        cachedDeviceId?.let { return it }
        synchronized(this) {
            cachedDeviceId?.let { return it }
            val id = "android-" + randomHex(12)
            cachedDeviceId = id
            return id
        }
    }

    /** Path only (no query / fragment), matching extractSignaturePath() in the app bundle. */
    fun signaturePath(url: String): String = URI(url).rawPath ?: ""

    fun buildHeaders(
        method: String,
        url: String,
        bodyText: String = "",
        ts: String = System.currentTimeMillis().toString(),
        nonce: String = randomHex(16),
        deviceId: String = defaultDeviceId(),
        ticket: String? = null,
        secret: String = SourceConfig.GATEWAY_SIGN_SECRET,
    ): Map<String, String> {
        val bodyHash = sha256Hex(bodyText)
        val message = listOf(
            SourceConfig.GATEWAY_APP_ID,
            ts,
            nonce,
            method.uppercase(),
            signaturePath(url),
            bodyHash,
        ).joinToString("\n")
        val sign = hmacSha256Hex(secret, message)
        val headers = linkedMapOf(
            "X-Qing-App-Id" to SourceConfig.GATEWAY_APP_ID,
            "X-Qing-App-Version" to SourceConfig.GATEWAY_APP_VERSION,
            "X-Qing-App-Version-Code" to SourceConfig.GATEWAY_VERSION_CODE,
            "X-Qing-App-Package" to SourceConfig.GATEWAY_PACKAGE,
            "X-Qing-Device-Id" to deviceId,
            "X-Qing-Ts" to ts,
            "X-Qing-Nonce" to nonce,
            "X-Qing-Sign" to sign,
        )
        if (!ticket.isNullOrBlank()) headers["Authorization"] = "Bearer $ticket"
        return headers
    }
}

data class GatewayResolvePayload(
    val data: JsonObject,
    val traceId: String?,
    val gateway: String,
)

class GatewayClient(
    private val transport: HttpTransport,
    private val baseUrls: List<String> = SourceConfig.GATEWAY_BASE_URLS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val deviceIdProvider: () -> String = GatewayAuth::defaultDeviceId,
    private val nonceProvider: () -> String = { GatewayAuth.randomHex(16) },
    private val ticket: String? = null,
    private val signSecret: String = SourceConfig.GATEWAY_SIGN_SECRET,
) {
    suspend fun resolve(source: String, rid: String, level: String = "standard"): GatewayResolvePayload {
        if (signSecret.isBlank() || baseUrls.isEmpty()) {
            throw SourceException(
                "当前构建未配置网关音源，请在 SourceConfig 中填写 GATEWAY_SIGN_SECRET 与 GATEWAY_BASE_URLS",
                code = "GATEWAY_NOT_CONFIGURED",
            )
        }
        val body = buildJsonObject {
            put("source", JsonPrimitive(source))
            put("rid", JsonPrimitive(rid))
            put("level", JsonPrimitive(level))
        }.toString()
        var lastError: SourceException? = null
        for (baseUrl in baseUrls) {
            val url = baseUrl + SourceConfig.GATEWAY_RESOLVE_PATH
            val ts = clock().toString()
            val headers = GatewayAuth.buildHeaders(
                method = "POST",
                url = url,
                bodyText = body,
                ts = ts,
                nonce = nonceProvider(),
                deviceId = deviceIdProvider(),
                ticket = ticket,
                secret = signSecret,
            ) + mapOf(
                "Content-Type" to "application/json",
                "User-Agent" to "okhttp/4.12.0",
                "Accept" to "application/json",
            )
            try {
                val resp = fetchJson(
                    transport,
                    HttpRequest(url = url, method = "POST", headers = headers, body = body, timeoutMs = 25_000),
                )
                val root = resp.data as? JsonObject
                val codeValue = root?.get("code")?.primitiveContent()
                val inner = root?.get("data") as? JsonObject
                val resolvedUrl = inner?.get("url")?.primitiveContent().orEmpty()
                if (codeValue == "0" && resolvedUrl.isNotEmpty()) {
                    return GatewayResolvePayload(
                        data = inner ?: JsonObject(emptyMap()),
                        traceId = root?.get("traceId")?.primitiveContent(),
                        gateway = baseUrl,
                    )
                }
                val message = listOfNotNull(
                    root?.get("message")?.primitiveContent()?.takeIf { it.isNotBlank() },
                    root?.get("error")?.primitiveContent()?.takeIf { it.isNotBlank() },
                ).firstOrNull() ?: "HTTP ${resp.status}"
                val errorCode = codeValue?.takeIf { it.isNotBlank() && it != "0" } ?: "HTTP_${resp.status}"
                throw SourceException(
                    message = "Gateway resolve failed: $message",
                    code = errorCode,
                    status = resp.status,
                    traceId = root?.get("traceId")?.primitiveContent(),
                    raw = root,
                    url = url,
                )
            } catch (e: SourceException) {
                val retryable = e.code == "TIMEOUT" || e.code == "NETWORK" || e.code == "INVALID_JSON" ||
                    e.status == 502 || e.status == 503 || e.code == null
                if (!retryable) throw e
                lastError = e
            }
        }
        throw lastError ?: SourceException("Gateway resolve failed", code = "NETWORK")
    }
}

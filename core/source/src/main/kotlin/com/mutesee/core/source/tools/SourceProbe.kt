package com.mutesee.core.source.tools

import com.mutesee.core.source.SourceEngine
import com.mutesee.core.source.SourceException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Runs a fixed live probe across all platforms and returns a stable JSON report. */
object SourceProbe {
    suspend fun run(
        engine: SourceEngine,
        keyword: String,
        onProgress: ((com.mutesee.core.source.SourceSearchOutcome) -> Unit)? = null,
    ): JsonObject {
        val outcomes = engine.searchAll(keyword, onProgress = onProgress)
        val sourceReports = mutableListOf<JsonObject>()
        for (outcome in outcomes) {
            val report = buildJsonObject {
                put("source", JsonPrimitive(outcome.source))
                val result = outcome.result
                if (result != null) {
                    put("ok", JsonPrimitive(true))
                    put("count", JsonPrimitive(result.count))
                    put("method", JsonPrimitive(result.method))
                    result.total?.let { put("total", JsonPrimitive(it)) }
                    result.items.firstOrNull()?.let { first ->
                        put("first", buildJsonObject {
                            put("rid", JsonPrimitive(first.rid))
                            put("name", JsonPrimitive(first.name))
                            put("artist", JsonPrimitive(first.artist))
                            put("album", JsonPrimitive(first.album))
                            put("duration", JsonPrimitive(first.duration))
                        })
                    }
                } else {
                    put("ok", JsonPrimitive(false))
                    put("code", JsonPrimitive(outcome.error?.code ?: "UNKNOWN"))
                    put("message", JsonPrimitive(outcome.error?.message ?: "unknown error"))
                }
            }
            sourceReports += report
        }

        val resolveReports = mutableListOf<JsonObject>()
        for (outcome in outcomes) {
            if (outcome.source !in listOf("kw", "kg", "tx", "bili")) continue
            val first = outcome.result?.items?.firstOrNull() ?: continue
            val level = if (outcome.source == "bili") "bili192" else "standard"
            val report = try {
                val resolved = engine.resolve(outcome.source, first.rid, level)
                buildJsonObject {
                    put("source", JsonPrimitive(outcome.source))
                    put("rid", JsonPrimitive(first.rid))
                    put("ok", JsonPrimitive(true))
                    put("needDecrypt", JsonPrimitive(resolved.needDecrypt))
                    put("url", JsonPrimitive(resolved.url.take(160)))
                    resolved.format?.let { put("format", JsonPrimitive(it)) }
                    resolved.traceId?.let { put("traceId", JsonPrimitive(it)) }
                }
            } catch (e: Exception) {
                buildJsonObject {
                    put("source", JsonPrimitive(outcome.source))
                    put("rid", JsonPrimitive(first.rid))
                    put("ok", JsonPrimitive(false))
                    put("code", JsonPrimitive((e as? SourceException)?.code ?: "UNKNOWN"))
                    put("message", JsonPrimitive(e.message ?: "unknown error"))
                }
            }
            resolveReports += report
        }

        return buildJsonObject {
            put("keyword", JsonPrimitive(keyword))
            put("generatedAt", JsonPrimitive(System.currentTimeMillis()))
            put("search", JsonArray(sourceReports))
            put("resolve", JsonArray(resolveReports))
        }
    }

    fun pretty(report: JsonObject): String =
        Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), report)
}

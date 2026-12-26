package com.mutesee.core.source

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

open class SourceException(
    message: String,
    val code: String? = null,
    val status: Int? = null,
    val traceId: String? = null,
    val raw: JsonElement? = null,
    val url: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

@Serializable
data class QualityOption(
    val level: String,
    val quality: String,
    val size: String? = null,
    val rawSize: String? = null,
    val format: String? = null,
)

@Serializable
data class SongItem(
    val source: String,
    val rid: String,
    val name: String,
    val artist: String = "",
    val album: String = "",
    val pic: String = "",
    val duration: String = "",
    val durationSeconds: Double? = null,
    val quality: List<QualityOption> = emptyList(),
    val extra: JsonObject? = null,
)

@Serializable
data class SearchResult(
    val source: String,
    val page: Int,
    val total: Long? = null,
    val count: Int,
    val items: List<SongItem>,
    val levels: List<String> = emptyList(),
    val method: String,
)

@Serializable
data class ResolveResult(
    val source: String,
    val rid: String,
    val level: String,
    val url: String,
    val backupUrls: List<String> = emptyList(),
    val headers: Map<String, String>? = null,
    val expiresAt: String? = null,
    val duration: Long? = null,
    val format: String? = null,
    val mimeType: String? = null,
    val playbackMode: String = "direct",
    val needDecrypt: Boolean = false,
    val encryption: JsonElement? = null,
    val cenc: JsonElement? = null,
    val traceId: String? = null,
    val extra: JsonObject? = null,
    val raw: JsonElement? = null,
)

data class SourceSearchOutcome(
    val source: String,
    val result: SearchResult? = null,
    val error: SourceException? = null,
) {
    val isSuccess: Boolean get() = result != null
}

package com.mutesee.data.download

import com.mutesee.data.AppSettings

/** Persisted task states of the download queue. */
object DownloadStatus {
    const val QUEUED = "queued"
    const val DOWNLOADING = "downloading"
    const val PAUSED = "paused"
    const val COMPLETED = "completed"
    const val FAILED = "failed"
    const val CANCELED = "canceled"

    /** Running or about to run (keeps the foreground service alive). */
    fun isActive(status: String): Boolean = status == QUEUED || status == DOWNLOADING

    /** Unfinished work: active or paused (a paused task keeps its partial file). */
    fun isPending(status: String): Boolean = isActive(status) || status == PAUSED

    fun isFinished(status: String): Boolean = !isPending(status)
}

/** Stable failure codes stored on a task and written to the run log. */
object DownloadError {
    const val NO_RESOURCE = "NO_RESOURCE"
    const val ENCRYPTED = "ENCRYPTED"
    const val TIMEOUT = "TIMEOUT"
    const val NETWORK = "NETWORK"
    const val HTTP_403 = "HTTP_403"
    const val INVALID_AUDIO = "INVALID_AUDIO"
    const val EMPTY = "EMPTY"
    const val STORAGE = "STORAGE"
    const val PREVIEW = "PREVIEW"
    const val CANCELED = "CANCELED"
    const val UNKNOWN = "UNKNOWN"
}

/** How the downloaded file is named: `歌名 - 歌手` or `歌手 - 歌名`. */
enum class NamingPreset(val key: String) {
    TitleArtist("title_artist"),
    ArtistTitle("artist_title");

    companion object {
        fun fromKey(key: String?): NamingPreset =
            entries.firstOrNull { it.key == key } ?: TitleArtist
    }
}

/** Snapshot of every download-related setting for one task run. */
data class DownloadOptions(
    val embedLyrics: Boolean = true,
    val saveLyricFile: Boolean = false,
    val lyricsWithTranslation: Boolean = true,
    val embedCover: Boolean = true,
    val saveCoverFile: Boolean = false,
    val overwriteExisting: Boolean = true,
    val namingPreset: NamingPreset = NamingPreset.TitleArtist,
    val folderTreeUri: String = "",
    val autoDowngrade: Boolean = true,
    val saveDirectUrl: Boolean = true,
    val lyricFormat: String = "plain",
    val coverQuality: String = "800",
    val enrichTags: Boolean = true,
) {
    val customFolder: Boolean get() = folderTreeUri.isNotBlank()
    val wantVerbatim: Boolean get() = lyricFormat == "verbatim"
}

fun AppSettings.toDownloadOptions(): DownloadOptions = DownloadOptions(
    embedLyrics = embedLyrics,
    saveLyricFile = saveLyricFile,
    lyricsWithTranslation = lyricsWithTranslation,
    embedCover = embedCover,
    saveCoverFile = saveCoverFile,
    overwriteExisting = overwriteExisting,
    namingPreset = NamingPreset.fromKey(namingPreset),
    folderTreeUri = downloadFolderUri,
    autoDowngrade = autoDowngrade,
    saveDirectUrl = saveDirectUrl,
    lyricFormat = lyricFormat,
    coverQuality = coverQuality,
    enrichTags = enrichTags,
)

/** One song queued for download. */
data class DownloadRequest(
    val title: String,
    val artist: String,
    val album: String = "",
    val source: String,
    val rid: String,
    val level: String,
    val coverUrl: String = "",
    /** False when pre-check failed and the song is only queued because of "try all". */
    val expectedAvailable: Boolean = true,
)

/**
 * What counts as "already downloaded": either the exact source track id or the same
 * title + artist on any source (see [com.mutesee.core.source.SongIdentity]).
 */
data class DownloadedIndex(
    val keys: Set<String> = emptySet(),
    val songs: Set<String> = emptySet(),
) {
    fun contains(source: String?, rid: String?, title: String, artist: String): Boolean {
        val s = source.orEmpty()
        val r = rid.orEmpty()
        if (r.isNotEmpty() && "$s:$r" in keys) return true
        val songKey = com.mutesee.core.source.SongIdentity.key(title, artist)
        return songKey != "|" && songKey in songs
    }
}

/** A download failure with a stable [code]. */
class DownloadException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

package com.mutesee.feature.recognize

import androidx.annotation.StringRes
import com.mutesee.R
import com.mutesee.core.source.MatchCandidate
import com.mutesee.core.source.MatchOutcome
import com.mutesee.core.source.MatchStatus
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.imports.ImportFailure
import com.mutesee.core.source.imports.ImportKind
import com.mutesee.core.source.imports.ImportedPlaylist
import com.mutesee.core.source.imports.TextPlaylistResult
import com.mutesee.data.playlist.PLAYLIST_PLATFORM_TEXT
import com.mutesee.data.playlist.SavedPlaylistEntity
import com.mutesee.data.recognize.TrackEntity
import kotlinx.serialization.json.Json

/** Status values stored on [com.mutesee.data.recognize.TrackEntity.status]. */
const val TRACK_STATUS_PENDING = "pending"
const val TRACK_STATUS_MATCHED = "matched"
const val TRACK_STATUS_NEEDS_CONFIRM = "needs_confirm"
const val TRACK_STATUS_UNMATCHED = "unmatched"

object CandidateCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(candidates: List<MatchCandidate>): String =
        json.encodeToString(kotlinx.serialization.builtins.ListSerializer(MatchCandidate.serializer()), candidates)

    fun decode(raw: String?): List<MatchCandidate> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(MatchCandidate.serializer()),
                raw,
            )
        }.getOrDefault(emptyList())
    }
}

fun statusKey(status: MatchStatus): String = when (status) {
    MatchStatus.Matched -> TRACK_STATUS_MATCHED
    MatchStatus.NeedsConfirm -> TRACK_STATUS_NEEDS_CONFIRM
    MatchStatus.Unmatched -> TRACK_STATUS_UNMATCHED
}

/**
 * After a track's match finishes, a confident match is ticked by default; anything the user
 * should confirm or that found nothing stays unticked.
 */
fun selectionAfterMatch(current: Set<String>, trackId: String, status: String): Set<String> =
    if (status == TRACK_STATUS_MATCHED) current + trackId else current - trackId

/**
 * Picks the batch quality shown after the app restarts: the saved choice when it is still
 * valid, otherwise the most common quality on the batch's tracks, otherwise the default.
 */
fun restoredBatchLevel(
    saved: String?,
    validLevels: List<String>,
    defaultLevel: String,
    trackLevels: List<String?>,
): String {
    if (saved != null && saved in validLevels) return saved
    return trackLevels
        .filterNotNull()
        .filter { it.isNotBlank() && it in validLevels }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key
        ?: defaultLevel
}

/** Platform + song identity pairs of tracks that already have a platform match. */
fun trackIdentityKeys(tracks: List<TrackEntity>): Set<Pair<String, String>> =
    tracks.mapNotNull { track ->
        val source = track.source?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val rid = track.rid?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        source to rid
    }.toSet()

/**
 * Imported songs that are not already in [existingKeys], also skipping duplicates inside the
 * imported list itself. Songs keep their platform order.
 */
fun freshImportedSongs(existingKeys: Set<Pair<String, String>>, songs: List<SongItem>): List<SongItem> {
    val seen = existingKeys.toHashSet()
    return songs.filter { song ->
        song.source.isNotBlank() && song.rid.isNotBlank() && seen.add(song.source to song.rid)
    }
}

/**
 * Preview of a shared link, a text playlist or a saved playlist, shown in the import dialog
 * before it replaces or appends to the current recognise list.
 */
data class ImportPreview(
    val title: String,
    /** Platform id of the source; [PLAYLIST_PLATFORM_TEXT] for pasted text / files. */
    val platformId: String,
    val kind: ImportKind,
    val coverUrl: String = "",
    /** Original share link, used to re-fetch a saved playlist; empty for text playlists. */
    val sourceUrl: String = "",
    /** Matched songs ready to add, platform order preserved. */
    val songs: List<SongItem>,
    /** The source had more songs than were kept. */
    val truncated: Boolean = false,
    /** Text playlists: lines that could not be matched to any platform and were skipped. */
    val skippedCount: Int = 0,
    val fromText: Boolean = false,
    /** Non-null once the preview is stored in "我的歌单". */
    val savedId: String? = null,
    val savedTitle: String = "",
) {
    val saved: Boolean get() = savedId != null
}

/** A pasted text is treated as a share link when it carries any http(s) URL. */
fun looksLikeLinkInput(text: String): Boolean =
    text.contains("http://", ignoreCase = true) || text.contains("https://", ignoreCase = true)

/** Best song of [outcome] only when the match is confident enough to be auto-selected. */
fun confidentMatchSong(outcome: MatchOutcome?): SongItem? {
    val result = outcome?.result ?: return null
    if (result.status != MatchStatus.Matched) return null
    return result.best?.song?.takeIf { it.source.isNotBlank() && it.rid.isNotBlank() }
}

fun previewFromImported(playlist: ImportedPlaylist): ImportPreview = ImportPreview(
    title = playlist.title,
    platformId = playlist.platform.id,
    kind = playlist.kind,
    coverUrl = playlist.coverUrl,
    sourceUrl = playlist.sourceUrl,
    songs = playlist.songs,
    truncated = playlist.truncated,
)

/** Builds a text-playlist preview from parsed lines and their matches (same order, null = none). */
fun previewFromText(
    parsed: TextPlaylistResult,
    matched: List<SongItem?>,
    fileName: String? = null,
): ImportPreview {
    val seen = HashSet<Pair<String, String>>()
    val songs = matched.filterNotNull().filter { song ->
        song.source.isNotBlank() && song.rid.isNotBlank() && seen.add(song.source to song.rid)
    }
    val fallbackTitle = fileName?.substringBeforeLast('.')?.trim().orEmpty()
    return ImportPreview(
        title = parsed.title.ifBlank { fallbackTitle },
        platformId = PLAYLIST_PLATFORM_TEXT,
        kind = ImportKind.PLAYLIST,
        songs = songs,
        truncated = parsed.totalCount > parsed.songs.size,
        skippedCount = parsed.songs.size - songs.size,
        fromText = true,
    )
}

fun previewFromSaved(entity: SavedPlaylistEntity, songs: List<SongItem>): ImportPreview = ImportPreview(
    title = entity.title,
    platformId = entity.platform,
    kind = if (entity.kind == "track") ImportKind.TRACK else ImportKind.PLAYLIST,
    coverUrl = entity.coverUrl,
    sourceUrl = entity.sourceUrl,
    songs = songs,
    savedId = entity.id,
    savedTitle = entity.title,
)

@StringRes
fun importFailureRes(failure: ImportFailure): Int = when (failure) {
    ImportFailure.NO_LINK -> R.string.import_error_no_link
    ImportFailure.UNSUPPORTED_PLATFORM -> R.string.import_error_unsupported_platform
    ImportFailure.UNSUPPORTED_LINK -> R.string.import_error_unsupported_link
    ImportFailure.INVALID_LINK -> R.string.import_error_invalid_link
    ImportFailure.PRIVATE -> R.string.import_error_private
    ImportFailure.EMPTY -> R.string.import_error_empty
    ImportFailure.NETWORK -> R.string.import_error_network
    ImportFailure.TIMEOUT -> R.string.import_error_timeout
    ImportFailure.PARSE -> R.string.import_error_parse
    ImportFailure.SERVER -> R.string.import_error_server
    ImportFailure.NO_MATCH -> R.string.import_error_no_match
}

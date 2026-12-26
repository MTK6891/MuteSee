package com.mutesee.core.source

/**
 * Extra audio-tag metadata that is not part of a normal search result.
 * All fields are optional/blank when the platform does not expose them —
 * the downloader simply writes whichever fields are present, and the user can
 * fill the rest through the manual edit entry point.
 */
data class TrackMeta(
    val albumArtist: String = "",
    val genre: String = "",
    val date: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val composer: String = "",
    val lyricist: String = "",
    val language: String = "",
    val copyright: String = "",
    val comment: String = "",
) {
    val isEmpty: Boolean get() = !hasAny

    val hasAny: Boolean get() = listOf(
        albumArtist, genre, date, trackNumber, discNumber,
        composer, lyricist, language, copyright, comment,
    ).any { it.isNotBlank() }

    /** Merge with [other], preferring this value when non-blank (fallback semantics). */
    fun merge(other: TrackMeta): TrackMeta = TrackMeta(
        albumArtist = albumArtist.ifBlank { other.albumArtist },
        genre = genre.ifBlank { other.genre },
        date = date.ifBlank { other.date },
        trackNumber = trackNumber.ifBlank { other.trackNumber },
        discNumber = discNumber.ifBlank { other.discNumber },
        composer = composer.ifBlank { other.composer },
        lyricist = lyricist.ifBlank { other.lyricist },
        language = language.ifBlank { other.language },
        copyright = copyright.ifBlank { other.copyright },
        comment = comment.ifBlank { other.comment },
    )
}

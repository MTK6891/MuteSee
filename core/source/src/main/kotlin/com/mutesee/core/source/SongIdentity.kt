package com.mutesee.core.source

import java.text.Normalizer
import java.util.Locale

/**
 * Identity of a song independent of the platform it came from.
 *
 * Used by "downloaded" checks so a song downloaded on one source is still recognised as
 * downloaded when another source returns the same title and artist.
 */
object SongIdentity {
    /** Case-, width- and whitespace-insensitive form of a single text field. */
    fun normalize(raw: String): String {
        if (raw.isEmpty()) return ""
        val folded = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
        val out = StringBuilder(folded.length)
        for (ch in folded) {
            if (!ch.isWhitespace()) out.append(ch)
        }
        return out.toString()
    }

    /** Cross-source key built from the normalised title and artist. */
    fun key(title: String, artist: String): String = normalize(title) + "|" + normalize(artist)
}

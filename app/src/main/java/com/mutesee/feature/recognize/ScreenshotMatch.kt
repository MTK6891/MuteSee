package com.mutesee.feature.recognize

import com.mutesee.core.source.MatchResult
import com.mutesee.core.source.MatchScorer
import com.mutesee.core.source.MatchStatus

internal data class ScreenshotMatch(val title: String, val artist: String, val status: MatchStatus)

private val damagedTranslation = Regex("^[가-힣]+\\s*\\d+\\s*[가-힣]+\\s*[(（]([A-Za-z]+(?:\\s+[A-Za-z]+){2,})[. …]*$")

internal fun screenshotAlias(title: String, artist: String): String? {
    if (artist.count { it in '\u4e00'..'\u9fff' } < 2) return null
    return damagedTranslation.matchEntire(title)?.groupValues?.get(1)?.takeIf { it.length >= 10 }
}

/** Require the same singer and a corroborated translation, including the clipped last word. */
private fun matchesTranslation(alias: String, name: String): Boolean {
    val stem = name.substringBefore('(').substringBefore('（').trim()
    if (stem.length < 2 || !stem.all { it in '\u4e00'..'\u9fff' }) return false
    val translation = MatchScorer.normalize(name.removePrefix(stem))
    val query = MatchScorer.normalize(alias)
    if (query.length < 9 || translation.length < query.length) return false
    if (translation.startsWith(query)) return true
    val shared = translation.commonPrefixWith(query).length
    return shared >= 6 && translation.drop(shared + 1).startsWith(query.drop(shared))
}

/** Resolve only newly scanned rows. Keep the OCR text in rawText and never rewrite a user's edit. */
internal fun screenshotMatch(title: String, artist: String, result: MatchResult): ScreenshotMatch {
    val original = ScreenshotMatch(title, artist, result.status)
    val first = result.best ?: return original
    val best = first.song
    if (result.status != MatchStatus.Matched) return original
    val query = MatchScorer.normalize(title)
    val target = MatchScorer.normalize(best.name)
    val singer = MatchScorer.normalize(best.artist)
    val review = original.copy(status = MatchStatus.NeedsConfirm)
    if (query.isEmpty() || target.isEmpty()) return review

    if (artist.isBlank()) {
        // Don't assign the first singer to a title with several different recordings.
        if (query != target || singer.isEmpty()) return review
        val ambiguous = result.candidates.any {
            MatchScorer.normalize(it.song.name) == target && it.song.artist.isNotBlank() &&
                MatchScorer.normalize(it.song.artist) != singer
        }
        return if (ambiguous) review else original.copy(artist = best.artist)
    }
    val credit = MatchScorer.normalize(artist)
    val alias = screenshotAlias(title, artist)
    val recovered = alias != null && matchesTranslation(alias, best.name)
    if (alias != null && !recovered && query != target) return review
    if (query == target && credit == singer) return original
    // A single substituted Han character, matching artist and two agreeing sources.
    // Conflicting near-ties and alternate versions stay editable rather than being auto-corrected.
    val oneTypo = query.length >= 4 && query.length == target.length &&
        query.all { it in '\u4e00'..'\u9fff' } && target.all { it in '\u4e00'..'\u9fff' } &&
        query.indices.count { query[it] != target[it] } == 1
    val singerTypo = query == target && credit.length >= 3 && credit.length == singer.length &&
        credit.all { it in '\u4e00'..'\u9fff' } && singer.all { it in '\u4e00'..'\u9fff' } &&
        credit.indices.count { credit[it] != singer[it] } == 1
    if (!oneTypo && !singerTypo && !recovered) return original
    if (singer.isEmpty() || (!singerTypo && singer != credit)) return review
    val sources = HashSet<String>()
    val top = first.score
    for (candidate in result.candidates) {
        val song = candidate.song
        if (MatchScorer.normalize(song.name) == target && MatchScorer.normalize(song.artist) == singer) {
            sources.add(song.source)
        } else if (candidate.score >= top - 0.03) return review
    }
    if (sources.size < 2) return review
    return when {
        singerTypo -> original.copy(artist = best.artist)
        recovered -> original.copy(title = best.name.substringBefore('(').substringBefore('（').trim())
        else -> original.copy(title = best.name)
    }
}

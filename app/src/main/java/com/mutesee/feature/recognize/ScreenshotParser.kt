package com.mutesee.feature.recognize

import com.mutesee.core.ocr.OcrResult
import com.mutesee.core.ocr.ParseResult
import com.mutesee.core.ocr.TrackParser
import com.mutesee.core.source.util.ChineseText

/** Both the debug probe and the user-facing import path must score exactly the same text. */
internal fun parseScreenshot(result: OcrResult): ParseResult {
    val parsed = result.playlist ?: return TrackParser.parse(result)
    // Use repeated simplified evidence only on predominantly Chinese title lists.
    val dominant = parsed.tracks.count { ChineseText.hasSimplifiedMarker(it.title) } * 2 >= parsed.tracks.size &&
        parsed.tracks.count { ChineseText.simplify(it.title) != it.title } <= 1
    fun normalize(text: String): String {
        if (text.length !in 2..12 || !text.all { it in '一'..'鿿' }) return text
        return if (dominant || ChineseText.hasSimplifiedMarker(text)) ChineseText.simplify(text) else text
    }
    return parsed.copy(tracks = parsed.tracks.map { it.copy(title = normalize(it.title), artist = normalize(it.artist)) })
}

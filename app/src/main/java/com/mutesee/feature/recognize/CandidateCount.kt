package com.mutesee.feature.recognize

/**
 * Count objects in the flat list emitted by CandidateCodec. Only for the badge.
 * The selection sheet still uses the actual serializer. No artwork, quality or
 * provider metadata is materialized as a row scrolls into view.
 */
internal fun candidateCount(json: String?): Int {
    if (json.isNullOrEmpty()) return 0
    var depth = 0
    var count = 0
    var quoted = false
    var escape = false
    for (c in json) {
        if (quoted) {
            if (escape) escape = false
            else if (c == '\\') escape = true
            else if (c == '"') quoted = false
        } else when (c) {
            '"' -> quoted = true
            '{' -> {
                if (depth == 1) count++
                depth++
            }
            '[' -> depth++
            '}', ']' -> {
                if (--depth < 0) return 0
                if (depth == 0) return if (c == ']') count else 0
            }
        }
    }
    return 0
}

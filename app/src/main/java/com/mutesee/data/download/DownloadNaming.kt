package com.mutesee.data.download

/** File-name rules shared by the downloader and its tests. */
object DownloadNaming {
    private val illegal = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
    private val whitespace = Regex("\\s+")

    /** Replaces characters that are invalid in a file name and trims surrounding dots. */
    fun sanitize(input: String): String = input
        .replace(illegal, "_")
        .replace(whitespace, " ")
        .trim()
        .trim('.')
        .take(120)
        .trim()

    fun baseName(title: String, artist: String, preset: NamingPreset): String {
        val t = sanitize(title).ifEmpty { "Unknown" }
        val a = sanitize(artist)
        return when (preset) {
            NamingPreset.TitleArtist -> if (a.isEmpty()) t else "$t - $a"
            NamingPreset.ArtistTitle -> if (a.isEmpty()) t else "$a - $t"
        }
    }

    fun numberedName(base: String, extension: String, index: Int): String =
        if (index <= 0) "$base.$extension" else "$base ($index).$extension"

    /**
     * Picks the file name under the overwrite rule. With overwrite on the plain name is
     * reused; otherwise the first free `name (n).ext` is returned.
     */
    fun chooseName(
        base: String,
        extension: String,
        overwrite: Boolean,
        taken: (String) -> Boolean,
    ): String {
        if (overwrite) return "$base.$extension"
        for (index in 0..9999) {
            val candidate = numberedName(base, extension, index)
            if (!taken(candidate)) return candidate
        }
        error("No free file name for $base")
    }

    /** Companion files share the final audio file's main name. */
    fun lrcName(audioDisplayName: String): String = "${stem(audioDisplayName)}.lrc"

    fun coverName(audioDisplayName: String): String = "${stem(audioDisplayName)}.jpg"

    fun stem(displayName: String): String {
        val dot = displayName.lastIndexOf('.')
        return if (dot > 0) displayName.substring(0, dot) else displayName
    }
}

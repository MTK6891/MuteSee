package com.mutesee.data.download

import android.content.Context
import android.net.Uri
import com.mutesee.core.source.TrackMeta
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File

/** Editable subset of audio tags shown in the manual tag editor. */
data class EditableTags(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val date: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val composer: String = "",
    val lyricist: String = "",
    val comment: String = "",
) {
    fun toMeta(): TrackMeta = TrackMeta(
        albumArtist = albumArtist, genre = genre, date = date,
        trackNumber = trackNumber, discNumber = discNumber,
        composer = composer, lyricist = lyricist, comment = comment,
    )

    companion object {
        fun from(title: String, artist: String, album: String, meta: TrackMeta) = EditableTags(
            title = title, artist = artist, album = album,
            albumArtist = meta.albumArtist, genre = meta.genre, date = meta.date,
            trackNumber = meta.trackNumber, discNumber = meta.discNumber,
            composer = meta.composer, lyricist = meta.lyricist, comment = meta.comment,
        )
    }
}

/**
 * Reads and writes audio tags on a MediaStore/SAF file by copying to a private temp
 * file (jaudiotagger needs random access), editing there, then streaming back to the
 * original Uri. Returns null on success or a short error message.
 */
object TagEditor {
    fun read(context: Context, uri: Uri, extension: String = "mp3"): Result<EditableTags> = runCatching {
        val temp = copyToTemp(context, uri, extension)
        try {
            val tag = AudioFileIO.read(temp).tag
            EditableTags(
                title = tag.firstText(FieldKey.TITLE),
                artist = tag.firstText(FieldKey.ARTIST),
                album = tag.firstText(FieldKey.ALBUM),
                albumArtist = tag.firstText(FieldKey.ALBUM_ARTIST),
                genre = tag.firstText(FieldKey.GENRE),
                date = tag.firstText(FieldKey.YEAR),
                trackNumber = tag.firstText(FieldKey.TRACK),
                discNumber = tag.firstText(FieldKey.DISC_NO),
                composer = tag.firstText(FieldKey.COMPOSER),
                lyricist = tag.firstText(FieldKey.LYRICIST),
                comment = tag.firstText(FieldKey.COMMENT),
            )
        } finally {
            temp.delete()
        }
    }

    fun write(context: Context, uri: Uri, tags: EditableTags, extension: String = "mp3"): String? {
        val temp = try {
            copyToTemp(context, uri, extension)
        } catch (e: Exception) {
            return e.message ?: "copy failed"
        }
        return try {
            val audioFile = AudioFileIO.read(temp)
            val tag = audioFile.tagOrCreateAndSetDefault
            fun put(key: String, value: String) {
                if (value.isBlank()) return
                runCatching { tag.setField(FieldKey.valueOf(key), value) }
            }
            put("TITLE", tags.title)
            put("ARTIST", tags.artist)
            put("ALBUM", tags.album)
            AudioFileIO.write(audioFile)
            // Write the extended tags through the shared helper so the field set stays in sync.
            val error = AudioTagger.write(temp, tags.title, tags.artist, tags.album, null, null, tags.toMeta())
            if (error != null) return error
            // Stream the edited temp file back to the original Uri.
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                temp.inputStream().use { it.copyTo(out) }
            } ?: return "cannot open target"
            null
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        } finally {
            temp.delete()
        }
    }

    private fun copyToTemp(context: Context, uri: Uri, extension: String): File {
        val safeExt = extension.trim().removePrefix(".").ifBlank { "mp3" }
            .filter { it.isLetterOrDigit() }
        val temp = File.createTempFile("tag-edit-", ".$safeExt", context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("cannot open source")
        return temp
    }

    private fun org.jaudiotagger.tag.Tag.firstText(key: FieldKey): String =
        runCatching { getFirst(key) }.getOrDefault("").orEmpty()
}

package com.mutesee.data.download

import com.mutesee.core.source.TrackMeta
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentFieldKey
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import org.jaudiotagger.tag.vorbiscomment.util.Base64Coder
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Writes title/artist/album, extended tags, lyrics and cover art into the audio file
 * with jaudiotagger. MP3 stores lyrics in USLT and art in APIC, FLAC in Vorbis
 * comments / PICTURE, M4A in `©lyr` / `covr`. Returns null on success or a short error.
 * Each field is written defensively — unsupported fields on a given format are skipped.
 */
object AudioTagger {
    @Volatile
    private var loggingOff = false

    /** Convenience overload kept for callers/tests that only write the basic fields. */
    fun write(
        file: File,
        title: String,
        artist: String,
        album: String,
        lyrics: String?,
        coverJpeg: ByteArray?,
    ): String? = write(file, title, artist, album, lyrics, coverJpeg, TrackMeta())

    fun write(
        file: File,
        title: String,
        artist: String,
        album: String,
        lyrics: String?,
        coverJpeg: ByteArray?,
        meta: TrackMeta,
    ): String? {
        silenceLogging()
        return try {
            val audioFile = AudioFileIO.read(file)
            val tag = audioFile.tagOrCreateAndSetDefault
            runCatching { tag.setField(FieldKey.TITLE, title) }
            if (artist.isNotBlank()) runCatching { tag.setField(FieldKey.ARTIST, artist) }
            if (album.isNotBlank()) runCatching { tag.setField(FieldKey.ALBUM, album) }
            writeMeta(tag, meta)
            var firstError: String? = null
            if (!lyrics.isNullOrBlank()) {
                runCatching { tag.setField(FieldKey.LYRICS, lyrics) }
                    .onFailure { firstError = it.message ?: it.javaClass.simpleName }
            }
            if (coverJpeg != null && coverJpeg.isNotEmpty()) {
                runCatching {
                    runCatching { tag.deleteArtworkField() }
                    if (tag is FlacTag) {
                        // jaudiotagger's Artwork path decodes the image via javax.imageio,
                        // which does not exist on Android. Build the PICTURE block directly.
                        tag.setField(
                            MetadataBlockDataPicture(coverJpeg, 3, "image/jpeg", "Cover", 0, 0, 0, 0),
                        )
                    } else if (tag is VorbisCommentTag) {
                        // Ogg Vorbis stores the same PICTURE block as base64 in a comment.
                        runCatching { tag.deleteField(VorbisCommentFieldKey.METADATA_BLOCK_PICTURE) }
                        val picture = MetadataBlockDataPicture(coverJpeg, 3, "image/jpeg", "Cover", 0, 0, 0, 0)
                        val encoded = String(Base64Coder.encode(picture.rawContent))
                        tag.setField(
                            tag.createField(VorbisCommentFieldKey.METADATA_BLOCK_PICTURE, encoded),
                        )
                    } else {
                        val artwork = ArtworkFactory.getNew()
                        artwork.binaryData = coverJpeg
                        artwork.mimeType = "image/jpeg"
                        artwork.description = "Cover"
                        artwork.pictureType = 3
                        tag.setField(artwork)
                    }
                }.onFailure { if (firstError == null) firstError = it.message ?: it.javaClass.simpleName }
            }
            AudioFileIO.write(audioFile)
            firstError
        } catch (e: Throwable) {
            e.message ?: e.javaClass.simpleName
        }
    }

    /**
     * Writes each extended tag independently so one unsupported field never blocks the rest.
     * Field keys are resolved by name via [FieldKey.valueOf] so a key missing from a
     * particular jaudiotagger version is simply skipped instead of breaking the build.
     */
    private fun writeMeta(tag: org.jaudiotagger.tag.Tag, meta: TrackMeta) {
        fun put(keyName: String, value: String) {
            if (value.isBlank()) return
            runCatching {
                val key = FieldKey.valueOf(keyName)
                tag.setField(key, value)
            }
        }
        put("ALBUM_ARTIST", meta.albumArtist)
        put("GENRE", meta.genre)
        put("YEAR", meta.date)
        put("TRACK", meta.trackNumber)
        put("DISC_NO", meta.discNumber)
        put("COMPOSER", meta.composer)
        put("LYRICIST", meta.lyricist)
        put("LANGUAGE", meta.language)
        put("COPYRIGHT", meta.copyright)
        put("COMMENT", meta.comment)
    }

    private fun silenceLogging() {
        if (loggingOff) return
        synchronized(this) {
            if (!loggingOff) {
                runCatching { Logger.getLogger("org.jaudiotagger").level = Level.OFF }
                loggingOff = true
            }
        }
    }
}

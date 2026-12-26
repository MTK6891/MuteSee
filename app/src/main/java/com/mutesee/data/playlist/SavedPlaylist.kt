package com.mutesee.data.playlist

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.mutesee.core.source.SongItem
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Platform tag of playlists imported from pasted text / .txt / .m3u files. */
const val PLAYLIST_PLATFORM_TEXT = "text"

/** A playlist the user saved from an import preview; songs are stored as JSON. */
@Entity(tableName = "saved_playlists")
data class SavedPlaylistEntity(
    @PrimaryKey val id: String,
    val title: String,
    val platform: String,
    val kind: String,
    val coverUrl: String = "",
    /** Original share link; empty for text playlists, so they cannot be re-fetched. */
    val sourceUrl: String = "",
    val songsJson: String,
    val songCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
interface SavedPlaylistDao {
    @Query("SELECT * FROM saved_playlists ORDER BY updatedAt DESC")
    fun observe(): Flow<List<SavedPlaylistEntity>>

    @Query("SELECT * FROM saved_playlists ORDER BY updatedAt DESC")
    suspend fun list(): List<SavedPlaylistEntity>

    @Query("SELECT * FROM saved_playlists WHERE id = :id")
    suspend fun byId(id: String): SavedPlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(playlist: SavedPlaylistEntity)

    @Query("UPDATE saved_playlists SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, title: String, updatedAt: Long)

    @Query(
        "UPDATE saved_playlists SET title = :title, coverUrl = :coverUrl, sourceUrl = :sourceUrl, " +
            "songsJson = :songsJson, songCount = :songCount, updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun updateContent(
        id: String,
        title: String,
        coverUrl: String,
        sourceUrl: String,
        songsJson: String,
        songCount: Int,
        updatedAt: Long,
    )

    @Query("DELETE FROM saved_playlists WHERE id = :id")
    suspend fun delete(id: String)
}

/** Stores and reads user-saved playlists ("我的歌单"). */
class SavedPlaylistRepository(
    private val dao: SavedPlaylistDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun observe(): Flow<List<SavedPlaylistEntity>> = dao.observe()

    suspend fun list(): List<SavedPlaylistEntity> = dao.list()

    suspend fun byId(id: String): SavedPlaylistEntity? = dao.byId(id)

    suspend fun save(
        title: String,
        platform: String,
        kind: String,
        coverUrl: String,
        sourceUrl: String,
        songs: List<SongItem>,
    ): SavedPlaylistEntity {
        val now = clock()
        val entity = SavedPlaylistEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { PLAYLIST_DEFAULT_TITLE },
            platform = platform,
            kind = kind,
            coverUrl = coverUrl,
            sourceUrl = sourceUrl,
            songsJson = encodeSongs(songs),
            songCount = songs.size,
            createdAt = now,
            updatedAt = now,
        )
        dao.upsert(entity)
        return entity
    }

    suspend fun rename(id: String, title: String): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return false
        dao.rename(id, trimmed, clock())
        return true
    }

    /** Replaces the stored songs of [id] after re-fetching its share link; the custom title stays. */
    suspend fun updateContent(
        id: String,
        defaultTitle: String,
        coverUrl: String,
        sourceUrl: String,
        songs: List<SongItem>,
    ): SavedPlaylistEntity? {
        val existing = dao.byId(id) ?: return null
        val next = existing.copy(
            title = existing.title,
            coverUrl = coverUrl.ifBlank { existing.coverUrl },
            sourceUrl = sourceUrl.ifBlank { existing.sourceUrl },
            songsJson = encodeSongs(songs),
            songCount = songs.size,
            updatedAt = clock(),
        )
        dao.updateContent(
            id = next.id,
            title = next.title.ifBlank { defaultTitle },
            coverUrl = next.coverUrl,
            sourceUrl = next.sourceUrl,
            songsJson = next.songsJson,
            songCount = next.songCount,
            updatedAt = next.updatedAt,
        )
        return dao.byId(id)
    }

    suspend fun delete(id: String) = dao.delete(id)

    fun encodeSongs(songs: List<SongItem>): String =
        json.encodeToString(ListSerializer(SongItem.serializer()), songs)

    fun decodeSongs(entity: SavedPlaylistEntity): List<SongItem> =
        runCatching {
            json.decodeFromString(ListSerializer(SongItem.serializer()), entity.songsJson)
        }.getOrDefault(emptyList())

    companion object {
        const val PLAYLIST_DEFAULT_TITLE = "我的歌单"
    }
}

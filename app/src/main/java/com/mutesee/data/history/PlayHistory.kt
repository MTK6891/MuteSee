package com.mutesee.data.history

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.mutesee.core.source.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** One played song; repeating a song bumps [playCount] and moves it to the top. */
@Entity(tableName = "play_history")
data class PlayHistoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val source: String,
    val rid: String,
    val coverUrl: String = "",
    val durationSeconds: Double? = null,
    val songJson: String,
    val playedAt: Long,
    val playCount: Int = 1,
)

@Dao
interface PlayHistoryDao {
    @Query("SELECT * FROM play_history ORDER BY playedAt DESC LIMIT 200")
    fun observe(): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history WHERE id = :id")
    suspend fun byId(id: String): PlayHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: PlayHistoryEntity)

    @Query("DELETE FROM play_history WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM play_history")
    suspend fun clear()
}

/** Records played songs and reads them back newest-first. */
class PlayHistoryRepository(
    private val dao: PlayHistoryDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun observe(): Flow<List<PlayHistoryEntity>> = dao.observe()

    /** Fire-and-forget record called when playback of a song starts. */
    fun record(song: SongItem) {
        if (song.source.isBlank() || song.rid.isBlank()) return
        scope.launch { recordNow(song) }
    }

    suspend fun recordNow(song: SongItem) {
        val id = historyId(song.source, song.rid)
        val existing = dao.byId(id)
        dao.upsert(
            PlayHistoryEntity(
                id = id,
                title = song.name,
                artist = song.artist,
                album = song.album,
                source = song.source,
                rid = song.rid,
                coverUrl = song.pic,
                durationSeconds = song.durationSeconds,
                songJson = json.encodeToString(SongItem.serializer(), song),
                playedAt = clock(),
                playCount = (existing?.playCount ?: 0) + 1,
            ),
        )
    }

    fun delete(id: String) {
        scope.launch { dao.delete(id) }
    }

    fun clear() {
        scope.launch { dao.clear() }
    }

    /** Restores the playable song of a history row. */
    fun decodeSong(entry: PlayHistoryEntity): SongItem? =
        runCatching { json.decodeFromString(SongItem.serializer(), entry.songJson) }.getOrNull()

    companion object {
        fun historyId(source: String, rid: String): String = "$source:$rid"
    }
}

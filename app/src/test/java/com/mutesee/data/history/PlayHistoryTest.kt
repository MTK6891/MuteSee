package com.mutesee.data.history

import com.mutesee.core.source.SongItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlayHistoryTest {
    private class FakeDao : PlayHistoryDao {
        val rows = LinkedHashMap<String, PlayHistoryEntity>()
        private val flow = MutableStateFlow<List<PlayHistoryEntity>>(emptyList())

        override fun observe(): Flow<List<PlayHistoryEntity>> = flow

        override suspend fun byId(id: String): PlayHistoryEntity? = rows[id]

        override suspend fun upsert(entry: PlayHistoryEntity) {
            rows[entry.id] = entry
            flow.value = rows.values.sortedByDescending { it.playedAt }
        }

        override suspend fun delete(id: String) {
            rows.remove(id)
            flow.value = rows.values.sortedByDescending { it.playedAt }
        }

        override suspend fun clear() {
            rows.clear()
            flow.value = emptyList()
        }
    }

    @Test
    fun recordingSameSongBumpsCountAndMovesItToTop() = runBlocking {
        var now = 1_000L
        val dao = FakeDao()
        val repository = PlayHistoryRepository(dao, clock = { now })
        val first = SongItem(source = "kw", rid = "1", name = "First", artist = "A")
        val second = SongItem(source = "tx", rid = "2", name = "Second", artist = "B", pic = "cover")

        repository.recordNow(first)
        now = 2_000L
        repository.recordNow(second)
        now = 3_000L
        repository.recordNow(first.copy(pic = "new-cover"))

        val repeated = dao.rows["kw:1"]
        assertNotNull(repeated)
        assertEquals(2, repeated!!.playCount)
        assertEquals(3_000L, repeated.playedAt)
        assertEquals("new-cover", repeated.coverUrl)
        assertEquals(1, dao.rows["tx:2"]!!.playCount)
        // Newest played comes first.
        assertEquals(listOf("kw:1", "tx:2"), dao.rows.values.sortedByDescending { it.playedAt }.map { it.id })
    }

    @Test
    fun decodeRestoresPlayableSongAndFallsBackOnBadJson() = runBlocking {
        val dao = FakeDao()
        val repository = PlayHistoryRepository(dao, clock = { 5_000L })
        val song = SongItem(
            source = "wy",
            rid = "99",
            name = "Song",
            artist = "Artist",
            album = "Album",
            pic = "https://example.invalid/cover.jpg",
            durationSeconds = 201.5,
        )
        repository.recordNow(song)
        val entry = dao.rows["wy:99"]!!
        assertEquals(song, repository.decodeSong(entry))

        assertNull(repository.decodeSong(entry.copy(songJson = "not json")))
        assertNull(repository.decodeSong(entry.copy(songJson = "{}")))
    }

    @Test
    fun idsAreScopedByPlatform() {
        assertEquals("kw:123", PlayHistoryRepository.historyId("kw", "123"))
        assertEquals("tx:123", PlayHistoryRepository.historyId("tx", "123"))
    }
}

package com.mutesee.data.playlist

import com.mutesee.core.source.SongItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedPlaylistRepositoryTest {
    private class FakeDao : SavedPlaylistDao {
        val items = MutableStateFlow<List<SavedPlaylistEntity>>(emptyList())

        override fun observe(): Flow<List<SavedPlaylistEntity>> = items

        override suspend fun list(): List<SavedPlaylistEntity> =
            items.value.sortedByDescending { it.updatedAt }

        override suspend fun byId(id: String): SavedPlaylistEntity? = items.value.firstOrNull { it.id == id }

        override suspend fun upsert(playlist: SavedPlaylistEntity) {
            items.value = items.value.filterNot { it.id == playlist.id } + playlist
        }

        override suspend fun rename(id: String, title: String, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(title = title, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updateContent(
            id: String,
            title: String,
            coverUrl: String,
            sourceUrl: String,
            songsJson: String,
            songCount: Int,
            updatedAt: Long,
        ) {
            items.value = items.value.map {
                if (it.id == id) {
                    it.copy(
                        title = title,
                        coverUrl = coverUrl,
                        sourceUrl = sourceUrl,
                        songsJson = songsJson,
                        songCount = songCount,
                        updatedAt = updatedAt,
                    )
                } else {
                    it
                }
            }
        }

        override suspend fun delete(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }

    private fun song(rid: String, name: String = "Song $rid") =
        SongItem(source = "wy", rid = rid, name = name, artist = "Artist", durationSeconds = 200.0)

    @Test
    fun saveTrimsTitleAndRoundTripsSongs() = runBlocking {
        val dao = FakeDao()
        var now = 100L
        val repo = SavedPlaylistRepository(dao, clock = { now })
        val entity = repo.save(
            title = "  My favorites  ",
            platform = "wy",
            kind = "playlist",
            coverUrl = "cover",
            sourceUrl = "https://music.163.com/playlist?id=1",
            songs = listOf(song("1"), song("2")),
        )
        assertEquals("My favorites", entity.title)
        assertEquals(2, entity.songCount)
        assertEquals(100L, entity.updatedAt)
        val decoded = repo.decodeSongs(dao.byId(entity.id)!!)
        assertEquals(listOf("1", "2"), decoded.map { it.rid })
        assertEquals("Artist", decoded.first().artist)
        assertEquals(200.0, decoded.first().durationSeconds!!, 0.0)
    }

    @Test
    fun blankTitleFallsBackToDefaultNameAndRowsAreNewestFirst() = runBlocking {
        val dao = FakeDao()
        var now = 1L
        val repo = SavedPlaylistRepository(dao, clock = { now })
        val first = repo.save("   ", "wy", "playlist", "", "", listOf(song("1")))
        assertEquals(SavedPlaylistRepository.PLAYLIST_DEFAULT_TITLE, first.title)
        now = 5L
        val second = repo.save("Second", "text", "playlist", "", "", listOf(song("2")))
        assertEquals(listOf(second.id, first.id), repo.list().map { it.id })
    }

    @Test
    fun renameRejectsBlankAndUpdatesTimestamp() = runBlocking {
        val dao = FakeDao()
        var now = 10L
        val repo = SavedPlaylistRepository(dao, clock = { now })
        val entity = repo.save("Old", "wy", "playlist", "", "", listOf(song("1")))
        assertFalse(repo.rename(entity.id, "   "))
        assertEquals("Old", dao.byId(entity.id)!!.title)
        now = 20L
        assertTrue(repo.rename(entity.id, " New "))
        val renamed = dao.byId(entity.id)!!
        assertEquals("New", renamed.title)
        assertEquals(20L, renamed.updatedAt)
    }

    @Test
    fun refreshReplacesSongsKeepsCustomTitleAndMissingIdReturnsNull() = runBlocking {
        val dao = FakeDao()
        var now = 10L
        val repo = SavedPlaylistRepository(dao, clock = { now })
        val entity = repo.save("Custom", "wy", "playlist", "old-cover", "https://x", listOf(song("1")))
        now = 30L
        val updated = repo.updateContent(
            id = entity.id,
            defaultTitle = "Platform title",
            coverUrl = "new-cover",
            sourceUrl = "",
            songs = listOf(song("3"), song("4"), song("5")),
        )
        assertNotNull(updated)
        assertEquals("Custom", updated!!.title)
        assertEquals("new-cover", updated.coverUrl)
        assertEquals("https://x", updated.sourceUrl)
        assertEquals(3, updated.songCount)
        assertEquals(30L, updated.updatedAt)
        assertEquals(listOf("3", "4", "5"), repo.decodeSongs(updated).map { it.rid })
        assertNull(repo.updateContent("missing", "x", "", "", listOf(song("9"))))
    }

    @Test
    fun deleteRemovesRowAndCorruptJsonDecodesToEmpty() = runBlocking {
        val dao = FakeDao()
        val repo = SavedPlaylistRepository(dao, clock = { 1L })
        val entity = repo.save("List", "wy", "playlist", "", "", listOf(song("1")))
        repo.delete(entity.id)
        assertNull(dao.byId(entity.id))
        val broken = SavedPlaylistEntity(
            id = "bad",
            title = "Bad",
            platform = "wy",
            kind = "playlist",
            songsJson = "{not json",
            songCount = 1,
            createdAt = 1L,
            updatedAt = 1L,
        )
        assertEquals(emptyList<SongItem>(), repo.decodeSongs(broken))
    }
}

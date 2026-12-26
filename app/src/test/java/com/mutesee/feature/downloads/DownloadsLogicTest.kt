package com.mutesee.feature.downloads

import com.mutesee.data.download.DownloadStatus
import com.mutesee.data.download.DownloadTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadsLogicTest {
    @Test fun projectionMatchesFullOrderAndPreservesPreviousSnapshots() {
        val a = task("a", DownloadStatus.PAUSED, 20)
        val b = task("b", DownloadStatus.DOWNLOADING, 10)
        val c = task("c", DownloadStatus.COMPLETED, 30)
        val progress = b.copy(progressBytes = 20)
        val index = DownloadRows("", DownloadFilter.ALL)
        val first = index.project(listOf(a,b,c))
        val second = index.project(listOf(a,progress,c))
        assertEquals(0L, first.first().progressBytes)
        assertEquals(20L, second.first().progressBytes)
        for (filter in DownloadFilter.entries) for (query in listOf("", "artist", "OTHER")) {
            val cache = DownloadRows(query, filter)
            val moved = progress.copy(status = DownloadStatus.COMPLETED, degraded = true)
            val renamed = a.copy(artist = "Other", fileName = "other.mp3")
            for (snapshot in listOf(listOf(a,b,c), listOf(a,progress,c), listOf(a,moved,c),
                listOf(renamed,moved,c), listOf(c,moved,renamed), listOf(c,renamed), emptyList())) {
                assertEquals(filterDownloadTasks(snapshot, query, filter), cache.project(snapshot))
            }
        }
    }

    private fun task(
        id: String,
        status: String,
        createdAt: Long,
        progress: Long = 0L,
        total: Long = 0L,
        fileName: String = "",
        artist: String = "Artist",
        degraded: Boolean = false,
        directUrl: String? = null,
    ) = DownloadTaskEntity(
        id = id,
        title = "Song $id",
        artist = artist,
        source = "kw",
        rid = id,
        requestedLevel = "lossless",
        status = status,
        createdAt = createdAt,
        updatedAt = createdAt,
        progressBytes = progress,
        totalBytes = total,
        fileName = fileName,
        degraded = degraded,
        directUrl = directUrl,
    )

    @Test
    fun activeTasksStayOnTopThenFinishedNewestFirst() {
        val ordered = orderedDownloadTasks(
            listOf(
                task("done-old", DownloadStatus.COMPLETED, 100),
                task("queued", DownloadStatus.QUEUED, 300),
                task("failed", DownloadStatus.FAILED, 400),
                task("downloading-new", DownloadStatus.DOWNLOADING, 500),
                task("downloading-old", DownloadStatus.DOWNLOADING, 200),
                task("done-new", DownloadStatus.COMPLETED, 600),
                task("canceled", DownloadStatus.CANCELED, 250),
            ),
        )
        assertEquals(
            listOf("downloading-new", "downloading-old", "queued", "done-new", "failed", "canceled", "done-old"),
            ordered.map { it.id },
        )
    }

    @Test
    fun progressFractionHandlesActiveCompletedAndUnknownTotals() {
        assertEquals(0.5f, downloadProgressFraction(task("a", DownloadStatus.DOWNLOADING, 1, 50, 100)))
        assertEquals(1f, downloadProgressFraction(task("b", DownloadStatus.DOWNLOADING, 1, 150, 100)))
        assertEquals(1f, downloadProgressFraction(task("c", DownloadStatus.COMPLETED, 1, 0, 0)))
        assertNull(downloadProgressFraction(task("d", DownloadStatus.DOWNLOADING, 1, 10, 0)))
        assertNull(downloadProgressFraction(task("e", DownloadStatus.QUEUED, 1)))
    }

    @Test
    fun mimeTypeFollowsFileExtension() {
        assertEquals("audio/flac", downloadMimeType("Song - Artist.flac"))
        assertEquals("audio/mpeg", downloadMimeType("Song (1).MP3"))
        assertEquals("audio/mp4", downloadMimeType("Song.m4a"))
        assertEquals("audio/ogg", downloadMimeType("Song.ogg"))
        assertNull(downloadMimeType("Song"))
        assertNull(downloadMimeType("Song.unknown"))
    }

    @Test
    fun pausedSitsBelowRunningAndAboveHistory() {
        val ordered = orderedDownloadTasks(
            listOf(
                task("done", DownloadStatus.COMPLETED, 100),
                task("paused", DownloadStatus.PAUSED, 900),
                task("queued", DownloadStatus.QUEUED, 200),
                task("downloading", DownloadStatus.DOWNLOADING, 150),
            ),
        )
        assertEquals(listOf("downloading", "queued", "paused", "done"), ordered.map { it.id })
    }

    @Test
    fun pendingAndFinishedSeparatePausedFromHistory() {
        assertEquals(true, DownloadStatus.isPending(DownloadStatus.PAUSED))
        assertEquals(true, DownloadStatus.isActive(DownloadStatus.DOWNLOADING))
        assertEquals(false, DownloadStatus.isActive(DownloadStatus.PAUSED))
        assertEquals(false, DownloadStatus.isFinished(DownloadStatus.PAUSED))
        assertEquals(true, DownloadStatus.isFinished(DownloadStatus.COMPLETED))
        assertEquals(true, DownloadStatus.isFinished(DownloadStatus.FAILED))
        assertEquals(true, DownloadStatus.isFinished(DownloadStatus.CANCELED))
    }

    @Test
    fun groupedProgressRowsMatchStableSortForEveryFilter() {
        val statuses = listOf(DownloadStatus.QUEUED, DownloadStatus.COMPLETED, DownloadStatus.FAILED,
            DownloadStatus.PAUSED, DownloadStatus.DOWNLOADING, DownloadStatus.CANCELED)
        val recent = List(600) { i ->
            task("$i", statuses[i % statuses.size], 200L - i / 3, degraded = i % 7 == 0)
        }
        for (input in listOf(recent, recent.reversed(), emptyList())) {
            for (filter in DownloadFilter.entries) {
                for (q in listOf("", " Song 1 ", "missing")) {
                    val expected = orderedDownloadTasks(input).filter {
                        downloadMatchesQuery(it, q) && downloadMatchesFilter(it, filter)
                    }
                    assertEquals(expected, filterDownloadTasks(input, q, filter))
                }
            }
        }
    }

    @Test
    fun filterAndQuerySearchDownloadHistory() {
        val tasks = listOf(
            task("1", DownloadStatus.DOWNLOADING, 10),
            task("2", DownloadStatus.PAUSED, 20),
            task("3", DownloadStatus.COMPLETED, 30, fileName = "晴天 - 周杰伦.flac"),
            task("4", DownloadStatus.COMPLETED, 40, fileName = "夜曲.flac", degraded = true),
            task("5", DownloadStatus.FAILED, 50),
        )
        assertEquals(listOf("1", "2", "5", "4", "3"), filterDownloadTasks(tasks, "", DownloadFilter.ALL).map { it.id })
        assertEquals(listOf("1", "2"), filterDownloadTasks(tasks, "", DownloadFilter.ACTIVE).map { it.id })
        assertEquals(listOf("4", "3"), filterDownloadTasks(tasks, "", DownloadFilter.COMPLETED).map { it.id })
        assertEquals(listOf("5"), filterDownloadTasks(tasks, "", DownloadFilter.FAILED).map { it.id })
        assertEquals(listOf("4"), filterDownloadTasks(tasks, "", DownloadFilter.DEGRADED).map { it.id })
        assertEquals(listOf("3"), filterDownloadTasks(tasks, "周杰伦", DownloadFilter.ALL).map { it.id })
        assertEquals(listOf("4"), filterDownloadTasks(tasks, "夜曲", DownloadFilter.ALL).map { it.id })
        assertEquals(listOf("4", "3"), filterDownloadTasks(tasks, "SONG", DownloadFilter.COMPLETED).map { it.id })
        assertEquals(emptyList<String>(), filterDownloadTasks(tasks, "不存在", DownloadFilter.ALL).map { it.id })
    }
}

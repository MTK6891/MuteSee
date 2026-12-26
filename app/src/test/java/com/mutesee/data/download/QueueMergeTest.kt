package com.mutesee.data.download

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class QueueMergeTest {
    private fun task(id: Int, stamp: Long) = DownloadTaskEntity(
        id = id.toString(), title = "song", artist = "", source = "kw", rid = "r$id",
        requestedLevel = "320k", createdAt = stamp, updatedAt = stamp,
    )

    @Test
    fun keepsNewestFirstAndPrefersIncomingIdOnOverlap() {
        val old = listOf(task(1, 15), task(2, 10), task(3, 8))
        val batch = listOf(task(1, 8), task(4, 10))
        assertEquals(listOf(batch[1], old[1], batch[0], old[2]), mergeQueuedTasks(old, batch))
    }

    @Test
    fun matchesReferenceEvenWithClockChangesAndTies() {
        val random = Random(30)
        repeat(100) {
            val old = List(random.nextInt(70)) { task(it, random.nextLong(30)) }.sortedByDescending { it.createdAt }
            val batch = List(random.nextInt(30)) { task(30 + it, random.nextLong(60)) }
            val expected = (batch + old.filter { row -> batch.none { it.id == row.id } }).sortedByDescending { it.createdAt }
            assertEquals(expected, mergeQueuedTasks(old, batch))
        }
    }
}

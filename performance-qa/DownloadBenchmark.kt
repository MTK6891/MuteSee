package com.mutesee.feature.downloads

import com.mutesee.data.download.DownloadStatus
import com.mutesee.data.download.DownloadTaskEntity
import kotlin.system.measureNanoTime

/** Optional standalone JVM harness, compiled as a friend of the app module. */
fun main() {
    val tasks = List(500) { i ->
        DownloadTaskEntity(
            id = i.toString(), title = "Example Track $i", artist = "Artist", source = "kw",
            rid = i.toString(), requestedLevel = "standard", createdAt = 500L - i, updatedAt = 0L,
            status = if (i == 499) DownloadStatus.DOWNLOADING else DownloadStatus.COMPLETED,
        )
    }
    val snapshots = List(200) { tick ->
        tasks.toMutableList().apply { this[499] = last().copy(progressBytes = tick.toLong()) }
    }
    for (query in listOf("", "track")) {
        val projection = DownloadRows(query, DownloadFilter.ALL)
        snapshots.forEach {
            check(projection.project(it) == filterDownloadTasks(it, query, DownloadFilter.ALL))
        }
        fun run(cached: Boolean): Long {
            var checksum = 0L
            val time = measureNanoTime {
                for (snapshot in snapshots) {
                    val rows = if (cached) projection.project(snapshot)
                        else filterDownloadTasks(snapshot, query, DownloadFilter.ALL)
                    checksum += rows.first().progressBytes + rows.size
                }
            }
            check(checksum == 119900L)
            return time
        }
        repeat(8) { run(false); run(true) }
        val old = mutableListOf<Long>()
        val new = mutableListOf<Long>()
        repeat(15) {
            if (it % 2 == 0) { old += run(false); new += run(true) }
            else { new += run(true); old += run(false) }
        }
        println("query='$query' snapshots=200 rows=500 medianBatchMs old=${old.sorted()[7]/1e6} W32=${new.sorted()[7]/1e6}")
    }
}

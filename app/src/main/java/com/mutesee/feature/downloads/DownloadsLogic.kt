package com.mutesee.feature.downloads

import com.mutesee.data.download.DownloadStatus
import com.mutesee.data.download.DownloadTaskEntity

/** Filters offered on the Downloads tab. */
enum class DownloadFilter { ALL, ACTIVE, COMPLETED, FAILED, DEGRADED }

/**
 * One flat order for the downloads tab: active tasks (downloading first, then queued, then
 * paused) sit on top, every finished record follows newest first.
 */
fun orderedDownloadTasks(tasks: List<DownloadTaskEntity>): List<DownloadTaskEntity> =
    tasks.sortedWith(
        compareBy<DownloadTaskEntity> { rank(it.status) }
            .thenByDescending { it.createdAt },
    )

private fun rank(status: String): Int = when (status) {
    DownloadStatus.DOWNLOADING -> 0
    DownloadStatus.QUEUED -> 1
    DownloadStatus.PAUSED -> 2
    else -> 3
}

/** Progress fraction of a task for its progress bar; null when it cannot be measured yet. */
fun downloadProgressFraction(task: DownloadTaskEntity): Float? = when {
    task.status == DownloadStatus.COMPLETED -> 1f
    task.totalBytes > 0L -> (task.progressBytes.toFloat() / task.totalBytes.toFloat()).coerceIn(0f, 1f)
    else -> null
}

/** MIME type used when opening a finished download by its file name. */
fun downloadMimeType(fileName: String): String? = when (fileName.substringAfterLast('.', "").lowercase()) {
    "mp3" -> "audio/mpeg"
    "flac" -> "audio/flac"
    "m4a" -> "audio/mp4"
    "ogg" -> "audio/ogg"
    "wav" -> "audio/wav"
    "aac" -> "audio/aac"
    else -> null
}

/** True when [task] matches the search [query] (title, artist or saved file name). */
fun downloadMatchesQuery(task: DownloadTaskEntity, query: String): Boolean =
    matchesNormalizedQuery(task, query.trim().lowercase())

private fun matchesNormalizedQuery(task: DownloadTaskEntity, q: String): Boolean {
    if (q.isEmpty()) return true
    return task.title.lowercase().contains(q) ||
        task.artist.lowercase().contains(q) ||
        task.fileName.lowercase().contains(q)
}

/** True when [task] passes the status filter chip. */
fun downloadMatchesFilter(task: DownloadTaskEntity, filter: DownloadFilter): Boolean = when (filter) {
    DownloadFilter.ALL -> true
    DownloadFilter.ACTIVE -> DownloadStatus.isPending(task.status)
    DownloadFilter.COMPLETED -> task.status == DownloadStatus.COMPLETED
    DownloadFilter.FAILED -> task.status == DownloadStatus.FAILED
    DownloadFilter.DEGRADED -> task.degraded
}

/** Applies the search box and status filter, keeping the tab's pinned ordering. */
fun filterDownloadTasks(
    tasks: List<DownloadTaskEntity>,
    query: String,
    filter: DownloadFilter,
): List<DownloadTaskEntity> {
    val q = query.trim().lowercase()
    val groups = Array(4) { ArrayList<DownloadTaskEntity>() }
    var newestFirst = true
    var previous = Long.MAX_VALUE
    for (task in tasks) {
        if (!downloadMatchesFilter(task, filter) || !matchesNormalizedQuery(task, q)) continue
        if (task.createdAt > previous) newestFirst = false
        previous = task.createdAt
        groups[rank(task.status)].add(task)
    }
    // The engine emits newest first, so progress updates only need a stable partition.
    if (!newestFirst) groups.forEach { group -> group.sortByDescending { it.createdAt } }
    val only = groups.singleOrNull { it.isNotEmpty() }
    return only ?: groups.flatMap { it }
}

/**
 * UI-only, scoped to one query and filter. The engine publishes immutable snapshots.
 * A byte-count update must not re-run case folding, filtering or sorting for every song.
 * Keep a single index and never mutate the previous frame's list.
 */
internal class DownloadRows(private val query: String, private val filter: DownloadFilter) {
    private var previous: List<DownloadTaskEntity>? = null
    private var visible = emptyList<DownloadTaskEntity>()
    private var index = emptyMap<String, Int>()

    fun project(tasks: List<DownloadTaskEntity>): List<DownloadTaskEntity> {
        val old = previous
        if (old === tasks) return visible
        if (old == null || old.size != tasks.size) return rebuild(tasks)
        var updated: ArrayList<DownloadTaskEntity>? = null
        for (i in tasks.indices) {
            val before = old[i]
            val after = tasks[i]
            if (before === after) continue
            if (before.id != after.id || before.status != after.status ||
                before.createdAt != after.createdAt || before.degraded != after.degraded ||
                before.title != after.title || before.artist != after.artist || before.fileName != after.fileName
            ) return rebuild(tasks)
            val position = index[after.id] ?: continue
            if (updated == null) updated = ArrayList(visible)
            updated[position] = after
        }
        previous = tasks
        if (updated != null) visible = updated
        return visible
    }

    private fun rebuild(tasks: List<DownloadTaskEntity>): List<DownloadTaskEntity> {
        visible = filterDownloadTasks(tasks, query, filter)
        index = HashMap<String, Int>(visible.size).also { map ->
            visible.forEachIndexed { i, task -> map[task.id] = i }
        }
        previous = tasks
        return visible
    }
}

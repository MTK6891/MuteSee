package com.mutesee.data.download

/** The engine keeps [current] newest first. New rows precede old ones on timestamp ties. */
internal fun mergeQueuedTasks(
    current: List<DownloadTaskEntity>,
    entities: List<DownloadTaskEntity>,
): List<DownloadTaskEntity> {
    if (entities.isEmpty()) return current
    val incomingIds = entities.mapTo(HashSet(entities.size * 2)) { it.id }
    val merged = ArrayList<DownloadTaskEntity>(entities.size + current.size)
    merged.addAll(entities)
    merged.sortByDescending { it.createdAt }
    val overlaps = current.isNotEmpty() && current.first().createdAt > merged.last().createdAt
    current.filterTo(merged) { it.id !in incomingIds }
    if (overlaps) merged.sortByDescending { it.createdAt }
    return merged
}

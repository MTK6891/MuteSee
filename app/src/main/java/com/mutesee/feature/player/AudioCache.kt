package com.mutesee.feature.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import com.mutesee.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.TreeMap

/** Cache size choices offered in settings (megabytes). */
val CacheLimitOptionsMb: List<Int> = listOf(128, 256, 512, 1024, 2048)

/** Default cache size in megabytes, matching the default in AppSettings. */
const val DefaultCacheLimitMb: Int = 512

/** Index of [cacheLimitMb] in [CacheLimitOptionsMb], falling back to the closest smaller option. */
fun cacheLimitIndex(cacheLimitMb: Int): Int {
    val exact = CacheLimitOptionsMb.indexOf(cacheLimitMb)
    if (exact >= 0) return exact
    return CacheLimitOptionsMb.indexOfLast { it <= cacheLimitMb }.coerceAtLeast(0)
}

/** Human-readable size such as "128 MB", "512 MB", "1 GB", "1.5 GB". */
fun formatCacheSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val mb = safe / (1024.0 * 1024.0)
    return when {
        mb >= 1024.0 -> {
            val gb = mb / 1024.0
            if (gb >= 100.0 || gb % 1.0 < 0.05) {
                String.format(Locale.US, "%.0f GB", gb)
            } else {
                String.format(Locale.US, "%.1f GB", gb)
            }
        }
        mb >= 100.0 -> String.format(Locale.US, "%.0f MB", mb)
        else -> String.format(Locale.US, "%.1f MB", mb)
    }
}

/**
 * Evicts least recently used entries when the cache exceeds a limit that can change at
 * runtime (the user picks a new cache size in settings).
 */
class DynamicCacheEvictor(private val maxBytes: () -> Long) : CacheEvictor {
    private val access = TreeMap<Long, MutableList<String>>()
    private val accessByKey = HashMap<String, Long>()
    private var seeded = false
    private var lastSeenKey: String? = null

    @Synchronized
    private fun seed(cache: Cache) {
        if (seeded) return
        seeded = true
        try {
            for (key in cache.keys) {
                val touched = cache.getCachedSpans(key).maxOfOrNull { it.lastTouchTimestamp } ?: 0L
                put(key, touched)
            }
        } catch (_: Exception) {
            // A broken cache index should not stop playback; trimming simply starts empty.
        }
    }

    @Synchronized
    private fun put(key: String, timestamp: Long) {
        val previous = accessByKey.remove(key)
        if (previous != null) {
            val bucket = access[previous]
            bucket?.remove(key)
            if (bucket.isNullOrEmpty()) access.remove(previous)
        }
        accessByKey[key] = timestamp
        access.getOrPut(timestamp) { mutableListOf() }.add(key)
    }

    @Synchronized
    private fun removeKey(key: String) {
        val previous = accessByKey.remove(key) ?: return
        val bucket = access[previous]
        bucket?.remove(key)
        if (bucket.isNullOrEmpty()) access.remove(previous)
    }

    @Synchronized
    private fun trim(cache: Cache, reserve: Long) {
        val limit = maxBytes().coerceAtLeast(1L)
        var total = cache.cacheSpace
        if (total + reserve <= limit) return
        val victims = ArrayList<String>()
        for (bucket in access.values) victims.addAll(bucket)
        for (key in victims) {
            if (total + reserve <= limit) break
            val size = cache.getCachedSpans(key).sumOf { it.length }
            cache.removeResource(key)
            removeKey(key)
            total -= size
        }
    }

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        synchronized(this) {
            seed(cache)
            lastSeenKey = key
            put(key, System.currentTimeMillis())
            trim(cache, reserve = length.coerceAtLeast(0L))
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        synchronized(this) {
            seed(cache)
            put(span.key, System.currentTimeMillis())
            trim(cache, reserve = 0L)
        }
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        synchronized(this) {
            removeKey(span.key)
        }
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        synchronized(this) {
            seed(cache)
            put(newSpan.key, System.currentTimeMillis())
            trim(cache, reserve = 0L)
        }
    }
}

/**
 * Disk cache for played audio. The size limit follows [SettingsRepository]; entries beyond
 * the limit are evicted least-recently-used first, and [clear] wipes everything.
 */
@OptIn(UnstableApi::class)
class AudioCache(
    context: Context,
    private val settings: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.cacheDir, "audio-cache")
    private val evictor = DynamicCacheEvictor { limitBytes() }

    private val simpleCache: SimpleCache by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SimpleCache(directory, evictor, StandaloneDatabaseProvider(appContext))
    }

    fun limitBytes(): Long =
        settings.settings.value.cacheLimitMb.coerceAtLeast(0).toLong() * 1024L * 1024L

    fun cache(): Cache = simpleCache

    /** Bytes currently stored on disk. */
    fun usedBytes(): Long = runCatching { simpleCache.cacheSpace }.getOrDefault(0L)

    /** Deletes least recently used entries until the cache fits the current limit. */
    suspend fun trimToLimit() = withContext(Dispatchers.IO) {
        runCatching {
            val c = simpleCache
            val limit = limitBytes()
            var total = c.cacheSpace
            if (total <= limit) return@runCatching
            data class Entry(val key: String, val size: Long, val touched: Long)
            val entries = c.keys.map { key ->
                val spans = c.getCachedSpans(key)
                Entry(key, spans.sumOf { it.length }, spans.maxOfOrNull { it.lastTouchTimestamp } ?: 0L)
            }.sortedBy { it.touched }
            for (entry in entries) {
                if (total <= limit) break
                c.removeResource(entry.key)
                total -= entry.size
            }
        }
    }

    /** Removes every cached song. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching {
            val c = simpleCache
            c.keys.toList().forEach { key ->
                try {
                    c.removeResource(key)
                } catch (_: Exception) {
                    // Skip an entry that vanished or is busy; the rest still gets cleared.
                }
            }
        }
    }
}

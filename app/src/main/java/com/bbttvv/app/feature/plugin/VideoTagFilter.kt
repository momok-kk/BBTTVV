package com.bbttvv.app.feature.plugin

import com.bbttvv.app.data.model.response.VideoItem
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** Looks up public archive tags only for configured rules. Completed matches survive the batch deadline. */
internal class VideoTagFilter(
    private val loadTags: suspend (String) -> List<String>,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val batchTimeoutMs: Long = 1_200L,
) {
    private data class Entry(val tags: List<String>, val loadedAtMs: Long)

    private val cache = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private val requests = Semaphore(4)
    private val lookupLocks = List(16) { Mutex() }

    suspend fun findMatches(items: List<VideoItem>, keywords: List<String>): Map<String, String> {
        if (items.isEmpty() || keywords.isEmpty()) return emptyMap()
        val ids = items.map { it.bvid }.filter { it.isNotBlank() }.distinct()
        val matches = ConcurrentHashMap<String, String>()
        withTimeoutOrNull(batchTimeoutMs) {
            coroutineScope {
                ids.map { bvid ->
                    async {
                        val tags = tagsFor(bvid)
                        keywords.firstOrNull { word -> tags.any { it.contains(word, ignoreCase = true) } }
                            ?.let { matches[bvid] = it }
                    }
                }.awaitAll()
            }
        }
        return matches
    }

    private fun cachedTags(bvid: String): List<String>? = synchronized(cache) {
        val entry = cache[bvid] ?: return@synchronized null
        if (nowMs() - entry.loadedAtMs < CACHE_TTL_MS) return@synchronized entry.tags
        cache.remove(bvid)
        null
    }

    private suspend fun tagsFor(bvid: String): List<String> {
        cachedTags(bvid)?.let { return it }
        return lookupLocks[(bvid.hashCode() and Int.MAX_VALUE) % lookupLocks.size].withLock {
            cachedTags(bvid)?.let { return@withLock it }
            val tags = try {
                requests.withPermit { loadTags(bvid) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withLock emptyList()
            }
            synchronized(cache) {
                cache[bvid] = Entry(tags, nowMs())
                if (cache.size > MAX_CACHE_ENTRIES) cache.remove(cache.keys.first())
            }
            tags
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 30 * 60 * 1_000L
        const val MAX_CACHE_ENTRIES = 512
    }
}

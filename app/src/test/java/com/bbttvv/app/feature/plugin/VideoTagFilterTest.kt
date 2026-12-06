package com.bbttvv.app.feature.plugin

import com.bbttvv.app.data.model.response.VideoItem
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTagFilterTest {
    @Test
    fun `tags are opt in and cached by video rather than by rule`() = runBlocking {
        val video = VideoItem(bvid = "BV1")
        var calls = 0
        var now = 0L
        val filter = VideoTagFilter(loadTags = {
            calls++
            listOf("LAN party")
        }, nowMs = { now })

        assertTrue(filter.findMatches(listOf(video), emptyList()).isEmpty())
        assertEquals(0, calls)
        assertEquals(mapOf("BV1" to "lan"), filter.findMatches(listOf(video, video), listOf("lan")))
        assertTrue(filter.findMatches(listOf(video), listOf("outdoors")).isEmpty())
        assertEquals(1, calls)

        now += 30 * 60 * 1_000L
        assertEquals(mapOf("BV1" to "party"), filter.findMatches(listOf(video), listOf("party")))
        assertEquals(2, calls)
    }

    @Test
    fun `deadline retains completed matches and failures can retry`() = runBlocking {
        var recovered = false
        val candidates = listOf("fast", "slow", "failed").map { VideoItem(bvid = it) }
        val filter = VideoTagFilter(batchTimeoutMs = 250, loadTags = { id ->
            when {
                id == "slow" -> awaitCancellation()
                id == "failed" && !recovered -> error("offline")
                else -> listOf("promotion")
            }
        })

        assertEquals(mapOf("fast" to "promotion"), filter.findMatches(candidates, listOf("promotion")))
        recovered = true
        assertEquals(mapOf("failed" to "promotion"), filter.findMatches(listOf(candidates.last()), listOf("promotion")))
    }
}

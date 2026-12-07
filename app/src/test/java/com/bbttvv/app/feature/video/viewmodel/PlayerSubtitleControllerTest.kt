package com.bbttvv.app.feature.video.viewmodel

import com.bbttvv.app.core.util.SubtitleCue
import com.bbttvv.app.data.model.response.PlayerInfoData
import com.bbttvv.app.data.model.response.SubtitleInfo
import com.bbttvv.app.data.model.response.SubtitleItem
import com.bbttvv.app.feature.video.screen.SubtitleTimeline
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSubtitleControllerTest {
    private val playerInfo = PlayerInfoData(
        subtitle = SubtitleInfo(subtitles = listOf(
            SubtitleItem(id = 1L, lan = "zh-CN", subtitleUrl = "https://i0.hdslb.com/example.json"),
        )),
    )
    private val cues = listOf(SubtitleCue(100L, 200L, "字幕示例"))

    @Test
    fun `subtitle fetch waits for user and failed cue load can retry or turn off`() = runBlocking {
        var metadataRequests = 0
        var cueRequests = 0
        val controller = PlayerSubtitleController(
            scope = this,
            getPlayerInfo = { _, _ -> metadataRequests++; Result.success(playerInfo) },
            getCues = { _, _, _ ->
                cueRequests++
                if (cueRequests == 1) Result.failure(IllegalStateException()) else Result.success(cues)
            },
        )
        controller.setMedia("BV_TEST", 1L)
        assertEquals(0, metadataRequests)
        controller.loadTracks()
        yield()
        val track = requireNotNull(controller.uiState.value.tracks).single()
        assertEquals(SUBTITLE_OFF, controller.uiState.value.selectedKey)
        assertEquals(0, cueRequests)
        controller.select(track.key)
        yield()
        assertEquals("字幕加载失败", controller.uiState.value.error)
        controller.select(SUBTITLE_RETRY)
        yield()
        assertEquals(cues, controller.uiState.value.cues)
        controller.select(SUBTITLE_OFF)
        assertEquals(SUBTITLE_OFF, controller.uiState.value.selectedKey)
        assertTrue(controller.uiState.value.cues.isEmpty())
    }

    @Test
    fun `changing media discards the old subtitle response`() = runBlocking {
        val oldCues = CompletableDeferred<Result<List<SubtitleCue>>>()
        val controller = PlayerSubtitleController(
            scope = this,
            getPlayerInfo = { _, _ -> Result.success(playerInfo) },
            getCues = { _, _, _ -> oldCues.await() },
        )
        controller.setMedia("BV_TEST", 1L)
        controller.loadTracks()
        yield()
        controller.select(requireNotNull(controller.uiState.value.tracks).single().key)
        yield()
        controller.setMedia("BV_TEST", 2L)
        oldCues.complete(Result.success(cues))
        yield()
        assertEquals(PlayerSubtitleUiState(), controller.uiState.value)
    }

    @Test
    fun `subtitle timeline handles gaps overlaps and backwards seeks`() {
        val timeline = SubtitleTimeline(listOf(
            SubtitleCue(100L, 500L, "第一条"),
            SubtitleCue(200L, 350L, "第二条"),
        ))
        assertNull(timeline.textAt(99L))
        assertEquals("第二条", timeline.textAt(200L))
        assertEquals("第一条", timeline.textAt(350L))
        assertNull(timeline.textAt(500L))
        assertEquals("第一条", timeline.textAt(100L))
    }
}

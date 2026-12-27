package com.bbttvv.app.data.model.response

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockModelsTest {
    @Test
    fun `cid accepts string response and chapter remains navigable`() {
        val segment = Json { ignoreUnknownKeys = true }.decodeFromString<SponsorSegment>(
            """{"segment":[12.5,12.5],"UUID":"chapter-1","category":"chapter","actionType":"chapter","cid":"987"}"""
        )

        assertEquals(987L, segment.cid)
        assertEquals(12_500L, segment.startTimeMs)
        assertTrue(segment.isNavigationType)
    }

    @Test
    fun `community category action support matches upstream table`() {
        assertTrue(SponsorActionType.supports(SponsorCategory.PADDING, SponsorActionType.SKIP))
        assertTrue(SponsorActionType.supports(SponsorCategory.JUMPSCARE, SponsorActionType.MUTE))
        assertTrue(SponsorActionType.supports(SponsorCategory.POI_HIGHLIGHT, SponsorActionType.POI))
        assertFalse(SponsorActionType.supports(SponsorCategory.JUMPSCARE, SponsorActionType.SKIP))
        assertFalse(SponsorActionType.supports(SponsorCategory.PADDING, SponsorActionType.MUTE))
        assertEquals("惊吓片段", SponsorCategory.getCategoryName(SponsorCategory.JUMPSCARE))
        assertEquals("填充内容/前黑/后黑", SponsorCategory.getCategoryName(SponsorCategory.PADDING))
    }
}

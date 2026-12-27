package com.bbttvv.app.core.player

import com.bbttvv.app.data.model.response.SponsorActionType
import com.bbttvv.app.data.model.response.SponsorCategory
import com.bbttvv.app.data.model.response.SponsorSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockSkipPolicyTest {
    @Test
    fun `ordinary segment is kept before playback end`() {
        assertEquals(
            119_000L,
            resolveSponsorBlockSkipTargetPositionMs(
                requestedPositionMs = 121_500L,
                durationMs = 120_000L,
                category = SponsorCategory.SPONSOR,
            )
        )
    }

    @Test
    fun `outro may finish naturally`() {
        assertEquals(
            120_000L,
            resolveSponsorBlockSkipTargetPositionMs(
                requestedPositionMs = 121_500L,
                durationMs = 120_000L,
                category = SponsorCategory.OUTRO,
            )
        )
    }

    @Test
    fun `unknown duration preserves nonnegative requested position`() {
        assertEquals(42_000L, resolveSponsorBlockSkipTargetPositionMs(42_000L, 0L, SponsorCategory.SPONSOR))
        assertEquals(0L, resolveSponsorBlockSkipTargetPositionMs(-1L, 0L, SponsorCategory.SPONSOR))
    }

    @Test
    fun `active mute segment covers its half open range only`() {
        val segments = listOf(
            muteSegment("jumpscare", 20f, 22f, SponsorCategory.JUMPSCARE),
            muteSegment("muted-sponsor", 30f, 32f, SponsorCategory.SPONSOR),
        )
        val enabled = setOf(SponsorCategory.JUMPSCARE, SponsorCategory.SPONSOR)
        val isEnabled: (String) -> Boolean = { it in enabled }

        assertNull(findActiveSponsorMuteSegment(segments, 19_999L, isEnabled))
        assertNotNull(findActiveSponsorMuteSegment(segments, 20_000L, isEnabled))
        assertNotNull(findActiveSponsorMuteSegment(segments, 21_999L, isEnabled))
        assertNull(findActiveSponsorMuteSegment(segments, 22_000L, isEnabled))
        assertNotNull(findActiveSponsorMuteSegment(segments, 30_500L, isEnabled))
    }

    @Test
    fun `disabled category or non mute action never mutes playback`() {
        val segments = listOf(
            muteSegment("jumpscare", 20f, 22f, SponsorCategory.JUMPSCARE),
            muteSegment("skip-row", 20f, 22f, SponsorCategory.SPONSOR, SponsorActionType.SKIP),
        )

        assertNull(findActiveSponsorMuteSegment(segments, 21_000L) { false })
        assertNull(findActiveSponsorMuteSegment(segments.drop(1), 21_000L) { true })
    }

    @Test
    fun `mute lookahead triggers focused polling shortly before and after the segment`() {
        val segments = listOf(muteSegment("jumpscare", 20f, 22f, SponsorCategory.JUMPSCARE))
        val enabled: (String) -> Boolean = { true }
        val disabled: (String) -> Boolean = { false }

        assertFalse(hasSponsorMuteSegmentNear(segments, 17_999L, enabled))
        assertTrue(hasSponsorMuteSegmentNear(segments, 18_000L, enabled))
        assertTrue(hasSponsorMuteSegmentNear(segments, 21_000L, enabled))
        assertTrue(hasSponsorMuteSegmentNear(segments, 22_999L, enabled))
        assertFalse(hasSponsorMuteSegmentNear(segments, 23_000L, enabled))
        assertFalse(hasSponsorMuteSegmentNear(segments, 21_000L, disabled))
    }

    private fun muteSegment(
        uuid: String,
        startSeconds: Float,
        endSeconds: Float,
        category: String,
        actionType: String = SponsorActionType.MUTE,
    ) = SponsorSegment(
        segment = listOf(startSeconds, endSeconds),
        UUID = uuid,
        category = category,
        actionType = actionType,
    )
}

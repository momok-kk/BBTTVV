package com.bbttvv.app.core.player

import com.bbttvv.app.data.model.response.SponsorCategory
import com.bbttvv.app.data.model.response.SponsorSegment

private const val SPONSOR_SKIP_END_GUARD_MS = 1_000L
private const val SPONSOR_MUTE_POLL_LOOKAHEAD_MS = 2_000L
private const val SPONSOR_MUTE_POLL_LINGER_MS = 1_000L

/**
 * Keeps ordinary SponsorBlock skips inside the playable timeline. Only an outro is allowed to
 * reach the exact media end, where Media3 may naturally transition to STATE_ENDED.
 */
internal fun resolveSponsorBlockSkipTargetPositionMs(
    requestedPositionMs: Long,
    durationMs: Long,
    category: String,
): Long {
    val safeRequestedPositionMs = requestedPositionMs.coerceAtLeast(0L)
    if (durationMs <= 0L) return safeRequestedPositionMs
    if (category == SponsorCategory.OUTRO) {
        return safeRequestedPositionMs.coerceAtMost(durationMs)
    }
    return safeRequestedPositionMs.coerceAtMost(
        (durationMs - SPONSOR_SKIP_END_GUARD_MS).coerceAtLeast(0L)
    )
}

/**
 * Returns the mute segment covering [currentPositionMs], if the community service supplied one
 * for an enabled category. Mute segments silence playback instead of seeking over the content.
 */
internal fun findActiveSponsorMuteSegment(
    segments: List<SponsorSegment>,
    currentPositionMs: Long,
    isCategoryEnabled: (String) -> Boolean,
): SponsorSegment? {
    if (currentPositionMs < 0L) return null
    return segments.firstOrNull { segment ->
        segment.isMuteType &&
            isCategoryEnabled(segment.category) &&
            segment.endTimeMs > segment.startTimeMs &&
            currentPositionMs >= segment.startTimeMs &&
            currentPositionMs < segment.endTimeMs
    }
}

/**
 * True while a mute segment is active or close enough that the player should check the position
 * more frequently, so short jumpscare segments are muted and restored on time.
 */
internal fun hasSponsorMuteSegmentNear(
    segments: List<SponsorSegment>,
    currentPositionMs: Long,
    isCategoryEnabled: (String) -> Boolean,
    lookAheadMs: Long = SPONSOR_MUTE_POLL_LOOKAHEAD_MS,
    lingerMs: Long = SPONSOR_MUTE_POLL_LINGER_MS,
): Boolean {
    if (currentPositionMs < 0L) return false
    return segments.any { segment ->
        segment.isMuteType &&
            isCategoryEnabled(segment.category) &&
            segment.endTimeMs > segment.startTimeMs &&
            currentPositionMs >= segment.startTimeMs - lookAheadMs &&
            currentPositionMs < segment.endTimeMs + lingerMs
    }
}

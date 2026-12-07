package com.bbttvv.app.feature.video.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.tv.material3.Text
import com.bbttvv.app.core.util.SubtitleCue
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PlayerSubtitleOverlay(
    player: Player,
    cues: List<SubtitleCue>,
    overlayMode: PlayerOverlayMode,
    modifier: Modifier = Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val timeline = remember(cues) { SubtitleTimeline(cues) }
    var text by remember(timeline) { mutableStateOf<String?>(null) }
    LaunchedEffect(player, timeline, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var ticker: Job? = null
            fun updateText() {
                text = timeline.textAt(player.currentPosition)
            }
            fun sync() {
                updateText()
                if (!player.isPlaying) {
                    ticker?.cancel()
                    ticker = null
                } else if (ticker == null) {
                    ticker = launch {
                        while (true) {
                            delay(100L)
                            updateText()
                        }
                    }
                }
            }
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) {
                        sync()
                    }
                }
            }
            player.addListener(listener)
            try {
                sync()
                awaitCancellation()
            } finally {
                player.removeListener(listener)
            }
        }
    }

    val caption = text ?: return
    Text(
        text = caption,
        modifier = modifier
            .padding(bottom = if (overlayMode == PlayerOverlayMode.FullControls) 165.dp else 32.dp)
            .padding(horizontal = 36.dp)
            .widthIn(max = 700.dp)
            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        color = Color.White,
        textAlign = TextAlign.Center,
        fontSize = 19.sp,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
}

internal class SubtitleTimeline(cues: List<SubtitleCue>) {
    private val ordered = cues.sortedBy(SubtitleCue::startMs)
    private val latestEndThroughIndex = LongArray(ordered.size).also { ends ->
        var latestEnd = 0L
        ordered.forEachIndexed { index, cue ->
            latestEnd = maxOf(latestEnd, cue.endMs)
            ends[index] = latestEnd
        }
    }

    fun textAt(positionMs: Long): String? {
        var low = 0
        var high = ordered.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (ordered[middle].startMs <= positionMs) low = middle + 1 else high = middle
        }
        // Prefer the latest cue and keep an earlier overlapping cue visible after it ends.
        var index = low - 1
        while (index >= 0 && latestEndThroughIndex[index] > positionMs) {
            val cue = ordered[index]
            if (positionMs < cue.endMs) return cue.content
            index--
        }
        return null
    }
}

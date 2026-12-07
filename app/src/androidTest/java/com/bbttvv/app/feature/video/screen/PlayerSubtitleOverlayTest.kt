package com.bbttvv.app.feature.video.screen

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.bbttvv.app.MainActivity
import com.bbttvv.app.core.util.SubtitleCue
import com.bbttvv.app.ui.theme.AppTheme
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerSubtitleOverlayTest {
    @Test
    fun pausedSeekRefreshesCaptionAndClearsItBetweenCues() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val bytes = silentAudio()
        val cues = listOf(SubtitleCue(0L, 2_000L, "第一处字幕"), SubtitleCue(4_000L, 6_000L, "第二处字幕"))
        lateinit var player: ExoPlayer
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                player = ExoPlayer.Builder(activity).build().apply {
                    val source = ProgressiveMediaSource.Factory { ByteArrayDataSource(bytes) }
                        .createMediaSource(MediaItem.fromUri(Uri.parse("memory://subtitle-test.wav")))
                    setMediaSource(source)
                    prepare()
                }
                activity.setContent {
                    AppTheme {
                        Box(Modifier.fillMaxSize()) {
                            PlayerSubtitleOverlay(player, cues, PlayerOverlayMode.Hidden, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
            try {
                assertTrue(device.wait(Until.hasObject(By.text("第一处字幕")), 5_000))
                scenario.onActivity { player.seekTo(5_000L) }
                assertTrue(device.wait(Until.hasObject(By.text("第二处字幕")), 5_000))
                scenario.onActivity { player.seekTo(3_000L) }
                assertTrue(device.wait(Until.gone(By.text("第二处字幕")), 5_000))
                assertTrue(!device.hasObject(By.text("第一处字幕")))
            } finally {
                scenario.onActivity { player.release() }
            }
        }
    }

    private fun silentAudio(): ByteArray {
        val sampleRate = 16_000
        val dataBytes = sampleRate * 2 * 8
        return ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()
    }
}

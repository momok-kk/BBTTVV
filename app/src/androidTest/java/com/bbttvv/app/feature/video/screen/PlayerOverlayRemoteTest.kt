package com.bbttvv.app.feature.video.screen

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bbttvv.app.feature.video.viewmodel.PlayerPlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerOverlayRemoteTest {
    private val overlay = PlayerOverlayStateMachine()
    private val effects = mutableListOf<PlayerOverlayEffect>()
    private val playback = PlayerPlaybackState(positionMs = 30_000, durationMs = 120_000)

    @Test
    fun backDuringScrubRestoresPlaybackAndIgnoresRepeatsAndRelease() {
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        overlay.promotePendingSeekToScrub(playback, { true }, effects::add)
        overlay.tickScrubPreview(playback, effects::add)
        assertTrue(overlay.uiState.isScrubbing)

        overlay.handleBack(effects::add)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = 2)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, action = KeyEvent.ACTION_UP)
        overlay.tickScrubPreview(playback, effects::add)

        assertFalse(overlay.uiState.isScrubbing)
        assertNull(overlay.uiState.simpleSeekState)
        assertEquals(PlayerFullControlsFocus.Progress, overlay.uiState.fullControlsFocus)
        assertEquals(PlayerOverlayEffect.ResumeAfterCanceledSeek, effects.last())
        assertTrue(effects.none { it is PlayerOverlayEffect.FinishSeekScrub || it is PlayerOverlayEffect.SeekBy })

        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, action = KeyEvent.ACTION_UP)
        assertEquals(PlayerOverlayEffect.SeekBy(10_000), effects.last())
    }

    @Test
    fun onlyOriginalSeekKeyReleaseCommitsDragAndPausedPlaybackStaysPaused() {
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        overlay.promotePendingSeekToScrub(playback, { false }, effects::add)
        overlay.tickScrubPreview(playback, effects::add)
        val target = requireNotNull(overlay.uiState.scrubPreviewPositionMs)

        key(KeyEvent.KEYCODE_DPAD_LEFT, action = KeyEvent.ACTION_UP)
        assertTrue(overlay.uiState.isScrubbing)

        key(KeyEvent.KEYCODE_DPAD_RIGHT, action = KeyEvent.ACTION_UP)
        assertFalse(overlay.uiState.isScrubbing)
        assertTrue(PlayerOverlayEffect.FinishSeekScrub(target, false) in effects)
    }

    @Test
    fun qualitySkipsDisabledRowsAndKeepsFocusOnFailure() {
        val options = listOf(
            PanelOption("120", "4K", isEnabled = false),
            PanelOption("80", "1080P"),
            PanelOption("64", "720P", isEnabled = false),
            PanelOption("32", "480P", isSelected = true),
        )
        overlay.activateAction(PlayerAction.Quality, effects::add)
        overlay.syncPanelOptions(options)
        assertEquals("32", overlay.uiState.selectedPanelKey)

        key(KeyEvent.KEYCODE_DPAD_UP, options)
        assertEquals("80", overlay.uiState.selectedPanelKey)
        key(KeyEvent.KEYCODE_DPAD_CENTER, options)
        assertEquals(PlayerOverlayEffect.ChangeQuality(80), effects.single())
        assertTrue(overlay.uiState.isChangingQuality)

        overlay.completeQualityChange("该画质不可用")
        overlay.syncPanelOptions(options)
        assertEquals(PlayerAction.Quality, overlay.uiState.activePanel)
        assertEquals("80", overlay.uiState.selectedPanelKey)
        assertEquals("该画质不可用", overlay.uiState.qualityError)

        key(KeyEvent.KEYCODE_DPAD_CENTER, options)
        overlay.completeQualityChange(null)
        assertNull(overlay.uiState.activePanel)
        assertEquals(PlayerFullControlsFocus.Actions, overlay.uiState.fullControlsFocus)
    }

    @Test
    fun qualityBackCancelsPendingRequest() {
        val options = listOf(PanelOption("80", "1080P"))
        overlay.activateAction(PlayerAction.Quality, effects::add)
        overlay.syncPanelOptions(options)
        key(KeyEvent.KEYCODE_DPAD_CENTER, options)
        overlay.handleBack(effects::add)

        assertEquals(PlayerOverlayEffect.CancelQualityChange, effects.last())
        assertNull(overlay.uiState.activePanel)
        assertEquals(PlayerFullControlsFocus.Actions, overlay.uiState.fullControlsFocus)
    }

    @Test
    fun downBeforePanelOptionsArriveMovesFromInitiallySelectedRow() {
        overlay.activateAction(PlayerAction.Quality, effects::add)
        key(KeyEvent.KEYCODE_DPAD_DOWN, emptyList())
        overlay.syncPanelOptions(
            listOf(
                PanelOption("80", "1080P"),
                PanelOption("64", "720P", isSelected = true),
                PanelOption("32", "480P", isEnabled = false),
                PanelOption("16", "360P"),
            )
        )

        assertEquals("16", overlay.uiState.selectedPanelKey)
    }

    @Test
    fun danmakuArrowsAdjustNumericRowsAndConfirmTogglesSwitch() {
        val options = listOf(
            PanelOption("enabled", "弹幕开关"),
            PanelOption("opacity", "透明度", isAdjustable = true),
        )
        overlay.activateAction(PlayerAction.Danmaku, effects::add)
        overlay.syncPanelOptions(options)

        key(KeyEvent.KEYCODE_DPAD_CENTER, options)
        key(KeyEvent.KEYCODE_DPAD_DOWN, options)
        key(KeyEvent.KEYCODE_DPAD_LEFT, options)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, options)
        key(KeyEvent.KEYCODE_DPAD_CENTER, options)

        assertEquals(
            listOf(
                PlayerOverlayEffect.ActivateDanmakuSetting("enabled"),
                PlayerOverlayEffect.ActivateDanmakuSetting("opacity", -1),
                PlayerOverlayEffect.ActivateDanmakuSetting("opacity", 1),
            ),
            effects,
        )
        assertEquals(PlayerAction.Danmaku, overlay.uiState.activePanel)
    }

    private fun key(
        keyCode: Int,
        options: List<PanelOption> = emptyList(),
        action: Int = KeyEvent.ACTION_DOWN,
        repeatCount: Int = 0,
    ) {
        overlay.handleKeyEvent(
            event = KeyEvent(0L, 0L, action, keyCode, repeatCount),
            playbackState = playback,
            actions = PlayerAction.entries,
            panelOptions = options,
            pauseForSeekScrub = { true },
            onEffect = effects::add,
        )
    }
}

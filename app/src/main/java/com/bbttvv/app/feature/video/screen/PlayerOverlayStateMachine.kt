package com.bbttvv.app.feature.video.screen

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bbttvv.app.feature.video.viewmodel.PlayerPlaybackState
import com.bbttvv.app.ui.input.isTvBackKey
import com.bbttvv.app.ui.input.isTvConfirmKey
import com.bbttvv.app.ui.input.resolveTvSinglePress

internal enum class PlayerOverlayMode {
    Hidden,
    FullControls,
}

internal enum class PlayerFullControlsFocus {
    Progress,
    Actions,
}

internal data class SimpleSeekState(
    val targetPositionMs: Long,
)

internal enum class PlayerAction(val label: String, val symbol: String) {
    Comments("视频评论", "评"),
    Speed("播放速度", "倍"),
    Quality("画质选择", "清"),
    Danmaku("弹幕设置", "弹"),
    Subtitles("字幕", "字"),
    SponsorNavigation("空降导航", "空"),
    Debug("调试信息", "D"),
}

internal data class PanelOption(
    val key: String,
    val label: String,
    val subtitle: String? = null,
    val valueText: String? = null,
    val isSelected: Boolean = false,
    val isEnabled: Boolean = true,
    val isAdjustable: Boolean = false,
    val presentation: PanelOptionPresentation = PanelOptionPresentation.Choice,
)

internal enum class PanelOptionPresentation {
    Choice,
    Setting,
}

internal enum class PlayerPanelLayout {
    Floating,
    RightSidebar,
}

internal fun resolvePlayerPanelLayout(activePanel: PlayerAction): PlayerPanelLayout =
    if (activePanel == PlayerAction.Danmaku) {
        PlayerPanelLayout.RightSidebar
    } else {
        PlayerPanelLayout.Floating
    }

internal fun buildPanelOptionsFocusKey(options: List<PanelOption>): String {
    return options.joinToString(separator = "|") { option ->
        "${option.key}:${option.isSelected}:${option.isEnabled}"
    }
}

internal data class PlayerOverlayUiState(
    val overlayMode: PlayerOverlayMode = PlayerOverlayMode.FullControls,
    val interactionToken: Int = 0,
    val simpleSeekState: SimpleSeekState? = null,
    val fullControlsFocus: PlayerFullControlsFocus = PlayerFullControlsFocus.Progress,
    val selectedActionIndex: Int = 0,
    val activePanel: PlayerAction? = null,
    val selectedPanelIndex: Int = -1,
    val selectedPanelKey: String? = null,
    val isChangingQuality: Boolean = false,
    val qualityError: String? = null,
    val showDebugOverlay: Boolean = false,
    val isScrubbing: Boolean = false,
    val scrubKeyCode: Int = KeyEvent.KEYCODE_UNKNOWN,
    val scrubDirection: Int = 0,
    val scrubPreviewPositionMs: Long? = null,
    val resumePlaybackAfterScrub: Boolean = false,
    val pendingSeekKeyCode: Int = KeyEvent.KEYCODE_UNKNOWN,
    val pendingSeekDirection: Int = 0,
)

internal fun PlayerOverlayUiState.withSyncedActions(actions: List<PlayerAction>): PlayerOverlayUiState {
    val currentPanel = activePanel
    val activePanelStillAvailable = currentPanel == null || currentPanel in actions
    val nextFullControlsFocus = when {
        activePanelStillAvailable && actions.isEmpty() && fullControlsFocus == PlayerFullControlsFocus.Actions -> {
            PlayerFullControlsFocus.Progress
        }

        activePanelStillAvailable -> fullControlsFocus
        actions.isEmpty() -> PlayerFullControlsFocus.Progress
        else -> PlayerFullControlsFocus.Actions
    }
    return copy(
        selectedActionIndex = selectedActionIndex.coerceIn(0, actions.lastIndex.coerceAtLeast(0)),
        activePanel = if (activePanelStillAvailable) currentPanel else null,
        selectedPanelIndex = if (activePanelStillAvailable) selectedPanelIndex else -1,
        selectedPanelKey = selectedPanelKey.takeIf { activePanelStillAvailable },
        isChangingQuality = activePanelStillAvailable && isChangingQuality,
        qualityError = qualityError.takeIf { activePanelStillAvailable },
        fullControlsFocus = nextFullControlsFocus,
    )
}

internal sealed interface PlayerOverlayEffect {
    data object ClearSeekPreview : PlayerOverlayEffect
    data object TogglePlayback : PlayerOverlayEffect
    data object ResumeAfterCanceledSeek : PlayerOverlayEffect
    data object CancelQualityChange : PlayerOverlayEffect
    data object ToggleDanmaku : PlayerOverlayEffect
    data object OpenComments : PlayerOverlayEffect
    data object ExitPlayer : PlayerOverlayEffect
    data class RequestSeekPreview(val targetPositionMs: Long) : PlayerOverlayEffect
    data class SeekBy(val deltaMs: Long) : PlayerOverlayEffect
    data class FinishSeekScrub(
        val targetPositionMs: Long,
        val resumePlaybackAfterScrub: Boolean,
    ) : PlayerOverlayEffect
    data class SetPlaybackSpeed(val speed: Float) : PlayerOverlayEffect
    data class ChangeQuality(val qualityId: Int) : PlayerOverlayEffect
    data class JumpToSponsorSegment(val segmentUuid: String) : PlayerOverlayEffect
    data class ActivateDanmakuSetting(val key: String, val direction: Int = 0) : PlayerOverlayEffect
    data class SelectSubtitle(val key: String) : PlayerOverlayEffect
}

internal class PlayerOverlayStateMachine {
    var uiState by mutableStateOf(PlayerOverlayUiState())
        private set

    private var canceledSeekKeyCode = KeyEvent.KEYCODE_UNKNOWN
    // A direction key can arrive before Compose has provided the newly opened panel's options.
    private var firstPanelMove: Int? = null

    fun resetForNewVideo(onEffect: (PlayerOverlayEffect) -> Unit) {
        firstPanelMove = null
        if (uiState.isScrubbing) canceledSeekKeyCode = uiState.scrubKeyCode
        if (uiState.isChangingQuality) onEffect(PlayerOverlayEffect.CancelQualityChange)
        if (uiState.simpleSeekState != null) {
            onEffect(PlayerOverlayEffect.ClearSeekPreview)
        }
        uiState = PlayerOverlayUiState(interactionToken = uiState.interactionToken + 1)
    }

    fun onPlaybackPaused() {
        if (uiState.overlayMode == PlayerOverlayMode.FullControls) return
        uiState = uiState.copy(
            overlayMode = PlayerOverlayMode.FullControls,
            fullControlsFocus = PlayerFullControlsFocus.Progress,
            interactionToken = uiState.interactionToken + 1,
        )
    }

    fun syncPanelOptions(panelOptions: List<PanelOption>) {
        if (uiState.activePanel == null) return
        val selectedIndex = panelOptions.indexOfFirst { it.isEnabled && it.key == uiState.selectedPanelKey }
            .takeIf { it >= 0 }
            ?: panelOptions.indexOfFirst { it.isEnabled && it.isSelected }.takeIf { it >= 0 }
            ?: panelOptions.indexOfFirst { it.isEnabled }
        uiState = uiState.copy(
            selectedPanelIndex = selectedIndex,
            selectedPanelKey = panelOptions.getOrNull(selectedIndex)?.key,
        )
        val pendingMove = firstPanelMove
        firstPanelMove = null
        if (pendingMove != null && pendingMove != 0) movePanel(pendingMove, panelOptions)
    }

    fun syncActions(actions: List<PlayerAction>) {
        val nextState = uiState.withSyncedActions(actions)
        if (nextState != uiState) {
            uiState = nextState
        }
    }

    fun showFullOverlay(
        focus: PlayerFullControlsFocus = uiState.fullControlsFocus,
        preserveSeekPreview: Boolean = false,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        clearPendingSeek()
        if (!preserveSeekPreview) {
            clearSeekPreview(onEffect)
        }
        uiState = uiState.copy(
            overlayMode = PlayerOverlayMode.FullControls,
            fullControlsFocus = if (uiState.activePanel != null) PlayerFullControlsFocus.Actions else focus,
            interactionToken = uiState.interactionToken + 1,
        )
    }

    fun hideOverlay(onEffect: (PlayerOverlayEffect) -> Unit) {
        clearPendingSeek()
        cancelSeekScrub(onEffect)
        clearSeekPreview(onEffect)
        closePanel(onEffect)
        uiState = uiState.copy(overlayMode = PlayerOverlayMode.Hidden)
    }

    fun dismissSeekPreview(onEffect: (PlayerOverlayEffect) -> Unit) {
        clearSeekPreview(onEffect)
    }

    fun handleBack(onEffect: (PlayerOverlayEffect) -> Unit) {
        clearPendingSeek()
        when {
            uiState.isScrubbing -> {
                cancelSeekScrub(onEffect)
                registerInteraction()
            }

            uiState.activePanel != null -> {
                closePanel(onEffect)
                showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
            }

            uiState.showDebugOverlay -> {
                uiState = uiState.copy(showDebugOverlay = false)
                showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
            }

            uiState.overlayMode == PlayerOverlayMode.FullControls -> {
                hideOverlay(onEffect)
            }

            else -> onEffect(PlayerOverlayEffect.ExitPlayer)
        }
    }

    fun handleKeyEvent(
        event: KeyEvent,
        playbackState: PlayerPlaybackState,
        actions: List<PlayerAction>,
        panelOptions: List<PanelOption>,
        pauseForSeekScrub: () -> Boolean,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ): Boolean {
        val isDpadLeft = event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        val isDpadRight = event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        val isSeekLeft = isDpadLeft || event.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
        val isSeekRight = isDpadRight || event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        val isSeekKey = isSeekLeft || isSeekRight
        val canSeekFromFullControls = uiState.overlayMode == PlayerOverlayMode.FullControls &&
            uiState.activePanel == null &&
            uiState.fullControlsFocus == PlayerFullControlsFocus.Progress
        val shouldHandleAsSeek = uiState.overlayMode != PlayerOverlayMode.FullControls ||
            canSeekFromFullControls ||
            (!isDpadLeft && !isDpadRight)
        val isBackKey = isTvBackKey(event.keyCode)
        val isConfirmKey = isTvConfirmKey(event.keyCode)
        val isTogglePlaybackKey = event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        val singlePress = resolveTvSinglePress(
            action = event.action,
            repeatCount = event.repeatCount,
            isHandledKey = isBackKey || isConfirmKey || isTogglePlaybackKey,
        )

        if (singlePress.isConsumed) {
            if (singlePress.shouldTrigger) {
                when {
                    isBackKey -> handleBack(onEffect)
                    isConfirmKey && uiState.isScrubbing -> finishSeekScrub(onEffect)
                    isConfirmKey -> activateConfirmKey(actions, panelOptions, onEffect)
                    isTogglePlaybackKey && !uiState.isScrubbing -> {
                        showFullOverlay(PlayerFullControlsFocus.Progress, onEffect = onEffect)
                        onEffect(PlayerOverlayEffect.TogglePlayback)
                    }
                }
            }
            return true
        }

        if (isSeekKey && event.keyCode == canceledSeekKeyCode) {
            if (event.action == KeyEvent.ACTION_UP) {
                canceledSeekKeyCode = KeyEvent.KEYCODE_UNKNOWN
                return true
            }
            if (event.repeatCount > 0) return true
            canceledSeekKeyCode = KeyEvent.KEYCODE_UNKNOWN
        }
        if (event.action == KeyEvent.ACTION_UP) {
            when {
                isSeekKey && uiState.isScrubbing && event.keyCode == uiState.scrubKeyCode -> {
                    if (event.isCanceled) cancelSeekScrub(onEffect) else finishSeekScrub(onEffect)
                    return true
                }

                isSeekKey && event.keyCode == uiState.pendingSeekKeyCode -> {
                    clearPendingSeek()
                    if (!event.isCanceled) {
                        stepSeek(
                            deltaMs = if (isSeekLeft) -SEEK_INTERVAL_MS else SEEK_INTERVAL_MS,
                            playbackState = playbackState,
                            onEffect = onEffect,
                        )
                    }
                    return true
                }
            }
            return isSeekKey && shouldHandleAsSeek
        }

        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (uiState.isScrubbing) return isSeekKey || event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN

        if (isSeekKey && shouldHandleAsSeek) {
            if (event.repeatCount == 0) {
                if (uiState.pendingSeekKeyCode == KeyEvent.KEYCODE_UNKNOWN) {
                    beginPendingSeek(event.keyCode, if (isSeekLeft) -1 else 1)
                }
            } else if (event.keyCode == uiState.pendingSeekKeyCode) {
                promotePendingSeekToScrub(playbackState, pauseForSeekScrub, onEffect)
            }
            return true
        }

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val direction = if (isDpadLeft) -1 else 1
                when (uiState.activePanel) {
                    PlayerAction.Danmaku -> {
                        val option = panelOptions.getOrNull(uiState.selectedPanelIndex)
                        if (event.repeatCount == 0 && option?.isEnabled == true && option.isAdjustable) {
                            onEffect(PlayerOverlayEffect.ActivateDanmakuSetting(option.key, direction))
                            registerInteraction()
                        }
                    }

                    null -> moveAction(direction, actions.size)
                    else -> if (isDpadLeft && event.repeatCount == 0) {
                        closePanel(onEffect)
                        showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
                    } else {
                        Unit
                    }
                }
                true
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    uiState.overlayMode == PlayerOverlayMode.FullControls && uiState.activePanel != null -> {
                        movePanel(1, panelOptions)
                    }

                    uiState.overlayMode != PlayerOverlayMode.FullControls -> {
                        showFullOverlay(PlayerFullControlsFocus.Progress, onEffect = onEffect)
                    }

                    uiState.fullControlsFocus == PlayerFullControlsFocus.Actions -> {
                        uiState = uiState.copy(
                            fullControlsFocus = PlayerFullControlsFocus.Progress,
                            interactionToken = uiState.interactionToken + 1,
                        )
                    }

                    else -> registerInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                when {
                    uiState.overlayMode == PlayerOverlayMode.FullControls && uiState.activePanel != null -> {
                        movePanel(-1, panelOptions)
                    }

                    uiState.overlayMode != PlayerOverlayMode.FullControls -> {
                        showFullOverlay(PlayerFullControlsFocus.Progress, onEffect = onEffect)
                    }

                    uiState.fullControlsFocus == PlayerFullControlsFocus.Progress && actions.isNotEmpty() -> {
                        showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
                    }

                    else -> registerInteraction()
                }
                true
            }

            else -> false
        }
    }

    private fun activateConfirmKey(
        actions: List<PlayerAction>,
        panelOptions: List<PanelOption>,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        when {
            uiState.activePanel != null -> activatePanelOption(panelOptions, onEffect)
            uiState.overlayMode == PlayerOverlayMode.FullControls -> {
                when (uiState.fullControlsFocus) {
                    PlayerFullControlsFocus.Progress -> {
                        showFullOverlay(PlayerFullControlsFocus.Progress, onEffect = onEffect)
                        onEffect(PlayerOverlayEffect.TogglePlayback)
                    }

                    PlayerFullControlsFocus.Actions -> activateSelectedAction(actions, onEffect)
                }
            }

            else -> {
                showFullOverlay(PlayerFullControlsFocus.Progress, onEffect = onEffect)
                onEffect(PlayerOverlayEffect.TogglePlayback)
            }
        }
    }

    fun promotePendingSeekToScrub(
        playbackState: PlayerPlaybackState,
        pauseForSeekScrub: () -> Boolean,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        val keyCode = uiState.pendingSeekKeyCode
        val duration = playbackState.durationMs
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN || uiState.isScrubbing || duration <= 0L) return
        val previewPosition = playbackState.positionMs.coerceIn(0L, duration)
        uiState = uiState.copy(
            isScrubbing = true,
            scrubKeyCode = keyCode,
            scrubDirection = uiState.pendingSeekDirection,
            scrubPreviewPositionMs = previewPosition,
            resumePlaybackAfterScrub = pauseForSeekScrub(),
        )
        showSeekPreview(previewPosition, onEffect)
    }

    fun tickScrubPreview(
        playbackState: PlayerPlaybackState,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        if (!uiState.isScrubbing || uiState.scrubDirection == 0) return
        val duration = playbackState.durationMs
        if (duration <= 0L) return
        val current = (uiState.scrubPreviewPositionMs ?: playbackState.positionMs).coerceIn(0L, duration)
        val next = (current + holdScrubStepMs(duration) * uiState.scrubDirection.toLong()).coerceIn(0L, duration)
        uiState = uiState.copy(scrubPreviewPositionMs = next)
        showSeekPreview(next, onEffect)
    }

    private fun clearPendingSeek() {
        uiState = uiState.copy(
            pendingSeekKeyCode = KeyEvent.KEYCODE_UNKNOWN,
            pendingSeekDirection = 0,
        )
    }

    private fun clearSeekPreview(onEffect: (PlayerOverlayEffect) -> Unit) {
        if (uiState.simpleSeekState != null) {
            onEffect(PlayerOverlayEffect.ClearSeekPreview)
            uiState = uiState.copy(simpleSeekState = null)
        }
    }

    private fun showSeekPreview(
        targetPosition: Long,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        clearPendingSeek()
        closePanel(onEffect)
        uiState = uiState.copy(
            overlayMode = PlayerOverlayMode.FullControls,
            fullControlsFocus = PlayerFullControlsFocus.Progress,
            simpleSeekState = SimpleSeekState(targetPositionMs = targetPosition),
            interactionToken = uiState.interactionToken + 1,
        )
        onEffect(PlayerOverlayEffect.RequestSeekPreview(targetPosition))
    }

    private fun registerInteraction() {
        uiState = uiState.copy(interactionToken = uiState.interactionToken + 1)
    }

    private fun beginPendingSeek(keyCode: Int, direction: Int) {
        uiState = uiState.copy(
            pendingSeekKeyCode = keyCode,
            pendingSeekDirection = direction,
            interactionToken = uiState.interactionToken + 1,
        )
    }

    private fun stepSeek(
        deltaMs: Long,
        playbackState: PlayerPlaybackState,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        val duration = playbackState.durationMs.coerceAtLeast(0L)
        val targetPosition = if (duration > 0L) {
            (playbackState.positionMs + deltaMs).coerceIn(0L, duration)
        } else {
            (playbackState.positionMs + deltaMs).coerceAtLeast(0L)
        }
        showSeekPreview(targetPosition, onEffect)
        onEffect(PlayerOverlayEffect.SeekBy(deltaMs))
    }

    private fun cancelSeekScrub(onEffect: (PlayerOverlayEffect) -> Unit) {
        if (!uiState.isScrubbing) return
        val resumeAfterScrub = uiState.resumePlaybackAfterScrub
        canceledSeekKeyCode = uiState.scrubKeyCode
        clearScrubState()
        clearSeekPreview(onEffect)
        if (resumeAfterScrub) onEffect(PlayerOverlayEffect.ResumeAfterCanceledSeek)
    }

    private fun finishSeekScrub(onEffect: (PlayerOverlayEffect) -> Unit) {
        val targetPosition = uiState.scrubPreviewPositionMs ?: return
        val resumeAfterScrub = uiState.resumePlaybackAfterScrub
        clearScrubState()
        onEffect(PlayerOverlayEffect.FinishSeekScrub(targetPosition, resumeAfterScrub))
        showSeekPreview(targetPosition, onEffect)
    }

    private fun clearScrubState() {
        uiState = uiState.copy(
            isScrubbing = false,
            scrubKeyCode = KeyEvent.KEYCODE_UNKNOWN,
            scrubDirection = 0,
            scrubPreviewPositionMs = null,
            resumePlaybackAfterScrub = false,
        )
    }

    private fun moveAction(delta: Int, actionCount: Int) {
        if (actionCount <= 0) return
        uiState = uiState.copy(
            fullControlsFocus = PlayerFullControlsFocus.Actions,
            selectedActionIndex = (uiState.selectedActionIndex + delta + actionCount) % actionCount,
            interactionToken = uiState.interactionToken + 1,
        )
    }

    private fun movePanel(delta: Int, panelOptions: List<PanelOption>) {
        if (firstPanelMove != null) {
            firstPanelMove = delta
            return
        }
        val count = panelOptions.size
        val start = uiState.selectedPanelIndex.takeIf { it in panelOptions.indices }
            ?: if (delta > 0) count - 1 else 0
        for (step in 1..count) {
            val index = (start + step * delta + count) % count
            val option = panelOptions[index]
            if (option.isEnabled) {
                uiState = uiState.copy(
                    selectedPanelIndex = index,
                    selectedPanelKey = option.key,
                    interactionToken = uiState.interactionToken + 1,
                )
                return
            }
        }
    }

    private fun closePanel(onEffect: (PlayerOverlayEffect) -> Unit) {
        if (uiState.activePanel == null) return
        val wasChangingQuality = uiState.isChangingQuality
        firstPanelMove = null
        uiState = uiState.copy(
            activePanel = null,
            selectedPanelIndex = -1,
            selectedPanelKey = null,
            isChangingQuality = false,
            qualityError = null,
        )
        if (wasChangingQuality) onEffect(PlayerOverlayEffect.CancelQualityChange)
    }

    fun completeQualityChange(error: String?) {
        if (uiState.activePanel != PlayerAction.Quality || !uiState.isChangingQuality) return
        uiState = uiState.copy(isChangingQuality = false, qualityError = error)
        if (error == null) {
            uiState = uiState.copy(
                activePanel = null,
                selectedPanelIndex = -1,
                selectedPanelKey = null,
                fullControlsFocus = PlayerFullControlsFocus.Actions,
                interactionToken = uiState.interactionToken + 1,
            )
        }
    }

    private fun activateSelectedAction(
        actions: List<PlayerAction>,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        activateAction(
            action = actions.getOrNull(uiState.selectedActionIndex) ?: return,
            onEffect = onEffect,
        )
    }

    fun activateAction(
        action: PlayerAction,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        when (action) {
            PlayerAction.Comments -> {
                uiState = uiState.copy(activePanel = null)
                onEffect(PlayerOverlayEffect.OpenComments)
                showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
            }

            PlayerAction.Debug -> {
                uiState = uiState.copy(
                    activePanel = null,
                    showDebugOverlay = !uiState.showDebugOverlay,
                )
                showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
            }

            PlayerAction.Danmaku,
            PlayerAction.Speed,
            PlayerAction.Quality,
            PlayerAction.Subtitles,
            PlayerAction.SponsorNavigation -> {
                firstPanelMove = 0
                uiState = uiState.copy(
                    activePanel = action,
                    fullControlsFocus = PlayerFullControlsFocus.Actions,
                    selectedPanelIndex = -1,
                    selectedPanelKey = null,
                    interactionToken = uiState.interactionToken + 1,
                )
            }
        }
    }

    private fun activatePanelOption(
        panelOptions: List<PanelOption>,
        onEffect: (PlayerOverlayEffect) -> Unit,
    ) {
        val action = uiState.activePanel ?: return
        val option = panelOptions.getOrNull(uiState.selectedPanelIndex)?.takeIf { it.isEnabled } ?: return
        when (action) {
            PlayerAction.Speed -> option.key.toFloatOrNull()?.let {
                onEffect(PlayerOverlayEffect.SetPlaybackSpeed(it))
            }

            PlayerAction.Quality -> {
                if (uiState.isChangingQuality) return
                if (!option.isSelected) {
                    val qualityId = option.key.toIntOrNull() ?: return
                    uiState = uiState.copy(isChangingQuality = true, qualityError = null)
                    onEffect(PlayerOverlayEffect.ChangeQuality(qualityId))
                    return
                }
            }

            PlayerAction.Danmaku -> if (!option.isAdjustable) {
                onEffect(PlayerOverlayEffect.ActivateDanmakuSetting(option.key))
            } else {
                Unit
            }
            PlayerAction.Subtitles -> onEffect(PlayerOverlayEffect.SelectSubtitle(option.key))
            PlayerAction.SponsorNavigation -> onEffect(PlayerOverlayEffect.JumpToSponsorSegment(option.key))
            PlayerAction.Comments,
            PlayerAction.Debug -> Unit
        }
        if (action != PlayerAction.Danmaku && action != PlayerAction.Subtitles) {
            closePanel(onEffect)
        }
        showFullOverlay(PlayerFullControlsFocus.Actions, onEffect = onEffect)
    }
}

private const val SEEK_INTERVAL_MS = 10_000L
internal const val HOLD_SCRUB_TICK_MS = 120L
private const val HOLD_SCRUB_TRAVERSE_MS = 10_000L
private const val HOLD_SCRUB_SHORT_VIDEO_THRESHOLD_MS = 40_000L
private const val HOLD_SCRUB_SHORT_SPEED_MS_PER_S = 4_000L

private fun holdScrubStepMs(durationMs: Long): Long {
    val duration = durationMs.coerceAtLeast(0L)
    if (duration <= 0L) return SEEK_INTERVAL_MS
    val step = if (duration < HOLD_SCRUB_SHORT_VIDEO_THRESHOLD_MS) {
        HOLD_SCRUB_SHORT_SPEED_MS_PER_S * HOLD_SCRUB_TICK_MS / 1000L
    } else {
        duration * HOLD_SCRUB_TICK_MS / HOLD_SCRUB_TRAVERSE_MS
    }
    return step.coerceAtLeast(1L)
}

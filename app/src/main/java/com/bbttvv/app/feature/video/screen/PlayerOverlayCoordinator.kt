package com.bbttvv.app.feature.video.screen

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bbttvv.app.core.store.player.DANMAKU_AREA_RATIO_VALUES
import com.bbttvv.app.core.store.player.DANMAKU_OPACITY_VALUES
import com.bbttvv.app.core.store.player.DANMAKU_STROKE_WIDTH_VALUES
import com.bbttvv.app.core.store.player.DANMAKU_TEXT_SIZE_VALUES
import com.bbttvv.app.core.store.PLAYER_PLAYBACK_SPEED_PRESETS
import com.bbttvv.app.core.store.player.DanmakuFontWeightPreset
import com.bbttvv.app.core.store.player.DanmakuLaneDensityPreset
import com.bbttvv.app.core.store.player.DanmakuSettings
import com.bbttvv.app.core.store.player.DanmakuSettingsStore
import com.bbttvv.app.feature.video.viewmodel.PlayerUiState
import com.bbttvv.app.feature.video.viewmodel.PlayerViewModel
import com.bbttvv.app.feature.video.viewmodel.PlayerSubtitleUiState
import com.bbttvv.app.feature.video.viewmodel.SUBTITLE_OFF
import com.bbttvv.app.feature.video.viewmodel.SUBTITLE_RETRY
import com.bbttvv.app.data.model.response.SponsorSegment
import com.bbttvv.app.ui.player.formatDanmakuAreaRatio
import com.bbttvv.app.ui.player.formatDanmakuFontWeight
import com.bbttvv.app.ui.player.formatDanmakuLaneDensity
import com.bbttvv.app.ui.player.formatDanmakuOpacity
import com.bbttvv.app.ui.player.nextTvOption
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal const val DANMAKU_PANEL_SESSION_ENABLED = "session_enabled"
internal const val DANMAKU_PANEL_OPACITY = "opacity"
internal const val DANMAKU_PANEL_TEXT_SIZE = "text_size"
internal const val DANMAKU_PANEL_SPEED = "speed"
internal const val DANMAKU_PANEL_AREA = "area"
internal const val DANMAKU_PANEL_STROKE_WIDTH = "stroke_width"
internal const val DANMAKU_PANEL_FONT_WEIGHT = "font_weight"
internal const val DANMAKU_PANEL_LANE_DENSITY = "lane_density"
internal const val DANMAKU_PANEL_FOLLOW_BILI_SHIELD = "follow_bili_shield"
internal const val DANMAKU_PANEL_AI_SHIELD_ENABLED = "ai_shield_enabled"
internal const val DANMAKU_PANEL_AI_SHIELD_LEVEL = "ai_shield_level"
internal const val DANMAKU_PANEL_ALLOW_SCROLL = "allow_scroll"
internal const val DANMAKU_PANEL_ALLOW_TOP = "allow_top"
internal const val DANMAKU_PANEL_ALLOW_BOTTOM = "allow_bottom"
internal const val DANMAKU_PANEL_ALLOW_COLOR = "allow_color"
internal const val DANMAKU_PANEL_ALLOW_SPECIAL = "allow_special"

@Stable
internal class PlayerOverlayPresentationState(
    initialDanmakuSettings: DanmakuSettings,
) {
    var danmakuSettings by mutableStateOf(initialDanmakuSettings)
        private set

    var isCommentsPanelVisible by mutableStateOf(false)
        private set

    private var pendingSettings: DanmakuSettings? = null

    fun syncStoredDanmakuSettings(storedSettings: DanmakuSettings) {
        val currentPending = pendingSettings
        if (currentPending != null) {
            if (storedSettings == currentPending) {
                pendingSettings = null
            } else {
                return
            }
        }
        if (storedSettings != danmakuSettings) {
            danmakuSettings = storedSettings
        }
    }

    fun resetForNewVideo() {
        isCommentsPanelVisible = false
    }

    fun syncOverlayVisibility(overlayUiState: PlayerOverlayUiState) {
        if (overlayUiState.activePanel != null || overlayUiState.overlayMode != PlayerOverlayMode.FullControls) {
            isCommentsPanelVisible = false
        }
    }

    fun showCommentsPanel() {
        isCommentsPanelVisible = true
    }

    fun hideCommentsPanel() {
        isCommentsPanelVisible = false
    }

    fun updateDanmakuSettings(settings: DanmakuSettings) {
        pendingSettings = settings
        danmakuSettings = settings
    }
}

@Composable
internal fun rememberPlayerOverlayPresentationState(
    storedDanmakuSettings: DanmakuSettings,
): PlayerOverlayPresentationState {
    val presentationState = remember { PlayerOverlayPresentationState(storedDanmakuSettings) }
    LaunchedEffect(storedDanmakuSettings) {
        presentationState.syncStoredDanmakuSettings(storedDanmakuSettings)
    }
    return presentationState
}

internal fun buildPlayerActions(hasSponsorNavigation: Boolean = false): List<PlayerAction> {
    return PlayerAction.entries.filter { action ->
        action != PlayerAction.SponsorNavigation || hasSponsorNavigation
    }
}

internal fun buildPlayerPanelOptions(
    activePanel: PlayerAction?,
    uiState: PlayerUiState,
    danmakuSettings: DanmakuSettings,
    isDanmakuEnabled: Boolean,
    sponsorSegments: List<SponsorSegment> = emptyList(),
    subtitles: PlayerSubtitleUiState = PlayerSubtitleUiState(),
): List<PanelOption> {
    return when (activePanel) {
        PlayerAction.Speed -> PLAYER_PLAYBACK_SPEED_PRESETS
            .map { speed ->
                PanelOption(
                    key = speed.toString(),
                    label = formatSpeed(speed),
                    isSelected = abs(uiState.playbackSpeed - speed) < 0.001f,
                )
            }

        PlayerAction.Quality -> uiState.qualityOptions.map { option ->
            PanelOption(
                key = option.id.toString(),
                label = option.label,
                subtitle = option.unsupportedReason,
                isSelected = option.id == uiState.selectedQuality,
                isEnabled = option.isSupported,
            )
        }

        PlayerAction.Danmaku -> buildDanmakuPanelOptions(
            danmakuSettings = danmakuSettings,
            isDanmakuEnabled = isDanmakuEnabled,
        )
        PlayerAction.Subtitles -> buildList {
            val status = when {
                subtitles.isLoading || (subtitles.tracks == null && subtitles.error == null) -> "正在加载字幕…"
                subtitles.tracks?.isEmpty() == true -> "此视频暂无可用字幕"
                else -> null
            }
            val isOff = subtitles.selectedKey == SUBTITLE_OFF
            add(PanelOption(SUBTITLE_OFF, "关闭字幕", subtitle = status.takeIf { isOff }, isSelected = isOff))
            subtitles.tracks.orEmpty().forEach { track ->
                val selected = track.key == subtitles.selectedKey
                add(PanelOption(track.key, track.label, subtitle = status.takeIf { selected }, isSelected = selected))
            }
            subtitles.error?.let { error ->
                add(PanelOption(SUBTITLE_RETRY, "重试字幕", subtitle = error))
            }
        }
        PlayerAction.SponsorNavigation -> buildSponsorNavigationOptions(sponsorSegments)
        PlayerAction.Comments,
        PlayerAction.Debug,
        null -> emptyList()
    }
}

internal fun panelTitleFor(action: PlayerAction?): String {
    return when (action) {
        PlayerAction.Danmaku -> "弹幕设置"
        PlayerAction.SponsorNavigation -> "空降导航"
        else -> action?.label.orEmpty()
    }
}

internal fun handlePlayerOverlayEffect(
    effect: PlayerOverlayEffect,
    overlayStateMachine: PlayerOverlayStateMachine,
    presentationState: PlayerOverlayPresentationState,
    viewModel: PlayerViewModel,
    context: Context,
    scope: CoroutineScope,
    exitTrace: PlayerExitTrace,
    onPrepareExitPlayer: () -> Unit,
    onExitPlayer: () -> Unit,
) {
    when (effect) {
        PlayerOverlayEffect.ClearSeekPreview -> viewModel.clearSeekPreview()
        is PlayerOverlayEffect.RequestSeekPreview -> viewModel.requestSeekPreview(effect.targetPositionMs)
        PlayerOverlayEffect.TogglePlayback -> viewModel.togglePlayback()
        PlayerOverlayEffect.ResumeAfterCanceledSeek -> viewModel.resumeAfterCanceledSeek()
        PlayerOverlayEffect.CancelQualityChange -> viewModel.cancelQualityChange()
        is PlayerOverlayEffect.SeekBy -> viewModel.seekBy(effect.deltaMs)
        is PlayerOverlayEffect.FinishSeekScrub -> {
            viewModel.finishSeekScrub(
                effect.targetPositionMs,
                effect.resumePlaybackAfterScrub,
            )
        }

        PlayerOverlayEffect.ToggleDanmaku -> {
            presentationState.hideCommentsPanel()
            viewModel.toggleDanmaku()
        }

        PlayerOverlayEffect.OpenComments -> {
            presentationState.showCommentsPanel()
            viewModel.ensureCommentsLoaded()
        }

        is PlayerOverlayEffect.SetPlaybackSpeed -> {
            presentationState.hideCommentsPanel()
            viewModel.setPlaybackSpeed(effect.speed)
        }

        is PlayerOverlayEffect.ChangeQuality -> {
            presentationState.hideCommentsPanel()
            viewModel.changeQuality(effect.qualityId) { error ->
                overlayStateMachine.completeQualityChange(error)
            }
        }

        is PlayerOverlayEffect.JumpToSponsorSegment -> {
            presentationState.hideCommentsPanel()
            viewModel.jumpToSponsorSegment(effect.segmentUuid)
        }
        is PlayerOverlayEffect.SelectSubtitle -> viewModel.selectSubtitle(effect.key)

        is PlayerOverlayEffect.ActivateDanmakuSetting -> {
            presentationState.hideCommentsPanel()
            handleDanmakuPanelAction(
                key = effect.key,
                direction = effect.direction,
                currentSettings = presentationState.danmakuSettings,
                onSettingsChanged = presentationState::updateDanmakuSettings,
                viewModel = viewModel,
                context = context,
                scope = scope,
            )
        }

        PlayerOverlayEffect.ExitPlayer -> {
            exitTrace.start("back_pressed")
            exitTrace.measure("playerView:pre_exit_detach") {
                onPrepareExitPlayer()
            }
            exitTrace.measure("finishPlaybackSession:back_pressed") {
                viewModel.finishPlaybackSession(reason = "back_pressed")
            }
            exitTrace.mark("navigateBack:request")
            onExitPlayer()
        }
    }
}

internal fun buildSponsorNavigationOptions(segments: List<SponsorSegment>): List<PanelOption> {
    return segments.asSequence()
        .filter { segment -> segment.isNavigationType && segment.startTimeMs >= 0L }
        .distinctBy { segment -> segment.UUID }
        .sortedBy { segment -> segment.startTimeMs }
        .map { segment ->
            PanelOption(
                key = segment.UUID,
                label = segment.description?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: segment.categoryName,
                subtitle = formatDuration(segment.startTimeMs),
                valueText = "跳转",
            )
        }
        .toList()
}

private fun buildDanmakuPanelOptions(
    danmakuSettings: DanmakuSettings,
    isDanmakuEnabled: Boolean,
): List<PanelOption> {
    return listOf(
        PanelOption(
            key = DANMAKU_PANEL_SESSION_ENABLED,
            label = "当前会话弹幕",
            subtitle = "只影响当前播放，不改默认值。",
            valueText = onOff(isDanmakuEnabled),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_OPACITY,
            isAdjustable = true,
            label = "弹幕透明度",
            subtitle = "范围 20% 到 100%。",
            valueText = formatDanmakuOpacity(danmakuSettings.opacity),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_TEXT_SIZE,
            isAdjustable = true,
            label = "弹幕字体大小",
            subtitle = "范围 40% 到 290%。",
            valueText = "${100 + (danmakuSettings.textSizeSp - 22) * 5}%",
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_SPEED,
            isAdjustable = true,
            label = "弹幕速度",
            subtitle = "数字越大越快。",
            valueText = danmakuSettings.speedLevel.toString(),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_AREA,
            isAdjustable = true,
            label = "弹幕占屏比",
            subtitle = "控制弹幕可用的垂直区域。",
            valueText = formatDanmakuAreaRatio(danmakuSettings.areaRatio),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_STROKE_WIDTH,
            isAdjustable = true,
            label = "弹幕文字描边粗细",
            subtitle = "0 会同时关闭描边。",
            valueText = danmakuSettings.strokeWidthPx.toString(),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_FONT_WEIGHT,
            label = "字体粗细",
            subtitle = "常规和加粗之间切换。",
            valueText = formatDanmakuFontWeight(danmakuSettings.fontWeight),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_LANE_DENSITY,
            isAdjustable = true,
            label = "轨道密度",
            subtitle = "稀疏更松，密集更紧。",
            valueText = formatDanmakuLaneDensity(danmakuSettings.laneDensity),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_FOLLOW_BILI_SHIELD,
            label = "跟随B站弹幕屏蔽",
            subtitle = "叠加账号云端过滤规则。",
            valueText = onOff(danmakuSettings.followBiliShield),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_AI_SHIELD_ENABLED,
            label = "智能云屏蔽",
            subtitle = "按权重过滤低质量弹幕。",
            valueText = onOff(danmakuSettings.aiShieldEnabled),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_AI_SHIELD_LEVEL,
            isAdjustable = true,
            label = "智能云屏蔽等级",
            subtitle = "范围 1 到 10，越高越严格。",
            valueText = danmakuSettings.aiShieldLevel.toString(),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_ALLOW_SCROLL,
            label = "允许滚动弹幕",
            valueText = onOff(danmakuSettings.allowScroll),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_ALLOW_TOP,
            label = "允许顶部悬停弹幕",
            valueText = onOff(danmakuSettings.allowTop),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_ALLOW_BOTTOM,
            label = "允许底部悬停弹幕",
            valueText = onOff(danmakuSettings.allowBottom),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_ALLOW_COLOR,
            label = "允许彩色弹幕",
            valueText = onOff(danmakuSettings.allowColor),
            presentation = PanelOptionPresentation.Setting,
        ),
        PanelOption(
            key = DANMAKU_PANEL_ALLOW_SPECIAL,
            label = "允许特殊弹幕",
            valueText = onOff(danmakuSettings.allowSpecial),
            presentation = PanelOptionPresentation.Setting,
        ),
    )
}

private fun handleDanmakuPanelAction(
    key: String,
    direction: Int,
    currentSettings: DanmakuSettings,
    onSettingsChanged: (DanmakuSettings) -> Unit,
    viewModel: PlayerViewModel,
    context: Context,
    scope: CoroutineScope,
) {
    if (key == DANMAKU_PANEL_SESSION_ENABLED) {
        viewModel.toggleDanmaku()
        return
    }

    val updatedSettings = when (key) {
        DANMAKU_PANEL_OPACITY -> currentSettings.copy(
            opacity = adjustTvOption(DANMAKU_OPACITY_VALUES, currentSettings.opacity, direction)
        )

        DANMAKU_PANEL_TEXT_SIZE -> currentSettings.copy(
            textSizeSp = adjustTvOption(DANMAKU_TEXT_SIZE_VALUES, currentSettings.textSizeSp, direction)
        )

        DANMAKU_PANEL_SPEED -> currentSettings.copy(
            speedLevel = (currentSettings.speedLevel + direction).coerceIn(1, 10)
        )

        DANMAKU_PANEL_AREA -> currentSettings.copy(
            areaRatio = adjustTvOption(DANMAKU_AREA_RATIO_VALUES, currentSettings.areaRatio, direction)
        )

        DANMAKU_PANEL_STROKE_WIDTH -> currentSettings.copy(
            strokeWidthPx = adjustTvOption(DANMAKU_STROKE_WIDTH_VALUES, currentSettings.strokeWidthPx, direction)
        )

        DANMAKU_PANEL_FONT_WEIGHT -> currentSettings.copy(
            fontWeight = nextTvOption(DanmakuFontWeightPreset.entries, currentSettings.fontWeight)
        )

        DANMAKU_PANEL_LANE_DENSITY -> currentSettings.copy(
            laneDensity = adjustTvOption(DanmakuLaneDensityPreset.entries, currentSettings.laneDensity, direction)
        )

        DANMAKU_PANEL_FOLLOW_BILI_SHIELD -> currentSettings.copy(
            followBiliShield = !currentSettings.followBiliShield
        )

        DANMAKU_PANEL_AI_SHIELD_ENABLED -> currentSettings.copy(
            aiShieldEnabled = !currentSettings.aiShieldEnabled
        )

        DANMAKU_PANEL_AI_SHIELD_LEVEL -> currentSettings.copy(
            aiShieldLevel = (currentSettings.aiShieldLevel + direction).coerceIn(1, 10)
        )

        DANMAKU_PANEL_ALLOW_SCROLL -> currentSettings.copy(
            allowScroll = !currentSettings.allowScroll
        )

        DANMAKU_PANEL_ALLOW_TOP -> currentSettings.copy(
            allowTop = !currentSettings.allowTop
        )

        DANMAKU_PANEL_ALLOW_BOTTOM -> currentSettings.copy(
            allowBottom = !currentSettings.allowBottom
        )

        DANMAKU_PANEL_ALLOW_COLOR -> currentSettings.copy(
            allowColor = !currentSettings.allowColor
        )

        DANMAKU_PANEL_ALLOW_SPECIAL -> currentSettings.copy(
            allowSpecial = !currentSettings.allowSpecial
        )

        else -> return
    }

    if (updatedSettings == currentSettings) return
    onSettingsChanged(updatedSettings)
    scope.launch {
        DanmakuSettingsStore.updateSettings(context) { updatedSettings }
    }
}

private fun <T> adjustTvOption(options: List<T>, current: T, direction: Int): T {
    val index = options.indexOf(current)
    if (index < 0) return if (direction < 0) options.last() else options.first()
    return options[(index + direction).coerceIn(options.indices)]
}

private fun onOff(value: Boolean): String = if (value) "开" else "关"

private fun formatSpeed(speed: Float): String {
    return if (speed % 1f == 0f) {
        "${speed.toInt()}倍"
    } else {
        "${speed}倍"
    }
}

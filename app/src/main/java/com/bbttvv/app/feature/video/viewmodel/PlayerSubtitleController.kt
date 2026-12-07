package com.bbttvv.app.feature.video.viewmodel

import com.bbttvv.app.core.util.SubtitleCue
import com.bbttvv.app.data.model.response.PlayerInfoData
import com.bbttvv.app.data.model.response.SubtitleItem
import com.bbttvv.app.data.repository.VideoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal const val SUBTITLE_OFF = "off"
internal const val SUBTITLE_RETRY = "retry"

internal data class PlayerSubtitleTrack(val key: String, val item: SubtitleItem) {
    val label: String get() = item.lanDoc.ifBlank { item.lan.ifBlank { "字幕" } }
}

internal data class PlayerSubtitleUiState(
    val tracks: List<PlayerSubtitleTrack>? = null,
    val selectedKey: String = SUBTITLE_OFF,
    val cues: List<SubtitleCue> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

internal class PlayerSubtitleController(
    private val scope: CoroutineScope,
    private val getPlayerInfo: suspend (String, Long) -> Result<PlayerInfoData> = VideoRepository::getPlayerInfo,
    private val getCues: suspend (String, Long, SubtitleItem) -> Result<List<SubtitleCue>> = { bvid, cid, track ->
        VideoRepository.getSubtitleCues(
            subtitleUrl = track.subtitleUrl,
            bvid = bvid,
            cid = cid,
            subtitleId = track.id,
            subtitleIdStr = track.idStr,
            subtitleLan = track.lan,
        )
    },
) {
    private data class Media(val bvid: String, val cid: Long)

    private var media: Media? = null
    private var request: Job? = null
    private val state = MutableStateFlow(PlayerSubtitleUiState())
    val uiState = state.asStateFlow()

    fun setMedia(bvid: String, cid: Long) {
        val next = Media(bvid, cid).takeIf { bvid.isNotBlank() && cid > 0 }
        if (next == media) return
        request?.cancel()
        media = next
        state.value = PlayerSubtitleUiState()
    }

    fun loadTracks() {
        val current = media ?: return
        if (state.value.tracks != null || state.value.isLoading) return
        state.value = PlayerSubtitleUiState(isLoading = true)
        request = scope.launch {
            val result = getPlayerInfo(current.bvid, current.cid)
            ensureActive()
            state.value = result.fold(
                onSuccess = { info ->
                    val tracks = info.subtitle?.subtitles.orEmpty()
                        .filter { it.subtitleUrl.isNotBlank() }
                        .mapIndexed { index, item ->
                            val id = item.idStr.ifBlank { item.id.takeIf { it > 0 }?.toString().orEmpty() }
                            PlayerSubtitleTrack("track:${id.ifBlank { index.toString() }}:${item.lan}", item)
                        }
                        .distinctBy(PlayerSubtitleTrack::key)
                    PlayerSubtitleUiState(tracks = tracks)
                },
                onFailure = { PlayerSubtitleUiState(error = "字幕列表加载失败") },
            )
        }
    }

    fun select(key: String) {
        val current = media ?: return
        val snapshot = state.value
        val tracks = snapshot.tracks
        if (tracks == null) {
            if (key == SUBTITLE_RETRY) loadTracks()
            return
        }
        if (key == SUBTITLE_OFF) {
            request?.cancel()
            state.value = PlayerSubtitleUiState(tracks = tracks)
            return
        }
        if (key == snapshot.selectedKey && snapshot.error == null) return
        val target = if (key == SUBTITLE_RETRY) snapshot.selectedKey else key
        val track = tracks.firstOrNull { it.key == target } ?: return
        request?.cancel()
        val loading = PlayerSubtitleUiState(tracks = tracks, selectedKey = track.key, isLoading = true)
        state.value = loading
        request = scope.launch {
            val result = getCues(current.bvid, current.cid, track.item)
            ensureActive()
            state.value = result.fold(
                onSuccess = { cues ->
                    loading.copy(
                        cues = cues,
                        isLoading = false,
                        error = if (cues.isEmpty()) "这条字幕暂无内容" else null,
                    )
                },
                onFailure = { loading.copy(isLoading = false, error = "字幕加载失败") },
            )
        }
    }
}

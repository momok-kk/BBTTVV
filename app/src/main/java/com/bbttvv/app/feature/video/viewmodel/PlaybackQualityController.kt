package com.bbttvv.app.feature.video.viewmodel

import androidx.annotation.MainThread
import com.bbttvv.app.core.network.NetworkModule
import com.bbttvv.app.core.store.SettingsManager
import com.bbttvv.app.core.util.MediaUtils
import com.bbttvv.app.feature.video.usecase.PlaybackSource
import com.bbttvv.app.feature.video.usecase.VideoPlaybackUseCase
import com.bbttvv.app.feature.video.usecase.StrictCustomCdnException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class PlaybackQualityController(
    private val scope: CoroutineScope,
    private val playbackUseCase: VideoPlaybackUseCase,
    private val ensureMainThread: (String) -> Unit,
    private val currentUiState: () -> PlayerUiState,
    private val currentSource: () -> PlaybackSource?,
    private val resolveCdnPreference: () -> SettingsManager.PlayerCdnPreference,
    private val isCurrentPlayback: (bvid: String, cid: Long) -> Boolean,
    private val switchPlaybackSource: (PlaybackSource) -> Unit,
) {
    private var qualityChangeJob: Job? = null
    private var qualityChangeGeneration: Long = 0L

    @MainThread
    fun changeQuality(qualityId: Int, onResult: (String?) -> Unit) {
        ensureMainThread("PlaybackQualityController.changeQuality")
        val state = currentUiState()
        val info = state.info
        if (info == null) {
            onResult("视频信息尚未加载，请稍后重试。")
            return
        }
        val option = state.qualityOptions.firstOrNull { it.id == qualityId }
        if (option != null && !option.isSupported) {
            onResult(option.unsupportedReason ?: "当前设备暂不支持该画质。")
            return
        }

        qualityChangeJob?.cancel()
        val generation = ++qualityChangeGeneration
        val bvid = info.bvid
        val cid = info.cid
        qualityChangeJob = scope.launch {
            if (!isCurrentQualityChange(generation, bvid, cid)) return@launch
            val appContext = NetworkModule.appContext
            val hdrSupported = MediaUtils.isHdrSupported(appContext)
            val dolbyVisionSupported = MediaUtils.isDolbyVisionSupported(appContext)
            val hevcSupported = MediaUtils.isHevcSupported()
            val av1Supported = MediaUtils.isAv1Supported()
            val previousSource = currentSource()
            val cdnPreference = resolveCdnPreference()

            val source = try {
                val loadedSource = playbackUseCase.changeQuality(
                    bvid = bvid,
                    cid = cid,
                    qualityId = qualityId,
                    cdnPreference = cdnPreference,
                    isHevcSupported = hevcSupported,
                    isAv1Supported = av1Supported,
                    isHdrSupported = hdrSupported,
                    isDolbyVisionSupported = dolbyVisionSupported,
                )
                if (!isCurrentQualityChange(generation, bvid, cid)) return@launch
                if (loadedSource?.actualQuality != qualityId) {
                    onResult(QUALITY_UNAVAILABLE)
                    return@launch
                }
                playbackUseCase.selectDashTracks(
                    source = loadedSource,
                    qualityId = qualityId,
                    videoCodecId = previousSource?.selectedVideoCodecId ?: loadedSource.selectedVideoCodecId,
                    audioQualityId = previousSource?.selectedAudioQualityId ?: loadedSource.selectedAudioQualityId,
                    cdnPreference = cdnPreference,
                    isHevcSupported = hevcSupported,
                    isAv1Supported = av1Supported,
                    isHdrSupported = hdrSupported,
                    isDolbyVisionSupported = dolbyVisionSupported,
                ) ?: loadedSource
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (isCurrentQualityChange(generation, bvid, cid)) {
                    onResult((error as? StrictCustomCdnException)?.message ?: QUALITY_UNAVAILABLE)
                }
                return@launch
            }

            if (!isCurrentQualityChange(generation, bvid, cid)) return@launch
            if (source.actualQuality != qualityId) {
                onResult(QUALITY_UNAVAILABLE)
                return@launch
            }

            switchPlaybackSource(source)
            onResult(null)
        }
    }

    @MainThread
    fun cancelPending() {
        ensureMainThread("PlaybackQualityController.cancelPending")
        qualityChangeJob?.cancel()
        qualityChangeJob = null
        qualityChangeGeneration += 1
    }

    private fun isCurrentQualityChange(
        generation: Long,
        bvid: String,
        cid: Long,
    ): Boolean {
        return generation == qualityChangeGeneration && isCurrentPlayback(bvid, cid)
    }
}

private const val QUALITY_UNAVAILABLE = "无法切换到该画质，请选择其他档位。"

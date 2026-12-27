package com.bbttvv.app.core.player

import androidx.media3.exoplayer.ExoPlayer

enum class PlayerEngineKind {
    EXO_PLAYER,
}

interface PlayerEngine {
    val kind: PlayerEngineKind
    val currentPosition: Long
    val duration: Long
    val bufferedPosition: Long
    val isPlaying: Boolean
    var playWhenReady: Boolean
    var volume: Float

    /** 空降助手等临时静音覆盖；不清除基础音量，解除后恢复。 */
    var muteOverride: Boolean

    fun seekTo(positionMs: Long)
    fun prepare()
    fun play()
    fun pause()
    fun stop()
    fun release()
    fun asExoPlayerOrNull(): ExoPlayer? = null
}

internal class ExoPlayerEngine(
    private val player: ExoPlayer,
) : PlayerEngine {
    override val kind: PlayerEngineKind = PlayerEngineKind.EXO_PLAYER
    override val currentPosition: Long
        get() = player.currentPosition
    override val duration: Long
        get() = player.duration
    override val bufferedPosition: Long
        get() = player.bufferedPosition
    override val isPlaying: Boolean
        get() = player.isPlaying
    override var playWhenReady: Boolean
        get() = player.playWhenReady
        set(value) {
            player.playWhenReady = value
        }
    private var baseVolume: Float = player.volume
    private var mutedByOverride: Boolean = false

    override var volume: Float
        get() = baseVolume
        set(value) {
            baseVolume = value.coerceIn(0f, 2f)
            applyEffectiveVolume()
        }

    override var muteOverride: Boolean
        get() = mutedByOverride
        set(value) {
            mutedByOverride = value
            applyEffectiveVolume()
        }

    private fun applyEffectiveVolume() {
        player.volume = if (mutedByOverride) 0f else baseVolume
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
    }

    override fun prepare() {
        player.prepare()
    }

    override fun play() {
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun stop() {
        player.stop()
    }

    override fun release() {
        player.release()
    }

    override fun asExoPlayerOrNull(): ExoPlayer = player
}

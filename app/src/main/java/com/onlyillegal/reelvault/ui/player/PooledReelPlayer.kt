package com.onlyillegal.reelvault.ui.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Single pooled ExoPlayer instance shared across vertical reel swiping so hardware video decoders
 * are never exhausted and 120Hz scrolling stays silky smooth.
 */
@OptIn(UnstableApi::class)
class PooledReelPlayer(context: Context) {

    private val extractorsFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(context.applicationContext, extractorsFactory)
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val _firstFrameRendered = MutableStateFlow(false)
    val firstFrameRendered: StateFlow<Boolean> = _firstFrameRendered.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _endedSignal = MutableStateFlow(0L)
    val endedSignal: StateFlow<Long> = _endedSignal.asStateFlow()

    private var currentPath: String? = null

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            _firstFrameRendered.value = true
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                _endedSignal.value = System.currentTimeMillis()
            }
        }
    }

    init {
        exoPlayer.addListener(listener)
        exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
    }

    fun playLocalFile(path: String, loop: Boolean, muted: Boolean) {
        exoPlayer.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exoPlayer.volume = if (muted) 0f else 1f
        if (currentPath == path) {
            if (!exoPlayer.isPlaying) {
                exoPlayer.playWhenReady = true
            }
            return
        }
        currentPath = path
        _firstFrameRendered.value = false
        val uri = Uri.fromFile(File(path))
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun setMuted(muted: Boolean) {
        exoPlayer.volume = if (muted) 0f else 1f
    }

    fun setLoop(loop: Boolean) {
        exoPlayer.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    fun setSpeed(speed: Float) {
        exoPlayer.playbackParameters = PlaybackParameters(speed)
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun pause() {
        exoPlayer.playWhenReady = false
    }

    fun resume() {
        if (currentPath != null) {
            exoPlayer.playWhenReady = true
        }
    }

    fun togglePlayPause(): Boolean {
        val next = !exoPlayer.playWhenReady
        exoPlayer.playWhenReady = next
        return next
    }

    fun stopAndClear() {
        currentPath = null
        _firstFrameRendered.value = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
    }

    fun release() {
        exoPlayer.removeListener(listener)
        exoPlayer.release()
    }
}

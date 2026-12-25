package com.onlyillegal.reelvault.ui.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.onlyillegal.reelvault.MainActivity
import com.onlyillegal.reelvault.data.db.ReelEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Media3 foreground MediaSessionService for background and lock-screen music playback
 * with system media notification controls.
 */
@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        exoPlayer = player
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }
}

/**
 * UI-facing controller wrapping Media3 MediaController bound to [MusicPlaybackService].
 * Exposes reactive playback state via StateFlows for the mini-player, full Now Playing screen,
 * and Music track list.
 */
@OptIn(UnstableApi::class)
class MusicPlayerController(
    context: Context,
    private val onPlaybackStarted: (() -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pendingAction: ((MediaController) -> Unit)? = null
    private var progressJob: Job? = null

    private val trackLookup = LinkedHashMap<String, ReelEntity>()

    private val _queue = MutableStateFlow<List<ReelEntity>>(emptyList())
    val queue: StateFlow<List<ReelEntity>> = _queue.asStateFlow()

    private val _currentTrack = MutableStateFlow<ReelEntity?>(null)
    val currentTrack: StateFlow<ReelEntity?> = _currentTrack.asStateFlow()

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            if (isPlaying) {
                onPlaybackStarted?.invoke()
                startProgressLoop()
            } else {
                syncPositionOnce()
                stopProgressLoop()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncCurrentItem()
            syncPositionOnce()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncPositionOnce()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _shuffleEnabled.value = shuffleModeEnabled
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _repeatMode.value = repeatMode
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            syncCurrentItem()
        }
    }

    init {
        connect()
    }

    private fun connect() {
        val token = SessionToken(appContext, ComponentName(appContext, MusicPlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val mc = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = mc
            mc.addListener(playerListener)
            _shuffleEnabled.value = mc.shuffleModeEnabled
            _repeatMode.value = mc.repeatMode
            _isPlaying.value = mc.isPlaying
            syncCurrentItem()
            syncPositionOnce()
            if (mc.isPlaying) startProgressLoop()
            val pending = pendingAction
            pendingAction = null
            pending?.invoke(mc)
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun withController(action: (MediaController) -> Unit) {
        val mc = controller
        if (mc != null) {
            action(mc)
        } else {
            pendingAction = action
        }
    }

    fun playQueue(tracks: List<ReelEntity>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        onPlaybackStarted?.invoke()

        val validStart = startIndex.coerceIn(0, tracks.lastIndex)
        trackLookup.clear()
        tracks.forEach { trackLookup[it.id] = it }
        _queue.value = tracks
        _currentIndex.value = validStart
        _currentTrack.value = tracks[validStart]
        _durationMs.value = tracks[validStart].durationMs.coerceAtLeast(0L)
        _positionMs.value = 0L

        val mediaItems = tracks.map { it.toMediaItem() }
        withController { mc ->
            mc.shuffleModeEnabled = shuffle
            _shuffleEnabled.value = shuffle
            val actualStart = if (shuffle && tracks.size > 1) {
                (tracks.indices).random()
            } else {
                validStart
            }
            _currentIndex.value = actualStart
            _currentTrack.value = tracks[actualStart]
            _durationMs.value = tracks[actualStart].durationMs.coerceAtLeast(0L)
            mc.setMediaItems(mediaItems, actualStart, 0L)
            mc.prepare()
            mc.play()
        }
    }

    fun playTrackAt(index: Int) {
        val currentQueue = _queue.value
        if (index !in currentQueue.indices) return
        onPlaybackStarted?.invoke()
        val track = currentQueue[index]
        _currentIndex.value = index
        _currentTrack.value = track
        _durationMs.value = track.durationMs.coerceAtLeast(0L)
        _positionMs.value = 0L
        withController { mc ->
            if (index < mc.mediaItemCount) {
                mc.seekToDefaultPosition(index)
                mc.prepare()
                mc.play()
            } else {
                playQueue(currentQueue, index, _shuffleEnabled.value)
            }
        }
    }

    fun togglePlayPause() {
        withController { mc ->
            if (mc.isPlaying || mc.playWhenReady) {
                mc.pause()
            } else {
                if (mc.mediaItemCount == 0 && _queue.value.isNotEmpty()) {
                    playQueue(_queue.value, _currentIndex.value, _shuffleEnabled.value)
                } else {
                    if (mc.playbackState == Player.STATE_ENDED) {
                        mc.seekTo(0L)
                    }
                    onPlaybackStarted?.invoke()
                    mc.play()
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        _positionMs.value = clamped
        withController { mc ->
            mc.seekTo(clamped)
        }
    }

    fun skipNext() {
        withController { mc ->
            if (mc.hasNextMediaItem()) {
                onPlaybackStarted?.invoke()
                mc.seekToNextMediaItem()
                mc.play()
            } else if (mc.mediaItemCount > 0) {
                onPlaybackStarted?.invoke()
                mc.seekToDefaultPosition(0)
                mc.play()
            }
        }
    }

    fun skipPrevious() {
        withController { mc ->
            if (mc.currentPosition > 3000L) {
                mc.seekTo(0L)
                _positionMs.value = 0L
            } else if (mc.hasPreviousMediaItem()) {
                onPlaybackStarted?.invoke()
                mc.seekToPreviousMediaItem()
                mc.play()
            } else if (mc.mediaItemCount > 0) {
                onPlaybackStarted?.invoke()
                mc.seekToDefaultPosition(mc.mediaItemCount - 1)
                mc.play()
            }
        }
    }

    fun toggleShuffle() {
        withController { mc ->
            val next = !mc.shuffleModeEnabled
            mc.shuffleModeEnabled = next
            _shuffleEnabled.value = next
        }
    }

    fun cycleRepeatMode() {
        withController { mc ->
            val next = when (mc.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            mc.repeatMode = next
            _repeatMode.value = next
        }
    }

    fun pause() {
        controller?.pause()
    }

    fun handleTrackDeleted(deletedId: String) {
        val currentQueue = _queue.value
        val idx = currentQueue.indexOfFirst { it.id == deletedId }
        if (idx == -1) return
        trackLookup.remove(deletedId)
        val updated = currentQueue.filterNot { it.id == deletedId }
        _queue.value = updated
        if (updated.isEmpty()) {
            stopAndClear()
            return
        }
        withController { mc ->
            if (idx < mc.mediaItemCount) {
                mc.removeMediaItem(idx)
            }
            syncCurrentItem()
        }
    }

    fun stopAndClear() {
        stopProgressLoop()
        trackLookup.clear()
        _queue.value = emptyList()
        _currentTrack.value = null
        _currentIndex.value = 0
        _isPlaying.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        controller?.let { mc ->
            mc.stop()
            mc.clearMediaItems()
        }
    }

    private fun syncCurrentItem() {
        val mc = controller ?: return
        val mediaId = mc.currentMediaItem?.mediaId
        if (mediaId != null) {
            val matched = trackLookup[mediaId]
            if (matched != null) {
                _currentTrack.value = matched
            }
            val idx = _queue.value.indexOfFirst { it.id == mediaId }
            if (idx >= 0) _currentIndex.value = idx
        } else if (mc.mediaItemCount == 0) {
            _currentTrack.value = null
        }
    }

    private fun syncPositionOnce() {
        val mc = controller ?: return
        _positionMs.value = mc.currentPosition.coerceAtLeast(0L)
        val dur = mc.duration
        if (dur != C.TIME_UNSET && dur > 0L) {
            _durationMs.value = dur
        } else {
            _currentTrack.value?.durationMs?.takeIf { it > 0L }?.let { _durationMs.value = it }
        }
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                syncPositionOnce()
                delay(400L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        stopProgressLoop()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        scope.cancel()
    }

    private fun ReelEntity.toMediaItem(): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(platform)

        if (thumbPath.isNotBlank()) {
            val thumbFile = File(thumbPath)
            if (thumbFile.exists()) {
                metadataBuilder.setArtworkUri(Uri.fromFile(thumbFile))
            }
        }

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.fromFile(File(localVideoPath)))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }
}

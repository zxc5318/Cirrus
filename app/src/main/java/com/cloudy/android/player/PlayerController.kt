package com.cloudy.android.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.cloudy.android.model.AudioEffectsState
import com.cloudy.android.model.AudioQuality
import com.cloudy.android.model.PlayMode
import com.cloudy.android.model.PlaybackState
import com.cloudy.android.model.SongUrlResult
import com.cloudy.android.model.Track
import com.cloudy.android.storage.DownloadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ExecutionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Main-thread MediaController coordinator. Releasing a screen controller leaves service playback alive. */
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val resolveStreamUrl: suspend (Track, AudioQuality) -> Result<SongUrlResult>,
    private val fetchFmTracks: suspend () -> Result<List<Track>>
) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val visualizer = AudioVisualizerManager(app)
    private val downloads by lazy { DownloadRepository(app) }
    private val mutableState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = mutableState.asStateFlow()
    private val mutablePositionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = mutablePositionMs.asStateFlow()
    val spectrumBars: StateFlow<List<Float>> = visualizer.spectrumBars
    val bassEnergy: StateFlow<Float> = visualizer.bassEnergy
    val sleepTimerRemainingMs: StateFlow<Long> = CloudyPlaybackService.sleepTimerRemainingMs
    private val controllerFuture = MediaController.Builder(app,
        SessionToken(app, ComponentName(app, CloudyPlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null
    private var quality = AudioQuality.EXHIGH
    private val commands = Mutex()
    private var queueTimeline: Timeline? = null
    private var queueSnapshot = emptyList<Track>()
    @Volatile private var released = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            synchronizeState(forcePosition = events.contains(Player.EVENT_POSITION_DISCONTINUITY))
        }
        override fun onPlayerError(error: PlaybackException) {
            mutableState.value = mutableState.value.copy(errorMessage = error.message ?: "Playback failed")
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mutableState.value = mutableState.value.copy(errorMessage = null)
        }
    }

    init {
        scope.launch {
            try {
                val connected = awaitController()
                if (released) return@launch
                controller = connected
                connected.addListener(listener)
                synchronizeState()
                while (isActive) {
                    // Frequent ticks belong only to progress/lyrics consumers.
                    mutablePositionMs.value = connected.currentPosition.coerceAtLeast(0L)
                    delay(100)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { report(error) }
        }
        scope.launch {
            CloudyPlaybackService.audioSessionId.collect { id -> visualizer.attach(id, mutableState.value.isPlaying) }
        }
    }

    fun playQueue(
        tracks: List<Track>,
        startIndex: Int = 0,
        quality: AudioQuality = AudioQuality.EXHIGH,
        isFm: Boolean = false
    ) {
        val snapshot = tracks.toList()
        command { player ->
            val queue = if (snapshot.isEmpty() && isFm) withContext(Dispatchers.IO) {
                fetchFmTracks().getOrThrow()
            } else snapshot
            if (queue.isEmpty()) { clear(player); return@command }
            this.quality = quality
            val items = withContext(Dispatchers.IO) { queue.map { mediaItem(it, quality) } }
            startPlaybackService()
            CloudyPlaybackService.activeService?.configureQueue(isFm, quality, resolveStreamUrl, fetchFmTracks)
            player.setMediaItems(items, startIndex.coerceIn(queue.indices), 0)
            player.prepare()
            player.play()
            mutableState.value = mutableState.value.copy(errorMessage = null)
        }
    }

    fun playTrack(track: Track, quality: AudioQuality = AudioQuality.EXHIGH) {
        command { player ->
            this.quality = quality
            val item = withContext(Dispatchers.IO) { mediaItem(track, quality) }
            startPlaybackService()
            CloudyPlaybackService.activeService?.configureQueue(false, quality, resolveStreamUrl, fetchFmTracks)
            val existing = (0 until player.mediaItemCount).firstOrNull {
                val queued = CloudyPlaybackService.trackOf(player.getMediaItemAt(it))
                queued?.id == track.id && queued.localUri == track.localUri
            }
            if (existing != null) {
                player.replaceMediaItem(existing, item)
                player.seekTo(existing, 0)
            } else if (player.mediaItemCount == 0) {
                player.setMediaItem(item)
            } else {
                val next = player.currentMediaItemIndex + 1
                player.addMediaItem(next, item)
                player.seekTo(next, 0)
            }
            player.prepare()
            player.play()
            mutableState.value = mutableState.value.copy(errorMessage = null)
        }
    }

    fun addToQueueNext(track: Track) = command { player ->
        if (player.mediaItemCount == 0) {
            val item = withContext(Dispatchers.IO) { mediaItem(track, quality) }
            startPlaybackService()
            player.setMediaItem(item); player.prepare(); player.play()
        } else {
            val current = CloudyPlaybackService.trackOf(player.currentMediaItem)
            if (current?.id == track.id && current.localUri == track.localUri) return@command
            val existing = (0 until player.mediaItemCount).firstOrNull {
                val item = CloudyPlaybackService.trackOf(player.getMediaItemAt(it))
                item?.id == track.id && item.localUri == track.localUri
            }
            if (existing != null) {
                val next = player.currentMediaItemIndex + if (existing < player.currentMediaItemIndex) 0 else 1
                player.moveMediaItem(existing, next.coerceAtMost(player.mediaItemCount - 1))
            } else {
                val item = withContext(Dispatchers.IO) { mediaItem(track, quality) }
                player.addMediaItem(player.currentMediaItemIndex + 1, item)
            }
        }
    }

    fun removeFromQueue(index: Int) = command { player ->
        if (index in 0 until player.mediaItemCount) player.removeMediaItem(index)
        if (player.mediaItemCount == 0) clear(player)
    }

    fun clearQueue() = command { clear(it) }

    private fun clear(player: MediaController) {
        CloudyPlaybackService.activeService?.configureQueue(false, quality, resolveStreamUrl, fetchFmTracks)
        player.stop()
        player.clearMediaItems()
        mutablePositionMs.value = 0L
        mutableState.value = PlaybackState(playMode = CloudyPlaybackService.currentMode)
    }

    fun togglePlayPause() = command { player ->
        if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) player.pause()
        else if (player.mediaItemCount > 0) {
            startPlaybackService()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.prepare(); player.play()
        }
    }

    fun seekTo(positionMs: Long) = command { player ->
        val end = player.duration.takeIf { it != C.TIME_UNSET && it >= 0 } ?: Long.MAX_VALUE
        player.seekTo(positionMs.coerceIn(0L, end))
        synchronizeState(forcePosition = true)
    }

    fun skipNext() = command { player ->
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
        else if (CloudyPlaybackService.fmEnabled) CloudyPlaybackService.activeService?.refillFm()
        else if (player.mediaItemCount > 0 && !CloudyPlaybackService.fmEnabled) player.seekTo(0, 0)
    }

    fun skipPrevious() = command { player ->
        if (player.currentPosition > 3000) player.seekTo(0)
        else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
        else if (player.mediaItemCount > 0) player.seekTo(player.mediaItemCount - 1, 0)
    }

    fun cyclePlayMode() = command {
        val modes = PlayMode.entries
        CloudyPlaybackService.activeService?.updatePlayMode(modes[(CloudyPlaybackService.currentMode.ordinal + 1) % modes.size])
    }

    fun setPlayMode(mode: PlayMode) = command { CloudyPlaybackService.activeService?.updatePlayMode(mode) }

    fun applyAudioEffects(state: AudioEffectsState) {
        if (!released) CloudyPlaybackService.effectsState.value = state.copy(bandsDb = state.bandsDb.toList())
    }

    fun startSleepTimer(minutes: Int) = command { CloudyPlaybackService.activeService?.startTimer(minutes) }
    fun cancelSleepTimer() = command { CloudyPlaybackService.activeService?.cancelTimer() }
    fun getCacheSizeBytes(): Long = CloudyPlaybackService.cacheSizeBytes(app)
    fun clearAudioCache() {
        if (released) return
        scope.launch {
            try { withContext(Dispatchers.IO) { CloudyPlaybackService.clearCache(app) } }
            catch (error: Exception) { if (error is CancellationException) throw error; report(error) }
        }
    }

    fun release() {
        if (released) return
        released = true
        scope.launch {
            controller?.removeListener(listener)
            visualizer.release()
            MediaController.releaseFuture(controllerFuture)
            controller = null
            scope.cancel()
        }
    }

    private fun command(action: suspend (MediaController) -> Unit) {
        if (released) return
        scope.launch {
            try {
                commands.withLock {
                    val player = awaitController()
                    if (!released) { action(player); synchronizeState() }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { report(error) }
        }
    }

    private suspend fun awaitController(): MediaController = suspendCancellableCoroutine { continuation ->
        controllerFuture.addListener({
            if (continuation.isActive) {
                try { continuation.resume(controllerFuture.get()) }
                catch (error: ExecutionException) { continuation.resumeWithException(error.cause ?: error) }
                catch (error: Exception) { continuation.resumeWithException(error) }
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun startPlaybackService() {
        // MediaSessionService promotes itself with its media notification as playback starts.
        // startService avoids an orphan startForegroundService deadline while a URL buffers.
        app.startService(Intent(app, CloudyPlaybackService::class.java))
    }

    private fun mediaItem(track: Track, quality: AudioQuality): MediaItem {
        val localUri = when {
            track.isLocal && track.localUri.isNotBlank() -> Uri.parse(track.localUri)
            else -> downloads.getDownloadedFilePath(track.id)?.let { Uri.fromFile(File(it)) }
        }
        return CloudyPlaybackService.mediaItem(track, quality, resolveStreamUrl, localUri)
    }

    private fun synchronizeState(forcePosition: Boolean = false) {
        val player = controller ?: return
        // Called for player events and explicit commands, never from position polling.
        mutablePositionMs.value = player.currentPosition.coerceAtLeast(0L)
        val timeline = player.currentTimeline
        if (timeline !== queueTimeline) {
            queueSnapshot = (0 until player.mediaItemCount).mapNotNull { CloudyPlaybackService.trackOf(player.getMediaItemAt(it)) }
            queueTimeline = timeline
        }
        val queue = queueSnapshot
        val current = CloudyPlaybackService.trackOf(player.currentMediaItem)
        val reportedDuration = player.duration.takeIf { it != C.TIME_UNSET && it >= 0 } ?: current?.durationMs ?: 0L
        val label = player.currentMediaItem?.mediaMetadata?.extras?.getString(CloudyPlaybackService.QUALITY_EXTRA)
            ?.let { runCatching { AudioQuality.valueOf(it).label }.getOrNull() }.orEmpty()
        val previous = mutableState.value
        val next = previous.copy(
            currentTrack = current, queue = queue,
            currentIndex = if (queue.isEmpty()) -1 else player.currentMediaItemIndex,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            durationMs = reportedDuration,
            playMode = CloudyPlaybackService.currentMode, isFmMode = CloudyPlaybackService.fmEnabled,
            currentQualityLabel = if (current?.isLocal == true) current.qualityTag else label,
            errorMessage = player.playerError?.message ?: mutableState.value.errorMessage
        )
        // Unrelated player events/commands must not publish a full state just because time passed.
        if (next != previous || forcePosition) {
            mutableState.value = next.copy(positionMs = mutablePositionMs.value)
        }
        visualizer.setPlaying(player.isPlaying)
    }

    private fun report(error: Exception) {
        mutableState.value = mutableState.value.copy(errorMessage = error.message ?: "Playback unavailable", isBuffering = false)
    }
}

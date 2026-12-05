package com.cloudy.android.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.cloudy.android.model.AudioEffectsState
import com.cloudy.android.model.AudioQuality
import com.cloudy.android.model.PlayMode
import com.cloudy.android.model.SongUrlResult
import com.cloudy.android.model.Track
import com.cloudy.android.storage.DownloadRepository
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The service, rather than an Activity or ViewModel, owns playback and audio effects. */
@androidx.annotation.OptIn(UnstableApi::class)
class CloudyPlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var effects: AudioEffectsManager
    private var session: MediaSession? = null
    private var timerJob: Job? = null
    private var fmJob: Job? = null
    private var fmFetcher: (suspend () -> Result<List<Track>>)? = null
    private var streamResolver: (suspend (Track, AudioQuality) -> Result<SongUrlResult>)? = null
    private var fmQuality = AudioQuality.EXHIGH
    private var queueGeneration = 0
    private var queuedIds = emptySet<String>()
    private val downloads by lazy { DownloadRepository(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        val http = OkHttpDataSource.Factory(OkHttpClient.Builder().build()).setUserAgent("CloudyAndroid/1.4.2")
        val resolving = DataSource.Factory {
            ResolvingDataSource(http.createDataSource(), object : ResolvingDataSource.Resolver {
                private var logicalUri: Uri? = null
                override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                    logicalUri = dataSpec.uri
                    if (dataSpec.uri.scheme != STREAM_SCHEME) return dataSpec
                    val request = requests[dataSpec.uri.lastPathSegment] ?: throw IOException("Queue item is no longer available")
                    return dataSpec.withUri(request.resolve())
                }
                // Keep expiring signed HTTP URLs out of cache redirect metadata.
                override fun resolveReportedUri(uri: Uri): Uri = logicalUri ?: uri
            })
        }
        val cached = CacheDataSource.Factory().setCache(audioCache(this))
            .setUpstreamDataSourceFactory(resolving)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val source = DefaultDataSource.Factory(this, cached)
        val offlineAware = DataSource.Factory {
            ResolvingDataSource(source.createDataSource(), object : ResolvingDataSource.Resolver {
                override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                    if (dataSpec.uri.scheme != STREAM_SCHEME) return dataSpec
                    val track = requests[dataSpec.uri.lastPathSegment]?.track ?: return dataSpec
                    val path = downloads.getDownloadedFilePath(track.id) ?: return dataSpec
                    // Recheck at open time: a queued song may finish downloading later.
                    // Route the file outside the streaming cache to avoid mixing qualities.
                    return dataSpec.withUri(Uri.fromFile(File(path)))
                }
            })
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(offlineAware))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        effects = AudioEffectsManager(
            onReverbChanged = { id, level -> player.setAuxEffectInfo(androidx.media3.common.AuxEffectInfo(id, level)) },
            onPlaybackSpeed = { speed -> player.setPlaybackSpeed(speed) }
        )
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                mutableAudioSession.value = audioSessionId
                effects.attachToSession(audioSessionId)
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                    val retained = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
                    // Remove only entries previously in the timeline. Other entries may be
                    // prepared by a controller on an IO thread before playlist replacement.
                    (queuedIds - retained).forEach(requests::remove)
                    queuedIds = retained
                }
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) refillFm()
            }
        })
        val builder = MediaSession.Builder(this, player)
        packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        session = builder.build()
        activeService = this
        mutablePlayer.value = player
        mutableAudioSession.value = player.audioSessionId
        effects.attachToSession(player.audioSessionId)
        scope.launch { effectsState.collect { effects.applyState(it) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Configure on the main thread before replacing the playlist. */
    internal fun configureQueue(
        isFm: Boolean,
        quality: AudioQuality,
        resolve: suspend (Track, AudioQuality) -> Result<SongUrlResult>,
        fetch: suspend () -> Result<List<Track>>
    ) {
        queueGeneration++
        fmJob?.cancel()
        fmJob = null
        fmEnabled = isFm
        fmQuality = quality
        fmFetcher = fetch
        streamResolver = resolve
        updatePlayMode(currentMode)
    }

    internal fun updatePlayMode(mode: PlayMode) {
        currentMode = mode
        player.shuffleModeEnabled = !fmEnabled && mode in setOf(PlayMode.SHUFFLE, PlayMode.HEARTBEAT)
        player.repeatMode = when {
            fmEnabled -> Player.REPEAT_MODE_OFF
            mode == PlayMode.REPEAT_ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_ALL
        }
    }

    internal fun refillFm() {
        if (!fmEnabled || fmJob?.isActive == true || player.mediaItemCount - player.currentMediaItemIndex > 3) return
        val fetch = fmFetcher ?: return
        val resolve = streamResolver ?: return
        val generation = queueGeneration
        fmJob = scope.launch {
            try {
                val tracks = withContext(Dispatchers.IO) { fetch().getOrThrow() }
                if (generation != queueGeneration || !fmEnabled) return@launch
                val existing = (0 until player.mediaItemCount).mapNotNull { trackOf(player.getMediaItemAt(it))?.id }.toSet()
                val downloads = DownloadRepository(this@CloudyPlaybackService)
                val additions = tracks.distinctBy { it.id }.filterNot { it.id in existing }.map { track ->
                    val uri = when {
                        track.isLocal && track.localUri.isNotBlank() -> Uri.parse(track.localUri)
                        else -> downloads.getDownloadedFilePath(track.id)?.let { Uri.fromFile(File(it)) }
                    }
                    mediaItem(track, fmQuality, resolve, uri)
                }
                if (additions.isNotEmpty()) {
                    val ended = player.playbackState == Player.STATE_ENDED
                    val firstAdded = player.mediaItemCount
                    player.addMediaItems(additions)
                    if (ended) { player.seekTo(firstAdded, 0); player.prepare() }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep the existing FM queue playable; a later transition retries. */ }
        }
    }

    internal fun startTimer(minutes: Int) {
        cancelTimer()
        if (minutes <= 0) return
        val deadline = SystemClock.elapsedRealtime() + minutes.toLong() * 60_000L
        timerJob = scope.launch {
            while (isActive) {
                val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                mutableSleepRemaining.value = remaining
                if (remaining == 0L) { player.pause(); break }
                delay(minOf(remaining, 250L))
            }
        }
    }

    internal fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
        mutableSleepRemaining.value = 0
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) stopSelf()
    }

    override fun onDestroy() {
        cancelTimer()
        scope.cancel()
        if (activeService === this) {
            activeService = null
            mutablePlayer.value = null
            mutableAudioSession.value = 0
            fmEnabled = false
        }
        effects.release()
        session?.release()
        session = null
        player.release()
        requests.clear()
        // The process-wide cache retains its lock across service restarts.
        super.onDestroy()
    }

    companion object {
        private const val STREAM_SCHEME = "cloudy"
        private const val TRACK_EXTRA = "cloudy.track"
        internal const val QUALITY_EXTRA = "cloudy.quality"
        private val json = Json { ignoreUnknownKeys = true }
        private val requests = ConcurrentHashMap<String, StreamRequest>()
        private val mutablePlayer = MutableStateFlow<ExoPlayer?>(null)
        private val mutableAudioSession = MutableStateFlow(0)
        private val mutableSleepRemaining = MutableStateFlow(0L)
        internal val effectsState = MutableStateFlow(AudioEffectsState())
        val activePlayer: StateFlow<ExoPlayer?> = mutablePlayer.asStateFlow()
        val audioSessionId: StateFlow<Int> = mutableAudioSession.asStateFlow()
        val sleepTimerRemainingMs: StateFlow<Long> = mutableSleepRemaining.asStateFlow()
        @Volatile internal var activeService: CloudyPlaybackService? = null
            private set
        @Volatile internal var currentMode = PlayMode.SEQUENCE
            private set
        @Volatile internal var fmEnabled = false
            private set
        private var cache: SimpleCache? = null

        @Synchronized internal fun audioCache(context: Context): SimpleCache = cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "audio_cache"),
            LeastRecentlyUsedCacheEvictor(1024L * 1024 * 1024),
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { cache = it }

        internal fun cacheSizeBytes(context: Context): Long = synchronized(this) {
            cache?.cacheSpace ?: File(context.cacheDir, "audio_cache").walkTopDown()
                .filter { it.isFile && it.name.endsWith(".exo") }.sumOf { it.length() }
        }

        internal fun clearCache(context: Context) {
            val cache = audioCache(context)
            cache.keys.toList().forEach(cache::removeResource)
        }

        internal fun mediaItem(
            track: Track,
            quality: AudioQuality,
            resolve: suspend (Track, AudioQuality) -> Result<SongUrlResult>,
            localUri: Uri? = null
        ): MediaItem {
            val id = UUID.randomUUID().toString()
            if (localUri == null) requests[id] = StreamRequest(track, quality, resolve)
            val extras = Bundle().apply {
                putString(TRACK_EXTRA, json.encodeToString(track))
                putString(QUALITY_EXTRA, quality.name)
            }
            val metadata = MediaMetadata.Builder().setTitle(track.title).setArtist(track.artistText)
                .setAlbumTitle(track.album.name).setExtras(extras)
                .setArtworkUri(track.resolvedCoverUrl.takeIf(String::isNotBlank)?.let(Uri::parse)).build()
            return MediaItem.Builder().setMediaId(id)
                .setUri(localUri ?: Uri.parse("$STREAM_SCHEME://track/$id"))
                .setCustomCacheKey(if (localUri == null) "netease:${track.id}:${quality.level}" else null)
                .setMediaMetadata(metadata).build()
        }

        internal fun trackOf(item: MediaItem?): Track? = try {
            item?.mediaMetadata?.extras?.getString(TRACK_EXTRA)?.let { json.decodeFromString<Track>(it) }
        } catch (_: RuntimeException) { null }

        private class StreamRequest(
            val track: Track,
            val quality: AudioQuality,
            val resolveUrl: suspend (Track, AudioQuality) -> Result<SongUrlResult>
        ) {
            private var resolved: Uri? = null
            private var resolvedAt = 0L
            @Synchronized fun resolve(): Uri {
                if (resolved != null && SystemClock.elapsedRealtime() - resolvedAt < 120_000) return resolved!!
                try {
                    val result = runBlocking { withTimeout(30_000) { resolveUrl(track, quality).getOrThrow() } }
                    val uri = Uri.parse(result.url)
                    if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) throw IOException("Stream URL is unavailable")
                    resolved = uri
                    resolvedAt = SystemClock.elapsedRealtime()
                    return uri
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Stream resolution interrupted")
                } catch (error: Exception) {
                    throw IOException(error.message ?: "Cannot resolve stream", error)
                }
            }
        }
    }
}

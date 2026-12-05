package com.cloudy.android

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.preferencesDataStore
import com.cloudy.android.data.NeteaseApiClient
import com.cloudy.android.data.SessionCookieStore
import com.cloudy.android.data.SettingsRepository
import com.cloudy.android.model.SongUrlResult
import com.cloudy.android.player.PlayerController
import com.cloudy.android.storage.DownloadRepository
import com.cloudy.android.storage.LocalMusicRepository
import com.cloudy.gocore.cloudycore.Cloudycore
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val Context.applicationSettings by preferencesDataStore(name = "cloudy_settings")

class CloudyApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(File(cacheDir, "image_cache"))
                .maxSizeBytes(120L * 1024 * 1024)
                .build()
        }
        .crossfade(180)
        .allowRgb565(true)
        .respectCacheHeaders(false)
        .build()

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Cloudycore.init(filesDir.absolutePath)
        container = AppContainer(this)
    }
}

/** Process-scoped dependencies keep playback and downloads alive across screen recreation. */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sessionCookieStore = SessionCookieStore(app).also {
        it.syncFromCore(Cloudycore.getCookieHeader())
    }
    val api = NeteaseApiClient(sessionCookieStore)
    val settingsRepository = SettingsRepository(app.applicationSettings)
    val localMusicRepository = LocalMusicRepository(app)
    val downloadRepository = DownloadRepository(app)
    val playerController = PlayerController(
        context = app,
        resolveStreamUrl = { track, quality ->
            val path = downloadRepository.getDownloadedFilePath(track.id)
            if (path != null) {
                Result.success(SongUrlResult(track.id, Uri.fromFile(File(path)).toString(),
                    type = File(path).extension))
            } else {
                api.getSongUrl(track.id, quality)
            }
        },
        fetchFmTracks = { api.getPersonalFm() }
    )

    init {
        scope.launch {
            settingsRepository.audioEffects.collect(playerController::applyAudioEffects)
        }
    }
}

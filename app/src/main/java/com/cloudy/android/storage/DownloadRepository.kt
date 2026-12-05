package com.cloudy.android.storage

import android.content.Context
import android.os.Environment
import android.os.SystemClock
import android.util.AtomicFile
import com.cloudy.android.model.AudioQuality
import com.cloudy.android.model.DownloadStatus
import com.cloudy.android.model.DownloadTask
import com.cloudy.android.model.SongUrlResult
import com.cloudy.android.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** All instances for a directory share downloads, cancellation, and the atomic metadata index. */
class DownloadRepository(context: Context) {
    private val store: Store = synchronized(stores) {
        val app = context.applicationContext
        val root = File(app.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            ?: File(app.filesDir, Environment.DIRECTORY_MUSIC), "CloudyDownloads").canonicalFile
        stores.getOrPut(root.path) { Store(root) }
    }
    val tasks: StateFlow<List<DownloadTask>> = store.state.asStateFlow()

    fun enqueueDownload(
        track: Track,
        quality: AudioQuality,
        resolveUrl: suspend () -> Result<SongUrlResult>,
        lyricsText: String? = null
    ) = synchronized(store) {
        if (store.jobs[track.id]?.isActive == true || getDownloadedFilePath(track.id) != null) return@synchronized
        val task = DownloadTask(track, quality)
        store.replace(task)
        val job = store.scope.launch(start = CoroutineStart.LAZY) {
            val executionContext = coroutineContext
            val owner = executionContext[Job]!!
            var part: File? = null
            var audio: File? = null
            var lyric: File? = null
            var committed = false
            try {
                store.permits.withPermit {
                    require(!track.isLocal) { "This track is already local" }
                    val result = resolveUrl().getOrThrow()
                    coroutineContext.ensureActive()
                    val ext = result.type.trim().trimStart('.').lowercase(Locale.ROOT)
                    require(ext in FORMATS) { "Unsupported audio format: $ext" }
                    val request = Request.Builder().url(result.url).build()
                    require(request.url.scheme in setOf("http", "https")) { "Invalid download URL" }
                    check(store.root.isDirectory || store.root.mkdirs()) { "Download directory is unavailable" }
                    val base = "${track.id}-${UUID.randomUUID()}"
                    val target = File(store.root, "$base.$ext")
                    val temporary = File(store.root, "$base.part")
                    part = temporary
                    audio = target
                    val call = store.client.newCall(request)
                    synchronized(store) {
                        executionContext.ensureActive()
                        store.calls[track.id] = call
                        store.replace(task.copy(status = DownloadStatus.DOWNLOADING))
                    }
                    call.execute().use { response ->
                        if (!response.isSuccessful) throw IOException("Download HTTP ${response.code}")
                        val body = response.body ?: throw IOException("Empty response body")
                        val mime = body.contentType()?.toString().orEmpty()
                        if (mime.contains("text/html") || mime.contains("json")) throw IOException("Server returned non-audio data")
                        val expected = body.contentLength()
                        var received = 0L
                        var lastUpdate = 0L
                        body.byteStream().use { input ->
                            temporary.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                    received += count
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastUpdate >= 100) {
                                        lastUpdate = now
                                        synchronized(store) {
                                            if (store.jobs[track.id] === owner) store.replace(task.copy(
                                                status = DownloadStatus.DOWNLOADING,
                                                progress = if (expected > 0) (received.toDouble() / expected).toFloat().coerceIn(0f, .99f) else 0f
                                            ))
                                        }
                                    }
                                }
                                output.fd.sync()
                            }
                        }
                        if (received == 0L || (expected >= 0 && received != expected)) throw IOException("Incomplete audio download")
                    }
                    coroutineContext.ensureActive()
                    synchronized(store) {
                        executionContext.ensureActive()
                        if (store.jobs[track.id] !== owner) throw CancellationException()
                        check(temporary.renameTo(target)) { "Cannot finalize downloaded audio" }
                        if (lyricsText != null) {
                            lyric = File(store.root, "$base.lrc").also { it.writeText(lyricsText, Charsets.UTF_8) }
                        }
                        val done = task.copy(status = DownloadStatus.COMPLETED, progress = 1f, localPath = target.path)
                        val updated = store.state.value.filterNot { it.track.id == track.id } + done
                        store.persist(updated)
                        store.state.value = updated
                        committed = true
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                synchronized(store) {
                    if (store.jobs[track.id] === owner) store.replace(task.copy(
                        status = DownloadStatus.FAILED, errorMessage = error.message ?: "Download failed"
                    ))
                }
            } finally {
                part?.delete()
                if (!committed) { audio?.delete(); lyric?.delete() }
                synchronized(store) {
                    if (store.jobs[track.id] === owner) {
                        store.jobs.remove(track.id)
                        store.calls.remove(track.id)
                    }
                }
            }
        }
        store.jobs[track.id] = job
        job.start()
        Unit
    }

    fun deleteDownload(trackId: Long) = synchronized(store) {
        val existing = store.state.value.firstOrNull { it.track.id == trackId }
        val updated = store.state.value.filterNot { it.track.id == trackId }
        try {
            store.persist(updated)
        } catch (error: IOException) {
            existing?.let { store.replace(it.copy(errorMessage = error.message ?: "Cannot update download index")) }
            return@synchronized
        }
        store.jobs.remove(trackId)?.cancel()
        store.calls.remove(trackId)?.cancel()
        store.state.value = updated
        existing?.localPath?.takeIf(String::isNotBlank)?.let { path ->
            store.safeFile(path)?.let { file ->
                file.delete()
                File(file.parentFile, "${file.nameWithoutExtension}.lrc").delete()
            }
        }
        Unit
    }

    fun getDownloadedFilePath(trackId: Long): String? = synchronized(store) {
        store.state.value.firstOrNull { it.track.id == trackId && it.status == DownloadStatus.COMPLETED }
            ?.localPath?.let(store::safeFile)?.takeIf { it.isFile && it.length() > 0 }?.path
    }

    private class Store(val root: File) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS).build()
        val jobs = mutableMapOf<Long, Job>()
        val calls = mutableMapOf<Long, Call>()
        val permits = Semaphore(3)
        val index = AtomicFile(File(root, "downloads_index.json"))
        val state = MutableStateFlow(load())

        fun safeFile(path: String): File? = try {
            File(path).canonicalFile.takeIf { it.parentFile == root }
        } catch (_: IOException) { null }

        private fun load(): List<DownloadTask> = try {
            index.openRead().bufferedReader().use { reader ->
                json.decodeFromString<List<DownloadTask>>(reader.readText()).filter {
                    it.status == DownloadStatus.COMPLETED && safeFile(it.localPath)?.let { f -> f.isFile && f.length() > 0 } == true
                }.distinctBy { it.track.id }
            }
        } catch (_: Exception) { emptyList() }

        fun replace(task: DownloadTask) {
            state.value = state.value.filterNot { it.track.id == task.track.id } + task
        }

        fun persist(tasks: List<DownloadTask>) {
            if (!root.isDirectory && !root.mkdirs()) throw IOException("Download directory is unavailable")
            val output = index.startWrite()
            try {
                output.write(json.encodeToString(tasks.filter { it.status == DownloadStatus.COMPLETED }).toByteArray(Charsets.UTF_8))
                index.finishWrite(output)
            } catch (error: Exception) {
                index.failWrite(output)
                throw error
            }
        }
    }

    private companion object {
        val stores = mutableMapOf<String, Store>()
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val FORMATS = setOf("mp3", "flac", "m4a", "wav", "ogg", "aac", "opus")
    }
}

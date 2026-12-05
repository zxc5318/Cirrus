package com.cloudy.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cloudy.android.CloudyApplication
import com.cloudy.android.model.*
import com.cloudy.android.ui.theme.CoverPaletteExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class CloudyViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as CloudyApplication).container
    private val api = container.api
    private val player = container.playerController
    val userProfile = container.sessionCookieStore.userProfile
    val settings = container.settingsRepository.settings
    val audioEffects = container.settingsRepository.audioEffects
    val playbackState = player.playbackState
    val positionMs: StateFlow<Long> = container.playerController.positionMs
    val spectrumBars = player.spectrumBars
    val bassEnergy = player.bassEnergy
    val sleepTimerRemainingMs = player.sleepTimerRemainingMs
    val downloadTasks = container.downloadRepository.tasks

    private val _coverPalette = MutableStateFlow(CoverPaletteColors())
    val coverPalette = _coverPalette.asStateFlow()
    private val _lyrics = MutableStateFlow(LyricsData())
    val lyrics = _lyrics.asStateFlow()
    private val _likedSongIds = MutableStateFlow<Set<Long>>(emptySet())
    val likedSongIds = _likedSongIds.asStateFlow()
    private val _dailyTracks = MutableStateFlow<List<Track>>(emptyList())
    val dailyTracks = _dailyTracks.asStateFlow()
    private val _styleTracks = MutableStateFlow<List<Track>>(emptyList())
    val styleTracks = _styleTracks.asStateFlow()
    private val _radarTracks = MutableStateFlow<List<Track>>(emptyList())
    val radarTracks = _radarTracks.asStateFlow()
    private val _fmTracks = MutableStateFlow<List<Track>>(emptyList())
    val fmTracks = _fmTracks.asStateFlow()
    private val _weeklyReport = MutableStateFlow<List<WeeklyReportItem>>(emptyList())
    val weeklyReport = _weeklyReport.asStateFlow()
    private val _recommendPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    val recommendPlaylists = _recommendPlaylists.asStateFlow()
    private val _selectedStyleTags = MutableStateFlow<Set<String>>(emptySet())
    val selectedStyleTags = _selectedStyleTags.asStateFlow()
    private val _hotKeywords = MutableStateFlow<List<String>>(emptyList())
    val hotKeywords = _hotKeywords.asStateFlow()
    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions = _searchSuggestions.asStateFlow()
    private val _searchResult = MutableStateFlow(SearchResult())
    val searchResult = _searchResult.asStateFlow()
    private val _isSearching = MutableStateFlow(false)
    val isSearching = _isSearching.asStateFlow()
    private val _userPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    val userPlaylists = _userPlaylists.asStateFlow()
    private val _recentTracks = MutableStateFlow<List<Track>>(emptyList())
    val recentTracks = _recentTracks.asStateFlow()
    private val _localTracks = MutableStateFlow<List<Track>>(emptyList())
    val localTracks = _localTracks.asStateFlow()
    private val _cloudDrive = MutableStateFlow(CloudDriveState())
    val cloudDrive = _cloudDrive.asStateFlow()
    private val _selectedPlaylist = MutableStateFlow<Playlist?>(null)
    val selectedPlaylist = _selectedPlaylist.asStateFlow()
    private val _selectedAlbum = MutableStateFlow<Pair<Album, List<Track>>?>(null)
    val selectedAlbum = _selectedAlbum.asStateFlow()
    private val _selectedArtist = MutableStateFlow<Pair<Artist, List<Track>>?>(null)
    val selectedArtist = _selectedArtist.asStateFlow()
    private val _detailLoading = MutableStateFlow(false)
    val detailLoading = _detailLoading.asStateFlow()
    private val _detailError = MutableStateFlow<String?>(null)
    val detailError = _detailError.asStateFlow()
    private val _comments = MutableStateFlow<List<CommentItem>>(emptyList())
    val comments = _comments.asStateFlow()
    private val _isLoadingComments = MutableStateFlow(false)
    val isLoadingComments = _isLoadingComments.asStateFlow()
    private val _qrLoginKey = MutableStateFlow<QrLoginKey?>(null)
    val qrLoginKey = _qrLoginKey.asStateFlow()
    private val _qrPollStatus = MutableStateFlow(QrPollStatus.WAITING_SCAN)
    val qrPollStatus = _qrPollStatus.asStateFlow()
    private val _qrStatusMessage = MutableStateFlow("正在生成二维码")
    val qrStatusMessage = _qrStatusMessage.asStateFlow()
    private val _authError = MutableStateFlow<String?>(null)
    val authError = _authError.asStateFlow()
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage = _snackbarMessage.asStateFlow()
    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes = _cacheSizeBytes.asStateFlow()
    private var qrJob: Job? = null
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var styleJob: Job? = null
    private var detailJob: Job? = null
    private var commentJob: Job? = null
    private val likeMutex = Mutex()

    init {
        viewModelScope.launch {
            playbackState.map { it.currentTrack }.distinctUntilChangedBy { it?.id to it?.resolvedCoverUrl }
                .collectLatest { track ->
                    commentJob?.cancel()
                    _comments.value = emptyList()
                    _isLoadingComments.value = false
                    _lyrics.value = LyricsData(songId = track?.id ?: 0)
                    _coverPalette.value = CoverPaletteColors()
                    if (track == null) return@collectLatest
                    coroutineScope {
                        launch {
                            if (track.id > 0) api.getLyrics(track.id).onSuccess { _lyrics.value = it }
                        }
                        launch {
                            if (track.resolvedCoverUrl.isNotBlank()) {
                                try {
                                    _coverPalette.value = withContext(Dispatchers.IO) {
                                        CoverPaletteExtractor.extract(application, track.resolvedCoverUrl.neteaseImageSized(128))
                                    }
                                } catch (error: Exception) { if (error is CancellationException) throw error }
                            }
                        }
                    }
                }
        }
        viewModelScope.launch {
            userProfile.map { it.isLoggedIn to it.userId }.distinctUntilChanged().collectLatest { (loggedIn, id) ->
                clearAccountData()
                coroutineScope {
                    launch { loadHome() }
                    if (loggedIn) {
                        launch { load(_dailyTracks, reportErrors = false) { api.getDailyRecommendSongs() } }
                        launch { load(_radarTracks, reportErrors = false) { api.getPrivateRadarTracks() } }
                        launch { load(_fmTracks, reportErrors = false) { api.getPersonalFm() } }
                        launch { load(_weeklyReport, reportErrors = false) { api.getWeeklyReport(id) } }
                        launch { load(_likedSongIds, reportErrors = false) { api.getLikedSongIds(id) } }
                        launch { load(_userPlaylists, reportErrors = false) { api.getUserPlaylists(id) } }
                        launch { load(_recentTracks, reportErrors = false) { api.getRecentSongs() } }
                        launch {
                            try { loadCloudDriveData() }
                            catch (error: Exception) {
                                if (error is CancellationException) throw error
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch { api.getHotSearchKeywords().onSuccess { _hotKeywords.value = it } }
        viewModelScope.launch { api.refreshLoginStatus() }
        viewModelScope.launch {
            playbackState.map { it.errorMessage }.distinctUntilChanged().collect { it?.let(::notify) }
        }
        refreshCacheSize()
    }

    private suspend fun loadHome() {
        val recommended = api.getRecommendPlaylists().onFailure { error ->
            if (error is CancellationException) throw error
        }.getOrNull()
        if (!recommended.isNullOrEmpty()) {
            _recommendPlaylists.value = recommended
        } else {
            load(_recommendPlaylists, reportErrors = false) { api.getTopPlaylists("全部", 18) }
        }
    }

    private suspend fun <T> load(
        target: MutableStateFlow<T>,
        reportErrors: Boolean = true,
        request: suspend () -> Result<T>,
    ) {
        request().onSuccess { target.value = it }.onFailure { error ->
            if (error is CancellationException) throw error
            if (reportErrors) notify(error.message ?: "请求失败，请重试")
        }
    }

    private fun action(block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (error: Exception) {
            if (error is CancellationException) throw error
            notify(error.message ?: "操作失败，请重试")
        }
    }

    fun notify(message: String) { _snackbarMessage.value = message }
    fun consumeSnackbar(message: String) { _snackbarMessage.compareAndSet(message, null) }
    private fun requireLogin(): Boolean = userProfile.value.isLoggedIn.also {
        if (!it) notify("请先登录网易云账号")
    }

    fun playTrack(track: Track) = player.playTrack(track, settings.value.audioQuality)
    fun playQueue(tracks: List<Track>, index: Int = 0) {
        if (tracks.isEmpty()) { notify("暂无可播放的歌曲"); return }
        player.playQueue(tracks, index, settings.value.audioQuality)
    }
    fun playFm() {
        if (requireLogin()) player.playQueue(fmTracks.value, quality = settings.value.audioQuality, isFm = true)
    }
    fun togglePlayPause() = player.togglePlayPause()
    fun skipNext() = player.skipNext()
    fun skipPrevious() = player.skipPrevious()
    fun seekTo(position: Long) = player.seekTo(position)
    fun cyclePlayMode() = player.cyclePlayMode()
    fun addToQueueNext(track: Track) = player.addToQueueNext(track)
    fun selectQueueIndex(index: Int) {
        val state = playbackState.value
        if (index in state.queue.indices) player.playQueue(state.queue, index, settings.value.audioQuality, state.isFmMode)
    }
    fun removeFromQueue(index: Int) = player.removeFromQueue(index)
    fun removeQueueIndex(index: Int) = player.removeFromQueue(index)
    fun clearQueue() = player.clearQueue()
    fun startSleepTimer(minutes: Int) = player.startSleepTimer(minutes)
    fun cancelSleepTimer() = player.cancelSleepTimer()
    fun toggleLike(track: Track? = playbackState.value.currentTrack) {
        if (track == null || track.isLocal || !requireLogin()) return
        action {
            likeMutex.withLock {
                val account = userProfile.value.userId
                val like = track.id !in _likedSongIds.value
                api.toggleLikeSong(track.id, like).getOrThrow()
                if (userProfile.value.userId == account && userProfile.value.isLoggedIn) {
                    _likedSongIds.update { if (like) it + track.id else it - track.id }
                }
            }
        }
    }
    fun download(track: Track? = playbackState.value.currentTrack) {
        if (track == null || track.isLocal) return
        val quality = settings.value.downloadQuality
        container.downloadRepository.enqueueDownload(track, quality, { api.getSongUrl(track.id, quality) })
        notify("已加入下载：${track.title}")
    }
    fun downloadTrack(track: Track) = download(track)
    fun deleteDownload(id: Long) { action { withContext(Dispatchers.IO) { container.downloadRepository.deleteDownload(id) } } }
    fun scanLocalMusic() { action { _localTracks.value = container.localMusicRepository.scan() } }
    fun loadCloudDrive() { if (requireLogin()) action { loadCloudDriveData() } }
    private suspend fun loadCloudDriveData() {
        val account = userProfile.value.userId
        var offset = 0
        val tracks = mutableListOf<Track>()
        var state: CloudDriveState
        do {
            state = api.getCloudDriveSongs(limit = 1000, offset = offset).getOrThrow()
            tracks += state.tracks
            offset += state.tracks.size
        } while (state.tracks.isNotEmpty() && offset < state.count)
        if (userProfile.value.isLoggedIn && userProfile.value.userId == account) {
            _cloudDrive.value = state.copy(tracks = tracks.distinctBy { it.id })
        }
    }
    fun deleteCloudTrack(id: Long) { if (requireLogin()) action {
        check(api.deleteCloudSongs(listOf(id)).getOrThrow()) { "云盘删除失败，请重试" }
        loadCloudDriveData()
    } }
    fun loadLikedPlaylist() {
        if (!requireLogin()) return
        loadDetail(_selectedPlaylist) {
            val account = userProfile.value.userId
            val ids = likeMutex.withLock {
                api.getLikedSongIds(account).getOrThrow().also { ids ->
                    if (userProfile.value.isLoggedIn && userProfile.value.userId == account) _likedSongIds.value = ids
                }
            }
            val tracks = ids.toList().chunked(200).flatMap { api.getSongDetails(it).getOrThrow() }
            check(userProfile.value.isLoggedIn && userProfile.value.userId == account) { "账号已切换，请重试" }
            Result.success(Playlist(-1, "我喜欢的音乐", trackCount = tracks.size, tracks = tracks))
        }
    }
    fun loadPlaylist(id: Long) = loadDetail(_selectedPlaylist) { api.getPlaylistDetail(id) }
    fun loadAlbum(id: Long) = loadDetail(_selectedAlbum) { api.getAlbumDetail(id) }
    fun loadArtist(id: Long) = loadDetail(_selectedArtist) { api.getArtistTopSongs(id) }
    private fun <T> loadDetail(target: MutableStateFlow<T?>, request: suspend () -> Result<T>) {
        detailJob?.cancel()
        target.value = null
        _detailLoading.value = true
        _detailError.value = null
        detailJob = viewModelScope.launch {
            try { target.value = request().getOrThrow() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _detailError.value = error.message ?: "加载失败，请重试"
            } finally { _detailLoading.value = false }
        }
    }

    fun suggest(query: String) {
        suggestionJob?.cancel()
        _searchSuggestions.value = emptyList()
        if (query.isBlank()) return
        suggestionJob = action {
            delay(300)
            api.getSearchSuggestions(query).onSuccess { _searchSuggestions.value = it }
        }
    }
    fun search(query: String, type: Int = 1) {
        searchJob?.cancel(); suggestionJob?.cancel()
        _searchSuggestions.value = emptyList()
        _searchResult.value = SearchResult()
        _isSearching.value = query.isNotBlank()
        if (query.isBlank()) return
        searchJob = action {
            try { load(_searchResult) { api.search(query.trim(), type) } }
            finally { _isSearching.value = false }
        }
    }
    fun toggleStyleTag(tag: String) {
        _selectedStyleTags.update { if (tag in it) it - tag else it + tag }
        loadStyleRecommend()
    }
    fun loadStyleRecommend() {
        styleJob?.cancel()
        styleJob = action { delay(250); load(_styleTracks) { api.getStyleRecommendSongs(selectedStyleTags.value.toList()) } }
    }
    fun loadComments(trackId: Long) {
        if (playbackState.value.currentTrack?.id == trackId) loadComments()
    }
    fun postComment(trackId: Long, content: String) {
        if (playbackState.value.currentTrack?.id == trackId) postComment(content)
    }
    fun loadComments() {
        commentJob?.cancel()
        val id = playbackState.value.currentTrack?.id ?: return
        if (id <= 0) { notify("本地歌曲暂无在线评论"); return }
        commentJob = action {
            _isLoadingComments.value = true
            try { load(_comments) { api.getSongComments(id) } }
            finally { _isLoadingComments.value = false }
        }
    }
    fun postComment(content: String) {
        val id = playbackState.value.currentTrack?.id ?: return
        if (id <= 0 || content.isBlank() || !requireLogin()) return
        action {
            check(api.postSongComment(id, content).getOrThrow()) { "评论发送失败" }
            notify("评论已发送")
            if (playbackState.value.currentTrack?.id == id) loadComments()
        }
    }

    fun startQrLogin() {
        stopQrLogin()
        _authError.value = null
        _qrLoginKey.value = null
        _qrPollStatus.value = QrPollStatus.WAITING_SCAN
        _qrStatusMessage.value = "正在生成二维码"
        qrJob = viewModelScope.launch {
            try {
                val key = api.createQrLoginKey().getOrThrow()
                _qrLoginKey.value = key
                _qrStatusMessage.value = "等待扫码"
                while (isActive) {
                    delay(2500)
                    val poll = api.pollQrLogin(key.unikey).getOrThrow()
                    _qrPollStatus.value = poll.status
                    _qrStatusMessage.value = when (poll.status) {
                        QrPollStatus.WAITING_SCAN -> "等待扫码"
                        QrPollStatus.WAITING_CONFIRM -> "已扫码，请在网易云音乐中确认"
                        QrPollStatus.SUCCESS -> "登录成功"
                        QrPollStatus.EXPIRED -> "已过期，点击刷新"
                        QrPollStatus.ERROR -> poll.message.ifBlank { "登录失败，点击刷新" }
                    }
                    if (poll.status == QrPollStatus.SUCCESS) {
                        api.refreshLoginStatus().getOrThrow()
                        break
                    }
                    if (poll.status in setOf(QrPollStatus.EXPIRED, QrPollStatus.ERROR)) break
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _qrPollStatus.value = QrPollStatus.ERROR
                _authError.value = error.message ?: "登录失败"
                _qrStatusMessage.value = "登录失败，点击刷新"
            }
        }
    }
    fun stopQrLogin() { qrJob?.cancel(); qrJob = null }
    fun loginWithCookie(cookie: String) {
        stopQrLogin(); _authError.value = null
        action {
            api.loginWithCookie(cookie).onFailure { _authError.value = it.message ?: "Cookie 登录失败" }
        }
    }
    fun logout() {
        stopQrLogin(); styleJob?.cancel(); detailJob?.cancel(); commentJob?.cancel()
        action { api.logout().onFailure { notify("本地已退出，服务器注销失败：${it.message}") } }
    }
    private fun clearAccountData() {
        styleJob?.cancel()
        _likedSongIds.value = emptySet(); _userPlaylists.value = emptyList()
        _recentTracks.value = emptyList(); _cloudDrive.value = CloudDriveState()
        _dailyTracks.value = emptyList(); _radarTracks.value = emptyList()
        _fmTracks.value = emptyList(); _weeklyReport.value = emptyList(); _styleTracks.value = emptyList()
        if (_selectedPlaylist.value?.id == -1L) _selectedPlaylist.value = null
    }
    fun updateSettings(transform: (AppSettings) -> AppSettings) { action { container.settingsRepository.updateSettings(transform) } }
    fun updateAudioEffects(transform: (AudioEffectsState) -> AudioEffectsState) = updateEffects(transform)
    fun updateEffects(transform: (AudioEffectsState) -> AudioEffectsState) { action { container.settingsRepository.updateAudioEffects(transform) } }
    fun refreshCacheSize() { action { _cacheSizeBytes.value = withContext(Dispatchers.IO) { player.getCacheSizeBytes() } } }
    fun clearCache() { player.clearAudioCache(); action { delay(400); refreshCacheSize(); notify("缓存清理已请求") } }
}

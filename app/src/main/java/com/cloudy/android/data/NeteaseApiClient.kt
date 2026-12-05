package com.cloudy.android.data

import com.cloudy.android.model.Album
import com.cloudy.android.model.Artist
import com.cloudy.android.model.AudioQuality
import com.cloudy.android.model.CloudDriveState
import com.cloudy.android.model.CommentItem
import com.cloudy.android.model.LyricsData
import com.cloudy.android.model.Playlist
import com.cloudy.android.model.QrLoginKey
import com.cloudy.android.model.QrPollResult
import com.cloudy.android.model.QrPollStatus
import com.cloudy.android.model.SearchResult
import com.cloudy.android.model.SongUrlResult
import com.cloudy.android.model.Track
import com.cloudy.android.model.UserProfile
import com.cloudy.android.model.WeeklyReportItem
import com.cloudy.gocore.cloudycore.Cloudycore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/** JSON adapter for the Go engine. The engine owns HTTP, encryption and session persistence. */
@Suppress("UNUSED_PARAMETER")
class NeteaseApiClient(
    private val cookieStore: SessionCookieStore,
    httpClient: OkHttpClient = OkHttpClient(),
    apiBase: String = "https://music.163.com",
    eapiBase: String = "https://interfacepc.music.163.com",
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    suspend fun createQrLoginKey(): Result<QrLoginKey> = apiResult {
        decode(Cloudycore.createQrLoginKeyJSON())
    }

    suspend fun pollQrLogin(unikey: String): Result<QrPollResult> = apiResult {
        require(unikey.isNotBlank()) { "QR login key is empty" }
        val result = decode<QrPollResult>(Cloudycore.pollQrLoginJSON(unikey))
        if (result.status == QrPollStatus.SUCCESS) {
            publishProfile(Cloudycore.getUserProfileJSON())
        }
        result
    }

    suspend fun loginWithCookie(cookieString: String): Result<UserProfile> = apiResult {
        publishProfile(Cloudycore.loginWithCookieJSON(cookieString))
    }

    suspend fun refreshLoginStatus(): Result<UserProfile> = apiResult {
        publishProfile(Cloudycore.refreshLoginStatusJSON())
    }

    suspend fun logout(): Result<Unit> = apiResult {
        Cloudycore.logout()
        cookieStore.syncFromCore(Cloudycore.getCookieHeader(), UserProfile())
    }

    suspend fun getDailyRecommendSongs(): Result<List<Track>> = apiResult {
        decode(Cloudycore.getDailyRecommendSongsJSON())
    }

    suspend fun getPersonalFm(): Result<List<Track>> = apiResult {
        decode(Cloudycore.getPersonalFmJSON())
    }

    suspend fun getRecommendPlaylists(limit: Int = 20): Result<List<Playlist>> = apiResult {
        decode(Cloudycore.getRecommendPlaylistsJSON(limit.toLong()))
    }

    suspend fun getTopPlaylists(cat: String = "全部", limit: Int = 24): Result<List<Playlist>> = apiResult {
        decode(Cloudycore.getTopPlaylistsJSON(cat, limit.toLong()))
    }

    /** The core saves selected tags to the account's daily style preferences. */
    suspend fun getStyleRecommendSongs(tags: List<String>): Result<List<Track>> = apiResult {
        decode(Cloudycore.getStyleRecommendSongsJSON(tags.distinct().joinToString(",")))
    }

    suspend fun getPrivateRadarTracks(): Result<List<Track>> = apiResult {
        decode(Cloudycore.getPrivateRadarTracksJSON())
    }

    suspend fun getWeeklyReport(userId: Long): Result<List<WeeklyReportItem>> = apiResult {
        decode(Cloudycore.getWeeklyReportJSON(userId))
    }

    suspend fun getUserPlaylists(userId: Long): Result<List<Playlist>> = apiResult {
        decode(Cloudycore.getUserPlaylistsJSON(userId))
    }

    suspend fun getPlaylistDetail(playlistId: Long): Result<Playlist> = apiResult {
        decode(Cloudycore.getPlaylistDetailJSON(playlistId))
    }

    suspend fun getSongDetails(songIds: List<Long>): Result<List<Track>> = apiResult {
        if (songIds.isEmpty()) emptyList()
        else decode(Cloudycore.getSongDetailsJSON(songIds.distinct().joinToString(",")))
    }

    suspend fun getLikedSongIds(userId: Long): Result<Set<Long>> = apiResult {
        decode<List<Long>>(Cloudycore.getLikedSongIdsJSON(userId)).toSet()
    }

    suspend fun toggleLikeSong(songId: Long, like: Boolean): Result<Boolean> = apiResult {
        Cloudycore.toggleLikeSong(songId, like)
    }

    suspend fun getRecentSongs(limit: Int = 100): Result<List<Track>> = apiResult {
        decode(Cloudycore.getRecentSongsJSON(limit.toLong()))
    }

    suspend fun getAlbumDetail(albumId: Long): Result<Pair<Album, List<Track>>> = apiResult {
        val detail = decode<AlbumDetail>(Cloudycore.getAlbumDetailJSON(albumId))
        detail.album to detail.tracks
    }

    suspend fun getArtistTopSongs(artistId: Long): Result<Pair<Artist, List<Track>>> = apiResult {
        val detail = decode<ArtistDetail>(Cloudycore.getArtistTopSongsJSON(artistId))
        detail.artist to detail.tracks
    }

    suspend fun getSongUrl(songId: Long, quality: AudioQuality): Result<SongUrlResult> = apiResult {
        decode(Cloudycore.getSongUrlJSON(songId, quality.level))
    }

    /** Includes the core's YRC timing and AMLL TTML / Kugou word-lyrics lookup. */
    suspend fun getLyrics(songId: Long): Result<LyricsData> = apiResult {
        decode(Cloudycore.getLyricsJSON(songId))
    }

    suspend fun getHotSearchKeywords(): Result<List<String>> = apiResult {
        decode(Cloudycore.getHotSearchKeywordsJSON())
    }

    suspend fun getSearchSuggestions(keyword: String): Result<List<String>> = apiResult {
        if (keyword.isBlank()) emptyList() else decode(Cloudycore.getSearchSuggestionsJSON(keyword))
    }

    suspend fun search(keyword: String, type: Int = 1, limit: Int = 30, offset: Int = 0): Result<SearchResult> = apiResult {
        if (keyword.isBlank()) SearchResult()
        else decode(Cloudycore.searchJSON(keyword, type.toLong(), limit.toLong(), offset.toLong()))
    }

    suspend fun getCloudDriveSongs(limit: Int = 100, offset: Int = 0): Result<CloudDriveState> = apiResult {
        decode(Cloudycore.getCloudDriveSongsJSON(limit.toLong(), offset.toLong()))
    }

    suspend fun deleteCloudSongs(songIds: List<Long>): Result<Boolean> = apiResult {
        if (songIds.isEmpty()) true else Cloudycore.deleteCloudSongs(songIds.distinct().joinToString(","))
    }

    suspend fun getSongComments(songId: Long, limit: Int = 30, offset: Int = 0): Result<List<CommentItem>> = apiResult {
        decode(Cloudycore.getSongCommentsJSON(songId, limit.toLong(), offset.toLong()))
    }

    suspend fun postSongComment(songId: Long, content: String): Result<Boolean> = apiResult {
        require(content.isNotBlank()) { "Comment is empty" }
        Cloudycore.postSongComment(songId, content.trim())
    }

    private inline fun <reified T> decode(value: String): T = json.decodeFromString(value)

    private fun publishProfile(value: String): UserProfile = decode<UserProfile>(value).also {
        cookieStore.syncFromCore(Cloudycore.getCookieHeader(), it)
    }

    private suspend fun <T> apiResult(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        // Keep the Go operation and its UI mirror ordered across all client instances.
        coreMutex.withLock {
            try {
                Result.success(block())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            } finally {
                // The Go jar may change even when a request fails (for example, invalid login).
                cookieStore.syncFromCore(Cloudycore.getCookieHeader())
            }
        }
    }

    @Serializable
    private data class AlbumDetail(val album: Album, val tracks: List<Track> = emptyList())

    @Serializable
    private data class ArtistDetail(val artist: Artist, val tracks: List<Track> = emptyList())

    private companion object {
        val coreMutex = Mutex()
    }
}

package com.cloudy.android.model

import kotlinx.serialization.Serializable

@Serializable
enum class AudioQuality(val level: String, val label: String, val bitrate: Int) {
    STANDARD("standard", "标准", 128000),
    HIGHER("higher", "较高", 192000),
    EXHIGH("exhigh", "极高", 320000),
    LOSSLESS("lossless", "无损 FLAC", 999000),
    HIRES("hires", "Hi-Res", 1920000),
    JYMASTER("jymaster", "超清母带", 2400000)
}

@Serializable
enum class PlayMode(val label: String) {
    SEQUENCE("列表循环"),
    REPEAT_ONE("单曲循环"),
    SHUFFLE("随机播放"),
    HEARTBEAT("心动模式")
}

@Serializable
enum class BackdropStyle(val label: String, val followCoverDefault: Boolean) {
    STATIC_COVER("静态", true),
    MIST("烟雾", true),
    SILK("丝绸", true),
    SUNSET("光斑", false),
    AURORA("极光", false),
    MINIMAL("星空", false),
    MIDNIGHT("深海", false),
    POOL_RIPPLE("波纹", false),
    MOON("月夜", false)
}

@Serializable
enum class GlassStyle(val label: String) {
    LIQUID("液态玻璃"),
    FROSTED("毛玻璃"),
    SOLID("纯色卡片")
}

@Serializable
enum class LyricDisplayMode(val label: String) {
    STANDARD("经典逐字"),
    FLOW_GLOW("律动 · 流光"),
    FLOW_STEPS("律动 · 云阶"),
    FLOW_CONFESS("律动 · 倾诉")
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

@Serializable
enum class EqPreset(val label: String, val bands: List<Float>) {
    FLAT("原声", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    POP("流行", listOf(-1f, 1.5f, 3.5f, 4f, 2f, 0f, -1f, 1f, 2.5f, 3f)),
    ROCK("摇滚", listOf(4.5f, 3.5f, 1.5f, -1f, -2f, 0.5f, 2.5f, 4f, 4.5f, 4f)),
    JAZZ("爵士", listOf(3f, 2f, 1f, 2f, -1.5f, -1.5f, 0f, 1.5f, 3f, 3.5f)),
    CLASSICAL("古典", listOf(4f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3.5f, 4.5f)),
    ELECTRONIC("电子", listOf(5f, 4f, 1f, 0f, -2f, 1f, 2f, 3.5f, 4.5f, 5f)),
    VOCAL("人声", listOf(-2f, -1.5f, 0f, 2.5f, 4.5f, 4.5f, 3f, 1f, -0.5f, -1.5f)),
    BASS("重低音", listOf(6f, 5.5f, 4f, 2f, 0f, -1f, -1f, 0f, 1f, 1.5f)),
    ACOUSTIC("木吉他", listOf(2.5f, 2f, 1f, 0.5f, 1.5f, 2f, 2.5f, 2f, 1.5f, 1f))
}

@Serializable
data class AudioEffectsState(
    val enabled: Boolean = false,
    val preset: EqPreset = EqPreset.FLAT,
    /** 10 bands: 31Hz, 62Hz, 125Hz, 250Hz, 500Hz, 1kHz, 2kHz, 4kHz, 8kHz, 16kHz in dB (-12..12) */
    val bandsDb: List<Float> = EqPreset.FLAT.bands,
    val bassBoost: Float = 0f,        // 0f..1f
    val spatial360: Float = 0f,       // 0f..1f (virtualizer / 8D)
    val enable8DPan: Boolean = false,
    val reverbLevel: Float = 0f,      // 0f..1f
    val loudnessNormalize: Boolean = false,
    val playbackSpeed: Float = 1.0f   // 0.5f..2.0f
) {
    companion object {
        val BAND_FREQUENCIES_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")
    }
}

@Serializable
data class Artist(
    val id: Long = 0L,
    val name: String = "",
    val coverUrl: String = ""
)

@Serializable
data class Album(
    val id: Long = 0L,
    val name: String = "",
    val coverUrl: String = "",
    val artistName: String = "",
    val publishTime: Long = 0L,
    val size: Int = 0
)

@Serializable
data class Track(
    val id: Long,
    val title: String,
    val artists: List<Artist> = emptyList(),
    val album: Album = Album(),
    val durationMs: Long = 0L,
    val coverUrl: String = "",
    val fee: Int = 0,               // 1 = VIP, 4 = Paid album, 8 = Free low quality
    val isLocal: Boolean = false,
    val localUri: String = "",
    val isCloud: Boolean = false,
    val cloudFileName: String = "",
    val cloudFileSize: Long = 0L,
    val qualityTag: String = "",
    val reason: String = ""         // e.g. "超82%人播放" in daily recommend
) {
    val artistText: String
        get() = if (artists.isEmpty()) "未知歌手" else artists.joinToString(" / ") { it.name }

    val resolvedCoverUrl: String
        get() = coverUrl.ifBlank { album.coverUrl }

    val isVip: Boolean
        get() = fee == 1 || fee == 4
}

@Serializable
data class Playlist(
    val id: Long,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val creatorName: String = "",
    val creatorId: Long = 0L,
    val trackCount: Int = 0,
    val playCount: Long = 0L,
    val subscribed: Boolean = false,
    val tracks: List<Track> = emptyList()
)

@Serializable
data class UserProfile(
    val userId: Long = 0L,
    val nickname: String = "",
    val avatarUrl: String = "",
    val backgroundUrl: String = "",
    val signature: String = "",
    val vipType: Int = 0,
    val level: Int = 0,
    val listenSongs: Int = 0,
    val isLoggedIn: Boolean = false
)

@Serializable
data class SongUrlResult(
    val id: Long,
    val url: String,
    val bitrate: Int = 0,
    val size: Long = 0L,
    val type: String = "mp3",
    val level: String = "",
    val isTrial: Boolean = false
)

@Serializable
data class LyricWord(
    val startMs: Long,
    val durationMs: Long,
    val text: String
) {
    val endMs: Long get() = startMs + durationMs
}

@Serializable
data class LyricLine(
    val startMs: Long,
    val durationMs: Long = 0L,
    val text: String,
    val translation: String = "",
    val romanization: String = "",
    val words: List<LyricWord> = emptyList()
) {
    val endMs: Long get() = if (durationMs > 0L) startMs + durationMs else startMs + 5000L
}

@Serializable
data class LyricsData(
    val songId: Long = 0L,
    val lines: List<LyricLine> = emptyList(),
    val isInstrumental: Boolean = false,
    val hasWordTiming: Boolean = false,
    val hasTranslation: Boolean = false,
    val hasRomanization: Boolean = false
)

@Serializable
data class CommentItem(
    val commentId: Long,
    val userId: Long,
    val nickname: String,
    val avatarUrl: String = "",
    val content: String,
    val timeStr: String = "",
    val likedCount: Int = 0,
    val liked: Boolean = false
)

@Serializable
data class SearchResult(
    val songs: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList()
)

@Serializable
data class QrLoginKey(
    val unikey: String,
    val qrUrl: String
)

@Serializable
enum class QrPollStatus {
    EXPIRED,
    WAITING_SCAN,
    WAITING_CONFIRM,
    SUCCESS,
    ERROR
}

@Serializable
data class QrPollResult(
    val status: QrPollStatus,
    val message: String = "",
    val nickname: String = "",
    val avatarUrl: String = ""
)

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED
}

@Serializable
data class DownloadTask(
    val track: Track,
    val quality: AudioQuality = AudioQuality.EXHIGH,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val localPath: String = "",
    val errorMessage: String = ""
)

@Serializable
data class CloudDriveState(
    val usedSizeBytes: Long = 0L,
    val maxSizeBytes: Long = 0L,
    val count: Int = 0,
    val tracks: List<Track> = emptyList()
)

@Serializable
data class WeeklyReportItem(
    val track: Track,
    val playCount: Int = 0,
    val score: Int = 0
)

@Serializable
data class StyleTag(
    val id: String,
    val name: String,
    val category: String // 语种 / 心情 / 场景 / 曲风
)

@Serializable
data class CoverPaletteColors(
    val primary: Long = 0xFFE0606A,
    val secondary: Long = 0xFF7B4B94,
    val tertiary: Long = 0xFF2B3A67,
    val background: Long = 0xFF14131B,
    val onBackground: Long = 0xFFF5F5F7,
    val isDark: Boolean = true,
    val swatches: List<Long> = emptyList()
)

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val backdropStyle: BackdropStyle = BackdropStyle.SILK,
    val backdropFollowCover: Boolean = true,
    val glassStyle: GlassStyle = GlassStyle.LIQUID,
    val glassOpacity: Float = 0.72f,
    val lyricDisplayMode: LyricDisplayMode = LyricDisplayMode.STANDARD,
    val lyricFontScale: Float = 1.0f,
    val showTranslation: Boolean = true,
    val showRomanization: Boolean = false,
    val lyricSparks: Boolean = true,
    val keepScreenOn: Boolean = false,
    val audioQuality: AudioQuality = AudioQuality.EXHIGH,
    val downloadQuality: AudioQuality = AudioQuality.LOSSLESS,
    val crossfadeMs: Int = 0,
    val maxCacheMb: Int = 1024
)

@Serializable
data class PlaybackState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playMode: PlayMode = PlayMode.SEQUENCE,
    val isFmMode: Boolean = false,
    val currentQualityLabel: String = "",
    val errorMessage: String? = null
)

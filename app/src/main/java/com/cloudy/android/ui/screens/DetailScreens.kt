package com.cloudy.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import com.cloudy.android.ui.components.CloudyGlassSheet
import com.cloudy.android.ui.components.CloudyChoiceChip
import com.cloudy.android.ui.components.CloudySegmentedControl
import com.cloudy.android.ui.components.CloudySlider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cloudy.android.model.*
import com.cloudy.android.ui.CloudyViewModel
import com.cloudy.android.ui.components.CloudyFormFactor
import com.cloudy.android.ui.components.CloudyTrackRow
import com.cloudy.android.ui.components.CloudyGlassButton
import com.cloudy.android.ui.components.LiquidGlassSurface
import com.cloudy.android.ui.components.contentHorizontalPadding
import com.cloudy.android.ui.components.isTablet
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.android.ui.theme.CloudySerif
import com.cloudy.android.ui.theme.CoverPaletteExtractor
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun screenContentPadding(formFactor: CloudyFormFactor): PaddingValues {
    val horizontal = formFactor.contentHorizontalPadding()
    // Content scrolls underneath the captured capsules; its last item must still clear both bars.
    val bottom = if (formFactor.isTablet) 120.dp else
        136.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(start = horizontal, end = horizontal, top = 12.dp, bottom = bottom)
}

@Composable
internal fun ScreenHeading(
    title: String,
    onBack: (() -> Unit)? = null,
    editorial: Boolean = false,
    action: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(vertical = if (editorial) 6.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
            fontFamily = if (editorial) CloudySerif else null, fontWeight = FontWeight.Bold)
        action()
    }
}

@Composable
internal fun EditorialSectionTitle(title: String) {
    Text(title, fontFamily = CloudySerif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun EmptyMessage(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PlayPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    CloudyGlassButton(onClick, enabled = enabled, selected = true) {
        Icon(Icons.Default.PlayArrow, null, Modifier.size(17.dp))
        Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
    }
}

internal fun LazyListScope.editorialTracks(
    tracks: List<Track>,
    group: String,
    vm: CloudyViewModel,
    currentId: Long?,
    liked: Set<Long>,
    onDelete: ((Track) -> Unit)? = null,
    allowDownload: Boolean = true,
) {
    val occurrences = mutableMapOf<Pair<Long, String>, Int>()
    val keys = tracks.map { track ->
        val identity = track.id to track.localUri
        val occurrence = occurrences.getOrDefault(identity, 0)
        occurrences[identity] = occurrence + 1
        "$group:${track.id}:${track.localUri}:$occurrence"
    }
    itemsIndexed(tracks, key = { index, _ -> keys[index] }, contentType = { _, _ -> "editorial_track" }) { index, track ->
        EditorialTrack(
            index, track, currentId, track.id in liked, onPlay = { vm.playQueue(tracks, index) },
            onPlayNext = { vm.addToQueueNext(track) },
            onDownload = if (allowDownload && !track.isLocal) ({ vm.download(track) }) else null,
            onLike = if (!track.isLocal) ({ vm.toggleLike(track) }) else null,
            onDelete = onDelete?.let { delete -> { delete(track) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorialTrack(
    index: Int,
    track: Track,
    currentId: Long?,
    liked: Boolean = false,
    onPlay: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onLike: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    var showActions by remember { mutableStateOf(false) }
    CloudyTrackRow(index, track, isCurrent = track.id == currentId, onClick = onPlay,
        onMenuClick = { showActions = true })
    if (showActions) {
        CloudyGlassSheet(onDismissRequest = { showActions = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
                Text(track.title, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    fontFamily = CloudySerif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                listOf(
                    "下一首播放" to onPlayNext,
                    "下载" to onDownload,
                    (if (liked) "取消喜欢" else "喜欢") to onLike,
                    "删除" to onDelete,
                ).forEach { (label, action) ->
                    if (action != null) {
                        Text(label, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) {
                                showActions = false
                                action()
                            }.padding(horizontal = 12.dp, vertical = 13.dp),
                            color = if (action === onDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionDetail(
    title: String,
    cover: String,
    description: String,
    tracks: List<Track>,
    vm: CloudyViewModel,
    onBack: () -> Unit,
    ready: Boolean = true,
    onRetry: (() -> Unit)? = null,
) {
    val formFactor = rememberCloudyFormFactor()
    val liked by vm.likedSongIds.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val loading by vm.detailLoading.collectAsStateWithLifecycle()
    val error by vm.detailError.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = screenContentPadding(formFactor)) {
        item(key = "cover_header", contentType = "cover_header") {
            CollectionCoverHeader(title, cover, description, tracks.size, formFactor.isTablet, onBack,
                onPlay = { vm.playQueue(tracks) },
                onShowTracks = { scope.launch { listState.animateScrollToItem(1) } })
        }
        when {
            !ready && loading -> item(key = "loading", contentType = "loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp), color = CloudyCoral)
            }
            !ready && error != null -> item(key = "error", contentType = "error") {
                EmptyMessage(error.orEmpty())
                if (onRetry != null) CloudyPill("重试", onRetry)
            }
            tracks.isEmpty() -> item(key = "empty", contentType = "empty") {
                EmptyMessage(if (ready) "这里还没有歌曲" else "正在载入…")
            }
        }
        editorialTracks(tracks, "collection", vm, playback.currentTrack?.id, liked)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionCoverHeader(
    title: String,
    cover: String,
    subtitle: String,
    count: Int,
    tablet: Boolean,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onShowTracks: () -> Unit,
) {
    val context = LocalContext.current
    val ambient by key(cover) {
        produceState(CloudyCoral, context) {
            if (cover.isNotBlank()) value = Color(CoverPaletteExtractor.extract(context, cover.neteaseImageSized(128)).primary)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), tintColor = MaterialTheme.colorScheme.surface) {
    Column(Modifier.padding(start = 8.dp, end = 16.dp, bottom = 16.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tablet) 22.dp else 14.dp)) {
            Box(Modifier.size(if (tablet) 156.dp else 112.dp).shadow(8.dp, shape).clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (cover.isBlank()) {
                    Icon(Icons.Default.Headphones, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    AsyncImage(cover.neteaseImageSized(600), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, fontFamily = CloudySerif, fontWeight = FontWeight.Bold,
                    style = if (tablet) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Text("$count 首", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlayPill("播放全部", count > 0, onPlay)
                    if (count > 0) CloudyPill("歌曲列表", onShowTracks)
                }
            }
        }
    }
    }
}

@Composable
fun PlaylistDetailScreen(vm: CloudyViewModel, onBack: () -> Unit, onRetry: (() -> Unit)? = null) {
    val playlist by vm.selectedPlaylist.collectAsStateWithLifecycle()
    CollectionDetail(playlist?.name ?: "歌单", playlist?.coverUrl.orEmpty(), listOfNotNull(playlist?.creatorName?.takeIf { it.isNotBlank() },
            playlist?.description?.takeIf { it.isNotBlank() }).joinToString(" · "),
        playlist?.tracks.orEmpty(), vm, onBack, playlist != null, onRetry)
}

@Composable
fun AlbumDetailScreen(vm: CloudyViewModel, onBack: () -> Unit, onRetry: (() -> Unit)? = null) {
    val detail by vm.selectedAlbum.collectAsStateWithLifecycle()
    CollectionDetail(detail?.first?.name ?: "专辑", detail?.first?.coverUrl.orEmpty(), detail?.first?.artistName.orEmpty(),
        detail?.second.orEmpty(), vm, onBack, detail != null, onRetry)
}

@Composable
fun ArtistDetailScreen(vm: CloudyViewModel, onBack: () -> Unit, onRetry: (() -> Unit)? = null) {
    val detail by vm.selectedArtist.collectAsStateWithLifecycle()
    CollectionDetail(detail?.first?.name ?: "歌手", detail?.first?.coverUrl.orEmpty(), "热门歌曲",
        detail?.second.orEmpty(), vm, onBack, detail != null, onRetry)
}

@Composable
fun RecentTracksScreen(vm: CloudyViewModel, onBack: () -> Unit) {
    val tracks by vm.recentTracks.collectAsStateWithLifecycle()
    CollectionDetail("最近播放", tracks.firstOrNull()?.resolvedCoverUrl.orEmpty(), "最近聆听的旋律", tracks, vm, onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalMusicScreen(vm: CloudyViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val tracks by vm.localTracks.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        if (allowed) vm.scanLocalMusic() else vm.notify("允许读取音频后可扫描本地音乐，可在系统设置中授权")
    }
    LaunchedEffect(Unit) { if (granted) vm.scanLocalMusic() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenContentPadding(rememberCloudyFormFactor())) {
        item(key = "local_header", contentType = "utility_header") {
            ScreenHeading("本地音乐", onBack, editorial = true)
            Text("${tracks.size} 首", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 8.dp))
            FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PlayPill("播放全部", tracks.isNotEmpty()) { vm.playQueue(tracks) }
                CloudyPill(if (granted) "刷新扫描" else "授权扫描", {
                    if (granted) vm.scanLocalMusic() else launcher.launch(permission)
                })
            }
        }
        if (!granted || tracks.isEmpty()) item(key = "local_empty", contentType = "empty") {
            EmptyMessage(if (granted) "没有找到音频文件，点击刷新重新扫描" else "仅在授权后读取设备上的音频文件")
        }
        editorialTracks(tracks, "local", vm, playback.currentTrack?.id, emptySet())
    }
}

@Composable
fun DownloadsScreen(vm: CloudyViewModel, onBack: () -> Unit) {
    val tasks by vm.downloadTasks.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val liked by vm.likedSongIds.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<Track?>(null) }
    val (completed, active) = remember(tasks) { tasks.partition { it.status == DownloadStatus.COMPLETED } }
    val offline = remember(completed) { completed.map { it.track } }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = screenContentPadding(rememberCloudyFormFactor()),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        item(key = "downloads_heading", contentType = "heading") { ScreenHeading("下载管理", onBack, editorial = true) }
        if (tasks.isEmpty()) item(key = "downloads_empty", contentType = "empty") {
            EmptyMessage("下载后可离线播放，在歌曲菜单中选择下载")
        }
        if (active.isNotEmpty()) item(key = "active_heading", contentType = "section_heading") {
            EditorialSectionTitle("下载任务")
        }
        itemsIndexed(active, key = { _, task -> "active:${task.track.id}" }, contentType = { _, _ -> "download_progress" }) { index, task ->
            LiquidGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
                    EditorialTrack(index, task.track, playback.currentTrack?.id,
                        onPlay = { vm.playTrack(task.track) }, onDelete = { pendingDelete = task.track })
                    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        val progress = task.progress.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                        if (task.status == DownloadStatus.FAILED) {
                            Text(task.errorMessage.ifBlank { "下载失败" }, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                            CloudyPill("重试下载", { vm.download(task.track) })
                        } else {
                            Text(if (task.status == DownloadStatus.QUEUED) "等待下载" else "${(progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        GlassMeter(progress)
                    }
                }
            }
        }
        if (offline.isNotEmpty()) item(key = "offline_heading", contentType = "section_heading") {
            Column(Modifier.padding(vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorialSectionTitle("已下载 · ${offline.size}")
                PlayPill("离线播放全部", true) { vm.playQueue(offline) }
            }
        }
        editorialTracks(offline, "offline", vm, playback.currentTrack?.id, liked,
            onDelete = { pendingDelete = it }, allowDownload = false)
    }
    pendingDelete?.let { track ->
        DeleteTrackDialog("删除下载？", "将移除「${track.title}」的下载任务和离线文件。", { pendingDelete = null }) {
            vm.deleteDownload(track.id)
        }
    }
}

@Composable
fun CloudDriveScreen(vm: CloudyViewModel, onBack: () -> Unit) {
    val cloud by vm.cloudDrive.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val liked by vm.likedSongIds.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<Track?>(null) }
    LaunchedEffect(Unit) { vm.loadCloudDrive() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenContentPadding(rememberCloudyFormFactor())) {
        item(key = "cloud_header", contentType = "utility_header") {
            ScreenHeading("网易云盘", onBack, editorial = true) { CloudyPill("刷新", vm::loadCloudDrive) }
            LiquidGlassSurface(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    val gb = 1024.0 * 1024 * 1024
                    val fraction = if (cloud.maxSizeBytes > 0) {
                        (cloud.usedSizeBytes.toDouble() / cloud.maxSizeBytes).toFloat().coerceIn(0f, 1f)
                    } else 0f
                    EditorialSectionTitle("存储空间")
                    Text(String.format(Locale.getDefault(), "%.1f GB / %.1f GB", cloud.usedSizeBytes / gb, cloud.maxSizeBytes / gb),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GlassMeter(fraction)
                }
            }
            if (cloud.tracks.isNotEmpty()) {
                Box(Modifier.padding(bottom = 8.dp)) {
                    PlayPill("播放全部 · ${cloud.count}", true) { vm.playQueue(cloud.tracks) }
                }
            }
        }
        if (cloud.tracks.isEmpty()) item(key = "cloud_empty", contentType = "empty") {
            EmptyMessage("云盘暂无歌曲，登录后可查看网易云音乐中的云盘")
        }
        editorialTracks(cloud.tracks, "cloud", vm, playback.currentTrack?.id, liked, onDelete = { pendingDelete = it })
    }
    pendingDelete?.let { track ->
        DeleteTrackDialog("从网易云盘删除？", "将从账号云盘中永久删除「${track.title}」。", { pendingDelete = null }) {
            vm.deleteCloudTrack(track.id)
        }
    }
}

@Composable
private fun GlassMeter(progress: Float) {
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
        color = CloudyCoral, trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f))
}

@Composable
private fun DeleteTrackDialog(title: String, message: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    CloudyGlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, fontFamily = CloudySerif, style = MaterialTheme.typography.titleLarge)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.align(Alignment.End)) {
                TextButton(onDismiss) { Text("取消") }
                TextButton({ onDismiss(); onDelete() }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

package com.cloudy.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cloudy.android.model.DownloadStatus
import com.cloudy.android.model.GlassStyle
import com.cloudy.android.model.Playlist
import com.cloudy.android.model.neteaseImageSized
import com.cloudy.android.ui.CloudyViewModel
import com.cloudy.android.ui.components.CloudyPlaylistCard
import com.cloudy.android.ui.components.LiquidGlassSurface
import com.cloudy.android.ui.components.gridColumns
import com.cloudy.android.ui.components.isTablet
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.android.ui.theme.CloudySerif
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class QuickAccess(val route: String, val title: String, val count: Int, val icon: ImageVector, val tint: Color)

@Composable
fun LibraryScreen(vm: CloudyViewModel, onPlaylist: (Playlist) -> Unit, onQuickAccess: (String) -> Unit) {
    val user by vm.userProfile.collectAsStateWithLifecycle()
    val playlists by vm.userPlaylists.collectAsStateWithLifecycle()
    val liked by vm.likedSongIds.collectAsStateWithLifecycle()
    val recent by vm.recentTracks.collectAsStateWithLifecycle()
    val local by vm.localTracks.collectAsStateWithLifecycle()
    val downloads by vm.downloadTasks.collectAsStateWithLifecycle()
    val cloud by vm.cloudDrive.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val formFactor = rememberCloudyFormFactor()
    val scope = rememberCoroutineScope()
    var playRequest by remember { mutableStateOf<Job?>(null) }
    var isLoadingFavorites by remember { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf(false) }

    val accent = CloudyCoral
    val favorites = QuickAccess("liked", "我喜欢的音乐", liked.size, Icons.Default.Favorite, CloudyCoral)
    val quick = listOf(
        QuickAccess("recent", "最近播放", recent.size, Icons.Default.History, Color(0xFFBD822F)),
        QuickAccess("local", "本地音乐", local.size, Icons.Default.Folder, Color(0xFF329978)),
        QuickAccess("downloads", "下载管理", downloads.count { it.status == DownloadStatus.COMPLETED },
            Icons.Default.Download, Color(0xFF428DB7)),
        QuickAccess("cloud", "网易云盘", cloud.count, Icons.Default.Cloud, Color(0xFF8465BD)),
    )
    val (created, subscribed) = remember(playlists, user.userId) {
        playlists.partition { !it.subscribed && it.creatorId == user.userId }
    }
    fun openQuick(entry: QuickAccess) {
        playRequest?.cancel()
        if (!user.isLoggedIn && entry.route in setOf("liked", "recent", "cloud")) login = true
        else onQuickAccess(entry.route)
    }
    fun playFavorites() {
        if (!user.isLoggedIn) {
            login = true
            return
        }
        if (isLoadingFavorites) return
        val account = user.userId
        isLoadingFavorites = true
        playRequest = scope.launch {
            try {
                vm.loadLikedPlaylist()
                val (playlist, error, profile) = combine(vm.selectedPlaylist, vm.detailError, vm.userProfile) { playlist, error, profile ->
                    Triple(playlist, error, profile)
                }.first { (playlist, error, profile) ->
                        playlist?.id == -1L || error != null || !profile.isLoggedIn || profile.userId != account
                    }
                if (profile.isLoggedIn && profile.userId == account) {
                    when {
                        error != null -> vm.notify(error)
                        playlist == null || playlist.tracks.isEmpty() -> vm.notify("我喜欢的音乐暂无歌曲")
                        else -> vm.playQueue(playlist.tracks)
                    }
                }
            } finally {
                isLoadingFavorites = false
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = screenContentPadding(formFactor),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "library_heading", contentType = "heading") { ScreenHeading("音乐库", editorial = true) }
        item(key = "account", contentType = "account_hero") {
            val accountAction = if (user.isLoggedIn) "退出登录" else "登录网易云账号"
            val onAccountAction: () -> Unit = {
                playRequest?.cancel()
                if (user.isLoggedIn) vm.logout() else login = true
            }
            LiquidGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().drawWithCache {
                        val coral = Brush.radialGradient(listOf(accent.copy(alpha = 0.19f), Color.Transparent),
                            Offset(size.width * 0.12f, 0f), size.width * 0.72f)
                        val indigo = Brush.radialGradient(listOf(accent.copy(alpha = 0.10f), Color.Transparent),
                            Offset(size.width, size.height), size.width * 0.65f)
                        onDrawBehind {
                            drawRect(coral)
                            drawRect(indigo)
                        }
                    }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(56.dp).clip(CircleShape).background(CloudyCoral.copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center) {
                        if (user.isLoggedIn && user.avatarUrl.isNotBlank()) {
                            AsyncImage(user.avatarUrl.neteaseImageSized(160), "头像", Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop)
                        } else Icon(Icons.Default.Person, null, tint = CloudyCoral)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(user.nickname.takeIf { user.isLoggedIn && it.isNotBlank() } ?: "让音乐与你重逢",
                            fontFamily = CloudySerif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (user.isLoggedIn && user.vipType > 0) {
                            Text("VIP", Modifier.background(CloudyCoral.copy(alpha = 0.14f), CircleShape)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(if (user.isLoggedIn) "累计听过 ${user.listenSongs} 首 · Lv.${user.level}" else "同步收藏、推荐与网易云盘",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!formFactor.isTablet) CloudyPill(accountAction, onAccountAction)
                    }
                    if (formFactor.isTablet) CloudyPill(accountAction, onAccountAction)
                }
            }
        }
        if (formFactor.isTablet) {
            item(key = "quick_tablet", contentType = "quick_row") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (listOf(favorites) + quick).forEach { entry ->
                        QuickCard(entry, Modifier.weight(1f)) { openQuick(entry) }
                    }
                }
            }
        } else {
            item(key = "quick_featured", contentType = "quick_featured") {
                LiquidGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(
                            CloudyCoral.copy(alpha = 0.20f), CloudyCoral.copy(alpha = 0.045f),
                        ))).clickable(role = Role.Button) { openQuick(favorites) }.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QuickBadge(favorites)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            QuickTitle(favorites)
                        }
                        PlayPill(if (isLoadingFavorites) "加载中…" else "播放", !isLoadingFavorites, ::playFavorites)
                    }
                }
            }
            items(quick.chunked(2), key = { "quick:${it.first().route}" }, contentType = { "quick_row" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { entry ->
                        QuickCard(entry, Modifier.weight(1f)) { openQuick(entry) }
                    }
                }
            }
        }
        item(key = "created_title", contentType = "section_heading") {
            EditorialSectionTitle("创建的歌单 · ${created.size}")
        }
        cloudyGridRows(created, formFactor.gridColumns(), "created", { it.id }) { playlist, modifier ->
            CloudyPlaylistCard(playlist, { playRequest?.cancel(); onPlaylist(playlist) }, modifier)
        }
        item(key = "subscribed_title", contentType = "section_heading") {
            EditorialSectionTitle("收藏的歌单 · ${subscribed.size}")
        }
        cloudyGridRows(subscribed, formFactor.gridColumns(), "subscribed", { it.id }) { playlist, modifier ->
            CloudyPlaylistCard(playlist, { playRequest?.cancel(); onPlaylist(playlist) }, modifier)
        }
        if (playlists.isEmpty()) item(key = "library_empty", contentType = "empty") {
            EmptyMessage(if (user.isLoggedIn) "还没有歌单，去发现页寻找喜欢的音乐" else "登录后查看你的歌单")
        }
    }
    if (login) LoginDialog(vm, onDismiss = { login = false })
}

@Composable
private fun QuickCard(entry: QuickAccess, modifier: Modifier, onClick: () -> Unit) {
    LiquidGlassSurface(modifier = modifier) {
        Column(Modifier.fillMaxWidth().heightIn(min = 106.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            QuickBadge(entry)
            QuickTitle(entry)
        }
    }
}

@Composable
private fun QuickBadge(entry: QuickAccess) {
    Box(Modifier.size(34.dp).background(entry.tint.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(entry.icon, null, tint = entry.tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun QuickTitle(entry: QuickAccess) {
    Text(entry.title, fontFamily = CloudySerif, fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text("${entry.count} 首", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

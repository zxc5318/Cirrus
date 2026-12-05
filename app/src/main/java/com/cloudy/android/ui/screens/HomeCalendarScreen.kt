package com.cloudy.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cloudy.android.model.Playlist
import com.cloudy.android.model.Track
import com.cloudy.android.model.neteaseImageSized
import com.cloudy.android.ui.CloudyViewModel
import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.components.CloudyPlaylistCard
import com.cloudy.android.ui.components.contentHorizontalPadding
import com.cloudy.android.ui.components.gridColumns
import com.cloudy.android.ui.components.isTablet
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.android.ui.theme.CloudySerif
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

private data class CalendarDeckSpec(
    val shortTab: String,
    val eyebrow: String,
    val title: String,
    val actionLabel: String,
    val secondaryLabel: String?,
    val gradientStart: Color,
    val gradientEnd: Color,
    val tabColor: Color,
    val paperBack1: Color,
    val paperBack2: Color,
)

private val DECK_SPECS = listOf(
    CalendarDeckSpec(
        shortTab = "日推",
        eyebrow = "每日推荐 · 今日专属",
        title = "今日份的私藏旋律",
        actionLabel = "播放",
        secondaryLabel = null,
        gradientStart = Color(0xFF7B3340),
        gradientEnd = Color(0xFF3E1821),
        tabColor = Color(0xFFB55162),
        paperBack1 = Color(0xFF4F202A),
        paperBack2 = Color(0xFF2B1016),
    ),
    CalendarDeckSpec(
        shortTab = "风格",
        eyebrow = "风格推荐 · 今日 20 首",
        title = "R&B · 流行漫游",
        actionLabel = "播放",
        secondaryLabel = "换风格",
        gradientStart = Color(0xFF7B7028),
        gradientEnd = Color(0xFF433D13),
        tabColor = Color(0xFF8C8033),
        paperBack1 = Color(0xFF534C1A),
        paperBack2 = Color(0xFF2E2A0E),
    ),
    CalendarDeckSpec(
        shortTab = "雷达",
        eyebrow = "私人雷达 · 猜你喜欢",
        title = "与你同频的好声音",
        actionLabel = "播放",
        secondaryLabel = null,
        gradientStart = Color(0xFF3A4478),
        gradientEnd = Color(0xFF1D2242),
        tabColor = Color(0xFF5865A6),
        paperBack1 = Color(0xFF272E56),
        paperBack2 = Color(0xFF151930),
    ),
    CalendarDeckSpec(
        shortTab = "FM",
        eyebrow = "私人 FM · 无限电台",
        title = "漫游未知的下一首",
        actionLabel = "开启 FM",
        secondaryLabel = null,
        gradientStart = Color(0xFF6B2D3C),
        gradientEnd = Color(0xFF36141D),
        tabColor = Color(0xFF994257),
        paperBack1 = Color(0xFF471C27),
        paperBack2 = Color(0xFF270E15),
    ),
    CalendarDeckSpec(
        shortTab = "周报",
        eyebrow = "听歌周报 · 最近常听",
        title = "这一周的音乐足迹",
        actionLabel = "重温",
        secondaryLabel = null,
        gradientStart = Color(0xFF2B5B57),
        gradientEnd = Color(0xFF153230),
        tabColor = Color(0xFF3F807A),
        paperBack1 = Color(0xFF1E413E),
        paperBack2 = Color(0xFF0F2422),
    ),
)

@Composable
fun HomeCalendarScreen(vm: CloudyViewModel, onPlaylist: (Playlist) -> Unit, onDiscover: () -> Unit) {
    val formFactor = rememberCloudyFormFactor()
    val horizontalPadding = formFactor.contentHorizontalPadding()
    val cols = formFactor.gridColumns()
    val daily by vm.dailyTracks.collectAsStateWithLifecycle()
    val style by vm.styleTracks.collectAsStateWithLifecycle()
    val radar by vm.radarTracks.collectAsStateWithLifecycle()
    val fm by vm.fmTracks.collectAsStateWithLifecycle()
    val weekly by vm.weeklyReport.collectAsStateWithLifecycle()
    val playlists by vm.recommendPlaylists.collectAsStateWithLifecycle()
    val user by vm.userProfile.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = 0) { DECK_SPECS.size }
    val scope = rememberCoroutineScope()
    val decks = remember(daily, style, radar, fm, weekly) {
        listOf(daily, style, radar, fm, weekly.map { it.track })
    }
    val date = remember { LocalDate.now() }
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "早上好"
            in 12..13 -> "中午好"
            in 14..17 -> "下午好"
            in 18..22 -> "晚上好"
            else -> "夜深了"
        }
    }
    val displayName = if (user.isLoggedIn && user.nickname.isNotBlank()) user.nickname else "Cirrus"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = 12.dp, bottom = screenContentPadding(formFactor).calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header", contentType = "header") {
            Column(Modifier) {
                Text(
                    text = date.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$greeting, $displayName",
                    fontFamily = CloudySerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 27.sp,
                    lineHeight = 33.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        item(key = "calendar_deck", contentType = "calendar_deck") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.weight(1f)) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxWidth(),
                        beyondViewportPageCount = 1,
                        key = { DECK_SPECS[it].shortTab },
                    ) { page ->
                        val spec = DECK_SPECS[page]
                        val nextSpec = DECK_SPECS[(page + 1) % DECK_SPECS.size]
                        val tracks = decks[page]
                        CalendarDeskCard(
                            spec = spec,
                            isTablet = formFactor.isTablet,
                            nextTitle = if (nextSpec.shortTab == "雷达") "私人雷达" else nextSpec.shortTab,
                            pageIndex = page,
                            pageCount = DECK_SPECS.size,
                            tracks = tracks,
                            isLoggedIn = user.isLoggedIn,
                            modifier = Modifier.graphicsLayer {
                                val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                transformOrigin = TransformOrigin(0.5f, 0.04f)
                                rotationX = offset.absoluteValue * -14f
                                cameraDistance = 18f * density
                                scaleX = 1f - 0.04f * offset.absoluteValue
                                scaleY = 1f - 0.04f * offset.absoluteValue
                                alpha = 1f - 0.18f * offset.absoluteValue
                            },
                            onPlayAll = { if (page == 3) vm.playFm() else vm.playQueue(tracks) },
                            onPlayTrack = { idx -> vm.playQueue(tracks, idx) },
                            onSecondary = onDiscover,
                        )
                    }
                }
                // Right-edge physical colored index bookmark tabs (1:1 Cloudy demo-calendar.png)
                Column(
                    modifier = Modifier.width(26.dp).padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (formFactor.isTablet) 3.dp else 5.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    DECK_SPECS.forEachIndexed { index, spec ->
                        val active = pager.currentPage == index
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (active) 1f else 0.84f)
                                .clip(RoundedCornerShape(topEnd = 7.dp, bottomEnd = 7.dp))
                                .background(spec.tabColor.copy(alpha = if (active) 1f else 0.58f))
                                .clickable { scope.launch { pager.animateScrollToPage(index) } }
                                .padding(vertical = if (formFactor.isTablet) 4.dp else 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = spec.shortTab.map { it.toString() }.joinToString("\n"),
                                fontSize = 9.5.sp,
                                lineHeight = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = Color.White.copy(alpha = if (active) 1f else 0.86f),
                            )
                        }
                    }
                }
            }
        }

        item(key = "playlists_heading", contentType = "section_heading") {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "今日为你推荐",
                    fontFamily = CloudySerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "探索更多",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDiscover).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        if (playlists.isEmpty()) {
            item(key = "playlists_empty", contentType = "empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    TextButton(onClick = onDiscover) { Text("去发现喜欢的歌单") }
                }
            }
        } else {
            cloudyGridRows(playlists, cols, "home_playlist", { it.id }) { playlist, modifier ->
                CloudyPlaylistCard(playlist, { onPlaylist(playlist) }, modifier)
            }
        }
    }
}

@Composable
private fun CalendarDeskCard(
    spec: CalendarDeckSpec,
    isTablet: Boolean,
    nextTitle: String,
    pageIndex: Int,
    pageCount: Int,
    tracks: List<Track>,
    isLoggedIn: Boolean,
    modifier: Modifier,
    onPlayAll: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onSecondary: () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        val cardShape = RoundedCornerShape(22.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Brush.linearGradient(listOf(spec.gradientStart, spec.gradientEnd)))
                .border(
                    width = 0.75.dp,
                    brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f))),
                    shape = cardShape,
                ),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)) {
                // Perforated desk calendar tear-off holes along top edge
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val step = 12.dp.toPx()
                    val count = (size.width / step).toInt().coerceAtLeast(8)
                    val gap = size.width / count
                    val radius = 2.1.dp.toPx()
                    repeat(count) { i ->
                        val cx = (i + 0.5f) * gap
                        drawCircle(Color.Black.copy(alpha = 0.48f), radius, Offset(cx, center.y))
                        drawCircle(Color.White.copy(alpha = 0.14f), radius * 0.55f, Offset(cx, center.y + 0.8.dp.toPx()))
                    }
                }
                Spacer(Modifier.height(10.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CalendarHero(spec, tracks, isLoggedIn, isTablet, onPlayAll, onSecondary,
                        Modifier.weight(if (isTablet) 0.40f else 1f))
                    if (isTablet) {
                        Box(Modifier.weight(0.38f)) {
                            CalendarPreview(tracks, isLoggedIn, true, onPlayTrack)
                        }
                    }
                    FannedCoverStack(tracks, isTablet)
                }
                if (!isTablet) {
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f), thickness = 0.5.dp)
                    Spacer(Modifier.height(8.dp))
                    CalendarPreview(tracks, isLoggedIn, false, onPlayTrack)
                }
            }
        }

        // Stacked paper thickness layers peeking out underneath (1:1 demo-calendar.png)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                .background(spec.paperBack1)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "‹  滑动翻页 · $nextTitle",
                    fontSize = 10.5.sp,
                    color = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${pageIndex + 1}/$pageCount",
                    fontSize = 10.5.sp,
                    color = Color.White.copy(alpha = 0.62f),
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                .background(spec.paperBack2),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarHero(
    spec: CalendarDeckSpec,
    tracks: List<Track>,
    isLoggedIn: Boolean,
    isTablet: Boolean,
    onPlayAll: () -> Unit,
    onSecondary: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "✦ ${spec.eyebrow}",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = spec.title,
            fontFamily = CloudySerif,
            fontWeight = FontWeight.Bold,
            fontSize = if (isTablet) 27.sp else 21.sp,
            lineHeight = if (isTablet) 33.sp else 26.sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val artistSummary = remember(tracks) {
            tracks.take(3).mapNotNull { it.artists.firstOrNull()?.name }.distinct().joinToString("、")
        }
        Text(
            text = if (artistSummary.isNotBlank()) "$artistSummary 等 ${tracks.size} 首"
            else if (isLoggedIn) "正在为你挑选今日旋律" else "登录网易云解锁专属台历",
            fontSize = 11.5.sp,
            color = Color.White.copy(alpha = 0.68f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CloudyOnDark {
                CloudyGlassButton(onPlayAll, enabled = tracks.isNotEmpty(), selected = true) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp))
                    Text(spec.actionLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (spec.secondaryLabel != null) {
                    CloudyGlassButton(onSecondary) {
                        Icon(Icons.Default.Tune, null, Modifier.size(14.dp))
                        Text(spec.secondaryLabel, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarPreview(
    tracks: List<Track>,
    isLoggedIn: Boolean,
    isTablet: Boolean,
    onPlayTrack: (Int) -> Unit,
) {
    if (tracks.isEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isTablet) "暂无推荐曲目" else if (isLoggedIn) "暂无推荐曲目，点击右侧或去发现页探索" else "登录后自动为你同步每日推荐与私人雷达",
                fontSize = 12.5.sp,
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            tracks.take(3).forEachIndexed { idx, track ->
                key(track.id, idx) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPlayTrack(idx) }
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = (idx + 1).toString().padStart(2, '0'),
                            fontSize = 11.5.sp,
                            fontFamily = CloudySerif,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.50f),
                            modifier = Modifier.width(24.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontFamily = CloudySerif,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artistText,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.58f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!isTablet) AsyncImage(
                            model = track.resolvedCoverUrl.neteaseImageSized(120),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FannedCoverStack(tracks: List<Track>, isTablet: Boolean) {
    Box(Modifier.size(width = if (isTablet) 116.dp else 92.dp, height = if (isTablet) 104.dp else 82.dp), contentAlignment = Alignment.Center) {
        val c2 = tracks.getOrNull(2)?.resolvedCoverUrl.orEmpty()
        val c1 = tracks.getOrNull(1)?.resolvedCoverUrl.orEmpty()
        val c0 = tracks.getOrNull(0)?.resolvedCoverUrl.orEmpty()
        if (c2.isNotBlank()) {
            AsyncImage(
                model = c2.neteaseImageSized(200),
                contentDescription = null,
                modifier = Modifier.size(if (isTablet) 72.dp else 58.dp).graphicsLayer {
                    translationX = 16.dp.toPx()
                    rotationZ = 10f
                }.clip(RoundedCornerShape(10.dp)).border(0.75.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop,
            )
        }
        if (c1.isNotBlank()) {
            AsyncImage(
                model = c1.neteaseImageSized(200),
                contentDescription = null,
                modifier = Modifier.size(if (isTablet) 74.dp else 60.dp).graphicsLayer {
                    translationX = (-14).dp.toPx()
                    rotationZ = -9f
                }.clip(RoundedCornerShape(10.dp)).border(0.75.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop,
            )
        }
        if (c0.isNotBlank()) {
            AsyncImage(
                model = c0.neteaseImageSized(240),
                contentDescription = null,
                modifier = Modifier.size(if (isTablet) 82.dp else 68.dp).shadow(8.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp)).border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                Modifier.size(if (isTablet) 82.dp else 68.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Headphones, null, tint = Color.White.copy(alpha = 0.6f))
            }
        }
    }
}

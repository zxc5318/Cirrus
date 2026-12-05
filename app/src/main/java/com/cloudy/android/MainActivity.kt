package com.cloudy.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Radio
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import com.cloudy.android.model.PlaybackState
import com.cloudy.android.ui.CloudyViewModel
import com.cloudy.android.model.neteaseImageSized
import com.cloudy.android.ui.components.CloudyFormFactor
import com.cloudy.android.ui.components.LiquidGlassSurface
import com.cloudy.android.ui.components.LocalGlassBackdrop
import com.cloudy.android.ui.components.rememberGlassBackdrop
import com.cloudy.android.ui.components.glassBackdropSource
import com.cloudy.android.ui.components.isTablet
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.android.ui.components.rememberDiscRotation
import com.cloudy.android.ui.nowplaying.FlyingCoverOverlay
import com.cloudy.android.ui.nowplaying.LocalNowPlayingFlight
import com.cloudy.android.ui.nowplaying.NowPlayingFlightState
import com.cloudy.android.ui.nowplaying.NowPlayingScreen
import com.cloudy.android.ui.nowplaying.easeRange
import com.cloudy.android.ui.nowplaying.rememberSmoothPlayhead
import com.cloudy.android.ui.theme.CloudySerif
import com.cloudy.android.ui.screens.*
import com.cloudy.android.ui.theme.CloudyTheme
import com.cloudy.android.ui.theme.DesktopCoverPalette
import com.cloudy.android.ui.theme.LocalCloudyAmbient
import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.nowplaying.FlightElement
import com.cloudy.android.ui.nowplaying.flightAnchor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CloudyApp() }
    }
}

@Composable
private fun CloudyApp(vm: CloudyViewModel = viewModel()) {
    val formFactor = rememberCloudyFormFactor()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val palette by vm.coverPalette.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val liked by vm.likedSongIds.collectAsStateWithLifecycle()
    val timer by vm.sleepTimerRemainingMs.collectAsStateWithLifecycle()
    val effects by vm.audioEffects.collectAsStateWithLifecycle()
    val comments by vm.comments.collectAsStateWithLifecycle()
    val loadingComments by vm.isLoadingComments.collectAsStateWithLifecycle()
    val user by vm.userProfile.collectAsStateWithLifecycle()
    val message by vm.snackbarMessage.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route.orEmpty()
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    var sidebarLogin by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { /* Playback remains available after denial. */ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val preferences = context.getSharedPreferences("cloudy_permissions", android.content.Context.MODE_PRIVATE)
            if (!preferences.getBoolean("notifications_requested", false)) {
                preferences.edit().putBoolean("notifications_requested", true).apply()
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.consumeSnackbar(it) }
    }
    fun openPlaylist(id: Long) { nav.navigate("playlist/$id") }
    fun navigate(destination: String) {
        nav.navigate(destination) {
            popUpTo(nav.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val darkTheme = when (settings.themeMode) {
        com.cloudy.android.model.ThemeMode.DARK -> true
        com.cloudy.android.model.ThemeMode.LIGHT -> false
        com.cloudy.android.model.ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val coverAccent = remember(palette, darkTheme, playback.currentTrack == null) {
        if (playback.currentTrack == null) Color(0xFFE0606A) else DesktopCoverPalette.accent(palette, darkTheme)
    }
    CloudyTheme(themeMode = settings.themeMode, accentColor = coverAccent,
        ambientColor = if (playback.currentTrack == null) Color(0xFFE0606A) else Color(palette.primary)) {
        val dark = when (settings.themeMode) {
            com.cloudy.android.model.ThemeMode.DARK -> true
            com.cloudy.android.model.ThemeMode.LIGHT -> false
            com.cloudy.android.model.ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
        val view = LocalView.current
        SideEffect {
            (context as? ComponentActivity)?.window?.let { window ->
                val systemBars = WindowCompat.getInsetsController(window, view)
                systemBars.isAppearanceLightStatusBars = !dark && !nowPlaying
                systemBars.isAppearanceLightNavigationBars = !dark && !nowPlaying
            }
        }
        val background = MaterialTheme.colorScheme.background
        val ambientColor = LocalCloudyAmbient.current
        val ambientTopLeft = ambientColor.copy(alpha = if (dark) 0.28f else 0.22f)
        val ambientMid = ambientColor.copy(alpha = if (dark) 0.14f else 0.13f)
        val ambientFoot = ambientColor.copy(alpha = if (dark) 0.06f else 0.07f)
        val flight = remember { NowPlayingFlightState() }
        val expandProgress = animateFloatAsState(
            targetValue = if (nowPlaying) 1f else 0f,
            animationSpec = tween(360, easing = CubicBezierEasing(0.18f, 0.92f, 0.22f, 1f)),
            label = "now playing expand",
        )
        SideEffect { flight.progressState = expandProgress }
        val stageVisible by remember { derivedStateOf { nowPlaying || expandProgress.value > .001f } }
        var stagePrepared by remember { mutableStateOf(false) }
        LaunchedEffect(playback.currentTrack != null) {
            if (playback.currentTrack != null) {
                // Prepare layout and images during idle time, before the first tap.
                delay(180)
                stagePrepared = true
            }
        }
        var glassOpacityPreview by remember(settings.glassOpacity) { mutableFloatStateOf(settings.glassOpacity) }
        val pageBackdrop = rememberGlassBackdrop()
        val glassBackdrop = rememberGlassBackdrop()
        CompositionLocalProvider(LocalNowPlayingFlight provides flight, LocalGlassBackdrop provides glassBackdrop,
            LocalGlassPaneBackdrop provides glassBackdrop,
            LocalCloudyGlass provides CloudyGlassMaterial(settings.glassStyle, glassOpacityPreview),
            LocalCloudyGlassOpacity provides { glassOpacityPreview = it },
            LocalCoverPalette provides palette) {
        Box(Modifier.fillMaxSize()) {
        // Record only the ambient scene here; page cards must never sample a layer containing themselves.
        Box(Modifier.matchParentSize().glassBackdropSource(pageBackdrop, background).drawWithCache {
            val wash = Brush.linearGradient(
                0f to ambientTopLeft,
                0.52f to ambientMid,
                1f to ambientFoot,
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
            val glow = Brush.radialGradient(
                colors = listOf(ambientTopLeft, Color.Transparent),
                center = Offset(size.width * 0.22f, size.height * 0.10f),
                radius = size.maxDimension.coerceAtLeast(1f) * 0.85f,
            )
            onDrawBehind {
                drawRect(background)
                drawRect(wash)
                drawRect(glow)
            }
        })
            Row(Modifier.fillMaxSize().graphicsLayer {
                val recede = 1f - 0.025f * expandProgress.value
                scaleX = recede
                scaleY = recede
            }.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
            )) {
                if (formFactor.isTablet) {
                    TabletSidebar(
                        vm = vm,
                        route = route,
                        playlistId = entry?.arguments?.getString("id")?.toLongOrNull(),
                        width = if (formFactor == CloudyFormFactor.TABLET_EXPANDED) 232.dp else 200.dp,
                        onNavigate = ::navigate,
                        onPlaylist = { id -> nav.navigate("playlist/$id") { launchSingleTop = true } },
                        onLogin = { sidebarLogin = true },
                        onFm = {
                            vm.playFm()
                            if (user.isLoggedIn) nowPlaying = true
                        },
                        fmActive = playback.isFmMode && route == "home",
                    )
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        snackbarHost = { if (!nowPlaying) SnackbarHost(snackbar) },
                        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                        bottomBar = {
                            if (!formFactor.isTablet) {
                                Column(
                                    Modifier.navigationBarsPadding().padding(horizontal = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (playback.currentTrack != null) {
                                        MiniPlayer(playback, vm.positionMs, { nowPlaying = true },
                                            vm::togglePlayPause, vm::skipNext)
                                    }
                                    FloatingNavigation(route, ::navigate)
                                }
                            } else {
                                Spacer(Modifier.navigationBarsPadding().height(
                                    if (playback.currentTrack != null) 84.dp else 0.dp,
                                ))
                            }
                        },
                    ) { padding ->
                        val destinationPadding = if (route == "settings") Modifier.padding(
                            top = padding.calculateTopPadding(),
                            bottom = if (!formFactor.isTablet && playback.currentTrack != null) 4.dp else 0.dp,
                        ).navigationBarsPadding() else Modifier.padding(top = padding.calculateTopPadding())
                        CompositionLocalProvider(LocalGlassBackdrop provides pageBackdrop) {
                        NavHost(navController = nav, startDestination = "home",
                            modifier = Modifier.fillMaxSize().glassBackdropSource(glassBackdrop, background).then(destinationPadding)) {
                            composable("home") { HomeCalendarScreen(vm, { openPlaylist(it.id) }, { nav.navigate("discovery") { launchSingleTop = true } }) }
                            composable("discovery") {
                                DiscoverySearchScreen(vm, { openPlaylist(it.id) },
                                    { nav.navigate("album/${it.id}") },
                                    { nav.navigate("artist/${it.id}") })
                            }
                            composable("library") {
                                LibraryScreen(vm, { openPlaylist(it.id) }) { destination ->
                                    if (destination == "liked") { nav.navigate("playlist/-1") }
                                    else nav.navigate(destination)
                                }
                            }
                            composable("settings") { SettingsScreen(vm) }
                            composable("playlist/{id}") { detail ->
                                val id = detail.arguments?.getString("id")?.toLongOrNull()
                                LaunchedEffect(id) {
                                    if (id == -1L) vm.loadLikedPlaylist() else if (id != null) vm.loadPlaylist(id)
                                }
                                PlaylistDetailScreen(vm, onBack = { nav.popBackStack() }, onRetry = {
                                    if (id == -1L) vm.loadLikedPlaylist() else if (id != null) vm.loadPlaylist(id)
                                })
                            }
                            composable("album/{id}") { detail ->
                                LaunchedEffect(detail.arguments?.getString("id")) { detail.arguments?.getString("id")?.toLongOrNull()?.let(vm::loadAlbum) }
                                AlbumDetailScreen(vm, onBack = { nav.popBackStack() }, onRetry = {
                                    detail.arguments?.getString("id")?.toLongOrNull()?.let(vm::loadAlbum)
                                })
                            }
                            composable("artist/{id}") { detail ->
                                LaunchedEffect(detail.arguments?.getString("id")) { detail.arguments?.getString("id")?.toLongOrNull()?.let(vm::loadArtist) }
                                ArtistDetailScreen(vm, onBack = { nav.popBackStack() }, onRetry = {
                                    detail.arguments?.getString("id")?.toLongOrNull()?.let(vm::loadArtist)
                                })
                            }
                            composable("recent") { RecentTracksScreen(vm) { nav.popBackStack() } }
                            composable("local") { LocalMusicScreen(vm) { nav.popBackStack() } }
                            composable("downloads") { DownloadsScreen(vm) { nav.popBackStack() } }
                            composable("cloud") { CloudDriveScreen(vm) { nav.popBackStack() } }
                        }
                        }
                    }
                    if (formFactor.isTablet && playback.currentTrack != null) {
                        MiniPlayer(
                            playback, vm.positionMs, { nowPlaying = true },
                            vm::togglePlayPause, vm::skipNext,
                            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp).widthIn(max = 760.dp),
                            wide = true,
                            liked = playback.currentTrack?.id in liked,
                            onLike = { playback.currentTrack?.let(vm::toggleLike) },
                        )
                    }
                }
            }
            // The player and its sheets register later and take priority over navigation.
            BackHandler(enabled = nowPlaying) { nowPlaying = false }
            if (nowPlaying || stagePrepared) {
                Surface(
                    Modifier
                        .fillMaxSize()
                        .layout { measurable, constraints ->
                            val measured = measurable.measure(constraints)
                            layout(measured.width, measured.height) {
                                // Hidden content retains composition/measurement, with no hit targets.
                                if (stageVisible) measured.place(0, 0)
                            }
                        }
                        .then(if (stageVisible) Modifier else Modifier.clearAndSetSemantics {})
                        .graphicsLayer {
                            val k = expandProgress.value
                            alpha = easeRange(k, 0f, .42f)
                            translationY = (1f - k) * 44.dp.toPx()
                            val s = 0.965f + 0.035f * k
                            scaleX = s
                            scaleY = s
                            val corner = (1f - k) * 28.dp.toPx()
                            shape = RoundedCornerShape(corner)
                            clip = corner > 0.5f
                        },
                    color = MaterialTheme.colorScheme.background,
                ) {
                    NowPlayingScreen(
                        active = stageVisible,
                        playbackState = playback,
                        positionMsFlow = vm.positionMs,
                        spectrumBarsFlow = vm.spectrumBars,
                        bassEnergyFlow = vm.bassEnergy,
                        settings = settings,
                        palette = palette,
                        lyrics = lyrics,
                        isLiked = playback.currentTrack?.id in liked,
                        sleepTimerRemainingMs = timer,
                        audioEffects = effects,
                        comments = comments,
                        isLoadingComments = loadingComments,
                        isLoggedIn = user.isLoggedIn,
                        onDismiss = { nowPlaying = false },
                        onTogglePlayPause = vm::togglePlayPause,
                        onSkipNext = vm::skipNext,
                        onSkipPrevious = vm::skipPrevious,
                        onSeek = vm::seekTo,
                        onCyclePlayMode = vm::cyclePlayMode,
                        onToggleLike = { playback.currentTrack?.let(vm::toggleLike) },
                        onDownloadCurrent = { playback.currentTrack?.let(vm::downloadTrack) },
                        onOpenComments = { playback.currentTrack?.let { vm.loadComments(it.id) } },
                        onPostComment = { text -> playback.currentTrack?.let { vm.postComment(it.id, text) } },
                        onUpdateEffects = vm::updateAudioEffects,
                        onUpdateSettings = vm::updateSettings,
                        onSelectQueueIndex = vm::selectQueueIndex,
                        onRemoveQueueIndex = vm::removeFromQueue,
                        onClearQueue = vm::clearQueue,
                        onStartSleepTimer = vm::startSleepTimer,
                        onCancelSleepTimer = vm::cancelSleepTimer,
                    )
                }
            }
            FlyingCoverOverlay(playback.currentTrack, flight, playback.isPlaying, vm.positionMs, playback.durationMs)
            if (nowPlaying) {
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().imePadding())
            }
            if (sidebarLogin) LoginDialog(vm) { sidebarLogin = false }
        }
        }
    }
}

private data class SidebarDestination(val route: String, val title: String, val icon: ImageVector)

private val sidebarDestinations = listOf(
    SidebarDestination("home", "为你推荐", Icons.Default.Home),
    SidebarDestination("fm", "私人 FM", Icons.Default.Radio),
    SidebarDestination("recent", "最近播放", Icons.Default.History),
    SidebarDestination("local", "本地音乐", Icons.Default.Folder),
    SidebarDestination("downloads", "下载管理", Icons.Default.FileDownload),
    SidebarDestination("cloud", "我的音乐云盘", Icons.Default.CloudQueue),
)

@Composable
private fun TabletSidebar(
    vm: CloudyViewModel,
    route: String,
    playlistId: Long?,
    width: Dp,
    onNavigate: (String) -> Unit,
    onPlaylist: (Long) -> Unit,
    onLogin: () -> Unit,
    onFm: () -> Unit,
    fmActive: Boolean,
) {
    val user by vm.userProfile.collectAsStateWithLifecycle()
    val playlists by vm.userPlaylists.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
    Box(Modifier.width(width).fillMaxHeight().background(colors.surfaceVariant.copy(alpha = .28f))) {
        Spacer(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(.5.dp)
            .background(colors.outlineVariant.copy(alpha = .65f)))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 10.dp)) {
            Row(
                Modifier.padding(vertical = 10.dp).fillMaxWidth().height(36.dp)
                    .clip(CircleShape).background(colors.onSurface.copy(alpha = .06f))
                    .clickable(onClickLabel = "搜索") { onNavigate("discovery") }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Icons.Default.Search, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                Text("搜索歌曲、歌手、歌单", fontSize = 12.sp, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(sidebarDestinations, key = { it.route }) { destination ->
                    val selected = if (destination.route == "fm") fmActive else
                        route == destination.route && !(destination.route == "home" && fmActive)
                    SidebarItem(destination.title, selected, {
                        if (destination.route == "fm") onFm() else onNavigate(destination.route)
                    }) {
                        Icon(destination.icon, null, Modifier.size(18.dp),
                            tint = if (selected) colors.primary else colors.onSurfaceVariant)
                    }
                }
                item(key = "playlists-header") {
                    Text("我的歌单", Modifier.padding(start = 10.dp, top = 20.dp, bottom = 6.dp),
                        fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
                if (!user.isLoggedIn) {
                    item(key = "playlist-login") {
                        TextButton(onClick = onLogin) { Text("登录同步歌单") }
                    }
                } else {
                    items(playlists.distinctBy { it.id }, key = { it.id }) { playlist ->
                        SidebarItem(playlist.name, route == "playlist/{id}" && playlistId == playlist.id,
                            { onPlaylist(playlist.id) }) {
                            Box(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceVariant),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.LibraryMusic, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                                AsyncImage(playlist.coverUrl.neteaseImageSized(84), null,
                                    Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SidebarItem(user.nickname.ifBlank { "未登录" }, route == "library", { onNavigate("library") }) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(colors.surfaceVariant),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PersonOutline, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                            AsyncImage(user.avatarUrl.neteaseImageSized(84), null,
                                Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                        }
                    }
                }
                IconButton(onClick = { onNavigate("settings") }) {
                    Icon(Icons.Default.Settings, "设置", Modifier.size(19.dp),
                        tint = if (route == "settings") colors.primary else colors.onSurfaceVariant)
                }
            }
        }
    }
    }
}

@Composable
private fun SidebarItem(title: String, selected: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .14f) else Color.Transparent)
            .selectable(selected, role = Role.Tab, onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon()
        Text(title, fontFamily = CloudySerif, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FloatingNavigation(route: String, onNavigate: (String) -> Unit) {
    val tabs = listOf("home" to "台历", "discovery" to "发现", "library" to "音乐库", "settings" to "设置")
    val icons = listOf(Icons.Default.CalendarMonth, Icons.Default.Search, Icons.Default.LibraryMusic, Icons.Default.Settings)
    val coral = MaterialTheme.colorScheme.primary
    LiquidGlassSurface(
        shape = CircleShape,
        isBar = true,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).height(56.dp),
    ) {
        Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { index, (destination, title) ->
                val selected = route == destination || (destination == "library" && route !in tabs.map { it.first })
                val color = if (selected) coral else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).fillMaxHeight().selectable(
                        selected = selected, role = Role.Tab, onClick = { onNavigate(destination) },
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(40.dp, 28.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (selected) coral.copy(alpha = 0.12f) else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icons[index], null, Modifier.size(22.dp), tint = color)
                    }
                    Text(title, fontSize = 11.sp, lineHeight = 14.sp, color = color)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(
    state: PlaybackState,
    positionMsFlow: StateFlow<Long>,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    liked: Boolean = false,
    onLike: () -> Unit = {},
) {
    val track = state.currentTrack ?: return
    val rotation = rememberDiscRotation(state.isPlaying)
    val flight = LocalNowPlayingFlight.current
    val surface = MaterialTheme.colorScheme.surface
    val tint = surface
    LiquidGlassSurface(
        shape = CircleShape,
        tintColor = tint,
        isBar = true,
        modifier = modifier.fillMaxWidth().height(if (wide) 60.dp else 56.dp),
    ) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "展开正在播放", onClick = onExpand)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp)
                    .onGloballyPositioned { coords ->
                        if (flight != null && coords.isAttached && flight.progress <= .001f) flight.barCoverBounds = coords.boundsInRoot()
                    }
                    .graphicsLayer {
                        val angle = rotation.floatValue
                        if (flight != null && !flight.isFlying) flight.barDiscAngle = angle
                        rotationZ = angle
                        alpha = if (flight?.isFlying == true) 0f else 1f
                        shadowElevation = 4.dp.toPx()
                        shape = CircleShape
                        clip = true
                    }.background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(0.75.dp, Color.White.copy(alpha = .48f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, null, Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    AsyncImage(track.resolvedCoverUrl.neteaseImageSized(300), null, Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(track.title, modifier = Modifier.flightAnchor(flight, FlightElement.TITLE, false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface, fontFamily = CloudySerif, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, lineHeight = 17.sp)
                    Text(track.artistText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp, lineHeight = 14.sp,
                        fontFamily = if (wide) CloudySerif else null)
                }
                if (wide) {
                    IconButton(onClick = onLike) {
                        Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (liked) "取消喜欢" else "喜欢", Modifier.size(20.dp),
                            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
                IconButton(onClick = onToggle, modifier = Modifier.flightAnchor(flight, FlightElement.PLAY, false)) { MiniTransportIcon(state.isPlaying, next = false) }
                IconButton(onClick = onNext) { MiniTransportIcon(playing = false, next = true) }
            }
            MiniPlayerProgress(positionMsFlow, state.durationMs.takeIf { it > 0 } ?: track.durationMs,
                track.id, state.isPlaying, Modifier.align(Alignment.BottomCenter).padding(horizontal = 30.dp, vertical = 3.dp).flightAnchor(flight, FlightElement.SCRUB, false))
        }
    }
}

@Composable
private fun MiniTransportIcon(playing: Boolean, next: Boolean) {
    val tint = MaterialTheme.colorScheme.onSurface
    val label = if (next) "下一首" else if (playing) "暂停" else "播放"
    Box(Modifier.size(if (next) 22.dp else 24.dp).semantics { contentDescription = label }
        .drawWithCache {
            val scale = size.width / 24f
            val weight = 1.55f * scale
            val triangle = Path().apply {
                moveTo(7f * scale, 5f * scale)
                lineTo(18f * scale, 12f * scale)
                lineTo(7f * scale, 19f * scale)
                close()
            }
            val stroke = Stroke(width = weight, join = StrokeJoin.Round)
            onDrawBehind {
                if (playing) {
                    drawLine(tint, Offset(9f * scale, 5f * scale), Offset(9f * scale, 19f * scale), weight, StrokeCap.Round)
                    drawLine(tint, Offset(15f * scale, 5f * scale), Offset(15f * scale, 19f * scale), weight, StrokeCap.Round)
                } else {
                    translate(left = if (next) -2f * scale else 0f) { drawPath(triangle, tint, style = stroke) }
                    if (next) drawLine(tint, Offset(19f * scale, 5f * scale), Offset(19f * scale, 19f * scale), weight, StrokeCap.Round)
                }
            }
        })
}

@Composable
private fun MiniPlayerProgress(
    positionMsFlow: StateFlow<Long>, durationMs: Long, trackId: Long, playing: Boolean, modifier: Modifier,
) {
    val position = rememberSmoothPlayhead(positionMsFlow, trackId, playing)
    val accent = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    Box(modifier.fillMaxWidth().height(2.dp).graphicsLayer().drawWithCache {
        val glow = Brush.radialGradient(listOf(accent.copy(alpha = .54f), Color.Transparent),
            center = Offset.Zero, radius = 5.dp.toPx())
        val corner = CornerRadius(size.height / 2f)
        onDrawBehind {
            val fraction = if (durationMs > 0) (position.value / durationMs).coerceIn(0f, 1f) else 0f
            val end = size.width * fraction
            drawRoundRect(trackColor, cornerRadius = corner)
            if (end > 0f) {
                drawRoundRect(accent, size = Size(end, size.height), cornerRadius = corner)
                translate(end, center.y) { drawCircle(glow, 5.dp.toPx(), Offset.Zero) }
            }
        }
    })
}

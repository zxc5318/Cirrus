package com.cloudy.android.ui.nowplaying

import com.cloudy.android.ui.components.CloudyGlassSheet
import com.cloudy.android.ui.components.CloudyChoiceChip
import com.cloudy.android.ui.components.CloudySegmentedControl
import com.cloudy.android.ui.components.CloudySlider
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cloudy.android.data.LyricsParser
import com.cloudy.android.model.*
import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.components.BackdropTouch
import com.cloudy.android.ui.components.CloudyBackdrop
import com.cloudy.android.ui.components.spectrumGroup
import com.cloudy.android.ui.components.CloudyTrackRow
import com.cloudy.android.ui.components.LiquidGlassSurface
import com.cloudy.android.ui.components.isTablet
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.android.ui.components.LocalBackdropTouch
import com.cloudy.android.ui.components.backdropTouchInput
import com.cloudy.android.ui.components.rememberDiscRotation
import com.cloudy.android.ui.theme.CloudySerif
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun NowPlayingScreen(
    active: Boolean = true,
    playbackState: PlaybackState,
    positionMsFlow: StateFlow<Long>,
    spectrumBarsFlow: StateFlow<List<Float>>,
    bassEnergyFlow: StateFlow<Float>,
    settings: AppSettings,
    palette: CoverPaletteColors,
    lyrics: LyricsData,
    isLiked: Boolean,
    sleepTimerRemainingMs: Long,
    audioEffects: AudioEffectsState,
    comments: List<CommentItem>,
    isLoadingComments: Boolean,
    isLoggedIn: Boolean,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onCyclePlayMode: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenComments: () -> Unit,
    onPostComment: (String) -> Unit,
    onUpdateEffects: ((AudioEffectsState) -> AudioEffectsState) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
) {
    val formFactor = rememberCloudyFormFactor()
    var tabletTab by rememberSaveable { mutableStateOf(StageTab.LYRICS) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = active) { if (sheet != null) sheet = null else onDismiss() }
    val pager = rememberPagerState { 4 }
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary
    val stageBackdrop = rememberGlassBackdrop()
    val backdropTouch = remember { BackdropTouch() }
    val bassState = bassEnergyFlow.collectAsStateWithLifecycle()
    val spectrumState = spectrumBarsFlow.collectAsStateWithLifecycle()
    val dragOffset = remember { mutableFloatStateOf(0f) }
    val dragSettle = remember { Animatable(0f) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    val dismissThreshold = with(LocalDensity.current) { 120.dp.toPx() }
    val dismissTravel = remember { mutableFloatStateOf(2000f) }
    val dismissAction by rememberUpdatedState(onDismiss)
    val trackId = playbackState.currentTrack?.id
    val view = LocalView.current
    DisposableEffect(active, settings.keepScreenOn, view) {
        val shouldKeepOn = active && settings.keepScreenOn
        view.keepScreenOn = shouldKeepOn
        onDispose {
            if (shouldKeepOn) view.keepScreenOn = false
        }
    }
    LaunchedEffect(active, formFactor.isTablet, tabletTab, trackId) {
        if (active && formFactor.isTablet && tabletTab == StageTab.COMMENTS && trackId != null && trackId > 0) {
            onOpenComments()
        }
    }
    val openComments = {
        if (formFactor.isTablet) tabletTab = StageTab.COMMENTS
        else {
            sheet = "comments"
            onOpenComments()
        }
    }
    val dragHeader = Modifier.pointerInput(dismissThreshold) {
        detectVerticalDragGestures(
            onDragStart = { settleJob[0]?.cancel() },
            onVerticalDrag = { change, delta ->
                change.consume()
                dragOffset.floatValue = (dragOffset.floatValue + delta).coerceAtLeast(0f)
            },
            onDragEnd = {
                settleJob[0] = scope.launch {
                    val dismiss = dragOffset.floatValue > dismissThreshold
                    if (dismiss) {
                        dragOffset.floatValue = 0f
                        dismissAction()
                    } else {
                        dragSettle.snapTo(dragOffset.floatValue)
                        dragSettle.animateTo(0f, tween(200, easing = CloudyPaneEase)) { dragOffset.floatValue = value }
                    }
                }
            },
            onDragCancel = {
                settleJob[0] = scope.launch {
                    dragSettle.snapTo(dragOffset.floatValue)
                    dragSettle.animateTo(0f) { dragOffset.floatValue = value }
                }
            },
        )
    }
    // The stage always has a dark scrim, independently of the surrounding app theme.
    CompositionLocalProvider(LocalContentColor provides Color.White, LocalBackdropTouch provides backdropTouch,
        LocalStageActive provides active, LocalGlassBackdrop provides stageBackdrop, LocalGlassPaneBackdrop provides stageBackdrop) {
        CloudyOnDark {
        Box(Modifier.fillMaxSize().onSizeChanged { dismissTravel.floatValue = it.height.toFloat() }.graphicsLayer { translationY = dragOffset.floatValue }.background(Color(0xFF101016)).backdropTouchInput(backdropTouch)) {
            CloudyBackdrop(settings.backdropStyle, palette, settings.backdropFollowCover,
                { if (!active) 0f else if (spectrumState.value.size >= 6) spectrumGroup(spectrumState.value, 0, 6) else bassState.value },
                active && playbackState.isPlaying, Modifier.matchParentSize().glassBackdropSource(stageBackdrop, Color(0xFF101016), throttleMs = 33L),
                highEnergyProvider = { if (!active) 0f else spectrumGroup(spectrumState.value, 16, spectrumState.value.size) },
                coverUrl = playbackState.currentTrack?.resolvedCoverUrl.orEmpty())
            if (formFactor.isTablet) {
                var stageTouchNonce by remember { mutableIntStateOf(0) }
                var stageImmersive by remember { mutableStateOf(false) }
                val immersiveTab = tabletTab == StageTab.LYRICS || tabletTab == StageTab.FLOW || tabletTab == StageTab.ANALYSIS
                LaunchedEffect(tabletTab, playbackState.isPlaying, stageTouchNonce, sheet) {
                    if (!immersiveTab || !playbackState.isPlaying || sheet != null) {
                        stageImmersive = false
                        return@LaunchedEffect
                    }
                    stageImmersive = false
                    kotlinx.coroutines.delay(4_000L)
                    stageImmersive = true
                }
                val chromeAlpha by animateFloatAsState(
                    targetValue = if (immersiveTab && stageImmersive) 0f else 1f,
                    animationSpec = tween(520),
                    label = "stage immersive chrome",
                )
                Column(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(tabletTab) {
                            if (immersiveTab) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        stageTouchNonce++
                                    }
                                }
                            }
                        }
                        .safeDrawingPadding(),
                ) {
                    Box(Modifier.graphicsLayer { alpha = chromeAlpha }) {
                        WideStageHeader(
                            selected = tabletTab,
                            onSelect = { stageTouchNonce++; tabletTab = it },
                            onDismiss = onDismiss,
                            keepScreenOn = settings.keepScreenOn,
                            onToggleKeepScreenOn = { stageTouchNonce++; onUpdateSettings { it.copy(keepScreenOn = !it.keepScreenOn) } },
                            onStyle = { stageTouchNonce++; sheet = "style" },
                            onEffects = { stageTouchNonce++; sheet = "effects" },
                            accent = accent,
                        )
                    }
                    if (tabletTab == StageTab.FLOW) {
                        WideLyricsPanel(true, settings, lyrics, positionMsFlow, playbackState.isPlaying,
                            accent, onSeek, onUpdateSettings, Modifier.weight(1f), pillsAlpha = chromeAlpha)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                                .graphicsLayer { alpha = chromeAlpha },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                TrackHeading(playbackState.currentTrack, isLiked, onToggleLike, openComments,
                                    onDownloadCurrent, { tabletTab = StageTab.QUEUE }, compact = true)
                            }
                            Box(Modifier.width(200.dp)) {
                                TransportRow(playbackState, onTogglePlayPause, onSkipNext, onSkipPrevious, compact = true)
                            }
                        }
                        Box(Modifier.padding(horizontal = 24.dp)) {
                            ProgressBarSection(positionMsFlow, playbackState.durationMs,
                                trackId, playbackState.isPlaying, onSeek, minimal = stageImmersive)
                        }
                    } else if (tabletTab == StageTab.ANALYSIS) {
                        AnalysisPage(
                            playbackState, spectrumBarsFlow, positionMsFlow, lyrics,
                            settings.showTranslation, accent, wide = true,
                            transport = {
                                ProgressBarSection(positionMsFlow,
                                    playbackState.durationMs.takeIf { it > 0 } ?: playbackState.currentTrack?.durationMs ?: 0L,
                                    trackId, playbackState.isPlaying, onSeek, minimal = stageImmersive)
                                Box(Modifier.graphicsLayer { alpha = chromeAlpha }) {
                                    TransportRow(playbackState, onTogglePlayPause, onSkipNext, onSkipPrevious, compact = true)
                                }
                            },
                        )
                    } else {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val fullWidth = maxWidth.value
                            // Desktop npSideX / npGapX / npSideMax; fit the left column in a single screen with zero scrolling.
                            val side = if (fullWidth >= 960f) StageMotion.sideInset(fullWidth) else 24f
                            val gap = if (fullWidth >= 960f) StageMotion.columnGap(fullWidth) else 24f
                            val columnWidth = maxOf(260f, StageMotion.coverMax(fullWidth))
                                .coerceAtMost((fullWidth - 2f * side - gap) * .46f).dp
                            val artworkHeight = minOf(columnWidth, (maxHeight - 236.dp).coerceAtLeast(132.dp))
                            Row(
                                Modifier.fillMaxSize().padding(start = side.dp, end = side.dp, top = 8.dp, bottom = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(gap.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    Modifier.width(columnWidth).fillMaxHeight(),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Column(Modifier.width(maxOf(260.dp, artworkHeight).coerceAtMost(columnWidth))) {
                                        StageArtwork(playbackState.currentTrack, playbackState.isPlaying,
                                            Modifier.width(artworkHeight), onSkipNext, onSkipPrevious)
                                        Spacer(Modifier.height(20.dp))
                                        TrackHeading(playbackState.currentTrack, isLiked, onToggleLike, openComments,
                                            onDownloadCurrent, { tabletTab = StageTab.QUEUE }, compact = true,
                                            actionsAlpha = chromeAlpha)
                                        Spacer(Modifier.height(6.dp))
                                        ProgressBarSection(positionMsFlow,
                                            playbackState.durationMs.takeIf { it > 0 } ?: playbackState.currentTrack?.durationMs ?: 0L,
                                            trackId, playbackState.isPlaying, onSeek,
                                            minimal = immersiveTab && stageImmersive)
                                        Box(Modifier.graphicsLayer { alpha = chromeAlpha }) {
                                            TransportRow(playbackState, onTogglePlayPause, onSkipNext, onSkipPrevious,
                                                compact = true, cycle = onCyclePlayMode)
                                        }
                                    }
                                }
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    when (tabletTab) {
                                        StageTab.LYRICS, StageTab.FLOW -> WideLyricsPanel(
                                            tabletTab == StageTab.FLOW, settings, lyrics, positionMsFlow, playbackState.isPlaying,
                                            accent, onSeek, onUpdateSettings, pillsAlpha = chromeAlpha,
                                        )
                                        StageTab.QUEUE -> EmbeddedQueue(playbackState, onSelectQueueIndex, onRemoveQueueIndex, onClearQueue)
                                        StageTab.COMMENTS -> EmbeddedComments(trackId, comments, isLoadingComments, isLoggedIn, onPostComment)
                                        StageTab.ANALYSIS -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                var phoneTouchNonce by remember { mutableIntStateOf(0) }
                var phoneImmersive by remember { mutableStateOf(false) }
                val phoneImmersivePage = pager.currentPage in 0..3
                LaunchedEffect(pager.currentPage, playbackState.isPlaying, phoneTouchNonce, sheet) {
                    if (!phoneImmersivePage || !playbackState.isPlaying || sheet != null) {
                        phoneImmersive = false
                        return@LaunchedEffect
                    }
                    phoneImmersive = false
                    kotlinx.coroutines.delay(4_000L)
                    phoneImmersive = true
                }
                val phoneChromeAlpha by animateFloatAsState(
                    targetValue = if (phoneImmersivePage && phoneImmersive) 0f else 1f,
                    animationSpec = tween(520),
                    label = "phone lyrics immersive chrome",
                )
                Column(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(pager.currentPage) {
                            if (phoneImmersivePage) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        phoneTouchNonce++
                                    }
                                }
                            }
                        }
                        .safeDrawingPadding(),
                ) {
                    Column(Modifier.graphicsLayer { alpha = phoneChromeAlpha }) {
                        Box(dragHeader.fillMaxWidth().height(20.dp).padding(top = 5.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(32.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .28f)))
                        }
                        Row(dragHeader.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StageIcon(Icons.Default.KeyboardArrowDown, "收起", onDismiss, glyphSize = 20.dp, touchSize = 40.dp, glass = true)
                            CloudySegmentedControl(listOf(0, 1, 2, 3), pager.currentPage,
                                { listOf("封面", "歌词", "律动", "分析")[it] },
                                { index -> phoneTouchNonce++; scope.launch { pager.animateScrollToPage(index) } }, Modifier.weight(1f))
                            StageIcon(Icons.Outlined.Palette, "背景与玻璃风格", { phoneTouchNonce++; sheet = "style" }, glyphSize = 18.dp, touchSize = 40.dp, glass = true)
                        }
                    }
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { page ->
                        when (page) {
                            0 -> CoverPage(playbackState, positionMsFlow, lyrics, accent, isLiked, onToggleLike, openComments,
                                onDownloadCurrent, { sheet = "queue" }, onSkipNext, onSkipPrevious) { scope.launch { pager.animateScrollToPage(1) } }
                            1 -> Column(Modifier.fillMaxSize()) {
                                LyricsView(lyrics, positionMsFlow, LyricDisplayMode.STANDARD,
                                    settings.showTranslation, settings.showRomanization, settings.lyricSparks,
                                    accent, onSeek, Modifier.weight(1f), playing = playbackState.isPlaying,
                                    fontScale = settings.lyricFontScale)
                                Box(Modifier.graphicsLayer { alpha = phoneChromeAlpha }) {
                                    LyricPills(settings, onUpdateSettings)
                                }
                            }
                            2 -> WideLyricsPanel(true, settings, lyrics, positionMsFlow, playbackState.isPlaying,
                                accent, onSeek, onUpdateSettings, pillsAlpha = phoneChromeAlpha)
                            else -> AnalysisPage(playbackState, spectrumBarsFlow, positionMsFlow, lyrics,
                                settings.showTranslation, accent)
                        }
                    }
                    ControlDock(playbackState, positionMsFlow, sleepTimerRemainingMs,
                        onTogglePlayPause, onSkipNext, onSkipPrevious, onSeek, onCyclePlayMode,
                        { sheet = "effects" }, openComments, onDownloadCurrent,
                        { sheet = "sleep" }, { sheet = "queue" },
                        chromeAlpha = phoneChromeAlpha, minimalProgress = phoneImmersivePage && phoneImmersive)
                }
            }
        }
    }
    }
    CompositionLocalProvider(LocalGlassBackdrop provides stageBackdrop, LocalGlassPaneBackdrop provides stageBackdrop) {
    CloudyOnDark {
    when (if (active) sheet else null) {
        "effects" -> AudioEffectsSheet(audioEffects, onUpdateEffects) { sheet = null }
        "queue" -> QueueSheet(playbackState.queue, playbackState.currentIndex, playbackState.playMode,
            onSelectQueueIndex, onRemoveQueueIndex, onCyclePlayMode, onClearQueue) { sheet = null }
        "comments" -> CommentsSheet(comments, isLoadingComments, isLoggedIn, onPostComment) { sheet = null }
        "style" -> StageStyleSheet(settings, onUpdateSettings) { sheet = null }
        "sleep" -> SleepSheet(sleepTimerRemainingMs, { onStartSleepTimer(it); sheet = null },
            { onCancelSleepTimer(); sheet = null }) { sheet = null }
    }
    }
    }
}

private enum class StageTab(val title: String) {
    LYRICS("歌词"), FLOW("律动"), ANALYSIS("分析"), QUEUE("待播清单"), COMMENTS("评论")
}

@Composable
private fun WideStageHeader(
    selected: StageTab, onSelect: (StageTab) -> Unit, onDismiss: () -> Unit,
    keepScreenOn: Boolean, onToggleKeepScreenOn: () -> Unit,
    onStyle: () -> Unit, onEffects: () -> Unit,
    accent: Color,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 24.dp)) {
        CloudySegmentedControl(StageTab.entries.toList(), selected, { it.title }, onSelect,
            Modifier.align(Alignment.CenterStart).width((maxWidth - 238.dp).coerceAtLeast(320.dp)))
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 144.dp)) {
            StageIcon(Icons.Default.KeyboardArrowDown, "收起", onDismiss, glyphSize = 19.dp, touchSize = 40.dp, glass = true)
        }
        Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StageIcon(Icons.Default.LightMode, if (keepScreenOn) "关闭屏幕常亮" else "开启屏幕常亮",
                onToggleKeepScreenOn, tint = if (keepScreenOn) accent else Color.White, glyphSize = 18.dp, touchSize = 40.dp, glass = true)
            StageIcon(Icons.Outlined.Palette, "背景与玻璃风格", onStyle, glyphSize = 18.dp, touchSize = 40.dp, glass = true)
            StageIcon(Icons.Default.Equalizer, "10 段均衡器", onEffects, glyphSize = 18.dp, touchSize = 40.dp, glass = true)
        }
    }
}

@Composable
private fun StagePill(label: String, selected: Boolean, onClick: () -> Unit, role: Role) {
    LiquidGlassSurface(modifier = Modifier.padding(2.dp).clip(CircleShape).selectable(selected, role = role, onClick = onClick),
        shape = CircleShape, isBar = true, lightweight = true) {
        Text(label, Modifier.background(if (selected) Color.White.copy(alpha = .16f) else Color.Transparent)
            .padding(horizontal = 11.dp, vertical = 8.dp), fontSize = 12.sp,
            color = Color.White.copy(alpha = if (selected) 1f else .68f), maxLines = 1)
    }
}

@Composable
private fun WideLyricsPanel(
    flow: Boolean, settings: AppSettings, lyrics: LyricsData, positionMsFlow: StateFlow<Long>,
    playing: Boolean, accent: Color, onSeek: (Long) -> Unit, update: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
    pillsAlpha: Float = 1f,
) {
    val mode = when {
        !flow -> LyricDisplayMode.STANDARD
        settings.lyricDisplayMode == LyricDisplayMode.STANDARD -> LyricDisplayMode.FLOW_GLOW
        else -> settings.lyricDisplayMode
    }
    Column(modifier.fillMaxSize()) {
        LyricsView(lyrics, positionMsFlow, mode, settings.showTranslation, settings.showRomanization,
            settings.lyricSparks, accent, onSeek, Modifier.weight(1f), playing = playing,
            fontScale = settings.lyricFontScale)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).graphicsLayer { alpha = pillsAlpha }.horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (flow) {
                LyricDisplayMode.entries.drop(1).forEach { style ->
                    StagePill(style.label.substringAfter(" · "), mode == style,
                        { update { it.copy(lyricDisplayMode = style) } }, Role.RadioButton)
                }
            }
            if (flow) StagePill("火花", settings.lyricSparks,
                { update { it.copy(lyricSparks = !it.lyricSparks) } }, Role.Checkbox)
            StagePill("译", settings.showTranslation, { update { it.copy(showTranslation = !it.showTranslation) } }, Role.Checkbox)
            StagePill("音", settings.showRomanization, { update { it.copy(showRomanization = !it.showRomanization) } }, Role.Checkbox)
            StagePill("常亮", settings.keepScreenOn, { update { it.copy(keepScreenOn = !it.keepScreenOn) } }, Role.Checkbox)
        }
    }
}

@Composable
private fun EmbeddedQueue(state: PlaybackState, onSelect: (Int) -> Unit, onRemove: (Int) -> Unit, onClear: () -> Unit) {
    val colors = darkColorScheme(
        onSurface = Color.White, onSurfaceVariant = Color.White.copy(alpha = .66f),
        surfaceVariant = Color.White.copy(alpha = .12f),
    )
    MaterialTheme(colorScheme = colors) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("待播清单 · " + state.queue.size, Modifier.weight(1f), color = Color.White,
                    fontFamily = CloudySerif, fontSize = 18.sp)
                if (state.queue.isNotEmpty()) TextButton(onClear) { Text("清空", color = Color.White.copy(alpha = .72f)) }
            }
            if (state.queue.isEmpty()) Text("暂无待播歌曲", color = Color.White.copy(alpha = .6f))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(state.queue) { index, track ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CloudyTrackRow(index, track, index == state.currentIndex, { onSelect(index) },
                            modifier = Modifier.weight(1f))
                        StageIcon(Icons.Default.Close, "移除 " + track.title, { onRemove(index) }, glyphSize = 17.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmbeddedComments(
    trackId: Long?, comments: List<CommentItem>, loading: Boolean, loggedIn: Boolean, onPost: (String) -> Unit,
) {
    var draft by rememberSaveable(trackId) { mutableStateOf("") }
    val online = trackId != null && trackId > 0
    val canPost = online && loggedIn
    val muted = Color.White.copy(alpha = .62f)
    Column(Modifier.fillMaxSize().imePadding()) {
        Text("评论", color = Color.White, fontFamily = CloudySerif, fontSize = 18.sp)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Color.White)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!loading && comments.isEmpty()) {
                item { Text(if (online) "暂无评论" else "此歌曲暂无在线评论", color = muted) }
            }
            items(comments.distinctBy { it.commentId }, key = { it.commentId }) { comment ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsyncImage(comment.avatarUrl.neteaseImageSized(80), null, Modifier.size(32.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(comment.nickname, color = Color.White, style = MaterialTheme.typography.labelLarge)
                        Text(comment.content, color = Color.White.copy(alpha = .9f), style = MaterialTheme.typography.bodyMedium)
                        Text(comment.timeStr + "  ·  ♡ " + comment.likedCount, color = muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (online) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CloudyGlassTextField(draft, { draft = it.take(2000) }, Modifier.weight(1f), enabled = canPost,
                    placeholder = { Text(if (loggedIn) "说说这首歌…" else "登录后参与评论", color = muted) }, maxLines = 2,
                    textColor = Color.White)
                TextButton(onClick = { onPost(draft.trim()); draft = "" }, enabled = canPost && draft.isNotBlank(),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White, disabledContentColor = muted)) { Text("发送") }
            }
        }
    }
}

@Composable
private fun CoverPage(
    state: PlaybackState, positionMsFlow: StateFlow<Long>, lyrics: LyricsData, accent: Color,
    liked: Boolean, onLike: () -> Unit, onComments: () -> Unit,
    onDownload: () -> Unit, onQueue: () -> Unit, next: () -> Unit, previous: () -> Unit, onLyrics: () -> Unit,
) {
    val track = state.currentTrack
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val artSize = minOf(maxWidth - 48.dp, maxHeight - 148.dp, 420.dp).coerceAtLeast(72.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center) {
            StageArtwork(track, state.isPlaying, Modifier.align(Alignment.CenterHorizontally).size(artSize), next, previous)
            Spacer(Modifier.height(28.dp))
            TrackHeading(track, liked, onLike, onComments, onDownload, onQueue)
            LyricPreview(lyrics, positionMsFlow, onLyrics)
        }
    }
}

@Composable
private fun TrackHeading(
    track: Track?, liked: Boolean, onLike: () -> Unit, onComments: () -> Unit,
    onDownload: () -> Unit, onQueue: () -> Unit, compact: Boolean = false,
    actionsAlpha: Float = 1f,
) {
    val flight = LocalNowPlayingFlight.current
    var showMore by remember { mutableStateOf(false) }
    val actions: @Composable RowScope.() -> Unit = {
        val actionTint = Color.White.copy(alpha = .82f)
        StageIcon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "喜欢", onLike,
            if (liked) MaterialTheme.colorScheme.primary else actionTint, glyphSize = 19.dp, touchSize = if (compact) 40.dp else 48.dp)
        StageIcon(Icons.Default.ChatBubbleOutline, "评论", onComments, actionTint, glyphSize = 18.dp, touchSize = if (compact) 40.dp else 48.dp)
        Box {
            StageIcon(Icons.Outlined.MoreHoriz, "更多", { showMore = true }, actionTint, glyphSize = 20.dp, touchSize = if (compact) 40.dp else 48.dp)
            if (showMore) CloudyGlassSheet(onDismissRequest = { showMore = false }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CloudySheetHeader("歌曲操作", track?.title, { showMore = false })
                    CloudyGlassButton({ showMore = false; onDownload() }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.FileDownload, null, Modifier.size(18.dp)); Text("下载当前歌曲")
                    }
                    CloudyGlassButton({ showMore = false; onQueue() }, Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(18.dp)); Text("播放队列")
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = compact && maxWidth < 380.dp
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track?.title.orEmpty().ifBlank { "未在播放" }, Modifier.flightAnchor(flight, FlightElement.TITLE, true), color = Color.White,
                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif, fontSize = 22.sp, lineHeight = 27.sp,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(track?.artistAndAlbum().orEmpty(), Modifier.padding(top = 4.dp),
                color = Color.White.copy(alpha = .6f), fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
                if (!stacked) Row(Modifier.graphicsLayer { alpha = actionsAlpha }, verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            if (stacked) Row(Modifier.fillMaxWidth().padding(top = 6.dp).graphicsLayer { alpha = actionsAlpha },
                verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

@Composable
private fun LyricPreview(lyrics: LyricsData, positionMsFlow: StateFlow<Long>, onLyrics: () -> Unit) {
    val index = rememberActiveLyric(lyrics, positionMsFlow)
    if (lyrics.lines.isEmpty() && !lyrics.isInstrumental) return
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "查看歌词", onClick = onLyrics)
        .padding(top = 13.dp, bottom = 4.dp)) {
        val first = lyrics.lines.getOrNull(index.coerceAtLeast(0))
        val second = lyrics.lines.getOrNull(index.coerceAtLeast(0) + 1)
        Text(first?.text ?: "纯音乐，请欣赏", color = Color.White.copy(alpha = .78f),
            fontFamily = CloudySerif, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(second?.text.orEmpty(), color = Color.White.copy(alpha = .42f),
            fontFamily = CloudySerif, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun rememberActiveLyric(lyrics: LyricsData, positionMsFlow: StateFlow<Long>): Int {
    val position = positionMsFlow.collectAsStateWithLifecycle()
    val index by remember(lyrics, position) {
        derivedStateOf { LyricsParser.findActiveLineIndex(lyrics.lines, position.value) }
    }
    return index
}

private fun Track.artistAndAlbum(): String =
    if (album.name.isBlank()) artistText else artistText + " — " + album.name

@Composable
private fun LyricPills(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        val names = listOf("经典", "流光", "云阶", "倾诉")
        TextButton({ update { it.copy(lyricDisplayMode = LyricDisplayMode.entries[(it.lyricDisplayMode.ordinal + 1) % 4]) } },
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(names[settings.lyricDisplayMode.ordinal]) }
        CloudyChoiceChip(settings.showTranslation, { update { it.copy(showTranslation = !it.showTranslation) } }, label = { Text("译") })
        Spacer(Modifier.width(8.dp))
        CloudyChoiceChip(settings.showRomanization, { update { it.copy(showRomanization = !it.showRomanization) } }, label = { Text("音") })
        Spacer(Modifier.width(8.dp))
        CloudyChoiceChip(settings.keepScreenOn, { update { it.copy(keepScreenOn = !it.keepScreenOn) } }, label = { Text("常亮") })
    }
}

private val analysisShape = RoundedCornerShape(22.dp)

@Composable
private fun AnalysisPage(
    state: PlaybackState, barsFlow: StateFlow<List<Float>>, positionMsFlow: StateFlow<Long>,
    lyrics: LyricsData, showTranslation: Boolean, accent: Color,
    wide: Boolean = false,
    transport: (@Composable () -> Unit)? = null,
) {
    // Single-screen unified fit mirroring desktop ui_analysis.go: zero vertical scrolling.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val availH = maxHeight
        val gap = if (wide) (availH * .016f).coerceIn(8.dp, 14.dp) else (availH * .012f).coerceIn(6.dp, 10.dp)
        val coverSize = if (wide) (availH * .20f).coerceIn(82.dp, 152.dp) else (availH * .13f).coerceIn(64.dp, 88.dp)
        val compactTitleSp = if (wide) (availH.value * .034f).coerceIn(19f, 26f).sp else 18.sp
        val cardPad = if (wide) 12.dp else 9.dp
        Column(
            Modifier.fillMaxSize().widthIn(max = 1080.dp)
                .padding(horizontal = if (wide) 28.dp else 14.dp, vertical = if (wide) 8.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            AnalysisCoverCard(cardPad) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AnalysisVinyl(state.currentTrack, state.isPlaying, accent, coverSize)
                    Column(Modifier.weight(1f).padding(start = if (wide) 18.dp else 10.dp)) {
                        Text(if (state.isPlaying) "llı 正在播放" else "llı 已暂停",
                            color = Color.White.copy(alpha = .62f), fontSize = 9.sp, letterSpacing = .5.sp)
                        Text(state.currentTrack?.title ?: "未在播放", Modifier.padding(top = 2.dp),
                            color = Color.White, fontFamily = CloudySerif, fontSize = compactTitleSp,
                            lineHeight = compactTitleSp * 1.15f, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(state.currentTrack?.artistAndAlbum().orEmpty(), Modifier.padding(top = 2.dp),
                            color = Color.White.copy(alpha = .66f), fontFamily = CloudySerif,
                            fontSize = if (wide) 13.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        QualityBadges(state)
                        if (wide && transport != null) {
                            Spacer(Modifier.height(4.dp))
                            transport()
                        } else {
                            AnalysisTimeline(state, barsFlow, positionMsFlow)
                        }
                    }
                }
            }
            AnalysisCard(
                playbackState = state,
                positionMsFlow = positionMsFlow,
                spectrumBarsFlow = barsFlow,
                isTablet = wide,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            AnalysisLyric(lyrics, positionMsFlow, showTranslation, wide)
        }
    }
}

@Composable
private fun AnalysisCoverCard(
    pad: Dp,
    content: @Composable () -> Unit,
) {
    LiquidGlassSurface(
        shape = analysisShape,
        cornerRadius = 22.dp,
        tintColor = Color(0xFF0A0D16),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.fillMaxWidth().padding(pad)) { content() }
    }
}

@Composable
private fun AnalysisVinyl(track: Track?, playing: Boolean, accent: Color, coverSize: Dp) {
    val angle = rememberDiscRotation(playing)
    val coverShape = RoundedCornerShape(9.dp)
    Box(Modifier.size(width = coverSize * (128f / 92f), height = coverSize), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.align(Alignment.CenterEnd).size(coverSize * (89f / 92f)).graphicsLayer {
            rotationZ = angle.floatValue
            shape = CircleShape
            shadowElevation = 8.dp.toPx()
        }.drawWithCache {
            val radius = size.minDimension / 2f
            val surface = Brush.sweepGradient(
                listOf(Color(0xFF0B0B10), Color(0xFF292930), Color(0xFF0B0B10),
                    Color(0xFF121218), Color(0xFF23232A), Color(0xFF0B0B10)),
            )
            val groove = Stroke(.45.dp.toPx())
            onDrawBehind {
                drawCircle(surface, radius)
                repeat(26) { ring ->
                    drawCircle(Color.White.copy(alpha = if (ring % 5 == 0) .11f else .046f),
                        radius * (.32f + ring * .025f), style = groove)
                }
                drawCircle(accent.copy(alpha = .85f), radius * .30f)
                drawCircle(Color.White.copy(alpha = .52f), radius * .26f, style = groove)
                drawCircle(Color.White.copy(alpha = .45f), radius * .025f, center + Offset(radius * .17f, 0f))
                drawCircle(Color(0xFF0F0E14), radius * .043f)
            }
        })
        Box(Modifier.size(coverSize).graphicsLayer {
            shape = coverShape
            shadowElevation = 8.dp.toPx()
            clip = true
        }.background(Color(0xFF242431)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MusicNote, null, Modifier.size(32.dp), tint = Color.White.copy(alpha = .35f))
            AsyncImage(track?.resolvedCoverUrl?.neteaseImageSized(300), track?.title?.let { it + "封面" },
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QualityBadges(state: PlaybackState) {
    val label = state.currentQualityLabel.ifBlank { state.currentTrack?.qualityTag.orEmpty() }
    val badges = when {
        label.contains("FLAC", ignoreCase = true) -> listOfNotNull("FLAC", "无损",
            label.replace("FLAC", "", ignoreCase = true).replace("无损", "").trim().takeIf(String::isNotBlank))
        label.isNotBlank() -> listOf(label)
        else -> emptyList()
    }
    FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        badges.forEach { badge ->
            val shape = RoundedCornerShape(3.dp)
            Text(badge, Modifier.background(Color.White.copy(alpha = .07f), shape)
                .border(.5.dp, Color.White.copy(alpha = .19f), shape).padding(horizontal = 4.dp, vertical = 1.dp),
                color = Color.White.copy(alpha = .79f), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AnalysisTimeline(state: PlaybackState, barsFlow: StateFlow<List<Float>>, positionMsFlow: StateFlow<Long>) {
    val bars = barsFlow.collectAsStateWithLifecycle()
    val position = positionMsFlow.collectAsStateWithLifecycle()
    val history = remember(state.currentTrack?.id) { FloatArray(44) }
    val duration = state.durationMs.takeIf { it > 0 } ?: state.currentTrack?.durationMs ?: 0L
    Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(15.dp).graphicsLayer().semantics {
        contentDescription = "播放进度与频谱峰值时间线"
    }) {
        val fraction = if (duration > 0) (position.value.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
        val index = (fraction * history.lastIndex).toInt()
        val sample = bars.value
        if (state.isPlaying) {
            var peak = 0f
            for (band in sample.indices) peak = maxOf(peak, safeUnit(sample[band]))
            history[index] = maxOf(history[index], peak)
        }
        val cell = size.width / history.size
        val minHeight = 1.dp.toPx()
        for (i in history.indices) {
            val x = cell * (i + .5f)
            val barHeight = (history[i] * size.height).coerceAtLeast(minHeight)
            drawLine(Color.White.copy(alpha = if (i <= index) .69f else .22f),
                Offset(x, size.height - barHeight), Offset(x, size.height), cell * .37f, StrokeCap.Round)
        }
    }
}

@Composable
private fun AnalysisLyric(lyrics: LyricsData, positionMsFlow: StateFlow<Long>, showTranslation: Boolean, wide: Boolean) {
    val index = rememberActiveLyric(lyrics, positionMsFlow)
    val line = lyrics.lines.getOrNull(index) ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(line.text, color = Color.White, fontFamily = CloudySerif, fontWeight = FontWeight.Bold,
            fontSize = if (wide) 22.sp else 16.sp, lineHeight = if (wide) 26.sp else 20.sp,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showTranslation && line.translation.isNotBlank()) {
            Text(line.translation, Modifier.padding(top = 2.dp), color = Color.White.copy(alpha = .63f),
                fontFamily = CloudySerif, fontSize = if (wide) 13.sp else 11.5.sp,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ControlDock(
    state: PlaybackState, positionMsFlow: StateFlow<Long>, sleepRemaining: Long,
    toggle: () -> Unit, next: () -> Unit, previous: () -> Unit, seek: (Long) -> Unit,
    cycle: () -> Unit, effects: () -> Unit, comments: () -> Unit,
    download: () -> Unit, sleep: () -> Unit, queue: () -> Unit, compact: Boolean = false,
    chromeAlpha: Float = 1f, minimalProgress: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 0.dp else 16.dp, vertical = 4.dp)) {
        ProgressBarSection(positionMsFlow, state.durationMs.takeIf { it > 0 } ?: state.currentTrack?.durationMs ?: 0L,
            state.currentTrack?.id, state.isPlaying, seek, minimal = minimalProgress)
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha }) {
            TransportRow(state, toggle, next, previous, compact = false, cycle = cycle)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StageIcon(Icons.Default.Equalizer, "10 段均衡器", effects)
                if (!compact) StageIcon(Icons.Default.ChatBubbleOutline, "评论", comments)
                StageIcon(Icons.Default.FileDownload, "下载当前歌曲", download)
                StageIcon(Icons.Default.Bedtime, if (sleepRemaining > 0) "睡眠定时 ${timeLabel(sleepRemaining)}" else "睡眠定时", sleep,
                    if (sleepRemaining > 0) MaterialTheme.colorScheme.primary else Color.White)
                if (!compact) StageIcon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列", queue)
            }
            if (sleepRemaining > 0) Text("${timeLabel(sleepRemaining)} 后停止播放", Modifier.align(Alignment.CenterHorizontally),
                color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
        }
    }
}

@Composable
private fun TransportRow(
    state: PlaybackState, toggle: () -> Unit, next: () -> Unit, previous: () -> Unit, compact: Boolean,
    cycle: (() -> Unit)? = null,
) {
    val flight = LocalNowPlayingFlight.current
    val size = if (compact) 22.dp else 28.dp
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(size * .5f, Alignment.CenterHorizontally)) {
        if (cycle != null) StageIcon(playModeIcon(state.playMode), state.playMode.label, cycle,
            Color.White.copy(alpha = .45f), glyphSize = size * .62f, touchSize = size * .62f + 16.dp)
        StageIcon(Icons.Default.SkipPrevious, "上一首", previous, glyphSize = size * .85f, touchSize = size * .85f + 16.dp)
        LiquidGlassSurface(
            modifier = Modifier.size(size * 1.25f + 18.dp).flightAnchor(flight, FlightElement.PLAY, true),
            shape = CircleShape, isBar = true, lightweight = true,
        ) {
            IconButton(toggle, Modifier.fillMaxSize()) {
                if (state.isBuffering) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.White)
                else Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (state.isPlaying) "暂停" else "播放", Modifier.size(size * 1.2f), tint = Color.White)
            }
        }
        StageIcon(Icons.Default.SkipNext, "下一首", next, glyphSize = size * .85f, touchSize = size * .85f + 16.dp)
        if (cycle != null) Spacer(Modifier.width(size * .62f + 16.dp))
    }
}

@Composable
private fun ProgressBarSection(
    positionMsFlow: StateFlow<Long>, duration: Long, trackId: Long?, playing: Boolean, seek: (Long) -> Unit,
    minimal: Boolean = false,
) {
    val flight = LocalNowPlayingFlight.current
    val accent = MaterialTheme.colorScheme.primary
    val position = rememberSmoothPlayhead(positionMsFlow, trackId, playing)
    val scrub = remember(trackId, duration) { mutableFloatStateOf(-1f) }
    val currentSeek by rememberUpdatedState(seek)
    val sampledPosition = positionMsFlow.collectAsStateWithLifecycle()
    val timeAlpha by animateFloatAsState(if (minimal) 0f else 1f, tween(420), label = "minimal progress timestamps")
    fun fraction(): Float = if (scrub.floatValue >= 0f) scrub.floatValue else
        if (duration > 0L) (position.value / duration).coerceIn(0f, 1f) else 0f

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (timeAlpha > 0.01f) {
            Box(Modifier.graphicsLayer { alpha = timeAlpha }) {
                ProgressTimestamp(positionMsFlow, scrub, duration, remaining = false)
            }
        }
        Box(Modifier.weight(1f).height(40.dp).semantics {
            contentDescription = "播放进度"
            val sampledFraction = if (duration > 0L) (sampledPosition.value.toDouble() / duration).toFloat() else 0f
            progressBarRangeInfo = ProgressBarRangeInfo(sampledFraction.coerceIn(0f, 1f), 0f..1f)
            if (duration > 0) setProgress { value ->
                currentSeek((value.coerceIn(0f, 1f) * duration).toLong())
                true
            }
        }.pointerInput(trackId, duration) {
            detectTapGestures { point ->
                if (duration > 0 && size.width > 0) {
                    currentSeek(((point.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                }
            }
        }.pointerInput(trackId, duration) {
            if (duration <= 0) return@pointerInput
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (scrub.floatValue >= 0f) currentSeek((scrub.floatValue * duration).toLong())
                    scrub.floatValue = -1f
                },
                onDragCancel = { scrub.floatValue = -1f },
            ) { change, _ ->
                if (size.width > 0) scrub.floatValue = (change.position.x / size.width).coerceIn(0f, 1f)
            }
        }.flightAnchor(flight, FlightElement.SCRUB, true).drawWithCache {
            val glowRadius = 12.dp.toPx()
            val glow = Brush.radialGradient(
                0f to Color.White.copy(alpha = .80f),
                .29f to Color(0xFFFFE7C6).copy(alpha = .42f),
                1f to Color.Transparent, center = Offset.Zero, radius = glowRadius,
            )
            val track = Color.White.copy(alpha = .18f)
            val stroke = 4.dp.toPx()
            val left = stroke / 2f
            val length = (size.width - stroke).coerceAtLeast(0f)
            onDrawBehind {
                val y = center.y
                val end = left + length * fraction()
                drawLine(track, Offset(left, y), Offset(left + length, y), stroke, StrokeCap.Round)
                if (duration > 0) {
                    if (end > left) drawLine(Color.White.copy(alpha = .9f), Offset(left, y), Offset(end, y), stroke, StrokeCap.Round)
                    translate(end, y) { drawCircle(glow, glowRadius, Offset.Zero) }
                    drawCircle(Color.White, 2.75.dp.toPx(), Offset(end, y))
                }
            }
        })
        if (timeAlpha > 0.01f) {
            Box(Modifier.graphicsLayer { alpha = timeAlpha }) {
                ProgressTimestamp(positionMsFlow, scrub, duration, remaining = true)
            }
        }
    }
}

@Composable
private fun ProgressTimestamp(flow: StateFlow<Long>, scrub: FloatState, duration: Long, remaining: Boolean) {
    val position = flow.collectAsStateWithLifecycle()
    val seconds by remember(position, scrub, duration, remaining) {
        derivedStateOf {
            val time = if (scrub.floatValue < 0f) position.value else (duration * scrub.floatValue).toLong()
            (if (remaining) duration - time else time).coerceAtLeast(0L) / 1000L
        }
    }
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", fontSize = 11.sp)
    Text((if (remaining) "-" else "") + timeLabel(seconds * 1_000L),
        Modifier.widthIn(min = if (remaining) 46.dp else 39.dp), color = Color.White.copy(alpha = .70f), style = style,
        textAlign = if (remaining) TextAlign.End else TextAlign.Start, maxLines = 1)
}

@Composable
private fun StageIcon(
    icon: ImageVector, description: String, action: () -> Unit,
    tint: Color = Color.White, glyphSize: Dp = 21.dp, touchSize: Dp = 48.dp,
    glass: Boolean = false,
) {
    if (glass) {
        LiquidGlassSurface(modifier = Modifier.size(touchSize), shape = CircleShape, isBar = true, lightweight = true) {
            IconButton(action, Modifier.fillMaxSize()) { Icon(icon, description, Modifier.size(glyphSize), tint = tint) }
        }
    } else {
        IconButton(action, Modifier.size(touchSize)) { Icon(icon, description, Modifier.size(glyphSize), tint = tint) }
    }
}

private fun playModeIcon(mode: PlayMode): ImageVector = when (mode) {
    PlayMode.SEQUENCE -> Icons.Default.Repeat
    PlayMode.REPEAT_ONE -> Icons.Default.RepeatOne
    PlayMode.SHUFFLE -> Icons.Default.Shuffle
    PlayMode.HEARTBEAT -> Icons.Default.Favorite
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun StageStyleSheet(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit, dismiss: () -> Unit) {
    CloudyGlassSheet(onDismissRequest = dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CloudySheetHeader("布置你的音乐空间", "背景、材质与歌词，让此刻更合心意", dismiss)
            val previewOpacity = LocalCloudyGlassOpacity.current
            var opacity by remember(settings.glassOpacity) { mutableFloatStateOf(settings.glassOpacity) }
            val palette = LocalCoverPalette.current
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BackdropStyle.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { style ->
                            val selected = settings.backdropStyle == style
                            Column(Modifier.weight(1f).shadow(if (selected) 4.dp else 0.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                                .selectable(selected, role = Role.RadioButton, onClick = {
                                    update { it.copy(backdropStyle = style, backdropFollowCover = style.followCoverDefault) }
                                }).border(if (selected) 1.5.dp else .5.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .10f),
                                    RoundedCornerShape(14.dp))) {
                                BackdropThumbnail(style, palette, if (selected) settings.backdropFollowCover else style.followCoverDefault,
                                    Modifier.fillMaxWidth().aspectRatio(1.4f).clip(RoundedCornerShape(14.dp)), live = selected)
                                LiquidGlassSurface(modifier = Modifier.align(Alignment.CenterHorizontally).padding(6.dp), shape = CircleShape, isBar = true, lightweight = true) {
                                    Text(style.label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("跟随封面色彩", Modifier.weight(1f))
                CloudySwitch(settings.backdropFollowCover, { value -> update { it.copy(backdropFollowCover = value) } })
            }
            Text("玻璃质感", style = MaterialTheme.typography.titleMedium)
            CloudySegmentedControl(GlassStyle.entries.toList(), settings.glassStyle, { it.label }, { glass ->
                update { it.copy(glassStyle = glass) }
            })
            Text("歌词模式", style = MaterialTheme.typography.titleMedium)
            CloudySegmentedControl(LyricDisplayMode.entries.toList(), settings.lyricDisplayMode,
                { it.label.substringAfter(" · ").removePrefix("经典") }, { mode -> update { it.copy(lyricDisplayMode = mode) } })
            var lyricScale by remember(settings.lyricFontScale) { mutableFloatStateOf(settings.lyricFontScale.coerceIn(.75f, 1.45f)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("歌词字号", Modifier.weight(1f))
                Text("${(lyricScale * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
            }
            CloudySlider(lyricScale, { value -> lyricScale = value; update { it.copy(lyricFontScale = value) } },
                modifier = Modifier.semantics { contentDescription = "歌词字号" }, valueRange = .75f..1.45f)
            Text("玻璃不透明度")
            CloudySlider(opacity, { value -> opacity = value; previewOpacity(value) },
                modifier = Modifier.semantics { contentDescription = "玻璃不透明度" }, valueRange = .15f..1f,
                onValueChangeFinished = { update { it.copy(glassOpacity = opacity) } })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("流光歌词火花", Modifier.weight(1f))
                CloudySwitch(settings.lyricSparks, { value -> update { it.copy(lyricSparks = value) } })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("播放页屏幕常亮", Modifier.weight(1f))
                CloudySwitch(settings.keepScreenOn, { value -> update { it.copy(keepScreenOn = value) } })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SleepSheet(remaining: Long, start: (Int) -> Unit, cancel: () -> Unit, dismiss: () -> Unit) {
    CloudyGlassSheet(onDismissRequest = dismiss) {
        Column(Modifier.navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CloudySheetHeader("伴你入眠", onClose = dismiss)
            Text(if (remaining > 0) "将在 ${timeLabel(remaining)} 后停止播放" else "让音乐在你睡着后轻轻停下。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 45, 60, 90).forEach { minutes -> CloudyChoiceChip(false, { start(minutes) }, label = { Text("$minutes 分钟") }) }
            }
            if (remaining > 0) TextButton(cancel) { Text("取消定时") }
        }
    }
}

private fun safeUnit(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
private fun timeLabel(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

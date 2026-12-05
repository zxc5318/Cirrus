package com.cloudy.android.ui.nowplaying

import android.os.Build
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudy.android.data.LyricsParser
import com.cloudy.android.model.*
import com.cloudy.android.ui.theme.CloudySerif
import kotlin.math.abs
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import android.os.SystemClock
import androidx.compose.ui.text.font.FontFamily

internal val LocalStageActive = staticCompositionLocalOf { true }

@Composable
fun LyricsView(
    lyrics: LyricsData, positionMsFlow: StateFlow<Long>, displayMode: LyricDisplayMode,
    showTranslation: Boolean, showRomanization: Boolean, showSparks: Boolean,
    accentColor: Color, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, playing: Boolean = true,
    fontScale: Float = 1.0f,
) {
    val position = positionMsFlow.collectAsStateWithLifecycle()
    val smooth = rememberSmoothPlayhead(positionMsFlow, lyrics.songId, playing)
    val playhead = remember(smooth) { { smooth.value.toLong() } }
    val index by remember(lyrics, position) { derivedStateOf { LyricsParser.findActiveLineIndex(lyrics.lines, position.value) } }
    LyricsStage(lyrics, index, playhead, displayMode, showTranslation, showRomanization, showSparks, accentColor, onSeek, modifier, fontScale)
}

@Composable
internal fun rememberSmoothPlayhead(
    flow: StateFlow<Long>, trackId: Long?, playing: Boolean = true,
): State<Float> {
    val running = playing && LocalStageActive.current
    val sample = flow.collectAsStateWithLifecycle()
    val smooth = remember(flow, trackId) { Animatable(flow.value.toFloat()) }
    LaunchedEffect(sample, smooth, running) {
        var previous = flow.value
        snapshotFlow { sample.value }.collectLatest { next ->
            val delta = next - previous
            previous = next
            if (!running || delta !in 1..250 || abs(smooth.value - next) > 300f) smooth.snapTo(next.toFloat())
            else smooth.animateTo(next.toFloat(), tween(100, easing = LinearEasing))
        }
    }
    return smooth.asState()
}

/** Compatibility for embedded callers with a sampled playhead. */
@Composable
fun LyricsView(
    lyrics: LyricsData, positionMs: Long, displayMode: LyricDisplayMode,
    showTranslation: Boolean, showRomanization: Boolean, showSparks: Boolean,
    accentColor: Color, onSeek: (Long) -> Unit, modifier: Modifier = Modifier,
) {
    val position = rememberUpdatedState(positionMs)
    LyricsStage(lyrics, LyricsParser.findActiveLineIndex(lyrics.lines, positionMs), { position.value },
        displayMode, showTranslation, showRomanization, showSparks, accentColor, onSeek, modifier)
}

@Composable
private fun LyricsStage(
    lyrics: LyricsData, index: Int, position: () -> Long, mode: LyricDisplayMode,
    translation: Boolean, romanization: Boolean, sparks: Boolean, accent: Color,
    seek: (Long) -> Unit, modifier: Modifier, fontScale: Float = 1.0f,
) {
    if (lyrics.lines.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (lyrics.isInstrumental) "纯音乐，请欣赏" else "歌词尚未抵达",
                color = Color.White.copy(alpha = .65f), fontFamily = CloudySerif)
        }
        return
    }
    if (mode != LyricDisplayMode.STANDARD) {
        FlowStage(lyrics, index, position, mode, translation, romanization, sparks, accent, modifier)
        return
    }
    val density = LocalDensity.current
    // Reuse small, quantized effects; never allocate a RenderEffect in an animation frame.
    val depth = remember(density) {
        if (Build.VERSION.SDK_INT >= 31) with(density) {
            (1..32).map { step ->
                val px = (step / 8f).dp.toPx()
                RenderEffect.createBlurEffect(px, px, Shader.TileMode.DECAL).asComposeRenderEffect()
            }
        } else emptyList()
    }
    val list = key(lyrics.songId) { rememberLazyListState() }
    var browsing by remember(lyrics.songId) { mutableStateOf(false) }
    val lastInput = remember(list) { longArrayOf(0L) }
    val paneInteraction = remember { MutableInteractionSource() }
    val paneHovered by paneInteraction.collectIsHoveredAsState()
    val userScroll = remember(list) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    lastInput[0] = SystemClock.uptimeMillis()
                    browsing = true
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(list, browsing, paneHovered) {
        if (browsing) {
            do {
                delay(100)
                if (list.isScrollInProgress) lastInput[0] = SystemClock.uptimeMillis()
                val hold = if (paneHovered) StageMotion.HoverHoldMs else StageMotion.BrowseHoldMs
            } while (list.isScrollInProgress || SystemClock.uptimeMillis() - lastInput[0] < hold)
            browsing = false
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val anchorPx = with(density) { (maxHeight * .3f).toPx() }
        val clampedScale = if (fontScale.isFinite()) fontScale.coerceIn(.75f, 1.45f) else 1f
        val fontSize = 30f * StageMotion.lyricGrow(maxWidth.value) * clampedScale
        LaunchedEffect(list, index, browsing, anchorPx, fontSize, translation, romanization) {
            if (index < 0 || browsing) return@LaunchedEffect
            val target = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
            if (target == null) list.animateScrollToItem(index)
            else {
                val delta = target.offset - list.layoutInfo.viewportStartOffset - anchorPx
                if (abs(delta) > .5f) list.scroll(MutatePriority.Default) {
                    var previous = 0f
                    val distanceDp = with(density) { delta.toDp().value }
                    val end = StageMotion.glide(1.2f, distanceDp)
                    animate(0f, delta, animationSpec = tween(1200, easing = Easing {
                        StageMotion.glide(it * 1.2f, distanceDp) / end
                    })) { value, _ ->
                        scrollBy(value - previous)
                        previous = value
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize().nestedScroll(userScroll).hoverable(paneInteraction), state = list,
            contentPadding = PaddingValues(top = maxHeight * .3f, bottom = maxHeight * .7f),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(lyrics.lines, key = { at, _ -> at }) { at, line ->
                val distance = abs(at - index)
                val active = distance == 0
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val focused by interaction.collectIsFocusedAsState()
                val clear = hovered || focused
                val opacity = animateFloatAsState(
                    if (active || clear) 1f else StageMotion.playbackAlpha(distance),
                    tween(StageMotion.AlphaDurationMs), label = "lyric depth",
                )
                val scale = animateFloatAsState(StageMotion.scale(distance), spring(dampingRatio = .9f, stiffness = 100f), label = "lyric scale")
                val blur = animateFloatAsState(if (clear || index < 0) 0f else StageMotion.desktopBlur(distance),
                    tween(StageMotion.DepthDurationMs), label = "lyric blur")
                Column(Modifier.fillMaxWidth().graphicsLayer {
                    val info = list.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == at }
                    val edge = if (item == null) 1f else StageMotion.edge(
                        item.offset - info.viewportStartOffset + item.size / 2f,
                        (info.viewportEndOffset - info.viewportStartOffset).toFloat(), StageMotion.EdgeDp.dp.toPx())
                    val visualDistance = if (item == null) distance.toFloat() else StageMotion.browseDistance(
                        (item.offset - info.viewportStartOffset).toFloat(), anchorPx,
                        item.size + 6.dp.toPx(),
                    )
                    // Scroll position is read in the layer: no recomposition or delayed focus animation.
                    alpha = (if (browsing) StageMotion.browseAlpha(visualDistance) else opacity.value) * edge
                    val visualScale = if (browsing) 1f - .06f * visualDistance.coerceIn(0f, 1f) else scale.value
                    scaleX = visualScale
                    scaleY = visualScale
                    transformOrigin = TransformOrigin(0f, .5f)
                    if (Build.VERSION.SDK_INT >= 31) {
                        val radius = if (clear) 0f else if (browsing) StageMotion.browseBlur(visualDistance) else blur.value
                        val step = (radius * 8f).toInt().coerceIn(0, 32)
                        renderEffect = depth.getOrNull(step - 1)
                    }
                }.hoverable(interaction).focusable(interactionSource = interaction)
                    .clickable(interactionSource = interaction, indication = null, onClickLabel = "跳转到这句歌词") {
                        browsing = false; seek(line.startMs)
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                    SungLine(line, position, active, fontSize, accent)
                    Subtitles(line, translation, romanization, clampedScale)
                }
            }
        }

    }
}

@Composable
private fun SungLine(line: LyricLine, position: () -> Long, active: Boolean, fontSize: Float, accent: Color) {
    val softGlow = if (active) Shadow(
        androidx.compose.ui.graphics.lerp(accent, Color.White, .72f).copy(alpha = .40f),
        Offset.Zero,
        with(LocalDensity.current) { (fontSize * .18f).sp.toPx() },
    ) else Shadow.None
    val style = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = fontSize.sp, fontWeight = FontWeight.ExtraBold,
        lineHeight = (fontSize * 1.25f).sp, letterSpacing = (-.4).sp, shadow = softGlow)
    // Shape the whole line once so kerning, whitespace and line breaks stay stable during the sweep.
    val text = remember(line) { line.words.joinToString("") { it.text }.ifBlank { line.text } }
    val layout = remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(text, color = Color.White.copy(alpha = if (active && line.words.isNotEmpty()) .38f else 1f), style = style,
        onTextLayout = { layout.value = it },
        modifier = Modifier.drawWithCache {
            val result = layout.value
            var start = 0
            val slices = if (result == null || result.layoutInput.text.text != text) emptyList() else line.words.map { word ->
                val end = start + word.text.length
                val path = result.getPathForRange(start, end)
                val bounds = path.getBounds()
                val rtl = start < text.length && result.getBidiRunDirection(start) == ResolvedTextDirection.Rtl
                start = end
                Triple(path, bounds, rtl)
            }
            val completed = Path()
            onDrawWithContent {
                drawContent()
                if (result != null && active) {
                    val now = position()
                    completed.rewind()
                    var hasCompleted = false
                    slices.forEachIndexed { index, (path, bounds, rtl) ->
                        val progress = LyricsParser.wordProgress(line.words[index], now)
                        if (progress >= 1f) {
                            completed.addPath(path)
                            hasCompleted = true
                        } else if (progress > 0f && bounds.width > 0f) clipPath(path) {
                            val litWidth = bounds.width * progress
                            // Draw crisp un-shadowed fill inside clipPath so no rectangular shadow edge ever appears.
                            if (rtl) clipRect(left = bounds.right - litWidth) {
                                drawText(result, color = Color.White)
                            } else clipRect(right = bounds.left + litWidth) {
                                drawText(result, color = Color.White)
                            }
                        }
                    }
                    if (hasCompleted) clipPath(completed) { drawText(result, color = Color.White) }
                }
            }
        })
}

@Composable
private fun Subtitles(line: LyricLine, translation: Boolean, romanization: Boolean, fontScale: Float = 1f) {
    val text = if (translation && line.translation.isNotBlank()) line.translation else if (romanization) line.romanization else ""
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 6.dp),
        color = Color.White.copy(alpha = .7f), fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold, fontSize = (17f * fontScale).sp, lineHeight = (22f * fontScale).sp)
}

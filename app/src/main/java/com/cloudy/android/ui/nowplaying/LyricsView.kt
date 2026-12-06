package com.cloudy.android.ui.nowplaying

import android.os.Build
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Brush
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
import kotlin.math.sin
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
        if (sparks) {
            AmbientLyricStardust(accent = accent, modifier = Modifier.matchParentSize())
        }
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
                    SungLine(line, position, active, fontSize, accent, if (clear || index < 0) 0f else blur.value)
                    Subtitles(line, translation, romanization, clampedScale)
                }
            }
        }

    }
}

@Composable
private fun AmbientLyricStardust(accent: Color, modifier: Modifier = Modifier) {
    val active = LocalStageActive.current
    val clockSec = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val startNs = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                clockSec.floatValue = (now - startNs) / 1_000_000_000f
            }
        }
    }
    val warmTint = remember(accent) { androidx.compose.ui.graphics.lerp(accent, Color.White, .76f) }
    val particles = remember {
        List(14) { i ->
            val seed = (i + 1) * 13.37
            StardustParticle(
                x = StageMotion.random(seed, 1.0),
                y = StageMotion.random(seed, 2.0),
                radiusDp = 1.1f + StageMotion.random(seed, 3.0) * 1.4f,
                speedY = 0.008f + StageMotion.random(seed, 4.0) * 0.012f,
                driftX = 0.012f + StageMotion.random(seed, 5.0) * 0.018f,
                phase = StageMotion.random(seed, 6.0) * 6.283f,
                twinkleSpeed = 0.55f + StageMotion.random(seed, 7.0) * 0.85f,
            )
        }
    }
    Canvas(modifier) {
        val t = clockSec.floatValue
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        for (p in particles) {
            val cy = (((p.y - t * p.speedY) % 1f) + 1f) % 1f * h
            val cx = (p.x + sin(t * 0.45f + p.phase) * p.driftX).coerceIn(0.02f, 0.98f) * w
            val twinkle = (0.35f + 0.65f * (0.5f + 0.5f * sin(t * p.twinkleSpeed + p.phase)))
            val r = p.radiusDp.dp.toPx()
            val haloR = r * 4.2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(warmTint.copy(alpha = 0.45f * twinkle), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = haloR,
                ),
                radius = haloR,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.82f * twinkle),
                radius = r,
                center = Offset(cx, cy),
            )
        }
    }
}

private data class StardustParticle(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val speedY: Float,
    val driftX: Float,
    val phase: Float,
    val twinkleSpeed: Float,
)

@Composable
private fun SungLine(
    line: LyricLine,
    position: () -> Long,
    active: Boolean,
    fontSize: Float,
    accent: Color,
    inactiveBlurDp: Float = 0f,
) {
    val density = LocalDensity.current
    val outerGlowPx = with(density) { (fontSize * .52f).sp.toPx() }
    val innerGlowPx = with(density) { (fontSize * .18f).sp.toPx() }
    val glowTint = remember(accent) { androidx.compose.ui.graphics.lerp(accent, Color.White, .78f) }
    val outerGlow = remember(glowTint, outerGlowPx) {
        Shadow(glowTint.copy(alpha = .78f), Offset.Zero, outerGlowPx)
    }
    val innerGlow = remember(innerGlowPx) {
        Shadow(Color.White.copy(alpha = .92f), Offset.Zero, innerGlowPx)
    }
    // On API < 31 (no RenderEffect), emulate soft-focus depth blur on inactive lines via Shadow.
    val fallbackBlurShadow = if (!active && Build.VERSION.SDK_INT < 31 && inactiveBlurDp > 0.2f) {
        val blurPx = with(density) { (inactiveBlurDp * 1.6f).dp.toPx() }
        Shadow(Color.White.copy(alpha = .58f), Offset.Zero, blurPx)
    } else Shadow.None
    val baseColor = when {
        active -> Color.White.copy(alpha = .40f)
        Build.VERSION.SDK_INT < 31 && inactiveBlurDp > 0.2f -> Color.White.copy(alpha = .42f)
        else -> Color.White
    }
    val style = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = fontSize.sp,
        fontWeight = FontWeight.ExtraBold,
        lineHeight = (fontSize * 1.25f).sp,
        letterSpacing = (-.4).sp,
        shadow = fallbackBlurShadow,
    )
    // Shape the whole line once so kerning, whitespace and line breaks stay stable during the sweep.
    val text = remember(line) { line.words.joinToString("") { it.text }.ifBlank { line.text } }
    val layout = remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        color = baseColor,
        style = style,
        onTextLayout = { layout.value = it },
        modifier = Modifier.drawWithCache {
            val result = layout.value
            var start = 0
            val wordSlices = if (result == null || result.layoutInput.text.text != text) emptyList() else line.words.map { word ->
                val end = (start + word.text.length).coerceAtMost(text.length)
                val firstLine = if (start < text.length) result.getLineForOffset(start) else 0
                val lastLine = if (end > start) result.getLineForOffset((end - 1).coerceAtLeast(start)) else firstLine
                val path = result.getPathForRange(start, end)
                val bounds = path.getBounds()
                val rtl = start < text.length && result.getBidiRunDirection(start) == ResolvedTextDirection.Rtl
                start = end
                WordGlowSlice(firstLine, lastLine, bounds.left, bounds.right, rtl)
            }
            val lineWidths = if (result != null) {
                FloatArray(result.lineCount) { i -> (result.getLineRight(i) - result.getLineLeft(i)).coerceAtLeast(0f) }
            } else FloatArray(0)
            val totalWidth = lineWidths.sum().coerceAtLeast(1f)
            val pad = outerGlowPx.coerceAtLeast(12f)
            onDrawWithContent {
                drawContent()
                if (result != null && active) {
                    val now = position()
                    if (wordSlices.isNotEmpty()) {
                        for (vLine in 0 until result.lineCount) {
                            val lineLeft = result.getLineLeft(vLine)
                            val lineRight = result.getLineRight(vLine)
                            val lineTop = result.getLineTop(vLine)
                            val lineBottom = result.getLineBottom(vLine)
                            var hasLit = false
                            var allLit = true
                            var minLitX = Float.POSITIVE_INFINITY
                            var maxLitX = Float.NEGATIVE_INFINITY
                            var anyWordOnLine = false
                            for (wIdx in wordSlices.indices) {
                                val slice = wordSlices[wIdx]
                                if (vLine < slice.firstLine || vLine > slice.lastLine) continue
                                anyWordOnLine = true
                                val p = LyricsParser.wordProgress(line.words[wIdx], now)
                                if (p < 1f) allLit = false
                                if (p <= 0f) continue
                                hasLit = true
                                val segLeft = if (vLine == slice.firstLine) slice.left else lineLeft
                                val segRight = if (vLine == slice.lastLine) slice.right else lineRight
                                val segWidth = (segRight - segLeft).coerceAtLeast(0f)
                                if (slice.rtl) {
                                    val litStart = segRight - segWidth * p
                                    if (litStart < minLitX) minLitX = litStart
                                    if (segRight > maxLitX) maxLitX = segRight
                                } else {
                                    val litEnd = segLeft + segWidth * p
                                    if (segLeft < minLitX) minLitX = segLeft
                                    if (litEnd > maxLitX) maxLitX = litEnd
                                }
                            }
                            if (hasLit && anyWordOnLine) {
                                val clipLeft = if (minLitX <= lineLeft + 2f) -pad else minLitX
                                val clipRight = if (allLit || maxLitX >= lineRight - 2f) size.width + pad else maxLitX
                                clipRect(left = clipLeft, top = lineTop - pad, right = clipRight, bottom = lineBottom + pad) {
                                    drawText(result, color = Color.White, shadow = outerGlow)
                                    drawText(result, color = Color.White, shadow = innerGlow)
                                }
                            }
                        }
                    } else {
                        val lineProgress = if (line.durationMs > 0L) {
                            ((now - line.startMs).toFloat() / line.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 1f
                        var remaining = totalWidth * lineProgress
                        for (vLine in 0 until result.lineCount) {
                            val w = lineWidths[vLine]
                            if (remaining <= 0f) break
                            val lineLeft = result.getLineLeft(vLine)
                            val lineTop = result.getLineTop(vLine)
                            val lineBottom = result.getLineBottom(vLine)
                            val full = remaining >= w - 1f
                            val clipRight = if (full) size.width + pad else lineLeft + remaining
                            clipRect(left = -pad, top = lineTop - pad, right = clipRight, bottom = lineBottom + pad) {
                                drawText(result, color = Color.White, shadow = outerGlow)
                                drawText(result, color = Color.White, shadow = innerGlow)
                            }
                            remaining -= w
                        }
                    }
                }
            }
        },
    )
}

private data class WordGlowSlice(
    val firstLine: Int,
    val lastLine: Int,
    val left: Float,
    val right: Float,
    val rtl: Boolean,
)

@Composable
private fun Subtitles(line: LyricLine, translation: Boolean, romanization: Boolean, fontScale: Float = 1f) {
    val text = if (translation && line.translation.isNotBlank()) line.translation else if (romanization) line.romanization else ""
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 6.dp),
        color = Color.White.copy(alpha = .7f), fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold, fontSize = (17f * fontScale).sp, lineHeight = (22f * fontScale).sp)
}

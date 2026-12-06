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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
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

// 1:1 port of Windows Cloudy's ui_light.go constants & wordHeld swell curve.
private const val LINE_AURA = 0.62f
private const val WORD_SWELL = 0.45f

private fun wordHeldSwell(word: LyricWord, isLast: Boolean, positionMs: Long): Float {
    val heldSec = word.durationMs / 1000.0
    if (heldSec < 1.0) return 0f
    var v = heldSec / 3.0
    v = if (v > 1.0) kotlin.math.sqrt(v) else v * v * v
    v *= 0.5
    var span = heldSec
    if (isLast) {
        v *= 1.5
        span *= 1.2
    }
    val t = (positionMs - word.startMs) / 1000.0 / span
    if (t <= 0.0 || t >= 1.0) return 0f
    return if (t < 0.5) {
        val u = 1.0 - t * 2.0
        (minOf(v, 0.8) * (1.0 - u * u)).toFloat()
    } else {
        val u = (t - 0.5) * 2.0
        (minOf(v, 0.8) * (1.0 - u * u * (3.0 - 2.0 * u))).toFloat()
    }
}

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
    // Windows ui_nowplaying.go:166 -> a.glowColor = tint.Mix(white, 0.75)
    val glowColor = remember(accent) { androidx.compose.ui.graphics.lerp(accent, Color.White, .75f) }
    // Windows ui_light.go:95 -> Blur(st.size * 0.22)
    val glowBlurPx = with(density) { (fontSize * .22f).sp.toPx() }
    val glowRenderEffect = remember(glowBlurPx) {
        if (Build.VERSION.SDK_INT >= 31 && glowBlurPx >= 0.5f) {
            RenderEffect.createBlurEffect(glowBlurPx, glowBlurPx, Shader.TileMode.DECAL).asComposeRenderEffect()
        } else null
    }
    // Smooth fade-in of line aura when a line becomes active.
    val activeGlowGain by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(320),
        label = "lyric aura gain",
    )
    // On API < 31 (no RenderEffect), gently soften inactive lines to match desktop depth-of-field.
    val fallbackBlurShadow = if (!active && Build.VERSION.SDK_INT < 31 && inactiveBlurDp > 0.2f) {
        val blurPx = with(density) { (inactiveBlurDp * 1.4f).dp.toPx() }
        Shadow(Color.White.copy(alpha = .52f), Offset.Zero, blurPx)
    } else Shadow.None
    val baseStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = fontSize.sp,
        fontWeight = FontWeight.ExtraBold,
        lineHeight = (fontSize * 1.25f).sp,
        letterSpacing = (-.4).sp,
        shadow = fallbackBlurShadow,
    )
    val plainText = remember(line) { line.words.joinToString("") { it.text }.ifBlank { line.text } }

    Box {
        if (activeGlowGain > 0.01f) {
            val now = position()
            val hasWords = line.words.isNotEmpty()
            val glowModifier = if (glowRenderEffect != null) {
                Modifier.graphicsLayer {
                    renderEffect = glowRenderEffect
                    alpha = activeGlowGain
                }
            } else {
                Modifier.graphicsLayer { alpha = activeGlowGain }
            }
            if (hasWords) {
                val firstStart = line.words.first().startMs
                if (now >= firstStart) {
                    val glowAnnotated = buildAnnotatedString {
                        line.words.forEachIndexed { wi, wd ->
                            if (now < wd.startMs) {
                                withStyle(SpanStyle(color = Color.Transparent)) { append(wd.text) }
                            } else {
                                val lit = LyricsParser.wordProgress(wd, now)
                                val swell = WORD_SWELL * wordHeldSwell(wd, wi == line.words.lastIndex, now)
                                val a = (LINE_AURA * lit + swell).coerceIn(0.02f, 1f)
                                val spanStyle = if (glowRenderEffect != null) {
                                    SpanStyle(color = glowColor.copy(alpha = a))
                                } else {
                                    // API < 31 fallback: smooth shadow halo drawn behind crisp foreground text.
                                    SpanStyle(
                                        color = glowColor.copy(alpha = a * 0.55f),
                                        shadow = Shadow(glowColor.copy(alpha = a), Offset.Zero, glowBlurPx * 1.35f),
                                    )
                                }
                                withStyle(spanStyle) { append(wd.text) }
                            }
                        }
                    }
                    Text(
                        text = glowAnnotated,
                        style = baseStyle.copy(shadow = Shadow.None),
                        modifier = glowModifier,
                    )
                }
            } else {
                val auraAlpha = LINE_AURA.coerceIn(0.02f, 1f)
                val glowStyle = if (glowRenderEffect != null) {
                    baseStyle.copy(shadow = Shadow.None)
                } else {
                    baseStyle.copy(shadow = Shadow(glowColor.copy(alpha = auraAlpha), Offset.Zero, glowBlurPx * 1.35f))
                }
                Text(
                    text = plainText,
                    color = glowColor.copy(alpha = if (glowRenderEffect != null) auraAlpha else auraAlpha * 0.55f),
                    style = glowStyle,
                    modifier = glowModifier,
                )
            }
        }

        // Crisp foreground lyrics: Windows ui_nowplaying.go:1049-1055 (0.38 + 0.62 * wordLit per word).
        if (active && line.words.isNotEmpty()) {
            val now = position()
            val fgAnnotated = buildAnnotatedString {
                line.words.forEach { wd ->
                    val lit = 0.38f + 0.62f * LyricsParser.wordProgress(wd, now)
                    withStyle(SpanStyle(color = Color.White.copy(alpha = lit))) { append(wd.text) }
                }
            }
            Text(text = fgAnnotated, style = baseStyle.copy(shadow = Shadow.None))
        } else {
            val fgColor = if (!active && Build.VERSION.SDK_INT < 31 && inactiveBlurDp > 0.2f) {
                Color.White.copy(alpha = .45f)
            } else {
                Color.White
            }
            Text(text = plainText, color = fgColor, style = baseStyle)
        }
    }
}

@Composable
private fun Subtitles(line: LyricLine, translation: Boolean, romanization: Boolean, fontScale: Float = 1f) {
    val text = if (translation && line.translation.isNotBlank()) line.translation else if (romanization) line.romanization else ""
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 6.dp),
        color = Color.White.copy(alpha = .7f), fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold, fontSize = (17f * fontScale).sp, lineHeight = (22f * fontScale).sp)
}

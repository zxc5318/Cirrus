package com.cloudy.android.ui.nowplaying

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import android.os.Build
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.android.model.*
import kotlin.math.*

private val stageDepthPool = mutableMapOf<Float, List<androidx.compose.ui.graphics.RenderEffect>>()
private val LocalWordDepth = staticCompositionLocalOf<List<androidx.compose.ui.graphics.RenderEffect>> { emptyList() }

/** Both phone and tablet use this stage. Playback is read only in layer/draw callbacks. */
@Composable
internal fun FlowStage(
    lyrics: LyricsData, index: Int, position: () -> Long, mode: LyricDisplayMode,
    translation: Boolean, romanization: Boolean, sparks: Boolean, accent: Color, modifier: Modifier,
) {
    val density = LocalDensity.current
    val depth = remember(density) {
        if (Build.VERSION.SDK_INT >= 31) stageDepthPool.getOrPut(density.density) {
            (1..12).map {
                val px = with(density) { (it * .5f).dp.toPx() }
                RenderEffect.createBlurEffect(px, px, Shader.TileMode.DECAL).asComposeRenderEffect()
            }
        } else emptyList()
    }
    CompositionLocalProvider(LocalWordDepth provides depth) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = maxWidth.value
        val height = maxHeight.value
        val font = (width * .045f).coerceIn(36f, 64f)
        val currentLine = lyrics.lines.getOrNull(index)
        val nextLine = lyrics.lines.getOrNull(index + 1)
        val gap = currentLine != null && nextLine != null &&
            nextLine.startMs - (currentLine.startMs + currentLine.durationMs) > 4000L
        // The previous line dissolves over 400 ms, without rebuilding either line each frame.
        for (at in max(0, index - 1)..index) {
            val line = lyrics.lines.getOrNull(at) ?: continue
            val fade = { if (at == index) 1f else 1f - StageMotion.cubicOut((position() - (lyrics.lines.getOrNull(index)?.startMs ?: 0L)) / 400f) }
            key(line.startMs, at, mode) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val inBreak = gap && position() > currentLine!!.startMs + currentLine.durationMs + 1000L
                    alpha = if (inBreak) 0f else fade()
                }) {
                    when (mode) {
                        LyricDisplayMode.FLOW_CONFESS -> TiltLine(line, position, width, fade, accent, sparks)
                        LyricDisplayMode.FLOW_STEPS -> PartitaLine(line, position, font, height, fade, accent, sparks)
                        else -> ClassicLine(line, position, font, height, accent, sparks)
                    }
                }
            }
        }
        if (index < 0 || gap) {
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(3) { dot ->
                    Text("●", color = Color.White.copy(alpha = .4f), fontSize = 16.sp,
                        modifier = Modifier.graphicsLayer {
                            val now = position()
                            val from = currentLine?.let { it.startMs + it.durationMs } ?: 0L
                            val to = nextLine?.startMs ?: 1L
                            val visible = index < 0 || now > from + 1000L
                            val lit = (((now - from).toFloat() / max(100L, to - from)) * 3f - dot).coerceIn(0f, 1f)
                            alpha = if (visible) (.28f + .72f * lit) else 0f
                            val breath = 1f + .12f * sin(position() / 420f + dot * .2f)
                            scaleX = breath; scaleY = breath
                        })
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val current = lyrics.lines.getOrNull(index)
            val subtitle = if (translation && !current?.translation.isNullOrBlank()) current?.translation
                else if (romanization) current?.romanization else null
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = Color.White.copy(alpha = .72f), fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            lyrics.lines.getOrNull(index + 1)?.let {
                Text(it.text, color = Color.White.copy(alpha = .32f), fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
    }
}

private data class WordShape(val x: Float, val y: Float, val rotate: Float, val scale: Float, val drift: Float)

private fun stageWords(line: LyricLine): List<LyricWord> = line.words.ifEmpty {
    listOf(LyricWord(line.startMs, max(150L, line.durationMs), line.text))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassicLine(line: LyricLine, position: () -> Long, font: Float, height: Float, accent: Color, sparks: Boolean) {
    val words = remember(line) { stageWords(line) }
    val shapes = remember(line) { words.indices.map { i ->
        val seed = (line.startMs + i).toDouble()
        WordShape((StageMotion.random(seed, 1.0) - .5f) * 36f, (StageMotion.random(seed, 2.0) - .5f) * 36f,
            (StageMotion.random(seed, 3.0) - .5f) * 10f, 1.1f + StageMotion.random(seed, 4.0) * .2f,
            (StageMotion.random(seed, 5.0) - .5f) * 10f)
    } }
    val arrangement = when ((line.startMs % 3).toInt()) { 0 -> Arrangement.Start; 1 -> Arrangement.Center; else -> Arrangement.End }
    val lift = listOf(-.14f, 0f, .12f)[((line.startMs * 2) % 3).toInt()] * height
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        FlowRow(Modifier.fillMaxWidth(.8f).graphicsLayer { translationY = lift.dp.toPx() },
            horizontalArrangement = arrangement, verticalArrangement = Arrangement.spacedBy(font.dp * .4f)) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val widths = remember(words, font, density) { words.map {
                with(density) { measurer.measure(it.text, TextStyle(fontSize = font.sp, fontWeight = FontWeight.ExtraBold), softWrap = false).size.width.toDp().value }
            } }
            words.forEachIndexed { i, word ->
                val shape = shapes[i]
                val next = shapes.getOrNull(i + 1)
                val grow = widths[i] * (shape.scale * 1.4f - 1f) / 2f
                val nextGrow = if (next == null) 0f else widths[i + 1] * (next.scale * 1.4f - 1f) / 2f
                val margin = max(font * .16f, grow + nextGrow + (if (next == null) 0f else shape.x - next.x) + font * .08f)
                Box(Modifier.padding(end = margin.dp)) {
                    StageWord(word, position, font, shape, accent, sparks, i == words.lastIndex)
                }
            }
        }
    }
}

@Composable
private fun StageWord(word: LyricWord, position: () -> Long, font: Float, shape: WordShape,
    accent: Color, sparks: Boolean, last: Boolean) {
    val style = remember(font) { TextStyle(fontFamily = FontFamily.SansSerif, fontSize = font.sp, fontWeight = FontWeight.ExtraBold) }
    // Shadows are painted on the word's draw node, with no large blurred container.
    val measurer = rememberTextMeasurer()
    val layout = remember(word.text, style, measurer) { measurer.measure(word.text, style, softWrap = false) }
    val glowColor = remember(accent) { androidx.compose.ui.graphics.lerp(Color.White, accent, .20f) }
    val depth = LocalWordDepth.current
    val bleed = 28.dp
    // Expand the outer graphicsLayer bounds by 28dp on all sides while reporting the exact
    // tight glyph bounds to FlowRow so offscreen alpha/blur layers NEVER clip into a rectangle.
    Box(
        Modifier
            .layout { measurable, constraints ->
                val padPx = bleed.roundToPx()
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = (constraints.minWidth + padPx * 2).coerceAtMost(Constraints.Infinity),
                        maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + padPx * 2 else Constraints.Infinity,
                        minHeight = (constraints.minHeight + padPx * 2).coerceAtMost(Constraints.Infinity),
                        maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + padPx * 2 else Constraints.Infinity,
                    ),
                )
                val innerW = (placeable.width - padPx * 2).coerceAtLeast(0)
                val innerH = (placeable.height - padPx * 2).coerceAtLeast(0)
                layout(innerW, innerH) {
                    placeable.place(-padPx, -padPx)
                }
            }
            .graphicsLayer {
                val now = position()
                val since = (now - word.startMs + 80) / 1000f
                val after = (now - max(word.startMs + 150, word.startMs + word.durationMs)) / 1000f
                val e = StageMotion.wordSpring(since)
                val initialX = shape.x + sin(shape.y) * 100f
                val initialY = shape.y + cos(shape.x) * 50f
                translationX = (initialX + (shape.x - initialX) * e).dp.toPx()
                translationY = (initialY + (shape.y - initialY) * e).dp.toPx()
                var scale = .5f + (shape.scale * 1.4f - .5f) * e
                rotationZ = shape.rotate + 20f * (1f - e)
                alpha = (since / .1f).coerceIn(0f, 1f)
                if (after > 0f) {
                    val q = StageMotion.cubicOut(after / .5f)
                    scale = shape.scale * (1.4f - .4f * q)
                    alpha = 1f - .18f * q
                    rotationZ = shape.rotate + shape.drift * (after / 5f).coerceIn(0f, 1f)
                }
                scaleX = scale; scaleY = scale
            }
            .stageSparks(sparks, word, position, last, accent)
            .padding(bleed),
    ) {
        Text(word.text, color = Color.Transparent, style = style, softWrap = false,
            modifier = Modifier.graphicsLayer {
                val now = position()
                val since = (now - word.startMs + 80) / 1000f
                val after = (now - max(word.startMs + 150, word.startMs + word.durationMs)) / 1000f
                val singing = max(.08f, max(150L, word.durationMs) / 1000f)
                alpha = if (after > 0f) 1f - .5f * StageMotion.cubicOut(after / .8f)
                    else .5f + .5f * (since / singing).coerceIn(0f, 1f)
                if (Build.VERSION.SDK_INT >= 31 && since < .2f) {
                    val blur = 5f * (1f - (since / .2f).coerceIn(0f, 1f))
                    renderEffect = depth.getOrNull((blur * 2f).toInt().coerceIn(0, depth.size) - 1)
                } else {
                    renderEffect = null
                }
            }.drawWithCache { onDrawBehind { drawText(layout, color = Color.White) } })
        Box(
            Modifier
                .matchParentSize()
                .layout { measurable, constraints ->
                    val padPx = bleed.roundToPx()
                    val expanded = Constraints.fixed(
                        constraints.maxWidth + padPx * 2,
                        constraints.maxHeight + padPx * 2,
                    )
                    val placeable = measurable.measure(expanded)
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(-padPx, -padPx)
                    }
                }
                .graphicsLayer {
                    val now = position()
                    val since = (now - word.startMs + 80) / 1000f
                    val after = (now - max(word.startMs + 150, word.startMs + word.durationMs)) / 1000f
                    val singing = max(.08f, max(150L, word.durationMs) / 1000f)
                    val glow = if (after > 0f) 1f - (after / .95f).coerceIn(0f, 1f)
                        else (since / max(.08f, .30f * singing)).coerceIn(0f, 1f)
                    // Soft, delicate desktop halo (no harsh rectangular bloom).
                    alpha = (.62f * glow).coerceIn(0f, 1f)
                }
                .drawWithCache {
                    val padPx = bleed.toPx()
                    val origin = Offset(padPx, padPx)
                    val softBlur = font.sp.toPx() * .24f
                    val softShadow = Shadow(glowColor.copy(alpha = .58f), Offset.Zero, softBlur)
                    onDrawBehind {
                        drawText(layout, color = Color.White.copy(alpha = .85f), topLeft = origin, shadow = softShadow)
                    }
                },
        )
    }
}

/** Seed, directions, and edge distances are built once per word and size, not per particle/frame. */
private fun Modifier.stageSparks(enabled: Boolean, word: LyricWord, position: () -> Long, last: Boolean, accent: Color): Modifier {
    if (!enabled) return this
    return drawWithCache {
        val seed = word.startMs.toDouble()
        val count = if (last) 16 else 9
        val rays = List(count) { i ->
            val angle = 2f * PI.toFloat() * (i + StageMotion.random(seed, i.toDouble()) * .7f) / count
            val direction = Offset(cos(angle), sin(angle))
            Triple(direction, size.width * .35f * abs(direction.x) + size.height * .35f * abs(direction.y),
                .55f + .45f * StageMotion.random(seed, i + 50.0))
        }
        val reach = size.maxDimension * .75f * if (last) 1.6f else 1f
        onDrawWithContent {
            drawContent()
            val since = (position() - word.startMs) / 1000f
            if (since >= 0f && since < .6f) {
                val t = since / .6f
                val out = StageMotion.cubicOut(t)
                val color = androidx.compose.ui.graphics.lerp(accent, Color.White, .6f * (1f - t)).copy(alpha = .9f * (1f - t).pow(2))
                rays.forEach { (direction, edge, speed) ->
                    val head = edge + reach * speed * out
                    val tail = max(edge, head - reach * .3f * (1f - t))
                    drawLine(color, center + direction * tail, center + direction * head, (.8f + 1.6f * (1f - t)).dp.toPx())
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartitaLine(line: LyricLine, position: () -> Long, font: Float, height: Float, fade: () -> Float, accent: Color, sparks: Boolean) {
    val rows = remember(line, height) { partitaRows(stageWords(line), line.startMs, height) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(.85f).graphicsLayer { scaleX = 1f + .05f * (1f - fade()); scaleY = scaleX },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { ri, row ->
                val words = row.words
                val left = row.left
                val x = row.x
                val rowScale = row.scale
                val rowFont = font * .8f * if (wordsLength(stageWords(line)) > 40) .8f else 1f
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val widths = remember(words, rowFont, density) { words.map {
                    with(density) { measurer.measure(it.text, TextStyle(fontSize = rowFont.sp,
                        fontWeight = FontWeight.ExtraBold), softWrap = false).size.width.toDp().value }
                } }
                val shapes = remember(words, rowScale) { words.indices.map { wi ->
                    val ws = words.first().startMs / 1000.0 + wi * 7.13
                    WordShape((StageMotion.random(ws, 1.0) - .5f) * 12f, (StageMotion.random(ws, 2.0) - .5f) * 12f,
                        (StageMotion.random(ws, 3.0) - .5f) * 6f, rowScale, (StageMotion.random(ws, 8.0) - .5f) * 20f)
                } }
                val pad = max(0f, rowFont * (rowScale * 1.4f - 1f) / 2f)
                Row(Modifier.padding(top = pad.dp, bottom = (pad + 10f).dp).then(Modifier.graphicsLayer {
                    val since = (position() - words.first().startMs + 80) / 1000f
                    val e = StageMotion.wordSpring(since)
                    translationX = (x + (if (left) -40f else 40f) * (1f - e)).dp.toPx()
                    translationY = ((ri - (rows.size - 1) / 2f) * 2.5f).dp.toPx()
                    scaleX = .85f + .15f * e; scaleY = scaleX
                    alpha = (since / .1f).coerceIn(0f, 1f)
                }).drawWithContent {
                    drawContent()
                    val guide = StageMotion.cubicOut((position() - words.first().startMs + 80) / 400f)
                    val end = words.last().let { max(it.startMs + 150, it.startMs + it.durationMs) }
                    val color = if (position() > end) Color.White.copy(alpha = .22f * guide) else accent.copy(alpha = guide)
                    val edge = if (left) -8.dp.toPx() else size.width + 8.dp.toPx()
                    drawLine(color, Offset(edge, size.height + 16.dp.toPx()), Offset(edge, size.height + (16f - 32f * guide).dp.toPx()), 1.dp.toPx())
                    val start = if (left) -16.dp.toPx() else size.width + 16.dp.toPx()
                    val finish = start + (size.width + 36.dp.toPx()) * guide * if (left) 1f else -1f
                    drawLine(color, Offset(start, size.height + 8.dp.toPx()), Offset(finish, size.height + 8.dp.toPx()), 1.dp.toPx())
                }.padding(horizontal = 8.dp, vertical = 3.dp), horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically) {
                    words.forEachIndexed { wi, word ->
                        val shape = shapes[wi]
                        val next = shapes.getOrNull(wi + 1)
                        val grow = widths[wi] * (rowScale * 1.4f - 1f) / 2f
                        val nextGrow = if (next == null) 0f else widths[wi + 1] * (rowScale * 1.4f - 1f) / 2f
                        val margin = if (next == null) 0f else max(rowFont * .2f,
                            grow + nextGrow + shape.x - next.x + rowFont * .1f)
                        Box(Modifier.padding(end = margin.dp)) {
                            StageWord(word, position, rowFont, shape, accent, sparks,
                                ri == rows.lastIndex && wi == words.lastIndex)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TiltLine(line: LyricLine, position: () -> Long, width: Float, fade: () -> Float, accent: Color, sparks: Boolean) {
    val initialFont = min(width * .06875f, 90f)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    fun partWidth(part: TiltPart, font: Float): Float {
        val text = part.words.joinToString("") { it.text }.trim()
        val size = with(density) { measurer.measure(text, TextStyle(fontSize = font.sp,
            fontWeight = if (part.lean) FontWeight.Light else FontWeight.Normal), softWrap = false).size.width.toDp().value }
        return size + text.codePointCount(0, text.length) * font * if (part.lean) .15f else .08f
    }
    val parts = remember(line, width, density) {
        tiltParts(stageWords(line), line.startMs) { parts -> parts.maxOf { partWidth(it, initialFont) } <= width * .85f }
    }
    val widest = remember(parts, initialFont, density) { parts.maxOfOrNull { partWidth(it, initialFont) } ?: 1f }
    val font = initialFont * if (widest > width * .85f) max(.5f, width * .85f / widest) else 1f
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(.85f).graphicsLayer { translationY = (-12f * (1f - fade())).dp.toPx() },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val count = parts.size
            parts.forEachIndexed { pi, part ->
                val words = part.words
                val lean = part.lean
                val partFont = font * if (part.tail) 1.18f else 1f
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.graphicsLayer {
                    val since = (position() - words.first().startMs + 250) / 1000f
                    val enter = 1f - (1f - (since / if (lean) .6f else .55f).coerceIn(0f, 1f)).pow(2)
                    translationY = ((if (lean) 24f else 20f) * (1f - enter)).dp.toPx()
                    scaleX = if (lean) .92f + .08f * enter else 1f; scaleY = scaleX; alpha = enter
                }) {
                    var character = 0
                    words.forEachIndexed { wi, word ->
                        val chars = word.text.trimEnd().codePoints().toArray()
                        chars.forEachIndexed charsLoop@ { ci, cp ->
                            if (Character.isWhitespace(cp)) {
                                Spacer(Modifier.width((partFont * if (lean) .35f else .25f).dp))
                                return@charsLoop
                            }
                            val order = character++
                            Text(String(Character.toChars(cp)), color = if (lean) accent else Color.White,
                                fontFamily = FontFamily.SansSerif, fontSize = partFont.sp,
                                fontWeight = if (lean) FontWeight.Light else FontWeight.Normal,
                                fontStyle = if (lean) androidx.compose.ui.text.font.FontStyle.Italic else null,
                                softWrap = false,
                                lineHeight = (partFont * if (lean) 1.25f else 1.35f).sp,
                                modifier = Modifier.padding(end = (partFont * if (lean) .15f else .08f).dp).graphicsLayer {
                                    val since = (position() - words.first().startMs + 250) / 1000f - order * if (lean) .05f else .04f
                                    val shown = 1f - (1f - (since / .5f).coerceIn(0f, 1f)).pow(2)
                                    val each = word.durationMs / max(1, chars.size) / 1000f
                                    val t = (position() - word.startMs) / 1000f - ci * each
                                    val d = each.coerceIn(.2f, .9f)
                                    val swell = when { t < 0f -> 0f; t <= d -> sin(t / d * PI.toFloat()); else -> .25f * ((t - d) / (d * 1.2f)).coerceIn(0f, 1f) }
                                    scaleX = 1f + swell * if (lean) .18f else .15f; scaleY = scaleX; alpha = shown
                                    if (lean) translationY = (partFont / 6f * (2f - shown) * if (order % 2 == 0) -1f else 1f).dp.toPx()
                                }.stageSparks(sparks && ci == 0, word, position, pi == count - 1 && wi == words.lastIndex, accent))
                        }
                        if (word.text.trimEnd() != word.text && wi < words.lastIndex) {
                            Spacer(Modifier.width((partFont * if (lean) .35f else .25f).dp))
                        }
                    }
                }
            }
        }
    }
}

package com.cloudy.android.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.android.model.Track
import com.cloudy.android.model.neteaseImageSized
import kotlin.math.*
import kotlinx.coroutines.launch

/** Desktop cover tokens and the same artwork/gesture engine in both layouts. */
@Composable
internal fun StageArtwork(track: Track?, playing: Boolean, modifier: Modifier = Modifier,
    next: () -> Unit = {}, previous: () -> Unit = {}) {
    val scale = animateFloatAsState(if (playing) 1f else .88f,
        spring(dampingRatio = .65f, stiffness = 100f), label = "artwork breath")
    val drag = remember { mutableFloatStateOf(0f) }
    val width = remember { mutableFloatStateOf(1f) }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentNext by rememberUpdatedState(next)
    val currentPrevious by rememberUpdatedState(previous)
    val flight = LocalNowPlayingFlight.current
    SideEffect { if (flight != null) flight.npCoverScale = { scale.value } }
    val coverShape = RoundedCornerShape(14.dp)
    LaunchedEffect(track?.id) { drag.floatValue = 0f; offset.snapTo(0f) }
    Box(modifier.aspectRatio(1f)
        .onGloballyPositioned { coords ->
            if (flight != null && coords.isAttached) flight.npCoverBounds = coords.boundsInRoot()
        }
        .onSizeChanged { width.floatValue = it.width.toFloat() }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onHorizontalDrag = { change, delta ->
                change.consume(); drag.floatValue += delta
            }, onDragEnd = {
                val distance = drag.floatValue
                if (distance < -width.floatValue * .4f) currentNext()
                else if (distance > width.floatValue * .4f) currentPrevious()
                scope.launch {
                    offset.snapTo(distance); drag.floatValue = 0f
                    offset.animateTo(0f, spring(dampingRatio = .72f, stiffness = 180f))
                }
            }, onDragCancel = { drag.floatValue = 0f })
        }.graphicsLayer {
            val x = drag.floatValue + offset.value
            translationX = x
            rotationY = (x / width.floatValue).coerceIn(-1f, 1f) * 16f
            cameraDistance = 900.dp.toPx()
            scaleX = scale.value; scaleY = scale.value
            alpha = if (flight?.isFlying == true) 0f
            else 1f - .85f * (abs(x) / (width.floatValue * 1.5f)).coerceIn(0f, 1f)
        }.drawWithCache {
            // Cache the desktop (0,30,60,-12,black .55) shadow once per size.
            // The small software bitmap moves with the cover; no per-frame blur pass.
            val logicalWidth = size.width / density
            val pad = 90f
            val factor = min(1f, 512f / (logicalWidth + 2 * pad))
            val edge = ceil((logicalWidth + pad * 2f) * factor).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(bitmap)
            canvas.scale(factor, factor)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                setShadowLayer(60f, 0f, 30f, android.graphics.Color.argb(140, 0, 0, 0))
            }
            canvas.drawRoundRect(pad + 12f, pad + 12f, pad + logicalWidth - 12f,
                pad + logicalWidth - 12f, 14f, 14f, paint)
            val image = bitmap.asImageBitmap()
            val inset = (pad * density).roundToInt()
            val destination = IntSize((size.width + inset * 2).roundToInt(), (size.height + inset * 2).roundToInt())
            onDrawBehind { drawImage(image, dstOffset = IntOffset(-inset, -inset), dstSize = destination) }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().clip(coverShape).background(Color(0xFF242431)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MusicNote, null, Modifier.size(48.dp), tint = Color.White.copy(alpha = .25f))
            AnimatedContent(track?.resolvedCoverUrl?.neteaseImageSized(800), transitionSpec = {
                fadeIn(tween(520)) togetherWith fadeOut(tween(520))
            }, label = "cover change") { url ->
                AsyncImage(url, track?.title?.let { "$it 封面" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

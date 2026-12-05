package com.cloudy.android.ui.nowplaying

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloudy.android.model.Track
import com.cloudy.android.model.neteaseImageSized
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.IEEErem

internal enum class FlightElement { TITLE, PLAY, SCRUB }

@Stable
class NowPlayingFlightState {
    var barCoverBounds by mutableStateOf<Rect?>(null)
    var npCoverBounds by mutableStateOf<Rect?>(null)
    var barDiscAngle = 0f
    var npCoverScale: () -> Float = { 1f }
    var progressState: State<Float> = mutableFloatStateOf(0f)
    val progress: Float get() = progressState.value
    internal val bar = mutableStateMapOf<FlightElement, Rect>()
    internal val stage = mutableStateMapOf<FlightElement, Rect>()
    val isFlying: Boolean get() = progress > .001f && progress < .999f && barCoverBounds != null && npCoverBounds != null
}
val LocalNowPlayingFlight = compositionLocalOf<NowPlayingFlightState?> { null }

internal fun easeRange(k: Float, from: Float, to: Float): Float {
    val t = ((k - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Keep only the cover as a clean hero flight; stretching mismatched text/icons/bars looks jittery. */
internal fun Modifier.flightAnchor(flight: NowPlayingFlightState?, element: FlightElement, destination: Boolean): Modifier = this

/** The final raster size stays fixed. Flight changes only a render layer, never offset/size. */
@Composable
fun FlyingCoverOverlay(track: Track?, flight: NowPlayingFlightState, playing: Boolean = false,
    positionMsFlow: StateFlow<Long>? = null, durationMs: Long = 0L) {
    if (track == null) return
    val from = flight.barCoverBounds ?: return
    val to = flight.npCoverBounds ?: return
    val density = LocalDensity.current
    fun Modifier.flyCover(start: Rect, end: Rect): Modifier =
        size(with(density) { end.width.toDp() }, with(density) { end.height.toDp() })
            .graphicsLayer {
                val k = flight.progress
                val landScale = flight.npCoverScale()
                val endWidth = end.width * landScale
                val endHeight = end.height * landScale
                val x = start.left + (end.left + (end.width - endWidth) / 2f - start.left) * k
                val y = start.top + (end.top + (end.height - endHeight) / 2f - start.top) * k
                val w = start.width + (endWidth - start.width) * k
                val h = start.height + (endHeight - start.height) * k
                transformOrigin = TransformOrigin.Center
                scaleX = w / end.width.coerceAtLeast(1f)
                scaleY = h / end.height.coerceAtLeast(1f)
                translationX = x + (w - end.width) / 2f
                translationY = y + (h - end.height) / 2f
                alpha = if (flight.isFlying) 1f else 0f
                rotationZ = flight.barDiscAngle.toDouble().IEEErem(360.0).toFloat() * (1f - k)
                val radius = start.width * .5f + (14.dp.toPx() - start.width * .5f) * k
                shape = RoundedCornerShape(radius / scaleX.coerceAtLeast(.01f))
                clip = true
                shadowElevation = (4f + 14f * k).dp.toPx()
            }
    Box(Modifier.flyCover(from, to).background(Color(0xFF242431)), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.MusicNote, null, Modifier.size(32.dp), tint = Color.White.copy(alpha = .35f))
        AsyncImage(track.resolvedCoverUrl.neteaseImageSized(800), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

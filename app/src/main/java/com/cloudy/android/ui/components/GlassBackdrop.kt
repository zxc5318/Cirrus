package com.cloudy.android.ui.components

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView

/** Only the page records here. Floating controls are siblings, never part of their own input. */
class GlassBackdrop internal constructor(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
        internal set
    var revision by mutableIntStateOf(0)
        internal set
}

/** Floating panes sample the composed page, while page cards sample only its ambient scene. */
val LocalGlassPaneBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** Records GPU display lists, with no bitmap readback or frame polling. */
@Composable
fun Modifier.glassBackdropSource(
    source: GlassBackdrop,
    background: Color,
    throttleMs: Long = 0L,
): Modifier {
    val view = LocalView.current
    val screenLocation = remember { IntArray(2) }
    val lastPublishNs = remember(source) { longArrayOf(0L) }
    return onGloballyPositioned {
        view.getLocationOnScreen(screenLocation)
        source.origin = it.positionInRoot() + Offset(screenLocation[0].toFloat(), screenLocation[1].toFloat())
    }.drawWithContent {
        val nowNs = System.nanoTime()
        val shouldRefresh = throttleMs <= 0L || lastPublishNs[0] == 0L || (nowNs - lastPublishNs[0]) >= throttleMs * 1_000_000L
        if (shouldRefresh) {
            source.layer.record {
                drawRect(background)
                this@drawWithContent.drawContent()
            }
            drawLayer(source.layer)
            lastPublishNs[0] = nowNs
            // Only consumers observe this state; page drawing does not subscribe to it.
            Snapshot.withoutReadObservation { source.revision++ }
        } else {
            drawRect(background)
            this@drawWithContent.drawContent()
        }
    }
}

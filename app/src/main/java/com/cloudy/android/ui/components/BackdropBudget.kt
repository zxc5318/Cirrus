package com.cloudy.android.ui.components

import com.cloudy.android.model.BackdropStyle
import kotlin.math.min
import kotlin.math.sqrt

/** A pixel budget, shared by every window size, rather than a tablet quality switch. */
internal fun backdropRenderScale(widthPx: Float, heightPx: Float): Float {
    val pixels = widthPx.coerceAtLeast(1f) * heightPx.coerceAtLeast(1f)
    return min(.5f, sqrt(262_144f / pixels))
}

/** Silk stays sharp enough at ~260k px while cutting phone GPU load by >10x; other scenes stay at half DIPs. */
internal fun backdropRenderScale(
    widthPx: Float, heightPx: Float, style: BackdropStyle, density: Float = 1f,
): Float = when (style) {
    BackdropStyle.SILK -> backdropRenderScale(widthPx, heightPx)
    BackdropStyle.STATIC_COVER -> 1f / (8f * density.coerceAtLeast(1f))
    else -> 1f / (2f * density.coerceAtLeast(1f))
}

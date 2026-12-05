package com.cloudy.android.ui.nowplaying

import kotlin.math.*

/** Desktop DIPs map to Android dp, font sizes to sp. No form-factor-specific physics. */
internal object StageMotion {
    const val BrowseHoldMs = 4_000L
    const val HoverHoldMs = 10_000L
    const val DepthDurationMs = 300
    const val AlphaDurationMs = 380
    const val EdgeDp = 88f

    // ui_nowplaying.go: timedLines. Keep the desktop formula independently testable.
    fun desktopBlur(distance: Int, level: Float = .5f): Float =
        if (distance <= 0) 0f else min(4f, .9f * distance) * (2f * level.coerceIn(0f, 1f))

    fun desktopAlpha(distance: Int): Float = if (distance <= 0) 1f else
        .28f * (1f - .5f * ((distance - 1) / 4f).coerceIn(0f, 1f))

    // Browsing follows the visual anchor, independent of the song's active index.
    fun browseDistance(rowTop: Float, anchor: Float, rowPitch: Float): Float =
        abs(rowTop - anchor) / rowPitch.coerceAtLeast(1f)

    fun browseBlur(distance: Float): Float = min(3f, .65f * distance.coerceAtLeast(0f))
    fun browseAlpha(distance: Float): Float = max(.32f, 1f - .48f * distance.coerceAtLeast(0f))
    fun playbackAlpha(distance: Int): Float = max(.20f, desktopAlpha(distance))

    fun scale(distance: Int): Float = if (distance == 0) 1f else .94f
    fun sideInset(width: Float) = maxOf(72f, width * .075f, (width - 1680f) / 2f)
    fun columnGap(width: Float) = (width * .055f).coerceIn(64f, 136f)
    fun coverMax(width: Float) = min(width * .34f, 540f)
    fun lyricGrow(width: Float) = (1f + (width - 640f) / 1600f).coerceIn(1f, 1.25f)
    fun cubicOut(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).pow(3)
    // ui_stage.go: springStep, stiffness 200, damping 20.
    fun wordSpring(seconds: Float): Float = if (seconds <= 0f) 0f else
        1f - exp(-10f * seconds) * (cos(10f * seconds) + sin(10f * seconds))
    fun random(seed: Double, offset: Double): Float = (sin(seed + offset) * 10000).let { (it - floor(it)).toFloat() }

    // ui_nowplaying.go: lyricOmega = 10. Flat mode has zero bounce.
    fun glide(seconds: Float, distanceDp: Float, bounce: Float = 0f): Float {
        val strength = bounce.coerceIn(0f, 1f) * 220f / max(220f, abs(distanceDp))
        val ratio = 1f - .45f * strength
        val decay = 10f * ratio
        val frequency = 10f * sqrt(1f - ratio * ratio)
        val t = seconds.coerceAtLeast(0f)
        val lag = if (frequency == 0f) (1f + decay * t) * exp(-decay * t) else
            (cos(frequency * t) + decay / frequency * sin(frequency * t)) * exp(-decay * t)
        return 1f - lag
    }

    fun edge(mid: Float, height: Float, depth: Float = EdgeDp): Float {
        fun ease(x: Float): Float = (x / depth).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        return min(ease(mid), ease(height - mid))
    }
}

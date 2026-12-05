package com.cloudy.android.ui.components

/** Desktop ui_kit.go:370: mean of bands [from, to), without temporary lists. */
internal fun spectrumGroup(bands: List<Float>, from: Int, to: Int): Float {
    val end = to.coerceIn(0, bands.size)
    val start = from.coerceIn(0, end)
    if (start == end) return 0f
    var sum = 0f
    for (i in start until end) sum += bands[i].let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
    return sum / (end - start)
}

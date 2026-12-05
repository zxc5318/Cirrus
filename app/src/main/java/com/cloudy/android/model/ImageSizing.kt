package com.cloudy.android.model

/**
 * Appends NetEase CDN resize parameters (?param=WxH) so thumbnails decode at the exact needed
 * resolution instead of 3000x3000 raw bitmaps, eliminating scroll jank and GC pauses.
 */
fun String.neteaseImageSized(sizePx: Int): String {
    if (isBlank()) return this
    val lower = lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return this
    if (!lower.contains("music.126.net")) return this
    if (lower.contains("param=")) return this
    val sep = if (contains("?")) "&" else "?"
    return "${this}${sep}param=${sizePx}y${sizePx}"
}

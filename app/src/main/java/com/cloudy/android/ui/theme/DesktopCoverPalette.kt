package com.cloudy.android.ui.theme

import androidx.compose.ui.graphics.luminance

import kotlin.math.*

/** Deterministic six-cluster palette, ported from cover_palette.go. Input is a 32px thumbnail. */
internal object DesktopCoverPalette {
    /** Keep a cover's hue, lifting/dimming its lightness until controls read on the app. */
    fun accent(palette: com.cloudy.android.model.CoverPaletteColors, dark: Boolean): androidx.compose.ui.graphics.Color {
        val raw = (palette.swatches.drop(1).ifEmpty { listOf(palette.primary) })
            .maxByOrNull { c ->
                val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c.toInt(), hsv)
                hsv[1] * .7f + (1f - kotlin.math.abs(hsv[2] - .65f)) * .3f
            } ?: palette.primary
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(raw.toInt(), hsv)
        hsv[1] = hsv[1].coerceIn(.24f, .70f)
        hsv[2] = hsv[2].coerceIn(if (dark) .72f else .42f, if (dark) 1f else .72f)
        var color = androidx.compose.ui.graphics.Color(android.graphics.Color.HSVToColor(hsv))
        val surface = if (dark) androidx.compose.ui.graphics.Color(0xFF1A1B21) else androidx.compose.ui.graphics.Color(0xFFF8F9FA)
        val target = if (dark) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Black
        repeat(20) {
            val a = color.luminance(); val b = surface.luminance()
            if ((maxOf(a, b) + .05f) / (minOf(a, b) + .05f) < 4.5f)
                color = androidx.compose.ui.graphics.lerp(color, target, .06f)
        }
        return color
    }

    // artwork.go: shrink uses box averages rather than bilinear resampling.
    fun shrink(pixels: IntArray, width: Int, height: Int, edge: Int): IntArray = IntArray(edge * edge) { at ->
        val x = at % edge; val y = at / edge
        val x0 = x * width / edge; val x1 = (x + 1) * width / edge
        val y0 = y * height / edge; val y1 = (y + 1) * height / edge
        var r = 0; var g = 0; var b = 0; var count = 0
        for (yy in y0 until max(y1, y0 + 1) step max(1, (y1 - y0) / 4)) {
            for (xx in x0 until max(x1, x0 + 1) step max(1, (x1 - x0) / 4)) {
                val c = pixels[yy.coerceAtMost(height - 1) * width + xx.coerceAtMost(width - 1)]
                // Go's image.RGBA returns premultiplied channels.
                val a = c ushr 24
                r += (c shr 16 and 255) * a / 255; g += (c shr 8 and 255) * a / 255; b += (c and 255) * a / 255
                count++
            }
        }
        (0xFF000000L or ((r / count).toLong() shl 16) or ((g / count).toLong() shl 8) or (b / count).toLong()).toInt()
    }

    fun dominant(pixels: IntArray): Long {
        val weight = DoubleArray(18)
        val sums = Array(18) { DoubleArray(3) }
        val gray = DoubleArray(3)
        for (c in pixels) {
            val p = doubleArrayOf((c shr 16 and 255) / 255.0, (c shr 8 and 255) / 255.0, (c and 255) / 255.0)
            val high = p.max(); val low = p.min(); val delta = high - low
            val saturation = if (high == 0.0) 0.0 else delta / high
            for (ch in 0..2) gray[ch] += p[ch]
            if (saturation < .15 || high < .15) continue
            var hue = when { delta == 0.0 -> 0.0; high == p[0] -> ((p[1] - p[2]) / delta % 6) * 60
                high == p[1] -> ((p[2] - p[0]) / delta + 2) * 60; else -> ((p[0] - p[1]) / delta + 4) * 60 }
            if (hue < 0) hue += 360
            val bucket = (hue / 360 * 18).toInt() % 18
            val w = saturation * saturation * high
            weight[bucket] += w
            for (ch in 0..2) sums[bucket][ch] += p[ch] * w
        }
        val best = weight.indices.maxBy { weight[it] }
        val chosen = if (weight[best] < 2) DoubleArray(3) { gray[it] / max(1, pixels.size) }
            else DoubleArray(3) { sums[best][it] / weight[best] }
        return 0xFF000000L or ((chosen[0] * 255).toLong() shl 16) or ((chosen[1] * 255).toLong() shl 8) or (chosen[2] * 255).toLong()
    }
    private data class Group(val color: DoubleArray, var count: Int)
    private fun distance(a: DoubleArray, b: DoubleArray): Double {
        val r = a[0] - b[0]; val g = a[1] - b[1]; val blue = a[2] - b[2]
        return sqrt(2 * r * r + 4 * g * g + 3 * blue * blue) / 765
    }
    fun extract(argb: IntArray): List<Long> {
        val pixels = argb.filter { (it ushr 24) >= 128 }.map { c -> doubleArrayOf(
            (c shr 16 and 255).toDouble(), (c shr 8 and 255).toDouble(), (c and 255).toDouble()) }
        if (pixels.size < 16) return emptyList()
        val centers = mutableListOf(DoubleArray(3) { ch -> pixels.sumOf { it[ch] } / pixels.size })
        val far = DoubleArray(pixels.size) { distance(pixels[it], centers[0]) }
        while (centers.size < 6) {
            val best = far.indices.maxBy { far[it] }
            if (far[best] < .02) break
            val color = pixels[best].copyOf()
            centers.add(color)
            for (i in pixels.indices) far[i] = min(far[i], distance(pixels[i], color))
        }
        val counts = IntArray(centers.size)
        repeat(10) {
            counts.fill(0)
            val sums = Array(centers.size) { DoubleArray(3) }
            for (pixel in pixels) {
                val best = centers.indices.minBy { distance(pixel, centers[it]) }
                counts[best]++
                for (ch in 0..2) sums[best][ch] += pixel[ch]
            }
            for (i in centers.indices) if (counts[i] > 0) for (ch in 0..2) centers[i][ch] = sums[i][ch] / counts[i]
        }
        val groups = centers.indices.filter { counts[it] > 0 }.map { Group(centers[it], counts[it]) }.toMutableList()
        var i = 0
        while (i < groups.size) {
            for (j in groups.lastIndex downTo i + 1) if (distance(groups[i].color, groups[j].color) < .07) {
                val t = groups[j].count.toDouble() / (groups[i].count + groups[j].count)
                for (ch in 0..2) groups[i].color[ch] += (groups[j].color[ch] - groups[i].color[ch]) * t
                groups[i].count += groups[j].count
                groups.removeAt(j)
            }
            i++
        }
        groups.sortByDescending { it.count }
        val ground = groups[0]
        fun score(group: Group): Double {
            val chroma = (group.color.max() - group.color.min()) / 255
            return sqrt(group.count.toDouble() / pixels.size) * (.35 + 1.6 * chroma) * min(1.0, distance(ground.color, group.color) / .25)
        }
        val selected = listOf(ground) + groups.drop(1).filter { distance(ground.color, it.color) >= .1 }.sortedByDescending(::score).take(4)
        return selected.map { g -> 0xFF000000L or (g.color[0].roundToLong().coerceIn(0, 255) shl 16) or
            (g.color[1].roundToLong().coerceIn(0, 255) shl 8) or g.color[2].roundToLong().coerceIn(0, 255) }
    }
}

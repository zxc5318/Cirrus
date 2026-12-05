package com.cloudy.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import com.cloudy.android.ui.theme.DesktopCoverPalette

/** backdrop.go:329 and artwork.go:488: Oklab gradient, 48px cover wash, then foot shade. */
@Composable
internal fun StaticCoverBackdrop(colors: List<Color>, coverUrl: String, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(context, coverUrl) {
        ImageRequest.Builder(context).data(coverUrl).size(128).allowHardware(false)
            .transformations(DesktopCoverWash).build()
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().drawWithCache {
            val gradient = Brush.verticalGradient(List(33) { lerp(colors[0], colors[1], it / 32f) })
            onDrawBehind { drawRect(gradient) }
        }) { }
        if (coverUrl.isNotBlank()) AsyncImage(request, null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, alpha = .1f)
        Canvas(Modifier.fillMaxSize().drawWithCache {
            val shade = Brush.verticalGradient(.55f to Color.Transparent, 1f to Color.Black.copy(alpha = .18f))
            onDrawBehind { drawRect(shade) }
        }) { }
    }
}

/** Runs once per decoded cover in Coil's worker context; the result is cached with the image. */
private object DesktopCoverWash : Transformation {
    override val cacheKey = "cloudy-desktop-cover-wash-48-5x3-v1"
    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val pixels = IntArray(input.width * input.height)
        input.getPixels(pixels, 0, input.width, 0, 0, input.width, input.height)
        val small = DesktopCoverPalette.shrink(pixels, input.width, input.height, 48)
        val px = Array(48 * 48) { i ->
            val r = ((small[i] ushr 16) and 255).toDouble()
            val g = ((small[i] ushr 8) and 255).toDouble()
            val b = (small[i] and 255).toDouble()
            val l = .3 * r + .59 * g + .11 * b
            doubleArrayOf(l + (r-l)*1.5, l + (g-l)*1.5, l + (b-l)*1.5)
        }
        val tmp = Array(px.size) { DoubleArray(3) }
        repeat(3) {
            for (y in 0 until 48) for (x in 0 until 48) for (c in 0..2) {
                var sum = 0.0
                for (k in -5..5) sum += px[y*48 + (x+k).coerceIn(0,47)][c]
                tmp[y*48+x][c] = sum / 11
            }
            for (y in 0 until 48) for (x in 0 until 48) for (c in 0..2) {
                var sum = 0.0
                for (k in -5..5) sum += tmp[(y+k).coerceIn(0,47)*48+x][c]
                px[y*48+x][c] = sum / 11
            }
        }
        val result = IntArray(px.size) { i ->
            (255 shl 24) or (px[i][0].coerceIn(0.0,255.0).toInt() shl 16) or
                (px[i][1].coerceIn(0.0,255.0).toInt() shl 8) or px[i][2].coerceIn(0.0,255.0).toInt()
        }
        return Bitmap.createBitmap(result, 48, 48, Bitmap.Config.ARGB_8888)
    }
}

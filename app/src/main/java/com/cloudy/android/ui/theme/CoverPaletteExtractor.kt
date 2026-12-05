package com.cloudy.android.ui.theme

import android.content.Context
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloudy.android.model.CoverPaletteColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object CoverPaletteExtractor {
    suspend fun extract(context: Context, imageUrl: String): CoverPaletteColors = withContext(Dispatchers.IO) {
        if (imageUrl.isBlank()) return@withContext CoverPaletteColors()
        val loader = ImageLoader(context.applicationContext)
        try {
            val result = loader.execute(ImageRequest.Builder(context).data(imageUrl)
                .allowHardware(false).size(128).build()) as? SuccessResult
                ?: return@withContext CoverPaletteColors()
            val bitmap = result.drawable.toBitmap(128, 128)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val swatches = DesktopCoverPalette.extract(DesktopCoverPalette.shrink(pixels, bitmap.width, bitmap.height, 32))
            val dominant = DesktopCoverPalette.dominant(DesktopCoverPalette.shrink(pixels, bitmap.width, bitmap.height, 24))
            CoverPaletteColors(
                primary = dominant,
                secondary = swatches.getOrElse(1) { dominant },
                tertiary = swatches.getOrElse(2) { dominant },
                background = 0xFF14131B, onBackground = 0xFFF6F5F2, isDark = true,
                swatches = swatches,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CoverPaletteColors()
        } finally {
            loader.shutdown()
        }
    }
}

package com.cloudy.android.data

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object QrBitmapGenerator {
    fun generate(qrUrl: String, size: Int = 512): Bitmap {
        require(qrUrl.isNotBlank()) { "QR URL is empty" }
        require(size in 64..4096) { "QR bitmap size must be between 64 and 4096" }
        val matrix = QRCodeWriter().encode(
            qrUrl, BarcodeFormat.QR_CODE, size, size,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 4,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
        // ZXing may exceed the requested size to preserve the minimum module size.
        val pixels = IntArray(matrix.width * matrix.height) { index ->
            if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }
}

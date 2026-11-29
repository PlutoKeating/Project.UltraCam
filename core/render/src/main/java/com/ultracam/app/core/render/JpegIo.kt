package com.ultracam.app.core.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** JPEG 编解码与 EXIF 方向处理。所有成片都经过这里，保证「拍摄方向」不会歪。 */
object JpegIo {

    fun decode(
        bytes: ByteArray,
        maxLongSide: Int = 0,
        mirrorHorizontally: Boolean = false,
    ): Bitmap {
        val orientation = orientationOf(bytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxLongSide)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IllegalArgumentException("无法解码 JPEG（${bytes.size} 字节）")
        return transform(decoded, orientation, mirrorHorizontally)
    }

    fun encode(bitmap: Bitmap, quality: Int = 94): ByteArray {
        val stream = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
            throw IllegalStateException("JPEG 编码失败")
        }
        return stream.toByteArray()
    }

    fun orientationOf(bytes: ByteArray): Int = try {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (error: Throwable) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun sampleSizeFor(width: Int, height: Int, maxLongSide: Int): Int {
        if (maxLongSide <= 0 || width <= 0 || height <= 0) return 1
        var sample = 1
        var longSide = max(width, height)
        while (longSide / 2 >= maxLongSide) {
            sample *= 2
            longSide /= 2
        }
        return sample
    }

    private fun transform(bitmap: Bitmap, orientation: Int, mirrorHorizontally: Boolean): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        if (mirrorHorizontally) {
            matrix.postScale(-1f, 1f)
        }
        if (matrix.isIdentity) return bitmap
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) {
            bitmap.recycle()
        }
        return transformed
    }
}

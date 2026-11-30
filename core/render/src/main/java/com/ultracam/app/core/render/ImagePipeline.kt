package com.ultracam.app.core.render

import android.graphics.Bitmap
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCapturePair
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.style.StyleRasterizer
import com.ultracam.app.core.style.StyleRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RenderOutput(
    val jpeg: ByteArray,
    val width: Int,
    val height: Int,
    val sidecar: CaptureSidecar,
)

/**
 * 成片管线：解码 → 调色 → 合成 → （可选）水印 → 编码。
 *
 * 调色与合成都在 CPU 上完成，跑在 Default 调度器里，不占用主线程，
 * 也不落任何中间文件。选择单一路径是为了让「缩略图预览 / 成片 / 再编辑」
 * 三种输出共用同一套像素运算，观感不会分叉。
 */
class ImagePipeline(
    private val styleRepository: StyleRepository,
) {

    suspend fun render(
        primaryJpeg: ByteArray,
        secondaryJpeg: ByteArray?,
        primaryIsBack: Boolean,
        layout: CompositeLayout,
        style: StyleParams,
        capturedAtMillis: Long,
        mirrorFront: Boolean = true,
        watermarkText: String? = null,
        maxLongSide: Int = MAX_LONG_SIDE,
    ): RenderOutput = withContext(Dispatchers.Default) {
        val safeLayout = layout.sanitized()
        val safeStyle = style.sanitized()
        val (mirrorPrimary, mirrorSecondary) = RoleOriginals.mirrorFlags(primaryIsBack, mirrorFront)
        val primaryBitmap = JpegIo.decode(
            primaryJpeg,
            maxLongSide = maxLongSide,
            mirrorHorizontally = mirrorPrimary,
        )
        val secondaryBitmap = secondaryJpeg?.let {
            JpegIo.decode(
                it,
                maxLongSide = maxLongSide,
                mirrorHorizontally = mirrorSecondary,
            )
        }

        try {
            val look = StyleComposer.compose(safeStyle, styleRepository.lut(safeStyle.lutId))
            val primarySize = ImageSize(primaryBitmap.width, primaryBitmap.height)
            val secondarySize = secondaryBitmap?.let { ImageSize(it.width, it.height) }
            val plan = com.ultracam.app.core.model.CompositeGeometry.plan(
                safeLayout,
                primarySize,
                secondarySize,
            )

            val primaryPixels = pixelsOf(primaryBitmap)
            val secondaryPixels = secondaryBitmap?.let { pixelsOf(it) }
            val styledPrimary = StyleRasterizer.apply(
                primaryPixels,
                primarySize.width,
                primarySize.height,
                look,
            )
            val styledSecondary = if (secondaryPixels != null && secondarySize != null) {
                StyleRasterizer.apply(secondaryPixels, secondarySize.width, secondarySize.height, look)
            } else {
                null
            }

            val combined = PixelCompositor.render(
                primary = styledPrimary,
                primarySize = primarySize,
                secondary = styledSecondary,
                secondarySize = secondarySize,
                plan = plan,
                borderColor = safeLayout.borderColor,
            )

            val outputBitmap = Bitmap.createBitmap(
                combined,
                plan.canvas.width,
                plan.canvas.height,
                Bitmap.Config.ARGB_8888,
            )
            if (!watermarkText.isNullOrBlank()) {
                WatermarkPainter.paint(outputBitmap, watermarkText)
            }
            val jpeg = JpegIo.encode(outputBitmap, JPEG_QUALITY)
            val sidecar = CaptureSidecar(
                capturedAtMillis = capturedAtMillis,
                style = safeStyle,
                layout = safeLayout,
                width = outputBitmap.width,
                height = outputBitmap.height,
                hasSecondary = secondaryJpeg != null,
                lensLabel = if (primaryIsBack) "back" else "front",
                mirrorFront = mirrorFront,
                watermarkText = watermarkText,
            )
            outputBitmap.recycle()
            RenderOutput(jpeg, plan.canvas.width, plan.canvas.height, sidecar)
        } finally {
            primaryBitmap.recycle()
            secondaryBitmap?.recycle()
        }
    }

    suspend fun render(pair: RawCapturePair, layout: CompositeLayout, style: StyleParams, mirrorFront: Boolean = true, watermarkText: String? = null): RenderOutput =
        render(
            primaryJpeg = pair.primary.jpeg,
            secondaryJpeg = pair.secondary?.jpeg,
            primaryIsBack = pair.primary.role == LensRole.BACK,
            layout = layout,
            style = style,
            capturedAtMillis = pair.capturedAtMillis,
            mirrorFront = mirrorFront,
            watermarkText = watermarkText,
        )

    suspend fun renderSingle(
        jpeg: ByteArray,
        role: LensRole,
        layout: CompositeLayout,
        style: StyleParams,
        capturedAtMillis: Long,
        mirrorFront: Boolean = true,
        watermarkText: String? = null,
    ): RenderOutput = render(
        primaryJpeg = jpeg,
        secondaryJpeg = null,
        primaryIsBack = role == LensRole.BACK,
        layout = layout,
        style = style,
        capturedAtMillis = capturedAtMillis,
        mirrorFront = mirrorFront,
        watermarkText = watermarkText,
    )

    private fun pixelsOf(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels
    }

    companion object {
        /** 成片长边上限：兼顾画质与处理耗时（约 300 万像素）。 */
        const val MAX_LONG_SIDE = 2560
        private const val JPEG_QUALITY = 94
    }
}

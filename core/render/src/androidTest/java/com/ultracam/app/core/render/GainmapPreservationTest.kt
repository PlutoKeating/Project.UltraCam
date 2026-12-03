package com.ultracam.app.core.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.Paint
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.CubeSource
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.style.StyleRepository
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Ultra HDR 原片保留的仪器验收。
 *
 * 测试自己生成一张 JPEG_R（基础 SDR + 增益图），因此不依赖真机相机；
 * 平台或编码器写不出增益图时用 [assumeTrue] 跳过并在报告中记录。
 * 关键在于：原片字节与增益图必须原样保留，镜像/风格/水印只落在独立的 SDR 处理版上。
 */
@RunWith(AndroidJUnit4::class)
class GainmapPreservationTest {

    private val layout = CompositeLayout.DEFAULT

    @Test
    fun hdrOriginalKeepsGainmapAndSdrCopyCarriesTransforms() = runBlocking {
        assumeTrue(
            "平台低于 Android 14，没有 Bitmap 增益图 API",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )
        val original = UltraHdrFixture().encode()
        val inspector = PlatformGainmapInspector()
        val initial = inspector.inspect(original)
        assumeTrue(
            "设备编码器没有写出 JPEG_R 增益图，跳过",
            initial.hasGainMap,
        )

        val pipeline = ImagePipeline(InMemoryStyleRepository(), inspector)
        val out = pipeline.renderHdr(
            original = original,
            layout = layout,
            style = StyleParams().copy(warmth = 0.6f, intensity = 1f),
            mirrorFront = true,
            watermarkText = "UltraCam",
            primaryIsBack = false,
            capturedAtMillis = 1_700_000_000_000L,
        )

        assertTrue("原片必须仍可读出增益图", out.inspection.hasGainMap)
        assertTrue("原片字节必须原样保留，不能被 SDR 管线替换", out.original.contentEquals(original))
        assertFalse("SDR 处理版必须是独立产物", out.sdr.jpeg.contentEquals(original))
        assertTrue("sidecar 必须关联 SDR 处理版并保留水印", out.sdr.sidecar.watermarkText == "UltraCam")
        assertFalse("SDR 处理版重编码后不应再带增益图", inspector.inspect(out.sdr.jpeg).hasGainMap)

        // 原片增益图在整条管线结束后依然可读。
        assertTrue("HdrRenderOutput 返回的原片必须仍带增益图", inspector.inspect(out.original).hasGainMap)
    }

    @Test
    fun mirrorStyleAndWatermarkOnlyChangeTheSdrCopy() = runBlocking {
        assumeTrue(
            "平台低于 Android 14，没有 Bitmap 增益图 API",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )
        val original = UltraHdrFixture().encode()
        val inspector = PlatformGainmapInspector()
        assumeTrue("设备编码器没有写出 JPEG_R 增益图，跳过", inspector.inspect(original).hasGainMap)
        val pipeline = ImagePipeline(InMemoryStyleRepository(), inspector)

        val neutral = pipeline.renderHdr(
            original, layout, StyleParams.NEUTRAL, mirrorFront = false,
            watermarkText = null, primaryIsBack = false,
        )
        val mirrored = pipeline.renderHdr(
            original, layout, StyleParams.NEUTRAL, mirrorFront = true,
            watermarkText = null, primaryIsBack = false,
        )
        val styled = pipeline.renderHdr(
            original, layout, StyleParams().copy(warmth = 0.8f, intensity = 1f),
            mirrorFront = false, watermarkText = null, primaryIsBack = false,
        )
        val marked = pipeline.renderHdr(
            original, layout, StyleParams.NEUTRAL, mirrorFront = false,
            watermarkText = "UltraCam", primaryIsBack = false,
        )

        assertFalse("镜像必须改变 SDR 处理版", neutral.sdr.jpeg.contentEquals(mirrored.sdr.jpeg))
        assertFalse("风格必须改变 SDR 处理版", neutral.sdr.jpeg.contentEquals(styled.sdr.jpeg))
        assertFalse("水印必须改变 SDR 处理版", neutral.sdr.jpeg.contentEquals(marked.sdr.jpeg))

        // 左半原来偏红、右半偏蓝；镜像后左侧应变为蓝色。
        val mirroredBitmap = decode(mirrored.sdr.jpeg)
        try {
            val left = mirroredBitmap.getPixel(4, mirroredBitmap.height / 2)
            assertTrue("镜像后左侧应来自原来的右半（蓝色）", Color.blue(left) > Color.red(left))
        } finally {
            mirroredBitmap.recycle()
        }

        // 三种处理都不允许改写原片。
        for (variant in listOf(mirrored, styled, marked)) {
            assertTrue("任何处理都不能改写 HDR 原片", variant.original.contentEquals(original))
            assertTrue("HDR 原片增益图必须保留", variant.inspection.hasGainMap)
        }

        // 水印应真的落在 SDR 处理版左下角。
        assertTrue("左下水印区域应有浅色像素", hasBrightPixelBottomLeft(marked.sdr.jpeg))
        assertFalse("无水印版本左下不应出现同样的亮块", hasBrightPixelBottomLeft(neutral.sdr.jpeg))
    }

    @Test
    fun plainJpegIsReportedAsNoGainMap() = runBlocking {
        val inspector = PlatformGainmapInspector()
        val plain = ByteArrayOutputStream().use { stream ->
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.GRAY)
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
            bitmap.recycle()
            stream.toByteArray()
        }
        val inspection = inspector.inspect(plain)
        assertFalse("普通 JPEG 不得被误判为 HDR", inspection.hasGainMap)
        assertNotNull(inspection)

        val pipeline = ImagePipeline(InMemoryStyleRepository(), inspector)
        val out = pipeline.renderHdr(plain, layout, StyleParams.NEUTRAL, watermarkText = null)
        assertFalse("普通 JPEG 走 HDR 路径时也必须如实报告无增益图", out.inspection.hasGainMap)
        assertTrue("原片字节仍然原样返回", out.original.contentEquals(plain))
    }

    private fun decode(bytes: ByteArray): Bitmap =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("SDR 处理版无法解码")

    private fun hasBrightPixelBottomLeft(jpeg: ByteArray): Boolean {
        val bitmap = decode(jpeg)
        return try {
            val endX = bitmap.width / 3
            val startY = bitmap.height * 2 / 3
            var bright = false
            var y = startY
            while (y < bitmap.height && !bright) {
                var x = 0
                while (x < endX && !bright) {
                    val pixel = bitmap.getPixel(x, y)
                    // 白字叠在红/蓝底上会把绿、蓝通道一起抬高；纯底色的绿/蓝至少有一个很低。
                    bright = Color.green(pixel) > 120 && Color.blue(pixel) > 120
                    x += 1
                }
                y += 1
            }
            bright
        } finally {
            bitmap.recycle()
        }
    }
}

/**
 * 与 app 的 [com.ultracam.app.AndroidGainmapInspector] 相同的平台逻辑，
 * 放在 core:render 的仪器测试里以免测试依赖 app 模块。
 */
private class PlatformGainmapInspector : GainmapInspector {
    override fun inspect(bytes: ByteArray): HdrInspection {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return HdrInspection(hasGainMap = false)
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return HdrInspection(hasGainMap = false)
        return try {
            if (!bitmap.hasGainmap()) {
                HdrInspection(hasGainMap = false, width = bitmap.width, height = bitmap.height)
            } else {
                val gainmap = bitmap.gainmap
                val contents = gainmap?.gainmapContents
                HdrInspection(
                    hasGainMap = true,
                    width = bitmap.width,
                    height = bitmap.height,
                    gainMapWidth = contents?.width ?: 0,
                    gainMapHeight = contents?.height ?: 0,
                )
            }
        } finally {
            bitmap.recycle()
        }
    }
}

/** 在测试屏幕上画一张左红右蓝的 SDR 基础图，并附加左右亮度不同的增益图。 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private class UltraHdrFixture {
    fun encode(): ByteArray {
        val width = 320
        val height = 200
        val base = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(base)
            val paint = Paint()
            paint.color = Color.rgb(220, 40, 40)
            canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), paint)
            paint.color = Color.rgb(40, 40, 220)
            canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), paint)

            val gainContents = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val gainCanvas = Canvas(gainContents)
                val gainPaint = Paint()
                gainPaint.color = Color.BLACK
                gainCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), gainPaint)
                gainPaint.color = Color.WHITE
                gainCanvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), gainPaint)

                val gainmap = Gainmap(gainContents)
                gainmap.setRatioMax(4f, 4f, 4f)
                gainmap.setDisplayRatioForFullHdr(4f)
                base.gainmap = gainmap
            } finally {
                gainContents.recycle()
            }

            val stream = ByteArrayOutputStream()
            check(base.compress(Bitmap.CompressFormat.JPEG, 95, stream)) { "JPEG 编码失败" }
            return stream.toByteArray()
        } finally {
            base.recycle()
        }
    }
}

/** 只提供内置预设、没有 LUT 的内存仓库。 */
private class InMemoryStyleRepository : StyleRepository {
    override fun presets(): List<StylePreset> = StylePresets.ALL

    override fun lut(id: String?): CubeLut? = null

    override suspend fun preload(ids: Set<String>): Map<String, CubeLut> = emptyMap()

    override fun importedLuts(): List<LutEntry> = emptyList()

    override suspend fun importCube(source: CubeSource): LutEntry =
        throw UnsupportedOperationException("测试不导入 LUT")

    override fun deleteImported(id: String) = Unit
}

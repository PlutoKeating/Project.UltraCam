package com.ultracam.app.core.render

import com.ultracam.app.core.model.CompositeGeometry
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayoutPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelCompositorTest {

    private val canvas = ImageSize(40, 40)
    private val primary = IntArray(canvas.width * canvas.height) { 0xFF102030.toInt() }
    private val secondary = IntArray(canvas.width * canvas.height) { 0xFFE0C0A0.toInt() }

    private fun render(layout: CompositeLayout, opacityChecked: Boolean = false): IntArray {
        val plan = CompositeGeometry.plan(layout, canvas, canvas)
        return PixelCompositor.render(
            primary = primary,
            primarySize = canvas,
            secondary = secondary,
            secondarySize = canvas,
            plan = plan,
            borderColor = 0xFFFFFFFF.toInt(),
        )
    }

    @Test
    fun `没有副图时输出等于主图`() {
        val plan = CompositeGeometry.plan(CompositeLayout.DEFAULT, canvas, null)
        val out = PixelCompositor.render(primary, canvas, null, null, plan, 0)
        assertTrue(out.contentEquals(primary))
    }

    @Test
    fun `角落小窗覆盖在右下角`() {
        val out = render(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.CORNER_PIP, secondaryScale = 0.3f))
        // 右下区域（小窗内部）应来自副图
        val bottomRight = out[(canvas.height - 6) * canvas.width + (canvas.width - 6)]
        assertEquals(channel(bottomRight, 16), 0xE0)
        // 左上区域应来自主图
        val topLeft = out[2 * canvas.width + 2]
        assertEquals(channel(topLeft, 16), 0x10)
    }

    @Test
    fun `叠化版式按透明度混合`() {
        val opaque = render(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.FULL_BLEND, blendOpacity = 1f))
        val transparent = render(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.FULL_BLEND, blendOpacity = 0f))
        val center = 20 * canvas.width + 20
        assertEquals(0xE0, channel(opaque[center], 16))
        assertEquals(0x10, channel(transparent[center], 16))
        assertNotEquals(opaque[center], transparent[center])
    }

    @Test
    fun `上下分屏各占一半`() {
        val out = render(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        val top = out[5 * canvas.width + 20]
        val bottom = out[(canvas.height - 5) * canvas.width + 20]
        assertEquals(channel(top, 16), 0x10)
        assertEquals(channel(bottom, 16), 0xE0)
    }

    @Test
    fun `左右分屏各占一半`() {
        val out = render(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.LEFT_RIGHT))
        val left = out[20 * canvas.width + 5]
        val right = out[20 * canvas.width + (canvas.width - 5)]
        assertEquals(channel(left, 16), 0x10)
        assertEquals(channel(right, 16), 0xE0)
    }

    @Test
    fun `描边画在小窗边缘`() {
        val layout = CompositeLayout.DEFAULT.copy(
            preset = LayoutPreset.CORNER_PIP,
            secondaryScale = 0.3f,
            cornerRadiusRatio = 0f,
            borderWidthRatio = 0.02f,
            corner = com.ultracam.app.core.model.PipCorner.TOP_LEFT,
            marginRatio = 0f,
        )
        val out = render(layout)
        // 小窗左上角紧贴画布左上角，边框内侧应出现接近白色的描边像素
        var brightest = 0
        for (y in 0 until 3) {
            for (x in 0 until 3) {
                brightest = maxOf(brightest, channel(out[y * canvas.width + x], 16))
            }
        }
        assertTrue("描边没有画出来，最亮像素 $brightest", brightest >= 0xF0)
    }

    @Test
    fun `圆角外侧保持主图`() {
        val layout = CompositeLayout.DEFAULT.copy(
            preset = LayoutPreset.CORNER_PIP,
            secondaryScale = 0.4f,
            cornerRadiusRatio = 0.5f,
            borderWidthRatio = 0f,
            corner = com.ultracam.app.core.model.PipCorner.TOP_LEFT,
            marginRatio = 0f,
        )
        val out = render(layout)
        // 小窗左上角的圆角外像素应还是主图颜色
        val cornerPixel = out[0]
        assertEquals(channel(cornerPixel, 16), 0x10)
    }

    private fun channel(pixel: Int, shift: Int): Int = (pixel shr shift) and 0xFF
}

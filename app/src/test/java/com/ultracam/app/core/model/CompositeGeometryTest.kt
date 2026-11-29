package com.ultracam.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeGeometryTest {

    private val canvas = ImageSize(1920, 1440)
    private val secondary = ImageSize(1080, 1440)

    @Test
    fun `单层输入只产出主层`() {
        val plan = CompositeGeometry.plan(CompositeLayout.DEFAULT, canvas, null)
        assertNull(plan.secondary)
        assertEquals(1920, plan.canvas.width)
        assertEquals(FloatRect.FULL, plan.primary.dst)
    }

    @Test
    fun `角落小窗保持在画布内且留出边距`() {
        val layout = CompositeLayout.DEFAULT.copy(corner = PipCorner.BOTTOM_RIGHT, marginRatio = 0.05f)
        val plan = CompositeGeometry.plan(layout, canvas, secondary)
        val pip = plan.secondary!!
        assertTrue(pip.dst.left >= 0f)
        assertTrue(pip.dst.top >= 0f)
        assertTrue(pip.dst.right <= 1f)
        assertTrue(pip.dst.bottom <= 1f)
        val marginPx = 0.05f * canvas.width
        assertEquals(marginPx, (1f - pip.dst.right) * canvas.width, 1.5f)
        assertEquals(marginPx, (1f - pip.dst.bottom) * canvas.height, 1.5f)
    }

    @Test
    fun `角落小窗不拉伸源图`() {
        val plan = CompositeGeometry.plan(CompositeLayout.DEFAULT, canvas, secondary)
        val pip = plan.secondary!!
        val dstAspectPx = pip.dst.widthPx(canvas) / pip.dst.heightPx(canvas)
        assertEquals(secondary.aspect, dstAspectPx, 0.01f)
        // 源图比目标更宽时，UV 只裁左右，不裁上下
        assertEquals(0f, pip.uv.v0, 0.0001f)
        assertEquals(1f, pip.uv.v1, 0.0001f)
    }

    @Test
    fun `左上与右下锚点落在正确象限`() {
        val topLeft = CompositeGeometry.plan(
            CompositeLayout.DEFAULT.copy(corner = PipCorner.TOP_LEFT),
            canvas,
            secondary,
        ).secondary!!
        assertTrue(topLeft.dst.left < 0.5f && topLeft.dst.top < 0.5f)

        val bottomRight = CompositeGeometry.plan(
            CompositeLayout.DEFAULT.copy(corner = PipCorner.BOTTOM_RIGHT),
            canvas,
            secondary,
        ).secondary!!
        assertTrue(bottomRight.dst.right > 0.5f && bottomRight.dst.bottom > 0.5f)
    }

    @Test
    fun `上下分屏以中线相接`() {
        val plan = CompositeGeometry.plan(
            CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM),
            canvas,
            secondary,
        )
        assertEquals(0.5f, plan.primary.dst.bottom, 0.0001f)
        val secondaryPlan = plan.secondary!!
        assertEquals(0.5f, secondaryPlan.dst.top, 0.0001f)
        assertEquals(0f, secondaryPlan.cornerRadiusPx, 0f)
    }

    @Test
    fun `左右分屏各占一半`() {
        val plan = CompositeGeometry.plan(
            CompositeLayout.DEFAULT.copy(preset = LayoutPreset.LEFT_RIGHT),
            canvas,
            secondary,
        )
        assertEquals(0.5f, plan.primary.dst.right, 0.0001f)
        assertEquals(0.5f, plan.secondary!!.dst.left, 0.0001f)
    }

    @Test
    fun `叠化版式副图铺满且带透明度`() {
        val plan = CompositeGeometry.plan(
            CompositeLayout.DEFAULT.copy(preset = LayoutPreset.FULL_BLEND, blendOpacity = 0.35f),
            canvas,
            secondary,
        )
        val secondaryPlan = plan.secondary!!
        assertEquals(0.35f, secondaryPlan.opacity, 0.0001f)
        assertEquals(FloatRect.FULL, secondaryPlan.dst)
    }

    @Test
    fun `圆角不超过短边一半且描边至少一像素`() {
        val plan = CompositeGeometry.plan(
            CompositeLayout.DEFAULT.copy(cornerRadiusRatio = 0.5f, borderWidthRatio = 0.001f),
            canvas,
            secondary,
        )
        val pip = plan.secondary!!
        val minSide = minOf(pip.dst.widthPx(canvas), pip.dst.heightPx(canvas))
        assertTrue(pip.cornerRadiusPx <= minSide / 2f + 0.01f)
        assertTrue(pip.borderWidthPx >= 1f)
    }

    @Test
    fun `cover 裁切保持目标比例`() {
        val wide = CompositeGeometry.coverUv(srcAspect = 16f / 9f, dstAspect = 1f)
        assertTrue(wide.u0 > 0f && wide.u1 < 1f)
        assertEquals(0f, wide.v0, 0.0001f)

        val tall = CompositeGeometry.coverUv(srcAspect = 0.75f, dstAspect = 1.5f)
        assertTrue(tall.v0 > 0f && tall.v1 < 1f)
        assertEquals(0f, tall.u0, 0.0001f)
    }

    @Test
    fun `非法比例被夹到合法区间`() {
        val layout = CompositeLayout(
            secondaryScale = 5f,
            marginRatio = -1f,
            cornerRadiusRatio = 2f,
            borderWidthRatio = 0.9f,
            blendOpacity = 3f,
        ).sanitized()
        assertEquals(0.6f, layout.secondaryScale, 0.0001f)
        assertEquals(0f, layout.marginRatio, 0.0001f)
        assertEquals(0.5f, layout.cornerRadiusRatio, 0.0001f)
        assertEquals(0.05f, layout.borderWidthRatio, 0.0001f)
        assertEquals(1f, layout.blendOpacity, 0.0001f)
    }
}

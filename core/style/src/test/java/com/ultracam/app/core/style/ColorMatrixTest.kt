package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMatrixTest {

    private val flat = StylePreset(
        id = "flat",
        nameZh = "基准",
        nameEn = "Flat",
        tagZh = "",
        tagEn = "",
    )

    @Test
    fun `无参数时为恒等矩阵`() {
        val m = ColorMatrix.build(flat, StyleParams())
        val identity = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        for (i in 0 until 9) {
            assertEquals(identity[i], m[i], 0.0001f)
        }
    }

    @Test
    fun `饱和度为负时趋于黑白`() {
        val m = ColorMatrix.build(StylePresets.GRAPHITE, StyleParams(presetId = StylePresets.GRAPHITE.id))
        assertEquals(m[0], m[3], 0.0001f)
        assertEquals(m[3], m[6], 0.0001f)
        assertEquals(m[1], m[4], 0.0001f)
        assertEquals(m[4], m[7], 0.0001f)
    }

    @Test
    fun `色温为正时红色增益高于蓝色`() {
        val m = ColorMatrix.build(flat, StyleParams(warmth = 1f))
        assertTrue(m[0] > 1f)
        assertTrue(m[8] < 1f)
    }

    @Test
    fun `色温为负时蓝色增益高于红色`() {
        val m = ColorMatrix.build(flat, StyleParams(warmth = -1f))
        assertTrue(m[8] > 1f)
        assertTrue(m[0] < 1f)
    }

    @Test
    fun `矩阵乘法与单位矩阵等价`() {
        val a = floatArrayOf(0.5f, 0.2f, 0.3f, 0.1f, 0.9f, 0f, 0f, 0.4f, 0.6f)
        val identity = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        val r = ColorMatrix.multiply(a, identity)
        for (i in 0 until 9) {
            assertEquals(a[i], r[i], 0.0001f)
        }
    }

    @Test
    fun `灰度矩阵把纯色映射为同一亮度`() {
        val m = ColorMatrix.saturationMatrix(0f)
        val red = ColorMatrix.apply(m, 1f, 0f, 0f)
        assertEquals(0.2126f, red[0], 0.0001f)
        assertEquals(red[0], red[1], 0.0001f)
        assertEquals(red[0], red[2], 0.0001f)

        val grey = ColorMatrix.apply(m, 0.5f, 0.5f, 0.5f)
        assertEquals(0.5f, grey[0], 0.0001f)
        assertEquals(0.5f, grey[2], 0.0001f)
    }
}

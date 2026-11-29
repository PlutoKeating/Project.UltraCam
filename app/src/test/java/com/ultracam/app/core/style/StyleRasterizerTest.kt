package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleRasterizerTest {

    private val width = 16
    private val height = 16

    private fun gradient(): IntArray {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val r = x * 255 / (width - 1)
                val g = y * 255 / (height - 1)
                val b = 128
                pixels[y * width + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return pixels
    }

    private fun channel(pixel: Int, shift: Int): Int = (pixel shr shift) and 0xFF

    @Test
    fun `强度为零时输出与输入完全一致`() {
        val source = gradient()
        val look = StyleComposer.compose(StyleParams(presetId = StylePresets.WARM_FILM.id, intensity = 0f), null)
        assertArrayEquals(source, StyleRasterizer.apply(source, width, height, look))
    }

    @Test
    fun `黑白风格把像素压成同一通道`() {
        val source = gradient()
        val look = StyleComposer.compose(
            StyleParams(presetId = StylePresets.GRAPHITE.id, intensity = 1f, texture = TextureChoice.NONE),
            null,
        )
        val out = StyleRasterizer.apply(source, width, height, look)
        for (pixel in out) {
            val r = channel(pixel, 16)
            val g = channel(pixel, 8)
            val b = channel(pixel, 0)
            assertEquals(r.toDouble(), g.toDouble(), 2.0)
            assertEquals(g.toDouble(), b.toDouble(), 2.0)
        }
    }

    @Test
    fun `颗粒是确定性的`() {
        val source = gradient()
        val look = StyleComposer.compose(
            StyleParams(presetId = StylePresets.FADED.id, intensity = 1f, grain = 0.8f),
            null,
        )
        val first = StyleRasterizer.apply(source, width, height, look)
        val second = StyleRasterizer.apply(source, width, height, look)
        assertArrayEquals(first, second)
    }

    @Test
    fun `暗角让角落比中心更暗`() {
        val source = IntArray(width * height) { (0xFF shl 24) or 0x808080 }
        val look = StyleComposer.compose(
            StyleParams(presetId = StylePresets.LOW_KEY.id, intensity = 1f, texture = TextureChoice.NONE),
            null,
        )
        val out = StyleRasterizer.apply(source, width, height, look)
        val center = out[(height / 2) * width + width / 2]
        val corner = out[0]
        assertTrue(channel(corner, 16) < channel(center, 16))
    }

    @Test
    fun `零强度下 3D LUT 不改变画面`() {
        val source = gradient()
        val plain = StyleComposer.compose(StyleParams(presetId = StylePresets.NATURAL.id, intensity = 0f), null)
        val withLut = StyleComposer.compose(
            StyleParams(presetId = StylePresets.NATURAL.id, intensity = 0f, lutId = "identity"),
            CubeLut.identity(),
        )
        assertArrayEquals(
            StyleRasterizer.apply(source, width, height, plain),
            StyleRasterizer.apply(source, width, height, withLut),
        )
    }

    @Test
    fun `身份 LUT 与无 LUT 结果接近`() {
        val source = gradient()
        val plain = StyleComposer.compose(StyleParams(presetId = StylePresets.WARM_FILM.id, intensity = 1f), null)
        val withLut = StyleComposer.compose(
            StyleParams(presetId = StylePresets.WARM_FILM.id, intensity = 1f, lutId = "identity"),
            CubeLut.identity(),
        )
        val a = StyleRasterizer.apply(source, width, height, plain)
        val b = StyleRasterizer.apply(source, width, height, withLut)
        for (i in a.indices) {
            assertEquals(channel(a[i], 16).toDouble(), channel(b[i], 16).toDouble(), 2.0)
        }
    }

    @Test
    fun `不同风格产出不同画面`() {
        val source = gradient()
        val warm = StyleRasterizer.apply(
            source,
            width,
            height,
            StyleComposer.compose(StyleParams(presetId = StylePresets.WARM_FILM.id, intensity = 1f), null),
        )
        val cool = StyleRasterizer.apply(
            source,
            width,
            height,
            StyleComposer.compose(StyleParams(presetId = StylePresets.COOL_FILM.id, intensity = 1f), null),
        )
        assertNotEquals(warm.toList(), cool.toList())
    }

    @Test
    fun `质感选择覆盖预设默认`() {
        val look = StyleComposer.compose(
            StyleParams(presetId = StylePresets.WARM_FILM.id, texture = TextureChoice.NONE),
            null,
        )
        assertEquals(com.ultracam.app.core.model.TextureMode.NONE, look.texture)
    }
}

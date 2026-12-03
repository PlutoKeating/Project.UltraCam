package com.ultracam.app.core.style

import com.ultracam.app.core.model.TextureMode
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class CubeLutSamplingTest {
    private val lut = CubeLut(2, FloatArray(24) { ((it * it + 3 * it + 1) % 31) / 32f })

    @Test
    fun `both samplers preserve legacy results across all six tetrahedra and clamped edges`() {
        // Recorded with the allocating sampler, before adding sampleInto.
        val cases = listOf(
            floatArrayOf(.75f, .5f, .25f) to floatArrayOf(.3515625f, .5078125f, .2421875f),
            floatArrayOf(.75f, .25f, .5f) to floatArrayOf(.40625f, .65625f, .2421875f),
            floatArrayOf(.5f, .25f, .75f) to floatArrayOf(.4609375f, .609375f, .3359375f),
            floatArrayOf(.25f, .5f, .75f) to floatArrayOf(.3359375f, .53125f, .546875f),
            floatArrayOf(.25f, .75f, .5f) to floatArrayOf(.3203125f, .421875f, .5859375f),
            floatArrayOf(.5f, .75f, .25f) to floatArrayOf(.390625f, .3515625f, .375f),
            floatArrayOf(-1f, 1f, 2f) to floatArrayOf(.21875f, .5f, .84375f),
        )
        val out = FloatArray(3)
        for ((point, expected) in cases) {
            val (r, g, b) = point
            val result: Unit = lut.sampleInto(r, g, b, out)
            assertEquals(Unit, result)
            assertArrayEquals(expected, out, 0f)
            assertArrayEquals(expected, lut.sample(r, g, b), 0f)
        }
    }

    @Test
    fun `identity LUT preserves random colors across multiple cells`() {
        val identity = CubeLut.identity(33)
        val random = Random(42)
        val out = FloatArray(3)
        repeat(100) {
            val point = FloatArray(3) { random.nextFloat() }
            val (r, g, b) = point
            identity.sampleInto(r, g, b, out)
            assertArrayEquals(point, out, 1e-6f)
            assertArrayEquals(point, identity.sample(r, g, b), 1e-6f)
        }
    }

    @Test
    fun `LUT rasterization preserves legacy pixels for every texture`() {
        val pixels = intArrayOf(0x80efd5aa.toInt(), 0xff102030.toInt(), 0xffb7e68b.toInt(), 0xff1829a0.toInt())
        for (mode in TextureMode.entries) {
            val expected = when (mode) {
                TextureMode.NONE -> intArrayOf(0x80c9c890.toInt(), 0xff13283d.toInt(), 0xffa2cd7f.toInt(), 0xff2e3e9a.toInt())
                TextureMode.SOFT_SKIN -> intArrayOf(0x80babb8d.toInt(), 0xff243649.toInt(), 0xff9bbf83.toInt(), 0xff394b92.toInt())
                TextureMode.GLOW -> intArrayOf(0x80bebf8e.toInt(), 0xff13283d.toInt(), 0xff9ec582.toInt(), 0xff2e3e9a.toInt())
                TextureMode.FILM -> intArrayOf(0x80c9c791.toInt(), 0xff14283c.toInt(), 0xffa3cc80.toInt(), 0xff2e4098.toInt())
            }
            val look = StyleLook(
                presetId = "test", curve = floatArrayOf(0f, 1f),
                matrix = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
                shadowTint = FloatArray(3), highlightTint = FloatArray(3), splitStrength = 0f,
                vignette = 0f, grain = 0f, texture = mode, intensity = 1f, lut = lut, lutStrength = .25f,
            )
            assertArrayEquals(mode.name, expected, StyleRasterizer.apply(pixels, 2, 2, look))
        }
    }
}

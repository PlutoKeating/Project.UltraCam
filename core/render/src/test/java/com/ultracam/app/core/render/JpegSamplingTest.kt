package com.ultracam.app.core.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解码采样必须让长边真正落回 2560 以内；旧实现用 `longSide / 2 >= max`
 * 判断，4032 在 2560 上限下仍会全尺寸解码。
 */
class JpegSamplingTest {

    private val pipelineCap = 2560

    @Test
    fun `4032 在 2560 上限下按 2 采样`() {
        assertEquals(2, JpegSampling.sampleSizeFor(4032, 3024, pipelineCap))
    }

    @Test
    fun `5000 在 2560 上限下按 2 采样`() {
        assertEquals(2, JpegSampling.sampleSizeFor(5000, 2500, pipelineCap))
    }

    @Test
    fun `恰好 2560 不降采样`() {
        assertEquals(1, JpegSampling.sampleSizeFor(2560, 1440, pipelineCap))
    }

    @Test
    fun `小图不降采样`() {
        assertEquals(1, JpegSampling.sampleSizeFor(1000, 750, pipelineCap))
    }

    @Test
    fun `上限更小时继续减半直到长边落入上限`() {
        assertEquals(8, JpegSampling.sampleSizeFor(4032, 3024, 1000))
    }

    @Test
    fun `解码后的长边始终不超过上限`() {
        val cases = listOf(
            Triple(4032, 3024, 2560),
            Triple(5000, 2500, 2560),
            Triple(2560, 1440, 2560),
            Triple(1000, 750, 2560),
            Triple(4032, 3024, 1000),
            Triple(3840, 2160, 2560),
            Triple(8000, 6000, 2560),
        )

        cases.forEach { (width, height, cap) ->
            val sample = JpegSampling.sampleSizeFor(width, height, cap)
            val decodedLongSide = maxOf(width, height) / sample
            assertTrue(
                "$width×$height 在 $cap 上限下解码为 $decodedLongSide",
                decodedLongSide <= cap,
            )
        }
    }

    @Test
    fun `无上限或非法尺寸返回 1`() {
        assertEquals(1, JpegSampling.sampleSizeFor(4032, 3024, 0))
        assertEquals(1, JpegSampling.sampleSizeFor(0, 0, 2560))
    }
}

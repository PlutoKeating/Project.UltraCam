package com.ultracam.app.core.style

import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.core.model.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneCurveTest {

    private val flat = StylePreset(
        id = "flat",
        nameZh = "基准",
        nameEn = "Flat",
        tagZh = "",
        tagEn = "",
    )

    @Test
    fun `全零参数近似恒等`() {
        val lut = ToneCurve.build(flat, StyleParams())
        for (i in lut.indices) {
            assertEquals(i / (lut.size - 1f), lut[i], 0.002f)
        }
    }

    @Test
    fun `曲线单调不减`() {
        for (preset in StylePresets.ALL) {
            val lut = ToneCurve.build(preset, StyleParams(presetId = preset.id))
            for (i in 1 until lut.size) {
                assertTrue("${preset.id} 在第 $i 级回落", lut[i] >= lut[i - 1])
            }
        }
    }

    @Test
    fun `曝光提亮中间调`() {
        val highKey = ToneCurve.build(StylePresets.HIGH_KEY, StyleParams(presetId = StylePresets.HIGH_KEY.id))
        val natural = ToneCurve.build(StylePresets.NATURAL, StyleParams())
        assertTrue(highKey[128] > natural[128])
    }

    @Test
    fun `暗调在暗部更低`() {
        val low = ToneCurve.build(StylePresets.LOW_KEY, StyleParams(presetId = StylePresets.LOW_KEY.id))
        val natural = ToneCurve.build(StylePresets.NATURAL, StyleParams(presetId = StylePresets.NATURAL.id))
        val darkIndex = (0.2f * 255).toInt()
        assertTrue(low[darkIndex] < natural[darkIndex])
    }

    @Test
    fun `明暗枢轴在中间调起作用`() {
        val neutral = ToneCurve.build(flat, StyleParams(tone = 0f))
        val lifted = ToneCurve.build(flat, StyleParams(tone = 0.6f))
        val flattened = ToneCurve.build(flat, StyleParams(tone = -0.6f))
        val midIndex = 128
        assertTrue(lifted[midIndex] > neutral[midIndex])
        assertTrue(flattened[midIndex] < neutral[midIndex])
    }

    @Test
    fun `输出始终在 0 到 1 之间`() {
        for (preset in StylePresets.ALL) {
            val lut = ToneCurve.build(preset, StyleParams(presetId = preset.id, tone = 1f))
            assertTrue(lut.first() >= 0f)
            assertTrue(lut.last() <= 1f)
        }
    }
}

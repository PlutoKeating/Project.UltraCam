package com.ultracam.app.core.render

import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.StyleParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ultra HDR 双产物策略的纯 JVM 契约：
 * - 原片字节永不重写，风格/水印/镜像只作用于 SDR 处理版；
 * - 没有增益图时按普通 JPEG 处理并明确提示；
 * - RAW 与 HDR 同快门互斥，并发 JPEG_R 只有 VERIFIED 才开放。
 */
class HdrOutputPolicyTest {

    private val gainMap = HdrInspection(
        hasGainMap = true,
        width = 4000,
        height = 3000,
        gainMapWidth = 1000,
        gainMapHeight = 750,
    )

    @Test
    fun `有增益图时保留原片并标记增益图已保留`() {
        val plan = HdrOutputPolicy.plan(
            inspection = gainMap,
            style = StyleParams.NEUTRAL,
            mirrorFront = true,
            watermarkText = null,
        )
        assertTrue("有增益图必须保留 HDR 原片", plan.keepHdrOriginal)
        assertTrue("Ultra HDR 路径必须产出 SDR 处理版", plan.produceSdr)
        assertEquals(HdrOutputNote.GAIN_MAP_PRESERVED, plan.note)
    }

    @Test
    fun `没有增益图时按普通 JPEG 处理并明确提示`() {
        val plan = HdrOutputPolicy.plan(
            inspection = HdrInspection(hasGainMap = false),
            style = StyleParams.NEUTRAL,
            mirrorFront = true,
            watermarkText = null,
        )
        assertFalse("没有增益图就不再产生第二条 HDR 原片记录", plan.keepHdrOriginal)
        assertTrue("普通 JPEG 仍然产出处理后的成片", plan.produceSdr)
        assertEquals(HdrOutputNote.NO_GAIN_MAP, plan.note)
    }

    @Test
    fun `镜像设置只作用于 SDR 处理版`() {
        for (mirror in listOf(true, false)) {
            val plan = HdrOutputPolicy.plan(gainMap, StyleParams.NEUTRAL, mirror, null)
            assertEquals("SDR 处理版沿用镜像设置", mirror, plan.sdrMirrorFront)
            assertTrue("原片在任何镜像设置下都必须原样保留", plan.keepHdrOriginal)
        }
    }

    @Test
    fun `风格与水印只作用于 SDR 处理版`() {
        val style = StyleParams().copy(warmth = 0.4f, intensity = 0.5f)
        val plan = HdrOutputPolicy.plan(gainMap, style, mirrorFront = true, watermarkText = "  UltraCam  ")
        assertEquals("SDR 处理版使用清洗后的风格参数", style.sanitized(), plan.sdrStyle)
        assertEquals("SDR 处理版使用去除首尾空白的水印", "UltraCam", plan.sdrWatermark)
        assertTrue("水印与风格不得以任何方式改写原片", plan.keepHdrOriginal)
    }

    @Test
    fun `空白水印不写入 SDR 处理版`() {
        val plan = HdrOutputPolicy.plan(gainMap, StyleParams.NEUTRAL, true, "   ")
        assertNull(plan.sdrWatermark)
    }

    @Test
    fun `RAW 与 HDR 同快门互斥`() {
        assertEquals(
            HdrGate.Blocked(HdrGateReason.RAW_HDR_EXCLUSIVE),
            HdrOutputPolicy.gate(
                mode = CaptureMode.SINGLE_BACK,
                hdrRequested = true,
                rawRequestedThisShutter = true,
                capability = CapabilityLevel.VERIFIED,
            ),
        )
    }

    @Test
    fun `并发 HDR 只有 VERIFIED 才开放`() {
        for (level in listOf(CapabilityLevel.DECLARED, CapabilityLevel.UNVERIFIED)) {
            assertEquals(
                "并发 $level 不能开放 JPEG_R",
                HdrGate.Blocked(HdrGateReason.CONCURRENT_UNVERIFIED),
                HdrOutputPolicy.gate(CaptureMode.CONCURRENT, true, false, level),
            )
        }
        assertEquals(
            "并发精确查询通过后才允许 JPEG_R",
            HdrGate.Allowed,
            HdrOutputPolicy.gate(CaptureMode.CONCURRENT, true, false, CapabilityLevel.VERIFIED),
        )
    }

    @Test
    fun `单摄与顺序 HDR 只需声明`() {
        for (mode in listOf(CaptureMode.SINGLE_BACK, CaptureMode.SEQUENTIAL)) {
            assertEquals(
                "$mode 的 JPEG_R 只需 HAL 声明",
                HdrGate.Allowed,
                HdrOutputPolicy.gate(mode, true, false, CapabilityLevel.DECLARED),
            )
        }
        assertEquals(
            "没有 JPEG_R 输出尺寸时必须拒绝",
            HdrGate.Blocked(HdrGateReason.FORMAT_UNSUPPORTED),
            HdrOutputPolicy.gate(
                CaptureMode.SINGLE_BACK,
                true,
                false,
                CapabilityLevel.UNSUPPORTED,
            ),
        )
    }

    @Test
    fun `未开启 HDR 时不干预普通快门`() {
        assertEquals(
            HdrGate.NotRequested,
            HdrOutputPolicy.gate(
                mode = CaptureMode.SINGLE_BACK,
                hdrRequested = false,
                rawRequestedThisShutter = true,
                capability = CapabilityLevel.DECLARED,
            ),
        )
    }
}

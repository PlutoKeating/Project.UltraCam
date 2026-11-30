package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CapabilityReason
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.FormatCapability
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCameraTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RAW 入口的模式裁决。并发双 RAW 只在精确门控为 VERIFIED 时才能开放；
 * 本实现不提供并发采集，双路走明确标注的顺序路径，因此
 * [RawCaptureMode] 里没有 CONCURRENT 这一档，结构上无法绕过矩阵。
 */
class RawCapturePlannerTest {

    private val back = RawCameraTarget("0", LensRole.BACK)
    private val front = RawCameraTarget("1", LensRole.FRONT)

    @Test
    fun `后置未声明 RAW 时没有可用 RAW 计划`() {
        val plan = RawCapturePlanner.plan(
            capabilities(CapabilityLevel.UNSUPPORTED, CapabilityReason.RAW_SIZES_MISSING),
            dualCaptureEnabled = true,
        )
        assertNull(plan)
    }

    @Test
    fun `没有并发组合时只做单后置 RAW`() {
        val plan = RawCapturePlanner.plan(
            capabilities(CapabilityLevel.DECLARED, CapabilityReason.RAW_SINGLE_NO_PAIR, pair = null),
            dualCaptureEnabled = true,
        )
        assertEquals(RawCaptureMode.SINGLE_BACK, plan?.mode)
        assertEquals(listOf(back), plan?.targets)
    }

    @Test
    fun `前置未声明 RAW 时只做单后置 RAW`() {
        val plan = RawCapturePlanner.plan(
            capabilities(
                CapabilityLevel.DECLARED,
                CapabilityReason.RAW_SINGLE_FRONT_MISSING,
                pair = pair(),
            ),
            dualCaptureEnabled = true,
        )
        assertEquals(RawCaptureMode.SINGLE_BACK, plan?.mode)
        assertEquals(listOf(back), plan?.targets)
    }

    @Test
    fun `并发 RAW 待验证时走顺序双 RAW 而不是并发`() {
        val plan = RawCapturePlanner.plan(
            capabilities(
                CapabilityLevel.UNVERIFIED,
                CapabilityReason.QUERY_NEEDS_API_35,
                pair = pair(),
            ),
            dualCaptureEnabled = true,
        )
        assertEquals(RawCaptureMode.SEQUENTIAL_DUAL, plan?.mode)
        assertEquals(listOf(back, front), plan?.targets)
    }

    @Test
    fun `并发 RAW 已精确验证时仍然使用顺序采集`() {
        val plan = RawCapturePlanner.plan(
            capabilities(
                CapabilityLevel.VERIFIED,
                CapabilityReason.QUERY_VERIFIED,
                pair = pair(),
            ),
            dualCaptureEnabled = true,
        )
        assertEquals(RawCaptureMode.SEQUENTIAL_DUAL, plan?.mode)
        assertTrue("顺序双 RAW 必须按后置、前置顺序采集", plan!!.targets.map { it.role } == listOf(LensRole.BACK, LensRole.FRONT))
    }

    @Test
    fun `关闭双摄后 RAW 退回单后置`() {
        val plan = RawCapturePlanner.plan(
            capabilities(
                CapabilityLevel.VERIFIED,
                CapabilityReason.QUERY_VERIFIED,
                pair = pair(),
            ),
            dualCaptureEnabled = false,
        )
        assertEquals(RawCaptureMode.SINGLE_BACK, plan?.mode)
        assertEquals(listOf(back), plan?.targets)
    }

    private fun capabilities(
        level: CapabilityLevel,
        reason: CapabilityReason,
        pair: ConcurrentPair? = pair(),
    ): CameraCapabilities = CameraCapabilities(
        hasBack = true,
        hasFront = true,
        concurrentPair = pair,
        supportsRealtimeEffect = true,
        supportsUltraHdr = false,
        supportsRaw = level != CapabilityLevel.UNSUPPORTED,
        supportsHeif = false,
        cameras = listOf(
            CameraSummary(
                cameraId = "0",
                lensFacing = "BACK",
                maxJpegSize = ImageSize(4000, 3000),
                focalLengthsMm = listOf(4.5f),
                hardwareLevel = "FULL",
            ),
            CameraSummary(
                cameraId = "1",
                lensFacing = "FRONT",
                maxJpegSize = ImageSize(3000, 4000),
                focalLengthsMm = listOf(2.5f),
                hardwareLevel = "FULL",
            ),
        ),
        formats = mapOf(CaptureFormat.RAW to FormatCapability(level, reason.name)),
    )

    private fun pair(): ConcurrentPair = ConcurrentPair(
        backId = "0",
        frontId = "1",
        backMaxJpeg = ImageSize(4000, 3000),
        frontMaxJpeg = ImageSize(3000, 4000),
    )
}

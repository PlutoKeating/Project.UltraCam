package com.ultracam.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureResolutionPolicyTest {

    private val backSummary = CameraSummary(
        cameraId = "0",
        lensFacing = "BACK",
        maxJpegSize = ImageSize(4000, 3000),
        focalLengthsMm = listOf(24f),
        hardwareLevel = "LIMITED",
    )

    private val frontSummary = CameraSummary(
        cameraId = "1",
        lensFacing = "FRONT",
        maxJpegSize = ImageSize(2560, 1440),
        focalLengthsMm = listOf(26f),
        hardwareLevel = "LIMITED",
    )

    private fun resolve(
        mode: CaptureMode,
        pair: ConcurrentPair? = null,
        cameras: List<CameraSummary> = listOf(backSummary, frontSummary),
    ): CaptureResolution = CaptureResolutionPolicy.resolve(mode, pair, cameras)

    @Test
    fun `并发 pair 小于平台上限时按 pair 的真实尺寸`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(1280, 960),
            frontMaxJpeg = ImageSize(640, 480),
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1280, 960), resolution.back)
        assertEquals(ImageSize(640, 480), resolution.front)
    }

    @Test
    fun `并发 pair 大于平台上限时夹到 1920x1440`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize(2560, 1440),
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertEquals(ImageSize(1920, 1440), resolution.front)
    }

    @Test
    fun `并发每路都绝不超过自己的 pair 上限`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize(1280, 720),
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertEquals(ImageSize(1280, 720), resolution.front)
        assertTrue(resolution.back.width <= pair.backMaxJpeg.width)
        assertTrue(resolution.back.height <= pair.backMaxJpeg.height)
        assertTrue(resolution.front!!.width <= pair.frontMaxJpeg.width)
        assertTrue(resolution.front!!.height <= pair.frontMaxJpeg.height)
    }

    @Test
    fun `单摄按后置传感器上限申请，不再固定 1920x1440`() {
        val resolution = resolve(CaptureMode.SINGLE_BACK)

        assertEquals(ImageSize(4000, 3000), resolution.back)
        assertNull(resolution.front)
    }

    @Test
    fun `顺序拍摄两路各自取传感器上限`() {
        val resolution = resolve(CaptureMode.SEQUENTIAL)

        assertEquals(ImageSize(4000, 3000), resolution.back)
        assertEquals(ImageSize(2560, 1440), resolution.front)
        assertEquals(ImageSize(4000, 3000), resolution.forRole(LensRole.BACK))
        assertEquals(ImageSize(2560, 1440), resolution.forRole(LensRole.FRONT))
    }

    @Test
    fun `缺 CameraSummary 时回退到 1920x1440`() {
        val resolution = resolve(CaptureMode.SINGLE_BACK, cameras = emptyList())

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertNull(resolution.front)
    }

    @Test
    fun `缺前置摘要时顺序拍摄前置目标回退到平台上限`() {
        val resolution = resolve(CaptureMode.SEQUENTIAL, cameras = listOf(backSummary))

        assertEquals(ImageSize(4000, 3000), resolution.back)
        assertNull(resolution.front)
        assertEquals(CaptureResolutionPolicy.FALLBACK, resolution.forRole(LensRole.FRONT))
    }

    @Test
    fun `无效摘要按缺失处理`() {
        val unknown = backSummary.copy(maxJpegSize = ImageSize.UNKNOWN)

        val resolution = resolve(CaptureMode.SINGLE_BACK, cameras = listOf(unknown))

        assertEquals(ImageSize(1920, 1440), resolution.back)
    }

    @Test
    fun `并发缺 pair 时回退到平台上限`() {
        val resolution = resolve(CaptureMode.CONCURRENT, pair = null)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertNull(resolution.front)
    }
}

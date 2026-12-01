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
        backId: String? = null,
        frontId: String? = null,
    ): CaptureResolution = CaptureResolutionPolicy.resolve(mode, pair, cameras, backId, frontId)

    @Test
    fun `并发 4比3 pair 按 1920x1440 申请`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize(1600, 1200),
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertEquals("能完整落在框内的 pair 尺寸不缩小", ImageSize(1600, 1200), resolution.front)
        assertEquals(CaptureAspect.RATIO_4_3, resolution.aspectForRole(LensRole.BACK))
        assertEquals(CaptureAspect.RATIO_4_3, resolution.aspectForRole(LensRole.FRONT))
    }

    @Test
    fun `并发 16比9 pair 按比例缩到 1920x1080 而不是 1920x1440`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(2560, 1440),
            frontMaxJpeg = ImageSize(1920, 1080),
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1920, 1080), resolution.back)
        assertEquals(ImageSize(1920, 1080), resolution.front)
        assertEquals(CaptureAspect.RATIO_16_9, resolution.aspectForRole(LensRole.BACK))
        assertEquals(CaptureAspect.RATIO_16_9, resolution.aspectForRole(LensRole.FRONT))
    }

    @Test
    fun `并发混合画幅各自保留比例`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize(2560, 1440),
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertEquals(ImageSize(1920, 1080), resolution.front)
        assertEquals(4f / 3f, resolution.back.aspect, 0.001f)
        assertEquals(16f / 9f, resolution.front!!.aspect, 0.001f)
        assertEquals(
            CaptureAspect.RATIO_4_3,
            CaptureResolutionPolicy.standardAspectFor(resolution.back),
        )
        assertEquals(
            CaptureAspect.RATIO_16_9,
            CaptureResolutionPolicy.standardAspectFor(resolution.front!!),
        )
    }

    @Test
    fun `并发小尺寸 pair 不放大`() {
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
        assertTrue(resolution.back.width <= CaptureResolutionPolicy.CONCURRENT_MAX_WIDTH)
        assertTrue(resolution.back.height <= CaptureResolutionPolicy.CONCURRENT_MAX_HEIGHT)
    }

    @Test
    fun `单摄按后置传感器上限申请，不再固定 1920x1440`() {
        val resolution = resolve(CaptureMode.SINGLE_BACK)

        assertEquals(ImageSize(4000, 3000), resolution.back)
        assertNull(resolution.front)
        assertEquals(ImageSize(4000, 3000), resolution.forRole(LensRole.BACK))
    }

    @Test
    fun `顺序拍摄两路各自取传感器上限`() {
        val resolution = resolve(CaptureMode.SEQUENTIAL)

        assertEquals(ImageSize(4000, 3000), resolution.back)
        assertEquals(ImageSize(2560, 1440), resolution.front)
        assertEquals(ImageSize(4000, 3000), resolution.forRole(LensRole.BACK))
        assertEquals(ImageSize(2560, 1440), resolution.forRole(LensRole.FRONT))
        assertEquals(CaptureAspect.RATIO_16_9, resolution.aspectForRole(LensRole.FRONT))
    }

    @Test
    fun `顺序缺前置摘要时仍保留前置流并回退到平台上限`() {
        val resolution = resolve(CaptureMode.SEQUENTIAL, cameras = listOf(backSummary))

        assertEquals(ImageSize(4000, 3000), resolution.back)
        assertEquals(CaptureResolutionPolicy.FALLBACK, resolution.front)
        assertEquals(CaptureResolutionPolicy.FALLBACK, resolution.forRole(LensRole.FRONT))
    }

    @Test
    fun `并发前置尺寸无效时仍保留前置流并回退到平台上限`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize.UNKNOWN,
        )

        val resolution = resolve(CaptureMode.CONCURRENT, pair)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertEquals(CaptureResolutionPolicy.FALLBACK, resolution.front)
    }

    @Test
    fun `缺 CameraSummary 时回退到 1920x1440`() {
        val resolution = resolve(CaptureMode.SINGLE_BACK, cameras = emptyList())

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertNull(resolution.front)
    }

    @Test
    fun `无效摘要按缺失处理`() {
        val unknown = backSummary.copy(maxJpegSize = ImageSize.UNKNOWN)

        val resolution = resolve(CaptureMode.SINGLE_BACK, cameras = listOf(unknown))

        assertEquals(ImageSize(1920, 1440), resolution.back)
    }

    @Test
    fun `并发缺 pair 时两路都回退到平台上限`() {
        val resolution = resolve(CaptureMode.CONCURRENT, pair = null)

        assertEquals(ImageSize(1920, 1440), resolution.back)
        assertEquals(CaptureResolutionPolicy.FALLBACK, resolution.front)
    }

    @Test
    fun `多后置时按真实绑定 ID 而不是 facing 顺序选摘要`() {
        val wide = backSummary
        val tele = backSummary.copy(
            cameraId = "2",
            maxJpegSize = ImageSize(3840, 2880),
        )
        val cameras = listOf(wide, tele)

        assertEquals(
            ImageSize(3840, 2880),
            resolve(CaptureMode.SINGLE_BACK, cameras = cameras, backId = "2").back,
        )
        assertEquals(
            ImageSize(4000, 3000),
            resolve(CaptureMode.SINGLE_BACK, cameras = cameras, backId = "0").back,
        )
        assertEquals(
            "缺少绑定 ID 时才退回首台后置",
            ImageSize(4000, 3000),
            resolve(CaptureMode.SINGLE_BACK, cameras = cameras).back,
        )
    }

    @Test
    fun `标准画幅按长边比取最近的 4比3 或 16比9`() {
        assertEquals(
            CaptureAspect.RATIO_4_3,
            CaptureResolutionPolicy.standardAspectFor(ImageSize(1920, 1440)),
        )
        assertEquals(
            CaptureAspect.RATIO_16_9,
            CaptureResolutionPolicy.standardAspectFor(ImageSize(1920, 1080)),
        )
        assertEquals(
            "竖拍尺寸也按长边比判断",
            CaptureAspect.RATIO_16_9,
            CaptureResolutionPolicy.standardAspectFor(ImageSize(1080, 1920)),
        )
        assertEquals(
            "1比1 取最近的 4比3",
            CaptureAspect.RATIO_4_3,
            CaptureResolutionPolicy.standardAspectFor(ImageSize(1440, 1440)),
        )
        assertEquals(
            "3比2 取更近的 4比3",
            CaptureAspect.RATIO_4_3,
            CaptureResolutionPolicy.standardAspectFor(ImageSize(1920, 1280)),
        )
    }
}

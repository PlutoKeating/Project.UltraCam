package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureModeNegotiatorTest {

    private fun capabilities(
        hasBack: Boolean = true,
        hasFront: Boolean = true,
        pair: ConcurrentPair? = null,
    ) = CameraCapabilities(
        hasBack = hasBack,
        hasFront = hasFront,
        concurrentPair = pair,
        supportsRealtimeEffect = true,
        supportsUltraHdr = false,
        supportsRaw = false,
        supportsHeif = true,
        cameras = emptyList(),
    )

    private val pair = ConcurrentPair(
        backId = "0",
        frontId = "1",
        backMaxJpeg = ImageSize(1920, 1440),
        frontMaxJpeg = ImageSize(1280, 960),
    )

    @Test
    fun `支持并发时用双摄`() {
        val result = CaptureModeNegotiator.negotiate(capabilities(pair = pair), dualEnabled = true)
        assertEquals(CaptureMode.CONCURRENT, result.mode)
        assertEquals(CaptureHint.DUAL_READY, result.hint)
        assertFalse(result.degradedFromConcurrent)
    }

    @Test
    fun `不支持并发但有前置时降到顺序拍摄并说明`() {
        val result = CaptureModeNegotiator.negotiate(capabilities(pair = null), dualEnabled = true)
        assertEquals(CaptureMode.SEQUENTIAL, result.mode)
        assertEquals(CaptureHint.SEQUENTIAL, result.hint)
        assertTrue(result.degradedFromConcurrent)
    }

    @Test
    fun `用户关闭双摄时使用单后置`() {
        val result = CaptureModeNegotiator.negotiate(capabilities(pair = pair), dualEnabled = false)
        assertEquals(CaptureMode.SINGLE_BACK, result.mode)
        assertEquals(CaptureHint.SINGLE_ONLY, result.hint)
        assertFalse(result.degradedFromConcurrent)
    }

    @Test
    fun `没有前置时只能单摄`() {
        val result = CaptureModeNegotiator.negotiate(
            capabilities(hasFront = false, pair = null),
            dualEnabled = true,
        )
        assertEquals(CaptureMode.SINGLE_BACK, result.mode)
        assertEquals(CaptureHint.SINGLE_ONLY, result.hint)
    }

    @Test
    fun `没有相机时给出明确提示`() {
        val result = CaptureModeNegotiator.negotiate(
            capabilities(hasBack = false, hasFront = false),
            dualEnabled = true,
        )
        assertEquals(CaptureHint.NO_CAMERA, result.hint)
    }
}

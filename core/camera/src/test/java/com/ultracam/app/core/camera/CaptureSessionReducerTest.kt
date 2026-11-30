package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.Negotiation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSessionReducerTest {

    private val pair = ConcurrentPair(
        backId = "2",
        frontId = "7",
        backMaxJpeg = ImageSize(1920, 1440),
        frontMaxJpeg = ImageSize(1280, 960),
    )

    private fun capabilities(
        hasBack: Boolean = true,
        hasFront: Boolean = true,
        pair: ConcurrentPair? = this.pair,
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

    private fun state(
        mode: CaptureMode = CaptureMode.CONCURRENT,
        hint: CaptureHint = CaptureHint.DUAL_READY,
        video: Boolean = false,
    ) = CaptureSessionState(
        negotiation = Negotiation(mode, hint, degradedFromConcurrent = false),
        videoMode = video,
    )

    @Test
    fun `关闭双摄后用单后置且不允许双摄录像`() {
        val result = CaptureSessionReducer.negotiate(state(), capabilities(), dualEnabled = false)
        assertEquals(CaptureMode.SINGLE_BACK, result.mode)
        assertEquals(CaptureHint.SINGLE_ONLY, result.hint)
        assertFalse(result.dualVideoAllowed)
        assertFalse(result.runtimeDegraded)
    }

    @Test
    fun `照片并发绑定失败降为顺序拍摄`() {
        val result = CaptureSessionReducer.degrade(state(), DegradeReason.BIND_FAILED, capabilities())
        assertEquals(CaptureMode.SEQUENTIAL, result.mode)
        assertEquals(CaptureHint.SEQUENTIAL, result.hint)
        assertTrue(result.negotiation.degradedFromConcurrent)
        assertTrue(result.runtimeDegraded)
        assertEquals(DegradeReason.BIND_FAILED, result.degradedReason)
    }

    @Test
    fun `视频并发绑定失败降为单后置`() {
        val result = CaptureSessionReducer.degrade(
            state(video = true),
            DegradeReason.CAMERA_DEVICE_ERROR,
            capabilities(),
        )
        assertEquals(CaptureMode.SINGLE_BACK, result.mode)
        assertFalse(result.dualVideoAllowed)
        assertTrue(result.runtimeDegraded)
    }

    @Test
    fun `无前置相机时降为单后置`() {
        val result = CaptureSessionReducer.degrade(
            state(),
            DegradeReason.CAMERA_DEVICE_ERROR,
            capabilities(hasFront = false, pair = null),
        )
        assertEquals(CaptureMode.SINGLE_BACK, result.mode)
        assertEquals(CaptureHint.SINGLE_ONLY, result.hint)
    }

    @Test
    fun `看门狗降级后再次协商保持降级`() {
        val degraded = CaptureSessionReducer.degrade(
            state(),
            DegradeReason.PROVIDER_RESTART,
            capabilities(),
        )
        val again = CaptureSessionReducer.negotiate(degraded, capabilities(), dualEnabled = true)
        assertEquals(CaptureMode.SEQUENTIAL, again.mode)
        assertTrue(again.runtimeDegraded)
        assertTrue(again.negotiation.degradedFromConcurrent)
        assertEquals(DegradeReason.PROVIDER_RESTART, again.degradedReason)
    }

    @Test
    fun `视频模式不允许双摄时仍可用单后置录像`() {
        val result = CaptureSessionReducer.negotiate(
            state(video = true),
            capabilities(hasFront = false, pair = null),
            dualEnabled = true,
        )
        assertTrue(result.videoMode)
        assertEquals(CaptureMode.SINGLE_BACK, result.mode)
        assertFalse(result.dualVideoAllowed)
    }

    @Test
    fun `切回照片时按持久降级恢复正确回退`() {
        val degradedVideo = CaptureSessionReducer.degrade(
            state(video = true),
            DegradeReason.CAMERA_DEVICE_ERROR,
            capabilities(),
        )
        val photo = CaptureSessionReducer.setVideoMode(
            degradedVideo,
            enabled = false,
            capabilities = capabilities(),
            dualEnabled = true,
        )
        assertEquals(CaptureMode.SEQUENTIAL, photo.mode)
        assertTrue(photo.runtimeDegraded)
        assertFalse(photo.videoMode)
        assertFalse(photo.dualVideoAllowed)
    }

    @Test
    fun `未降级时切到视频仍允许双摄录像`() {
        val video = CaptureSessionReducer.setVideoMode(
            state(),
            enabled = true,
            capabilities = capabilities(),
            dualEnabled = true,
        )
        assertTrue(video.dualVideoAllowed)
        assertFalse(video.runtimeDegraded)
    }
}

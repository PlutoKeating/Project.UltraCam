package com.ultracam.app.core.camera

import com.ultracam.app.core.model.DegradeReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchdogPolicyTest {

    @Test
    fun `多相机中任一关闭且带原因才降级`() {
        val states = listOf(
            WatchdogCameraState(closed = false, reason = null),
            WatchdogCameraState(closed = true, reason = DegradeReason.CAMERA_DEVICE_ERROR),
        )
        assertEquals(DegradeReason.CAMERA_DEVICE_ERROR, WatchdogPolicy.reasonFor(states))
    }

    @Test
    fun `全部正常时不降级`() {
        val states = listOf(
            WatchdogCameraState(closed = false, reason = null),
            WatchdogCameraState(closed = false, reason = DegradeReason.BIND_FAILED),
        )
        assertNull(WatchdogPolicy.reasonFor(states))
    }

    @Test
    fun `关闭但没有原因时不降级`() {
        assertNull(
            WatchdogPolicy.reasonFor(listOf(WatchdogCameraState(closed = true, reason = null))),
        )
    }

    @Test
    fun `多个故障取首个原因`() {
        val states = listOf(
            WatchdogCameraState(closed = true, reason = DegradeReason.PROVIDER_RESTART),
            WatchdogCameraState(closed = true, reason = DegradeReason.BIND_FAILED),
        )
        assertEquals(DegradeReason.PROVIDER_RESTART, WatchdogPolicy.reasonFor(states))
    }
}

package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CapabilityCachePolicyTest {

    private fun capabilities(error: String? = null) = CameraCapabilities.EMPTY.copy(probeError = error)

    @Test
    fun `failed result is not cached`() {
        val policy = CapabilityCachePolicy()

        policy.record(capabilities(error = "camera service busy"))

        assertNull(policy.cached())
    }

    @Test
    fun `successful result is cached until invalidated`() {
        val policy = CapabilityCachePolicy()
        val success = capabilities()

        assertSame(success, policy.record(success))
        assertSame(success, policy.cached())

        policy.invalidate()
        assertNull(policy.cached())
    }

    @Test
    fun `refresh after failure re-probes and then caches success`() = runTest {
        val policy = CapabilityCachePolicy()
        val probe = object : CameraCapabilityProbe {
            var attempts = 0
            var result = capabilities(error = "camera service busy")

            override suspend fun probe(): CameraCapabilities {
                policy.cached()?.let { return it }
                attempts++
                return policy.record(result)
            }

            override suspend fun refresh(): CameraCapabilities {
                policy.invalidate()
                return probe()
            }
        }

        assertEquals("camera service busy", probe.probe().probeError)
        assertEquals(1, probe.attempts)

        // 失败不缓存：下一次 probe 必须重新探测。
        assertEquals("camera service busy", probe.probe().probeError)
        assertEquals(2, probe.attempts)

        probe.result = capabilities()
        assertNull(probe.refresh().probeError)
        assertEquals(3, probe.attempts)

        // 成功进入缓存：再 probe 不再触发探测。
        probe.probe()
        assertEquals(3, probe.attempts)
    }
}

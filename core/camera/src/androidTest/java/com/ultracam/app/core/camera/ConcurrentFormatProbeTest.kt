package com.ultracam.app.core.camera

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 并发格式矩阵的仪器测试。
 *
 * 查询使用实际并发 ID 和两个 SessionConfiguration。没有并发组合不声称验证。
 */
@RunWith(AndroidJUnit4::class)
class ConcurrentFormatProbeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun resetRegistryBefore() {
        ConcurrentVerificationRegistry.reset()
    }

    @After
    fun resetRegistryAfter() {
        ConcurrentVerificationRegistry.reset()
    }

    private fun probeCapabilities(): CameraCapabilities = runBlocking {
        CameraXCapabilityProbe(context, CameraSession(context)).probe()
    }

    @Test
    fun declaredConcurrentSizesAreReadableAndApi33DoesNotAdvertiseJpegR() {
        val capabilities = probeCapabilities()
        val pair = capabilities.concurrentPair
        if (pair == null) {
            // 没有并发组合时唯一可验证的事实：不能声称并发已验证。
            assertTrue("没有并发组合时不得声称已验证", !capabilities.concurrentVerified)
            return
        }

        assertTrue("后置并发尺寸必须有效", pair.backMaxJpeg.isValid)
        assertTrue("前置并发尺寸必须有效", pair.frontMaxJpeg.isValid)
        assertTrue("并发组合的后置 ID 必须出现在相机列表", capabilities.cameras.any { it.cameraId == pair.backId })
        assertTrue("并发组合的前置 ID 必须出现在相机列表", capabilities.cameras.any { it.cameraId == pair.frontId })

        if (Build.VERSION.SDK_INT < 34) {
            assertEquals(CapabilityLevel.UNSUPPORTED, capabilities.formatCapability(CaptureFormat.ULTRA_HDR).level)
        }
    }

    @Test
    fun ultraHdrRolesFollowThePerCameraDeclaration() {
        assumeTrue(
            "JPEG_R 只在 API 34+ 可用",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )
        val capabilities = probeCapabilities()
        if (capabilities.supportsUltraHdr) {
            assertTrue(
                "后置声明 JPEG_R 时角色集合必须包含 BACK",
                LensRole.BACK in capabilities.ultraHdrRoles,
            )
        } else {
            assertFalse(
                "后置没有 JPEG_R 时不得声称 BACK 支持 HDR",
                LensRole.BACK in capabilities.ultraHdrRoles,
            )
        }
        if (!capabilities.hasFront) {
            assertFalse(
                "没有前置相机时不得声称 FRONT 支持 HDR",
                LensRole.FRONT in capabilities.ultraHdrRoles,
            )
        }
    }

    @Test
    fun exactSessionQueryIsOnlyClaimedWhenTheDeviceProvidesIt() {
        val capabilities = probeCapabilities()
        val pair = capabilities.concurrentPair
        assumeTrue("本机没有前后并发组合，跳过精确查询", pair != null)

        val probe = ConcurrentFormatProbe(context)
        assumeTrue("Camera2 没有提供这对真实 ID", probe.queryAvailable(pair!!))

        val result = probe.query(pair, capabilities.concurrentJpegSize ?: ImageSize(1920, 1440))
        assertTrue("整对查询应返回格式结论", result.available)
        assertEquals(result.raw == true, capabilities.formatCapability(CaptureFormat.RAW).level == CapabilityLevel.VERIFIED)
        assertEquals(result.ultraHdr == true, capabilities.formatCapability(CaptureFormat.ULTRA_HDR).level == CapabilityLevel.VERIFIED)
    }
}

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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 并发格式矩阵的仪器测试。
 *
 * 模拟器（API 34）只能验证：声明的并发尺寸真实可读，且并发 RAW/JPEG_R
 * 在无法精确查询时保持 UNVERIFIED。API 35+ 的精确会话查询需要真机
 * 提供 `INFO_SESSION_CONFIGURATION_QUERY_VERSION`，否则用 Assume 跳过并
 * 在测试报告中记录 skip，不把模拟器结果当成 HAL 结论。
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
    fun declaredConcurrentSizesAreReadableAndHighFormatsStayUnverifiedBelowApi35() {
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

        if (Build.VERSION.SDK_INT < CapabilityPolicy.SESSION_QUERY_MIN_SDK) {
            val raw = capabilities.formatCapability(CaptureFormat.RAW)
            if (raw.level != CapabilityLevel.UNSUPPORTED) {
                // 前置没有 RAW 时策略返回 DECLARED；唯一禁止的是“未精确查询就 VERIFIED”。
                assertNotEquals("API 33/34 的并发 RAW 不得为 VERIFIED", CapabilityLevel.VERIFIED, raw.level)
                assertNotNull("并发 RAW 必须带原因码", raw.reason)
            }
            val hdr = capabilities.formatCapability(CaptureFormat.ULTRA_HDR)
            if (hdr.level != CapabilityLevel.UNSUPPORTED) {
                assertNotEquals(
                    "API 33/34 的并发 JPEG_R 不得为 VERIFIED",
                    CapabilityLevel.VERIFIED,
                    hdr.level,
                )
                assertNotNull("并发 JPEG_R 必须带原因码", hdr.reason)
            }
            assertTrue("API 33/34 不允许声称并发已验证", !capabilities.concurrentVerified)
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
        assumeTrue(
            "精确会话查询只在 API 35+ 验证",
            Build.VERSION.SDK_INT >= CapabilityPolicy.SESSION_QUERY_MIN_SDK,
        )
        val capabilities = probeCapabilities()
        val pair = capabilities.concurrentPair
        assumeTrue("本机没有前后并发组合，跳过精确查询", pair != null)

        val probe = ConcurrentFormatProbe(context)
        assumeTrue("本机没有会话配置查询版本，跳过精确查询", probe.queryAvailable(pair!!))

        val result = probe.query(pair, capabilities.concurrentJpegSize ?: ImageSize(1920, 1440))
        assertTrue("精确查询应返回 JPEG 结论", result.available)

        if (capabilities.formatCapability(CaptureFormat.RAW).level == CapabilityLevel.VERIFIED) {
            assertEquals("RAW 标为 VERIFIED 时精确查询必须接受", true, result.raw)
        }
        if (capabilities.formatCapability(CaptureFormat.ULTRA_HDR).level == CapabilityLevel.VERIFIED) {
            assertEquals("JPEG_R 标为 VERIFIED 时精确查询必须接受", true, result.ultraHdr)
        }
    }
}

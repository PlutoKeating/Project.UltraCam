package com.ultracam.app.core.camera

import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CaptureAspect
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CaptureResolutionPolicy
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真实 [androidx.camera.core.resolutionselector.ResolutionSelector] 对象必须同时携带
 * 目标尺寸与画幅；只设 ResolutionStrategy 会被默认 4:3 过滤掉 16:9 目标。
 */
@RunWith(AndroidJUnit4::class)
class PhotoResolutionSelectorTest {

    @Test
    fun `16比9 目标同时携带 16比9 画幅`() {
        val selector = photoResolutionSelector(ImageSize(1920, 1080), CaptureAspect.RATIO_16_9)
        val resolution = requireNotNull(selector.resolutionStrategy)
        val aspect = requireNotNull(selector.aspectRatioStrategy)

        assertEquals(Size(1920, 1080), resolution.boundSize)
        assertEquals(
            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
            resolution.fallbackRule,
        )
        assertEquals(AspectRatio.RATIO_16_9, aspect.preferredAspectRatio)
    }

    @Test
    fun `4比3 目标同时携带 4比3 画幅`() {
        val selector = photoResolutionSelector(ImageSize(1920, 1440), CaptureAspect.RATIO_4_3)
        val resolution = requireNotNull(selector.resolutionStrategy)
        val aspect = requireNotNull(selector.aspectRatioStrategy)

        assertEquals(Size(1920, 1440), resolution.boundSize)
        assertEquals(AspectRatio.RATIO_4_3, aspect.preferredAspectRatio)
    }

    @Test
    fun `并发 16比9 策略结果驱动真实 selector`() {
        val pair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize(2560, 1440),
        )
        val resolution = CaptureResolutionPolicy.resolve(CaptureMode.CONCURRENT, pair, emptyList())
        val role = LensRole.FRONT
        val selector = photoResolutionSelector(
            resolution.forRole(role),
            resolution.aspectForRole(role),
        )

        assertEquals(Size(1920, 1080), requireNotNull(selector.resolutionStrategy).boundSize)
        assertEquals(
            AspectRatio.RATIO_16_9,
            requireNotNull(selector.aspectRatioStrategy).preferredAspectRatio,
        )
    }

    @Test
    fun `单摄传感器尺寸使用 closer 标准的 4比3 画幅`() {
        val resolution = CaptureResolutionPolicy.resolve(
            CaptureMode.SINGLE_BACK,
            null,
            listOf(
                CameraSummary(
                    cameraId = "0",
                    lensFacing = "BACK",
                    maxJpegSize = ImageSize(4000, 3000),
                    focalLengthsMm = listOf(24f),
                    hardwareLevel = "LIMITED",
                ),
            ),
        )
        val selector = photoResolutionSelector(
            resolution.forRole(LensRole.BACK),
            resolution.aspectForRole(LensRole.BACK),
        )

        assertEquals(Size(4000, 3000), requireNotNull(selector.resolutionStrategy).boundSize)
        assertEquals(
            AspectRatio.RATIO_4_3,
            requireNotNull(selector.aspectRatioStrategy).preferredAspectRatio,
        )
    }
}

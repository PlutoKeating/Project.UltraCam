package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraIds
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayoutPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CameraMappingTest {

    private fun pair(backId: String, frontId: String) = ConcurrentPair(
        backId = backId,
        frontId = frontId,
        backMaxJpeg = ImageSize(1920, 1440),
        frontMaxJpeg = ImageSize(1280, 960),
    )

    @Test
    fun `相机映射保留设备探测出的前后 ID`() {
        assertEquals(CameraIds(backId = "2", frontId = "7"), cameraIdsFor(pair("2", "7")))
    }

    @Test
    fun `空的后置 ID 无法绑定`() {
        assertThrows(IllegalArgumentException::class.java) { cameraIdsFor(pair("", "7")) }
    }

    @Test
    fun `空的前置 ID 无法绑定`() {
        assertThrows(IllegalArgumentException::class.java) { cameraIdsFor(pair("2", "")) }
    }

    @Test
    fun `未知的后置 ID 无法绑定`() {
        assertThrows(IllegalArgumentException::class.java) { cameraIdsFor(pair("unknown", "7")) }
    }

    @Test
    fun `未知的前置 ID 无法绑定`() {
        assertThrows(IllegalArgumentException::class.java) { cameraIdsFor(pair("2", "unknown")) }
    }

    @Test
    fun `相同的前后 ID 无法绑定`() {
        assertThrows(IllegalArgumentException::class.java) { cameraIdsFor(pair("7", "7")) }
    }

    @Test
    fun `默认视频布局按后置全屏前置画中画映射`() {
        assertEquals(
            VideoLayerRole.FULLSCREEN to VideoLayerRole.OVERLAY,
            videoLayerRoles(CompositeLayout.DEFAULT),
        )
    }

    @Test
    fun `前置为主时按后置画中画前置全屏映射`() {
        val layout = CompositeLayout.DEFAULT.copy(primaryIsBack = false)
        assertEquals(
            VideoLayerRole.OVERLAY to VideoLayerRole.FULLSCREEN,
            videoLayerRoles(layout),
        )
    }

    @Test
    fun `叠化视频布局保持后置全屏`() {
        val layout = CompositeLayout.DEFAULT.copy(preset = LayoutPreset.FULL_BLEND)
        assertEquals(
            VideoLayerRole.FULLSCREEN to VideoLayerRole.OVERLAY,
            videoLayerRoles(layout),
        )
    }

    @Test
    fun `叠化视频布局忽略前置为主`() {
        val layout = CompositeLayout.DEFAULT.copy(
            preset = LayoutPreset.FULL_BLEND,
            primaryIsBack = false,
        )
        assertEquals(
            VideoLayerRole.FULLSCREEN to VideoLayerRole.OVERLAY,
            videoLayerRoles(layout),
        )
    }
}

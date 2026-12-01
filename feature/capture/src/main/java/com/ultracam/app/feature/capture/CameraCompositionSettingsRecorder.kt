package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.model.CompositeLayout

/**
 * 生产实现：委托给挂起的 [CameraController.updateComposition]。
 *
 * 这是唯一 Android-bound 的实现文件；纯接口与 [videoLayoutSupported] 留在
 * `CompositionSettingsRecorder.kt`，可以被离线 JVM 工具单独编译。
 */
class CameraCompositionSettingsRecorder(
    private val controller: CameraController,
) : CompositionSettingsRecorder {
    override suspend fun record(layout: CompositeLayout) {
        controller.updateComposition(layout)
    }
}

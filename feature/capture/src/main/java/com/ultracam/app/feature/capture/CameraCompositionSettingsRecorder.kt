package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.model.CompositeLayout

/**
 * 生产实现：委托给挂起的 [CameraController.updateComposition]。
 *
 * 同一版式用于预览和录像。
 */
class CameraCompositionSettingsRecorder(
    private val controller: CameraController,
) : CompositionSettingsRecorder {
    override suspend fun record(layout: CompositeLayout) {
        controller.updateComposition(layout)
    }
}

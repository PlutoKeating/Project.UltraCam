package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset

/**
 * 视频合成设置的唯一提交端口。
 *
 * 生产实现直接更新 CameraX 的 `CompositionSettings`，测试用 fake 断言拖动、缩放与
 * 版式切换是否真的提交过。照片不走这个端口：照片是应用侧合成，版式只影响成片。
 */
interface CompositionSettingsRecorder {
    suspend fun record(layout: CompositeLayout)
}

/** 生产实现：委托给挂起的 [CameraController.updateComposition]。 */
class CameraCompositionSettingsRecorder(
    private val controller: CameraController,
) : CompositionSettingsRecorder {
    override suspend fun record(layout: CompositeLayout) {
        controller.updateComposition(layout)
    }
}

/**
 * CameraX 合成模式在当前实现里能真实表达的版式。
 *
 * 只有小窗与叠化能一一映射到 `CompositionSettings`；上下/左右分屏需要非等比裁切，
 * 当前合成模式做不到，界面必须给出文字说明而不是悄悄按小窗输出。
 */
fun videoLayoutSupported(preset: LayoutPreset): Boolean =
    preset == LayoutPreset.CORNER_PIP || preset == LayoutPreset.FULL_BLEND

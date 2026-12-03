package com.ultracam.app.feature.capture

import com.ultracam.app.core.model.CompositeLayout

/**
 * 视频合成设置的唯一提交端口。
 *
 * 生产实现直接更新 CameraX 的 `CompositionSettings`，测试用 fake 断言拖动、缩放与
 * 版式切换是否真的提交过。照片不走这个端口：照片是应用侧合成，版式只影响成片。
 */
interface CompositionSettingsRecorder {
    suspend fun record(layout: CompositeLayout)
}

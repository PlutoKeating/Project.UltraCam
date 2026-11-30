package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraIds
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.Negotiation

/** 视频合成层职责；Pair 中的顺序始终为 [LensRole.BACK]、[LensRole.FRONT] 对应的 config。 */
enum class VideoLayerRole { FULLSCREEN, OVERLAY }

fun cameraIdsFor(pair: ConcurrentPair): CameraIds {
    require(pair.backId.isNotBlank()) { "后置相机 ID 为空" }
    require(pair.frontId.isNotBlank()) { "前置相机 ID 为空" }
    require(pair.backId != "unknown" && pair.frontId != "unknown") { "相机 ID 无法转换" }
    require(pair.backId != pair.frontId) { "前后摄使用了相同相机 ID" }
    return CameraIds(pair.backId, pair.frontId)
}

fun videoLayerRoles(layout: CompositeLayout): Pair<VideoLayerRole, VideoLayerRole> =
    if (layout.primaryIsBack || layout.preset == LayoutPreset.FULL_BLEND) {
        VideoLayerRole.FULLSCREEN to VideoLayerRole.OVERLAY
    } else {
        VideoLayerRole.OVERLAY to VideoLayerRole.FULLSCREEN
    }

/**
 * 降级阶梯的唯一裁决点：
 * `双摄并发 → 顺序拍摄 → 单摄`。这里是纯函数，行为可被单元测试钉死。
 */
object CaptureModeNegotiator {

    fun negotiate(capabilities: CameraCapabilities, dualEnabled: Boolean): Negotiation {
        if (!capabilities.hasBack && !capabilities.hasFront) {
            return Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.NO_CAMERA, degradedFromConcurrent = dualEnabled)
        }
        if (!capabilities.hasBack) {
            return Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, degradedFromConcurrent = dualEnabled)
        }
        if (!dualEnabled) {
            return Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, degradedFromConcurrent = false)
        }
        if (capabilities.concurrentPair != null && capabilities.hasFront) {
            return Negotiation(CaptureMode.CONCURRENT, CaptureHint.DUAL_READY, degradedFromConcurrent = false)
        }
        if (capabilities.hasFront) {
            return Negotiation(CaptureMode.SEQUENTIAL, CaptureHint.SEQUENTIAL, degradedFromConcurrent = dualEnabled)
        }
        return Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, degradedFromConcurrent = dualEnabled)
    }
}

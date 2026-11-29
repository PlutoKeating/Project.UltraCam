package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.Negotiation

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
        if (dualEnabled && capabilities.concurrentPair != null && capabilities.hasFront) {
            return Negotiation(CaptureMode.CONCURRENT, CaptureHint.DUAL_READY, degradedFromConcurrent = false)
        }
        if (capabilities.hasFront) {
            return Negotiation(CaptureMode.SEQUENTIAL, CaptureHint.SEQUENTIAL, degradedFromConcurrent = dualEnabled)
        }
        return Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, degradedFromConcurrent = dualEnabled)
    }
}

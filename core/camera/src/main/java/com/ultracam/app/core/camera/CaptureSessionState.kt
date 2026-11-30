package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.Negotiation

/**
 * 一次取景会话的唯一有效状态。
 *
 * 模式与提示文案只从 [negotiation] 投影，避免页面状态与协商结果各存一份而漂移；
 * 运行时降级在整段会话内持续有效，不因为切换模式重新试探并发。
 */
data class CaptureSessionState(
    val negotiation: Negotiation,
    val videoMode: Boolean = false,
    val runtimeDegraded: Boolean = false,
    val degradedReason: DegradeReason? = null,
) {
    val mode: CaptureMode get() = negotiation.mode
    val hint: CaptureHint get() = negotiation.hint

    /** 只有真正拿到并发会话时才允许双摄合成录像。 */
    val dualVideoAllowed: Boolean get() = mode == CaptureMode.CONCURRENT && !runtimeDegraded
}

package com.ultracam.app.core.camera

import com.ultracam.app.core.model.DegradeReason

/** Android 层把 CameraState 转成这个纯数据后交给 [WatchdogPolicy] 裁决。 */
data class WatchdogCameraState(
    val closed: Boolean,
    val reason: DegradeReason?,
)

/** 只要有一个物理相机已关闭且带明确原因，就触发整段会话的降级。 */
object WatchdogPolicy {
    fun reasonFor(states: List<WatchdogCameraState>): DegradeReason? =
        states.firstOrNull { it.closed && it.reason != null }?.reason
}

package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCameraTarget

/** RAW 入口当前会执行的采集形态，界面必须如实标注。 */
enum class RawCaptureMode { SINGLE_BACK, SEQUENTIAL_DUAL }

data class RawCapturePlan(
    val mode: RawCaptureMode,
    val targets: List<RawCameraTarget>,
)

/**
 * RAW 目标裁决。这里的硬约束是：**不提供并发 RAW 形态**。
 *
 * 并发双 RAW 只有在 API 35+ 精确会话查询为 VERIFIED 时才允许开放；本实现不
 * 实现并发采集，双路统一走顺序路径，因此不存在“绕过能力矩阵的并发 RAW”分支。
 * 前置没有声明 RAW 时退回单后置，绝不猜测。
 */
object RawCapturePlanner {

    private const val UNKNOWN_CAMERA_ID = "unknown"
    private const val BACK_LABEL = "BACK"
    private const val FRONT_LABEL = "FRONT"

    /** `null` 表示默认后置没有声明 RAW，RAW 入口必须禁用。 */
    fun plan(capabilities: CameraCapabilities, dualCaptureEnabled: Boolean): RawCapturePlan? {
        if (!CapabilityPolicy.allowsSingleBackFormat(capabilities, CaptureFormat.RAW)) return null
        val raw = capabilities.formatCapability(CaptureFormat.RAW)

        val backId = capabilities.cameras
            .firstOrNull { it.lensFacing == BACK_LABEL }
            ?.cameraId
            ?.takeUnless { it.isBlank() || it == UNKNOWN_CAMERA_ID }
            ?: return null

        val single = RawCapturePlan(
            mode = RawCaptureMode.SINGLE_BACK,
            targets = listOf(RawCameraTarget(backId, LensRole.BACK)),
        )
        if (!dualCaptureEnabled) return single

        val pair = capabilities.concurrentPair ?: return single
        val frontDeclaresRaw = raw.level == CapabilityLevel.VERIFIED ||
            raw.level == CapabilityLevel.UNVERIFIED
        if (!frontDeclaresRaw) return single
        if (pair.frontId.isBlank() || pair.frontId == UNKNOWN_CAMERA_ID || pair.frontId == backId) {
            return single
        }

        return RawCapturePlan(
            mode = RawCaptureMode.SEQUENTIAL_DUAL,
            targets = listOf(
                RawCameraTarget(backId, LensRole.BACK),
                RawCameraTarget(pair.frontId, LensRole.FRONT),
            ),
        )
    }
}

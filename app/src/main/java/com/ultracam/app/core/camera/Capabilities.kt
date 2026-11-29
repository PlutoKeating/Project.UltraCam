package com.ultracam.app.core.camera

import com.ultracam.app.core.model.ImageSize

/** 一次取景实际使用的模式。 */
enum class CaptureMode {
    /** 前后摄同时出流，一次快门得到两张原图。 */
    CONCURRENT,

    /** 顺序拍摄：先拍主画面，引导用户翻转手机后再拍副画面。 */
    SEQUENTIAL,

    /** 只有后置可用（无前置或前置被占用）。 */
    SINGLE_BACK,
}

enum class LensRole { BACK, FRONT }

enum class DegradeReason { CAMERA_DEVICE_ERROR, PROVIDER_RESTART, FRAME_STALL, BIND_FAILED }

/** 取景框下沿那行状态文案的语义，界面据此选择具体措辞。 */
enum class CaptureHint { DUAL_READY, SEQUENTIAL, SINGLE_ONLY, NO_CAMERA }

data class CameraSummary(
    val cameraId: String,
    val lensFacing: String,
    val maxJpegSize: ImageSize,
    val focalLengthsMm: List<Float>,
    val hardwareLevel: String,
)

data class ConcurrentPair(
    val backId: String,
    val frontId: String,
    val backMaxJpeg: ImageSize,
    val frontMaxJpeg: ImageSize,
)

data class CameraCapabilities(
    val hasBack: Boolean,
    val hasFront: Boolean,
    val concurrentPair: ConcurrentPair?,
    val supportsRealtimeEffect: Boolean,
    val supportsUltraHdr: Boolean,
    val supportsRaw: Boolean,
    val supportsHeif: Boolean,
    val cameras: List<CameraSummary>,
    val probeError: String? = null,
) {
    companion object {
        val EMPTY = CameraCapabilities(
            hasBack = false,
            hasFront = false,
            concurrentPair = null,
            supportsRealtimeEffect = false,
            supportsUltraHdr = false,
            supportsRaw = false,
            supportsHeif = false,
            cameras = emptyList(),
        )
    }
}

data class Negotiation(
    val mode: CaptureMode,
    val hint: CaptureHint,
    /** 用户要求双摄但本机做不到时为 true，界面必须说明原因。 */
    val degradedFromConcurrent: Boolean,
)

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

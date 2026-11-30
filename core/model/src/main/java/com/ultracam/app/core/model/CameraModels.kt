package com.ultracam.app.core.model

/** 一次取景实际使用的模式。 */
enum class CaptureMode {
    /** 前后摄同时出流，一次快门得到两张原图。 */
    CONCURRENT,

    /** 顺序拍摄：先拍主画面，引导用户翻转手机后再拍副画面。 */
    SEQUENTIAL,

    /** 只有后置可用（无前置或前置被占用）。 */
    SINGLE_BACK,
}

/** 取景框下沿那行状态文案的语义，界面据此选择具体措辞。 */
enum class CaptureHint { DUAL_READY, SEQUENTIAL, SINGLE_ONLY, NO_CAMERA }

enum class LensRole { BACK, FRONT }

enum class DegradeReason { CAMERA_DEVICE_ERROR, PROVIDER_RESTART, FRAME_STALL, BIND_FAILED }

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

/** 设备探测得到的真实相机 ID；并发配置顺序固定为后置、前置。 */
data class CameraIds(val backId: String, val frontId: String)

/** 本机可能产出的拍摄/导出格式。 */
enum class CaptureFormat { JPEG, RAW, ULTRA_HDR, HEIF }

/**
 * 能力可信度：
 * - [DECLARED] 相机 HAL 声明支持，但尚未在本机验证；
 * - [VERIFIED] 已通过 API 35+ 精确会话查询或真实绑定验证；
 * - [UNVERIFIED] 已声明，但当前平台无法验证（例如 API 33/34 的并发高格式）；
 * - [UNSUPPORTED] 声明缺失或编码器不存在。
 */
enum class CapabilityLevel { DECLARED, VERIFIED, UNVERIFIED, UNSUPPORTED }

data class FormatCapability(
    val level: CapabilityLevel,
    val reason: String?,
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
    val formats: Map<CaptureFormat, FormatCapability> = emptyMap(),
    val concurrentJpegSize: ImageSize? = null,
    val concurrentVerified: Boolean = false,
    val probeError: String? = null,
) {
    fun formatCapability(format: CaptureFormat): FormatCapability =
        formats[format] ?: FormatCapability(CapabilityLevel.UNSUPPORTED, "尚未探测")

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
            formats = CaptureFormat.entries.associateWith {
                FormatCapability(CapabilityLevel.UNSUPPORTED, "尚未探测")
            },
        )
    }
}

data class Negotiation(
    val mode: CaptureMode,
    val hint: CaptureHint,
    /** 用户要求双摄但本机做不到时为 true，界面必须说明原因。 */
    val degradedFromConcurrent: Boolean,
)

data class Shot(val jpeg: ByteArray, val size: ImageSize, val role: LensRole)

/** 一次双路拍照的结果：单路失败也保留已经拿到的帧，不允许静默丢片。 */
sealed interface CapturePairResult {
    data class Both(val primary: Shot, val secondary: Shot) : CapturePairResult
    data class PrimaryOnly(val primary: Shot) : CapturePairResult
    data class SecondaryOnly(val secondary: Shot) : CapturePairResult
    data object Failed : CapturePairResult
}

data class RawCapturePair(
    val primary: Shot,
    val secondary: Shot?,
    val capturedAtMillis: Long,
) {
    val primaryIsBack: Boolean get() = primary.role == LensRole.BACK
}

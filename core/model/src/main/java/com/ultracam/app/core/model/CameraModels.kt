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

/**
 * 格式能力的稳定原因码。`FormatCapability.reason` 保存这里的枚举名，
 * 由界面层映射到本地化文案；数据层不再携带用户可见的中文/英文句子。
 */
enum class CapabilityReason {
    NOT_PROBED,
    JPEG_NO_CONCURRENT_PAIR,
    JPEG_BIND_VERIFIED,
    JPEG_QUERY_REJECTED,
    JPEG_QUERY_PENDING,
    JPEG_DECLARED,
    RAW_SIZES_MISSING,
    RAW_SINGLE_NO_PAIR,
    RAW_SINGLE_FRONT_MISSING,
    RAW_QUERY_REJECTED,
    ULTRA_HDR_REQUIRES_ANDROID_14,
    ULTRA_HDR_SIZES_MISSING,
    ULTRA_HDR_SINGLE_NO_PAIR,
    ULTRA_HDR_SINGLE_FRONT_MISSING,
    ULTRA_HDR_QUERY_REJECTED,
    QUERY_VERIFIED,
    QUERY_NEEDS_API_35,
    QUERY_VERSION_UNAVAILABLE,
    HEIF_ENCODER_AVAILABLE,
    HEIF_ENCODER_MISSING,
}

data class FormatCapability(
    val level: CapabilityLevel,
    /** [CapabilityReason] 的枚举名；界面层负责本地化。 */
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
    /**
     * 默认后置 / 前置相机各自是否声明 JPEG_R 输出。
     *
     * 聚合的 [formats] 只能说明「有一台相机能拍 HDR」，无法回答「当前主画面镜头
     * 能不能拍 HDR」。顺序拍摄会按版式切换主次，因此必须按角色判断，避免把
     * JPEG_R 绑到不支持的前置相机上导致 CameraX 抛异常。
     */
    val ultraHdrRoles: Set<LensRole> = emptySet(),
    val probeError: String? = null,
) {
    fun formatCapability(format: CaptureFormat): FormatCapability =
        formats[format] ?: FormatCapability(CapabilityLevel.UNSUPPORTED, CapabilityReason.NOT_PROBED.name)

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
                FormatCapability(CapabilityLevel.UNSUPPORTED, CapabilityReason.NOT_PROBED.name)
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

/**
 * RAW DNG 的 ImageDescription 前缀。DNG 不支持 ExifInterface 的
 * `saveAttributes`（只允许 JPEG/PNG/WebP），因此 captureId 在 DngCreator
 * 写出时随 ImageDescription 一起写入，读取端用 [RAW_CAPTURE_ID_MARKER]
 * 从 EXIF 取回。
 */
const val RAW_DESCRIPTION_PREFIX = "UltraCam RAW"
const val RAW_CAPTURE_ID_MARKER = "captureId="

/**
 * 一次 RAW 采集的目标：必须绑定真实相机 ID，不能再用 `DEFAULT_BACK_CAMERA`
 * 之类的逻辑选择器。角色只用于落库命名和 UI 标注。
 */
data class RawCameraTarget(
    val cameraId: String,
    val role: LensRole,
)

/**
 * 一次 RAW 采集的产物。`timestampNanos` 是 ImageProxy 携带的
 * `SENSOR_TIMESTAMP`，也是与 `TotalCaptureResult` 精确配对的键。
 */
data class RawCaptureResult(
    val dng: ByteArray,
    val cameraId: String,
    val role: LensRole,
    val timestampNanos: Long,
    val size: ImageSize,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawCaptureResult) return false
        return dng.contentEquals(other.dng) &&
            cameraId == other.cameraId &&
            role == other.role &&
            timestampNanos == other.timestampNanos &&
            size == other.size
    }

    override fun hashCode(): Int {
        var result = dng.contentHashCode()
        result = 31 * result + cameraId.hashCode()
        result = 31 * result + role.hashCode()
        result = 31 * result + timestampNanos.hashCode()
        result = 31 * result + size.hashCode()
        return result
    }
}

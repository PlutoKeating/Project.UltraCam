package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CapabilityReason
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.FormatCapability
import com.ultracam.app.core.model.ImageSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 探测阶段拿到的原始证据。纯数据、无 Android 类型，便于 JVM 表驱动测试。
 *
 * 所有 `declared` 字段只代表 HAL/编码器声明；`accepted` 字段只来自 API 35+
 * 精确会话查询（`null` 表示没有查询）。策略据此裁决 DECLARED/VERIFIED/
 * UNVERIFIED/UNSUPPORTED，绝不让声明冒充验证。
 */
data class CapabilityEvidence(
    val sdkInt: Int,
    val rawSizesDeclared: Boolean,
    val jpegRSizesDeclared: Boolean,
    /** 导出链路的真实可用性：HEVC 编码器与 `image/heic` 解码器同时存在。 */
    val heifExportAvailable: Boolean,
    val concurrentPairDeclared: Boolean,
    val backMaxJpeg: ImageSize? = null,
    val frontMaxJpeg: ImageSize? = null,
    /** 并发两台相机都声明 RAW；前置缺失时只影响并发，不影响单摄 RAW。 */
    val concurrentRawSizesDeclared: Boolean = rawSizesDeclared,
    /** 并发两台相机都声明 JPEG_R；前置缺失时只影响并发，不影响单摄 HDR。 */
    val concurrentJpegRSizesDeclared: Boolean = jpegRSizesDeclared,
    val sessionQueryAvailable: Boolean = false,
    val concurrentJpegAccepted: Boolean? = null,
    val concurrentRawAccepted: Boolean? = null,
    val concurrentUltraHdrAccepted: Boolean? = null,
    val concurrentBindSucceeded: Boolean = false,
)

data class CapabilityMatrix(
    val formats: Map<CaptureFormat, FormatCapability>,
    val concurrentJpegSize: ImageSize?,
    val concurrentVerified: Boolean,
)

/** 能力矩阵的纯裁决点：声明、精确查询与真实绑定在这里合成唯一可信度。 */
object CapabilityPolicy {

    const val SESSION_QUERY_MIN_SDK = 35
    private const val CONCURRENT_MAX_WIDTH = 1920
    private const val CONCURRENT_MAX_HEIGHT = 1440

    fun evaluate(evidence: CapabilityEvidence): CapabilityMatrix {
        val concurrentJpegSize = concurrentJpegSizeOf(evidence)
        val concurrentVerified = evidence.concurrentPairDeclared && (
            evidence.concurrentBindSucceeded ||
                (evidence.sessionQueryAvailable && evidence.concurrentJpegAccepted == true)
            )
        return CapabilityMatrix(
            formats = mapOf(
                CaptureFormat.JPEG to jpeg(evidence),
                CaptureFormat.RAW to raw(evidence),
                CaptureFormat.ULTRA_HDR to ultraHdr(evidence),
                CaptureFormat.HEIF to heif(evidence),
            ),
            concurrentJpegSize = concurrentJpegSize,
            concurrentVerified = concurrentVerified,
        )
    }

    /**
     * 并发会话真实绑定成功后的提升：只把已声明的 JPEG 升为 VERIFIED。
     * 并发 RAW/JPEG_R 仍必须由 API 35+ 精确查询证明，绑定成功不能代替格式验证。
     */
    fun promoteConcurrentVerified(capabilities: CameraCapabilities): CameraCapabilities {
        val pair = capabilities.concurrentPair ?: return capabilities
        if (capabilities.concurrentVerified) return capabilities
        val formats = capabilities.formats.toMutableMap()
        formats[CaptureFormat.JPEG] = cap(
            CapabilityLevel.VERIFIED,
            CapabilityReason.JPEG_BIND_VERIFIED,
        )
        return capabilities.copy(
            formats = formats,
            concurrentVerified = true,
            concurrentJpegSize = capabilities.concurrentJpegSize ?: concurrentJpegSize(pair),
        )
    }

    private fun jpeg(evidence: CapabilityEvidence): FormatCapability = when {
        !evidence.concurrentPairDeclared ->
            cap(CapabilityLevel.DECLARED, CapabilityReason.JPEG_NO_CONCURRENT_PAIR)

        evidence.concurrentBindSucceeded ->
            cap(CapabilityLevel.VERIFIED, CapabilityReason.JPEG_BIND_VERIFIED)

        evidence.sessionQueryAvailable && evidence.concurrentJpegAccepted == true ->
            cap(CapabilityLevel.VERIFIED, CapabilityReason.QUERY_VERIFIED)

        evidence.sessionQueryAvailable && evidence.concurrentJpegAccepted == false ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.JPEG_QUERY_REJECTED)

        evidence.sessionQueryAvailable ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.JPEG_QUERY_PENDING)

        else ->
            cap(CapabilityLevel.DECLARED, CapabilityReason.JPEG_DECLARED)
    }

    private fun raw(evidence: CapabilityEvidence): FormatCapability = when {
        !evidence.rawSizesDeclared ->
            cap(CapabilityLevel.UNSUPPORTED, CapabilityReason.RAW_SIZES_MISSING)

        !evidence.concurrentPairDeclared ->
            cap(CapabilityLevel.DECLARED, CapabilityReason.RAW_SINGLE_NO_PAIR)

        !evidence.concurrentRawSizesDeclared ->
            cap(CapabilityLevel.DECLARED, CapabilityReason.RAW_SINGLE_FRONT_MISSING)

        evidence.sessionQueryAvailable && evidence.concurrentRawAccepted == true ->
            cap(CapabilityLevel.VERIFIED, CapabilityReason.QUERY_VERIFIED)

        evidence.sessionQueryAvailable && evidence.concurrentRawAccepted == false ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.RAW_QUERY_REJECTED)

        evidence.sdkInt < SESSION_QUERY_MIN_SDK ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.QUERY_NEEDS_API_35)

        else ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.QUERY_VERSION_UNAVAILABLE)
    }

    private fun ultraHdr(evidence: CapabilityEvidence): FormatCapability = when {
        evidence.sdkInt < 34 ->
            cap(CapabilityLevel.UNSUPPORTED, CapabilityReason.ULTRA_HDR_REQUIRES_ANDROID_14)

        !evidence.jpegRSizesDeclared ->
            cap(CapabilityLevel.UNSUPPORTED, CapabilityReason.ULTRA_HDR_SIZES_MISSING)

        !evidence.concurrentPairDeclared ->
            cap(CapabilityLevel.DECLARED, CapabilityReason.ULTRA_HDR_SINGLE_NO_PAIR)

        !evidence.concurrentJpegRSizesDeclared ->
            cap(CapabilityLevel.DECLARED, CapabilityReason.ULTRA_HDR_SINGLE_FRONT_MISSING)

        evidence.sessionQueryAvailable && evidence.concurrentUltraHdrAccepted == true ->
            cap(CapabilityLevel.VERIFIED, CapabilityReason.QUERY_VERIFIED)

        evidence.sessionQueryAvailable && evidence.concurrentUltraHdrAccepted == false ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.ULTRA_HDR_QUERY_REJECTED)

        evidence.sdkInt < SESSION_QUERY_MIN_SDK ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.QUERY_NEEDS_API_35)

        else ->
            cap(CapabilityLevel.UNVERIFIED, CapabilityReason.QUERY_VERSION_UNAVAILABLE)
    }

    private fun heif(evidence: CapabilityEvidence): FormatCapability =
        if (evidence.heifExportAvailable) {
            cap(CapabilityLevel.DECLARED, CapabilityReason.HEIF_ENCODER_AVAILABLE)
        } else {
            cap(CapabilityLevel.UNSUPPORTED, CapabilityReason.HEIF_ENCODER_MISSING)
        }

    private fun cap(level: CapabilityLevel, reason: CapabilityReason): FormatCapability =
        FormatCapability(level, reason.name)

    /**
     * 单摄动作（RAW/HDR/HEIF）只受“声明是否存在”约束：
     * 并发会话未验证不能阻断默认后置相机的单摄路径。
     */
    fun allowsSingleBackFormat(capabilities: CameraCapabilities, format: CaptureFormat): Boolean {
        val capability = capabilities.formats[format]
        if (capability == null) {
            return when (format) {
                CaptureFormat.JPEG -> true
                CaptureFormat.RAW -> capabilities.supportsRaw
                CaptureFormat.ULTRA_HDR -> capabilities.supportsUltraHdr
                CaptureFormat.HEIF -> capabilities.supportsHeif
            }
        }
        return capability.level != CapabilityLevel.UNSUPPORTED
    }

    private fun concurrentJpegSizeOf(evidence: CapabilityEvidence): ImageSize? {
        if (!evidence.concurrentPairDeclared) return null
        return concurrentJpegSizeOf(evidence.backMaxJpeg, evidence.frontMaxJpeg)
    }

    fun concurrentJpegSize(pair: ConcurrentPair): ImageSize =
        concurrentJpegSizeOf(pair.backMaxJpeg, pair.frontMaxJpeg)
            ?: ImageSize(CONCURRENT_MAX_WIDTH, CONCURRENT_MAX_HEIGHT)

    private fun concurrentJpegSizeOf(back: ImageSize?, front: ImageSize?): ImageSize? {
        if (back == null || front == null || !back.isValid || !front.isValid) return null
        return ImageSize(
            minOf(back.width, front.width, CONCURRENT_MAX_WIDTH),
            minOf(back.height, front.height, CONCURRENT_MAX_HEIGHT),
        )
    }
}

/**
 * 进程内已成功绑定过的并发组合。绑定是运行时事实，能力探测据此把
 * DECLARED 提升为 VERIFIED，同时保持 `CameraCapabilities` 不可变。
 */
object ConcurrentVerificationRegistry {

    @Volatile
    private var verified: ConcurrentPair? = null

    fun markVerified(pair: ConcurrentPair) {
        verified = pair
    }

    fun isVerified(pair: ConcurrentPair): Boolean = verified?.let {
        it.backId == pair.backId && it.frontId == pair.frontId
    } == true

    fun reset() {
        verified = null
    }
}

/** 探测结果缓存：失败（带 probeError）不进入缓存，避免一次失败永久锁死能力页。 */
class CapabilityCachePolicy {

    private var cached: CameraCapabilities? = null

    fun cached(): CameraCapabilities? = cached

    fun record(result: CameraCapabilities): CameraCapabilities {
        if (result.probeError == null) {
            cached = result
        }
        return result
    }

    fun invalidate() {
        cached = null
    }
}

/** 进程级能力快照；能力页、设置页与拍摄页共享同一份已探测结果。 */
object CameraCapabilityState {

    private val mutable = MutableStateFlow<CameraCapabilities?>(null)
    val capabilities: StateFlow<CameraCapabilities?> = mutable.asStateFlow()

    private val mutableError = MutableStateFlow<String?>(null)
    val probeError: StateFlow<String?> = mutableError.asStateFlow()

    fun publish(value: CameraCapabilities) {
        mutable.value = value
        mutableError.value = null
    }

    /** 探测失败只更新错误提示，不覆盖上一份可用矩阵。 */
    fun publishError(message: String) {
        mutableError.value = message
    }

    fun reset() {
        mutable.value = null
        mutableError.value = null
    }
}

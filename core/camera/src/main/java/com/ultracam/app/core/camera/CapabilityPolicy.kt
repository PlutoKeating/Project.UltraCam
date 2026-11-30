package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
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
    val hevcEncoderAvailable: Boolean,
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
        formats[CaptureFormat.JPEG] = FormatCapability(
            CapabilityLevel.VERIFIED,
            "前后并发已成功绑定",
        )
        return capabilities.copy(
            formats = formats,
            concurrentVerified = true,
            concurrentJpegSize = capabilities.concurrentJpegSize ?: concurrentJpegSize(pair),
        )
    }

    private fun jpeg(evidence: CapabilityEvidence): FormatCapability = when {
        !evidence.concurrentPairDeclared ->
            FormatCapability(CapabilityLevel.DECLARED, "相机可输出 JPEG；本机没有前后并发组合")

        evidence.concurrentBindSucceeded ->
            FormatCapability(CapabilityLevel.VERIFIED, "前后并发已成功绑定")

        evidence.sessionQueryAvailable && evidence.concurrentJpegAccepted == true ->
            FormatCapability(CapabilityLevel.VERIFIED, "API 35+ 精确会话查询通过")

        evidence.sessionQueryAvailable && evidence.concurrentJpegAccepted == false ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "精确会话查询拒绝了并发 JPEG")

        evidence.sessionQueryAvailable ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "并发 JPEG 尚未精确查询")

        else ->
            FormatCapability(CapabilityLevel.DECLARED, "已声明前后并发，尚未成功绑定验证")
    }

    private fun raw(evidence: CapabilityEvidence): FormatCapability = when {
        !evidence.rawSizesDeclared ->
            FormatCapability(CapabilityLevel.UNSUPPORTED, "未声明 RAW_SENSOR 输出尺寸")

        !evidence.concurrentPairDeclared ->
            FormatCapability(CapabilityLevel.DECLARED, "单摄 RAW 可用；本机没有前后并发组合")

        !evidence.concurrentRawSizesDeclared ->
            FormatCapability(CapabilityLevel.DECLARED, "单摄 RAW 可用；前置未声明 RAW，无法并发")

        evidence.sessionQueryAvailable && evidence.concurrentRawAccepted == true ->
            FormatCapability(CapabilityLevel.VERIFIED, "API 35+ 精确会话查询通过")

        evidence.sessionQueryAvailable && evidence.concurrentRawAccepted == false ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "精确会话查询拒绝了并发 RAW")

        evidence.sdkInt < SESSION_QUERY_MIN_SDK ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "API 33/34 无法精确查询并发 RAW 会话")

        else ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "设备未提供会话配置查询版本")
    }

    private fun ultraHdr(evidence: CapabilityEvidence): FormatCapability = when {
        evidence.sdkInt < 34 ->
            FormatCapability(CapabilityLevel.UNSUPPORTED, "JPEG_R 需要 Android 14 及以上")

        !evidence.jpegRSizesDeclared ->
            FormatCapability(CapabilityLevel.UNSUPPORTED, "未声明 JPEG_R 输出尺寸")

        !evidence.concurrentPairDeclared ->
            FormatCapability(CapabilityLevel.DECLARED, "单摄 Ultra HDR 可用；本机没有前后并发组合")

        !evidence.concurrentJpegRSizesDeclared ->
            FormatCapability(CapabilityLevel.DECLARED, "单摄 Ultra HDR 可用；前置未声明 JPEG_R，无法并发")

        evidence.sessionQueryAvailable && evidence.concurrentUltraHdrAccepted == true ->
            FormatCapability(CapabilityLevel.VERIFIED, "API 35+ 精确会话查询通过")

        evidence.sessionQueryAvailable && evidence.concurrentUltraHdrAccepted == false ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "精确会话查询拒绝了并发 JPEG_R")

        evidence.sdkInt < SESSION_QUERY_MIN_SDK ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "API 34 无法精确查询并发 JPEG_R 会话")

        else ->
            FormatCapability(CapabilityLevel.UNVERIFIED, "设备未提供会话配置查询版本")
    }

    private fun heif(evidence: CapabilityEvidence): FormatCapability =
        if (evidence.hevcEncoderAvailable) {
            FormatCapability(CapabilityLevel.DECLARED, "HEVC 编码器可用")
        } else {
            FormatCapability(CapabilityLevel.UNSUPPORTED, "没有 HEVC 编码器")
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

    fun publish(value: CameraCapabilities) {
        mutable.value = value
    }

    fun reset() {
        mutable.value = null
    }
}

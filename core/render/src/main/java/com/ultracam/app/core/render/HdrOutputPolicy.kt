package com.ultracam.app.core.render

import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.StyleParams

/** 策略层给界面的说明码；本地化文案由界面层决定。 */
enum class HdrOutputNote {
    /** 原片带增益图，已作为独立 HDR 记录保留。 */
    GAIN_MAP_PRESERVED,

    /** 相机最终只返回普通 JPEG，按普通照片处理。 */
    NO_GAIN_MAP,
}

/** Ultra HDR 快门被拒绝的原因码。 */
enum class HdrGateReason {
    RAW_HDR_EXCLUSIVE,
    CONCURRENT_UNVERIFIED,
    FORMAT_UNSUPPORTED,
}

/** 一次 PRESS 的 HDR 准入结论。 */
sealed interface HdrGate {
    data object NotRequested : HdrGate
    data object Allowed : HdrGate
    data class Blocked(val reason: HdrGateReason) : HdrGate
}

/**
 * Ultra HDR 双产物计划。
 *
 * 不变式：HDR 原片永远原样保留；镜像、风格与水印只作用于独立的 SDR 处理版。
 */
data class HdrOutputPlan(
    /** 带增益图的原片是否作为独立媒体记录保留；没有增益图时不重复产出。 */
    val keepHdrOriginal: Boolean,
    /** Ultra HDR 路径必须产出 SDR 处理版。 */
    val produceSdr: Boolean,
    /** SDR 处理版沿用的前置镜像设置。 */
    val sdrMirrorFront: Boolean,
    /** SDR 处理版使用的风格参数（已清洗）。 */
    val sdrStyle: StyleParams,
    /** SDR 处理版烘焙的水印；空白时为 null。 */
    val sdrWatermark: String?,
    val note: HdrOutputNote,
)

/**
 * Ultra HDR 的纯策略裁决点。
 *
 * 这里只决定「保留什么、拒绝什么、提示什么」，不接触 Bitmap、CameraX 或 MediaStore，
 * 因此可以在 JVM 上覆盖有/无增益图、镜像、风格、水印、RAW 互斥与并发未验证。
 */
object HdrOutputPolicy {

    fun plan(
        inspection: HdrInspection,
        style: StyleParams,
        mirrorFront: Boolean,
        watermarkText: String?,
    ): HdrOutputPlan {
        val safeStyle = style.sanitized()
        return HdrOutputPlan(
            keepHdrOriginal = inspection.hasGainMap,
            produceSdr = true,
            sdrMirrorFront = mirrorFront,
            sdrStyle = safeStyle,
            sdrWatermark = watermarkText?.trim()?.takeIf { it.isNotEmpty() },
            note = if (inspection.hasGainMap) {
                HdrOutputNote.GAIN_MAP_PRESERVED
            } else {
                HdrOutputNote.NO_GAIN_MAP
            },
        )
    }

    /**
     * Ultra HDR 准入：
     * - RAW 与 HDR 每次快门互斥；
     * - 单摄/顺序只需要 HAL 声明 JPEG_R；
     * - 并发 JPEG_R 必须由 API 35+ 精确查询或真实绑定证明为 VERIFIED。
     */
    fun gate(
        mode: CaptureMode,
        hdrRequested: Boolean,
        rawRequestedThisShutter: Boolean,
        capability: CapabilityLevel,
    ): HdrGate = when {
        !hdrRequested -> HdrGate.NotRequested
        rawRequestedThisShutter -> HdrGate.Blocked(HdrGateReason.RAW_HDR_EXCLUSIVE)
        capability == CapabilityLevel.UNSUPPORTED -> HdrGate.Blocked(HdrGateReason.FORMAT_UNSUPPORTED)
        mode == CaptureMode.CONCURRENT && capability != CapabilityLevel.VERIFIED ->
            HdrGate.Blocked(HdrGateReason.CONCURRENT_UNVERIFIED)

        else -> HdrGate.Allowed
    }
}

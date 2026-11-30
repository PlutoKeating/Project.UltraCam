package com.ultracam.app.core.render

import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.StyleParams

/** 策略层给界面的说明码；本地化文案由界面层决定。 */
enum class HdrOutputNote {
    /** 原片带增益图，已作为独立 HDR 记录保留。 */
    GAIN_MAP_PRESERVED,

    /** 相机最终只返回普通 JPEG，按普通照片处理。 */
    NO_GAIN_MAP,
}

/** Ultra HDR 会话被拒绝、必须回退 SDR 的原因码。 */
enum class HdrGateReason {
    /** 并发 JPEG_R 尚未接线，即使矩阵显示 VERIFIED 也不开放。 */
    CONCURRENT_NOT_WIRED,

    /** 当前主画面镜头没有声明 JPEG_R。 */
    PRIMARY_ROLE_UNSUPPORTED,

    /** 平台或 HAL 没有声明 JPEG_R 输出。 */
    FORMAT_UNSUPPORTED,
}

/** 一次快门的 HDR 准入结论。 */
sealed interface HdrGate {
    data object NotRequested : HdrGate
    data object Allowed : HdrGate
    data class Blocked(val reason: HdrGateReason) : HdrGate
}

/**
 * 一次会话的 HDR 决策：角色分配与准入结论。
 *
 * `primaryRole` / `secondaryRole` 与 [com.ultracam.app.core.model.CompositeLayout]
 * 的主次一致；顺序拍摄的恢复取景必须复用同一份决策，格式才能保持一致。
 */
data class HdrSessionPlan(
    val gate: HdrGate,
    val primaryRole: LensRole,
    /** 顺序拍摄的第二路角色；单摄与并发为 null。 */
    val secondaryRole: LensRole?,
    /** 顺序拍摄第二路是否也按 JPEG_R 绑定；副画面缺失时只降级这一路。 */
    val secondaryHdr: Boolean,
) {
    val hdrActive: Boolean get() = gate == HdrGate.Allowed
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
 * 因此可以在 JVM 上覆盖有/无增益图、镜像、风格、水印与逐镜头 HDR 准入。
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
     * 会话级 HDR 准入：
     * - 单摄固定后置，只要求后置自己的相机声明 JPEG_R；
     * - 顺序拍摄只要求主画面角色声明 JPEG_R；副画面未声明时单独降为 SDR，
     *   不影响主画面已经拿到的 HDR；
     * - 并发 JPEG_R 尚未接线，任何矩阵等级都不开放；
     * - RAW 与 HDR 是两次独立快门，视图层不会同时发起，故这里没有组合分支。
     */
    fun session(
        mode: CaptureMode,
        hdrRequested: Boolean,
        capability: CapabilityLevel,
        primaryIsBack: Boolean,
        declaredRoles: Set<LensRole>,
    ): HdrSessionPlan {
        val primaryRole = when (mode) {
            CaptureMode.SINGLE_BACK -> LensRole.BACK
            CaptureMode.SEQUENTIAL, CaptureMode.CONCURRENT ->
                if (primaryIsBack) LensRole.BACK else LensRole.FRONT
        }
        val secondaryRole = if (mode == CaptureMode.SEQUENTIAL) {
            if (primaryRole == LensRole.BACK) LensRole.FRONT else LensRole.BACK
        } else {
            null
        }
        val gate = when {
            !hdrRequested -> HdrGate.NotRequested
            capability == CapabilityLevel.UNSUPPORTED -> HdrGate.Blocked(HdrGateReason.FORMAT_UNSUPPORTED)
            mode == CaptureMode.CONCURRENT -> HdrGate.Blocked(HdrGateReason.CONCURRENT_NOT_WIRED)
            primaryRole !in declaredRoles -> HdrGate.Blocked(HdrGateReason.PRIMARY_ROLE_UNSUPPORTED)
            else -> HdrGate.Allowed
        }
        return HdrSessionPlan(
            gate = gate,
            primaryRole = primaryRole,
            secondaryRole = secondaryRole,
            secondaryHdr = gate == HdrGate.Allowed &&
                secondaryRole != null &&
                secondaryRole in declaredRoles,
        )
    }
}

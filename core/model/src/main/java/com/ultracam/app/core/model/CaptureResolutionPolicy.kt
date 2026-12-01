package com.ultracam.app.core.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * CameraX 公开 API 能表达的标准画幅只有 4:3 与 16:9。
 * 1:1、3:2 等传感器比例必须映射到最近的标准画幅，否则会被 AspectRatioStrategy 过滤掉。
 */
enum class CaptureAspect { RATIO_4_3, RATIO_16_9 }

/**
 * 一次拍照会话对每台相机的真实出图目标（按镜头角色，不按主次）。
 *
 * 主次互换只改变合成顺序，不改变任何一路的采集尺寸，所以这里固定用
 * [LensRole.BACK] / [LensRole.FRONT] 而不是 primary/secondary。
 */
data class CaptureResolution(
    val back: ImageSize,
    /** 没有前置流（单摄模式）时为 null；前置能力未知但会出流时回退到平台上限。 */
    val front: ImageSize?,
) {
    /** 绑定某一路相机时应申请的尺寸；前置能力未知时回退到平台上限。 */
    fun forRole(role: LensRole): ImageSize = when (role) {
        LensRole.BACK -> back
        LensRole.FRONT -> front ?: CaptureResolutionPolicy.FALLBACK
    }

    /** 与 [forRole] 同一尺寸推导出的标准画幅，保证标签与绑定看到同一个结果。 */
    fun aspectForRole(role: LensRole): CaptureAspect =
        CaptureResolutionPolicy.standardAspectFor(forRole(role))
}

/**
 * 拍照会话的尺寸策略：并发、顺序与单摄向 HAL 申请的目标尺寸在这里唯一裁决。
 *
 * - 并发：每路按比例缩放，完整落在 1920×1440 的框内（`min(1920/w, 1440/h)`），
 *   绝不改变宽高比、也不超过平台保证的并发流上限；
 * - 单摄 / 顺序：该路 sensor max JPEG（成片长边由 `ImagePipeline` 另行夹到 2560）；
 * - 探测数据缺失或无效时回退到 [FALLBACK]，不猜测传感器能力。
 */
object CaptureResolutionPolicy {

    /** AOSP 保证的并发出图上限：1440p JPEG。 */
    const val CONCURRENT_MAX_WIDTH = 1920
    const val CONCURRENT_MAX_HEIGHT = 1440

    /** 探测数据缺失时的唯一回退值，也是前置能力未知时的绑定目标。 */
    val FALLBACK: ImageSize = ImageSize(CONCURRENT_MAX_WIDTH, CONCURRENT_MAX_HEIGHT)

    private const val BACK_LABEL = "BACK"
    private const val FRONT_LABEL = "FRONT"
    private const val FOUR_THREE = 4f / 3f
    private const val SIXTEEN_NINE = 16f / 9f

    /**
     * @param backId / frontId 已绑定的真实 camera ID，只有单摄/顺序使用；缺少 ID 时才退回首台
     *   同 facing 相机。并发模式忽略这两个参数，上限始终以 pair 的声明为准。
     */
    fun resolve(
        mode: CaptureMode,
        pair: ConcurrentPair?,
        cameras: List<CameraSummary>,
        backId: String? = null,
        frontId: String? = null,
    ): CaptureResolution = when (mode) {
        // 并发上限以 pair 的声明为准：摘要代表传感器上限，可能高于并发流上限。
        CaptureMode.CONCURRENT -> concurrentResolution(pair)
        CaptureMode.SEQUENTIAL -> CaptureResolution(
            back = summaryTarget(cameras, backId, BACK_LABEL) ?: FALLBACK,
            // 顺序拍摄按定义一定有前置流；元数据缺失时仍要给出真实绑定目标。
            front = summaryTarget(cameras, frontId, FRONT_LABEL) ?: FALLBACK,
        )
        CaptureMode.SINGLE_BACK -> CaptureResolution(
            back = summaryTarget(cameras, backId, BACK_LABEL) ?: FALLBACK,
            front = null,
        )
    }

    /** 按长边比取最近的 4:3 或 16:9；1:1/3:2 等比例落到更近的一档。 */
    fun standardAspectFor(size: ImageSize): CaptureAspect {
        val ratio = ratioOf(size)
        return if (abs(ratio - FOUR_THREE) <= abs(ratio - SIXTEEN_NINE)) {
            CaptureAspect.RATIO_4_3
        } else {
            CaptureAspect.RATIO_16_9
        }
    }

    private fun ratioOf(size: ImageSize): Float {
        if (!size.isValid) return FOUR_THREE
        val longSide = max(size.width, size.height)
        val shortSide = min(size.width, size.height)
        return longSide.toFloat() / shortSide
    }

    private fun concurrentResolution(pair: ConcurrentPair?): CaptureResolution {
        val backMax = pair?.backMaxJpeg?.takeIf { it.isValid } ?: FALLBACK
        val frontMax = pair?.frontMaxJpeg?.takeIf { it.isValid } ?: FALLBACK
        return CaptureResolution(
            back = fitInsideConcurrent(backMax),
            // 并发模式按定义一定有前置流；尺寸未知时仍返回回退目标。
            front = fitInsideConcurrent(frontMax),
        )
    }

    /** 等比例缩放到 1920×1440 框内：不改宽高比，也不超过任一边。 */
    private fun fitInsideConcurrent(size: ImageSize): ImageSize {
        val scale = min(
            min(
                CONCURRENT_MAX_WIDTH.toFloat() / size.width,
                CONCURRENT_MAX_HEIGHT.toFloat() / size.height,
            ),
            1f,
        )
        if (scale >= 1f) return size
        return ImageSize(
            (size.width * scale).roundToInt().coerceIn(1, CONCURRENT_MAX_WIDTH),
            (size.height * scale).roundToInt().coerceIn(1, CONCURRENT_MAX_HEIGHT),
        )
    }

    private fun summaryTarget(
        cameras: List<CameraSummary>,
        cameraId: String?,
        facing: String,
    ): ImageSize? {
        val match = cameraId
            ?.let { id -> cameras.firstOrNull { it.cameraId == id } }
            ?: cameras.firstOrNull { it.lensFacing == facing }
        return match?.maxJpegSize?.takeIf { it.isValid }
    }
}

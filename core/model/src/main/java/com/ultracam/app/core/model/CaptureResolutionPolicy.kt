package com.ultracam.app.core.model

/**
 * 一次拍照会话对每台相机的真实出图目标（按镜头角色，不按主次）。
 *
 * 主次互换只改变合成顺序，不改变任何一路的采集尺寸，所以这里固定用
 * [LensRole.BACK] / [LensRole.FRONT] 而不是 primary/secondary。
 */
data class CaptureResolution(
    val back: ImageSize,
    /** 没有前置相机（或前置能力未知）时为 null。 */
    val front: ImageSize?,
) {
    /** 绑定某一路相机时应申请的尺寸；前置能力未知时回退到平台上限。 */
    fun forRole(role: LensRole): ImageSize = when (role) {
        LensRole.BACK -> back
        LensRole.FRONT -> front ?: CaptureResolutionPolicy.FALLBACK
    }
}

/**
 * 拍照会话的尺寸策略：并发、顺序与单摄向 HAL 申请的目标尺寸在这里唯一裁决。
 *
 * - 并发：每路 `min(1920×1440, 该路 sensor max JPEG)`，绝不向 HAL 申请超过平台
 *   保证的并发流上限；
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

    fun resolve(
        mode: CaptureMode,
        pair: ConcurrentPair?,
        cameras: List<CameraSummary>,
    ): CaptureResolution = when (mode) {
        CaptureMode.CONCURRENT -> concurrentResolution(pair)
        CaptureMode.SEQUENTIAL -> CaptureResolution(
            back = singleTarget(cameras, BACK_LABEL),
            front = summaryTarget(cameras, FRONT_LABEL),
        )
        CaptureMode.SINGLE_BACK -> CaptureResolution(
            back = singleTarget(cameras, BACK_LABEL),
            front = null,
        )
    }

    private fun concurrentResolution(pair: ConcurrentPair?): CaptureResolution {
        val back = pair?.backMaxJpeg?.takeIf { it.isValid } ?: FALLBACK
        val front = pair?.frontMaxJpeg?.takeIf { it.isValid }
        return CaptureResolution(
            back = concurrentTarget(back),
            front = front?.let(::concurrentTarget),
        )
    }

    private fun concurrentTarget(size: ImageSize): ImageSize = ImageSize(
        minOf(size.width, CONCURRENT_MAX_WIDTH),
        minOf(size.height, CONCURRENT_MAX_HEIGHT),
    )

    private fun singleTarget(cameras: List<CameraSummary>, facing: String): ImageSize =
        summaryTarget(cameras, facing) ?: FALLBACK

    private fun summaryTarget(cameras: List<CameraSummary>, facing: String): ImageSize? = cameras
        .firstOrNull { it.lensFacing == facing }
        ?.maxJpegSize
        ?.takeIf { it.isValid }
}

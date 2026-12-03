package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RawCameraTarget

/** RAW 入口当前会执行的采集形态，界面必须如实标注。 */
enum class RawCaptureMode { SINGLE_BACK, SEQUENTIAL_DUAL, CONCURRENT_DUAL }

data class RawCapturePlan(
    val mode: RawCaptureMode,
    val targets: List<RawCameraTarget>,
)

/** Sequential RAW uses the same regular + high-resolution output union as concurrent probing. */
internal fun <T> rawOutputSizes(regular: Array<T>?, highResolution: Array<T>?): List<T> =
    stillOutputSizes(regular, highResolution)

/** Only the exact verified pair is eligible for concurrent capture. */
object RawCapturePlanner {

    private const val UNKNOWN_CAMERA_ID = "unknown"
    private const val BACK_LABEL = "BACK"

    /** `null` 表示默认后置没有声明 RAW，RAW 入口必须禁用。 */
    fun plan(capabilities: CameraCapabilities, dualCaptureEnabled: Boolean): RawCapturePlan? {
        val raw = capabilities.formatCapability(CaptureFormat.RAW)
        val pair = capabilities.concurrentPair
        if (dualCaptureEnabled && raw.level == CapabilityLevel.VERIFIED && pair != null) {
            return RawCapturePlan(RawCaptureMode.CONCURRENT_DUAL, listOf(
                RawCameraTarget(pair.backId, LensRole.BACK), RawCameraTarget(pair.frontId, LensRole.FRONT),
            ))
        }
        if (!CapabilityPolicy.allowsSingleBackFormat(capabilities, CaptureFormat.RAW)) return null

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

        if (pair == null || raw.level != CapabilityLevel.UNVERIFIED) return single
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

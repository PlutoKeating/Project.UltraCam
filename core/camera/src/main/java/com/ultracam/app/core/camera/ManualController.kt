package com.ultracam.app.core.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.applyCamera2Interop
import androidx.camera.core.Camera
import kotlin.math.pow

/** 设备给出的手动参数范围。 */
data class ManualRanges(
    val isoMin: Int,
    val isoMax: Int,
    val shutterMinNanos: Long,
    val shutterMaxNanos: Long,
    val focusMaxDiopters: Float,
    val supported: Boolean,
)

data class ManualSettings(
    val enabled: Boolean = false,
    val iso: Int = 0,
    val shutterNanos: Long = 0L,
    val focusDiopters: Float = 0f,
) {
    companion object {
        val AUTO = ManualSettings()
    }
}

/**
 * 手动曝光/对焦。
 *
 * 走 `CameraControl.applyCamera2Interop`：把 AE/AF 关掉，再把 ISO、曝光时间、
 * 焦距（屈光度）写进重复请求。关闭手动时清空这些键，交回 CameraX 的 3A。
 */
@OptIn(ExperimentalCamera2Interop::class)
class ManualController(context: Context) {

    private val cameraManager: CameraManager? = context.getSystemService(CameraManager::class.java)

    fun ranges(camera: Camera?): ManualRanges? {
        val info = camera?.cameraInfo ?: return null
        val characteristics = try {
            val id = Camera2CameraInfo.from(info).cameraId
            cameraManager?.getCameraCharacteristics(id)
        } catch (error: Throwable) {
            null
        } ?: return null

        val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposureRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val focusMax = characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val supported = isoRange != null && exposureRange != null
        return ManualRanges(
            isoMin = isoRange?.lower ?: 0,
            isoMax = isoRange?.upper ?: 0,
            shutterMinNanos = exposureRange?.lower ?: 0L,
            shutterMaxNanos = exposureRange?.upper ?: 0L,
            focusMaxDiopters = focusMax,
            supported = supported,
        )
    }

    suspend fun apply(camera: Camera?, settings: ManualSettings) {
        val control = camera?.cameraControl ?: return
        if (!settings.enabled) {
            control.applyCamera2Interop { clearAllCaptureRequestOptions() }
            return
        }
        control.applyCamera2Interop {
            setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, settings.iso)
            setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, settings.shutterNanos)
            setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, settings.focusDiopters)
        }
    }

    companion object {
        /** 滑杆位置（0..1）与曝光时间之间的对数映射。 */
        fun shutterFor(position: Float, ranges: ManualRanges): Long {
            if (ranges.shutterMinNanos <= 0L || ranges.shutterMaxNanos <= ranges.shutterMinNanos) {
                return ranges.shutterMinNanos
            }
            val ratio = ranges.shutterMaxNanos.toDouble() / ranges.shutterMinNanos.toDouble()
            val value = ranges.shutterMinNanos * ratio.pow(position.coerceIn(0f, 1f).toDouble())
            return value.coerceIn(
                ranges.shutterMinNanos.toDouble(),
                ranges.shutterMaxNanos.toDouble(),
            ).toLong()
        }

        fun positionForShutter(nanos: Long, ranges: ManualRanges): Float {
            if (ranges.shutterMinNanos <= 0L || ranges.shutterMaxNanos <= ranges.shutterMinNanos) {
                return 0f
            }
            val ratio = ranges.shutterMaxNanos.toDouble() / ranges.shutterMinNanos.toDouble()
            val value = nanos.toDouble().coerceAtLeast(1.0) / ranges.shutterMinNanos
            return (kotlin.math.ln(value) / kotlin.math.ln(ratio)).toFloat().coerceIn(0f, 1f)
        }

        fun formatShutter(nanos: Long): String {
            val seconds = nanos / 1_000_000_000.0
            return if (seconds >= 1.0) {
                "%.1fs".format(seconds)
            } else {
                "1/%.0fs".format(1.0 / seconds)
            }
        }
    }
}

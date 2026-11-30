package com.ultracam.app.core.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.util.Size
import androidx.annotation.RequiresApi
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize

/**
 * API 35+ 精确会话查询的结果。`null` 表示这一档没有查询（API 33/34、
 * 设备没有查询版本或该格式没有声明尺寸），绝不把“没查”当成“支持”。
 */
data class ConcurrentQueryResult(
    val jpeg: Boolean? = null,
    val raw: Boolean? = null,
    val ultraHdr: Boolean? = null,
) {
    val available: Boolean get() = jpeg != null

    companion object {
        val UNAVAILABLE = ConcurrentQueryResult()
    }
}

/**
 * 用 `CameraDevice.CameraDeviceSetup.isSessionConfigurationSupported` 对并发
 * 前后摄逐台做精确会话查询。
 *
 * 只有 API 35+ 且两台相机都提供 `INFO_SESSION_CONFIGURATION_QUERY_VERSION`
 * 时才会真正查询；其余情况返回 [ConcurrentQueryResult.UNAVAILABLE]，由
 * [CapabilityPolicy] 保持 UNVERIFIED。
 */
class ConcurrentFormatProbe(
    context: Context,
) {

    private val cameraManager: CameraManager? = context.getSystemService(CameraManager::class.java)

    fun queryAvailable(pair: ConcurrentPair): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        val manager = cameraManager ?: return false
        return listOf(pair.backId, pair.frontId).all { id ->
            try {
                Api35SessionQuery.queryVersion(manager, id) > 0
            } catch (throwable: Throwable) {
                false
            }
        }
    }

    fun query(pair: ConcurrentPair, jpegSize: ImageSize): ConcurrentQueryResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return ConcurrentQueryResult.UNAVAILABLE
        }
        val manager = cameraManager ?: return ConcurrentQueryResult.UNAVAILABLE
        val jpeg = Size(jpegSize.width, jpegSize.height)
        val back = queryCamera(manager, pair.backId, jpeg)
        val front = queryCamera(manager, pair.frontId, jpeg)
        return ConcurrentQueryResult(
            jpeg = both(back.jpeg, front.jpeg),
            raw = both(back.raw, front.raw),
            ultraHdr = both(back.ultraHdr, front.ultraHdr),
        )
    }

    private fun queryCamera(manager: CameraManager, cameraId: String, jpeg: Size): ConcurrentQueryResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return ConcurrentQueryResult.UNAVAILABLE
        }
        return try {
            Api35SessionQuery.query(manager, cameraId, jpeg)
        } catch (throwable: Throwable) {
            ConcurrentQueryResult.UNAVAILABLE
        }
    }

    private fun both(first: Boolean?, second: Boolean?): Boolean? =
        if (first == null || second == null) null else first && second
}

/**
 * API 35 专有类型集中在这里：低版本运行时不加载本对象，避免引用
 * `CameraDeviceSetup` / `OutputConfiguration(format, size)` 造成类解析失败。
 */
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private object Api35SessionQuery {

    private val PREVIEW = Size(1280, 720)

    fun queryVersion(manager: CameraManager, cameraId: String): Int =
        manager.getCameraCharacteristics(cameraId)
            .get(CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION) ?: 0

    fun query(manager: CameraManager, cameraId: String, jpeg: Size): ConcurrentQueryResult {
        if (queryVersion(manager, cameraId) <= 0) return ConcurrentQueryResult.UNAVAILABLE
        val setup = manager.getCameraDeviceSetup(cameraId)
        val characteristics = manager.getCameraCharacteristics(cameraId)
        val preview = closest(characteristics, ImageFormat.PRIVATE, PREVIEW) ?: PREVIEW
        val jpegOutput = closest(characteristics, ImageFormat.JPEG, jpeg) ?: jpeg

        val jpegAccepted = isSupported(
            setup,
            listOf(
                OutputConfiguration(ImageFormat.PRIVATE, preview),
                OutputConfiguration(ImageFormat.JPEG, jpegOutput),
            ),
        )
        val rawAccepted = largest(characteristics, ImageFormat.RAW_SENSOR)?.let { size ->
            isSupported(
                setup,
                listOf(
                    OutputConfiguration(ImageFormat.PRIVATE, preview),
                    OutputConfiguration(ImageFormat.JPEG, jpegOutput),
                    OutputConfiguration(ImageFormat.RAW_SENSOR, size),
                ),
            )
        }
        val ultraHdrAccepted = largest(characteristics, ImageFormat.JPEG_R)?.let { size ->
            isSupported(
                setup,
                listOf(
                    OutputConfiguration(ImageFormat.PRIVATE, preview),
                    OutputConfiguration(ImageFormat.JPEG_R, size),
                ),
            )
        }
        return ConcurrentQueryResult(
            jpeg = jpegAccepted,
            raw = rawAccepted,
            ultraHdr = ultraHdrAccepted,
        )
    }

    private fun closest(
        characteristics: CameraCharacteristics,
        format: Int,
        target: Size,
    ): Size? = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        ?.getOutputSizes(format)
        ?.minByOrNull { size ->
            kotlin.math.abs(size.width - target.width) + kotlin.math.abs(size.height - target.height)
        }

    private fun isSupported(
        setup: CameraDevice.CameraDeviceSetup,
        outputs: List<OutputConfiguration>,
    ): Boolean = try {
        setup.isSessionConfigurationSupported(
            SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs),
        )
    } catch (throwable: Throwable) {
        false
    }

    private fun largest(characteristics: CameraCharacteristics, format: Int): Size? =
        characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(format)
            ?.maxByOrNull { it.width.toLong() * it.height }
}

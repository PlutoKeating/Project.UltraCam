package com.ultracam.app.core.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.ImageReader
import android.os.Build
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import java.util.concurrent.Executor
import java.util.concurrent.TimeoutException
import kotlin.math.abs

data class ConcurrentQueryResult(val jpeg: Boolean? = null, val raw: Boolean? = null, val ultraHdr: Boolean? = null) {
    val available: Boolean get() = jpeg != null || raw != null || ultraHdr != null
    companion object { val UNAVAILABLE = ConcurrentQueryResult() }
}

internal fun ConcurrentStillFormat.platformFormat(): Int? = when (this) {
    ConcurrentStillFormat.RAW -> ImageFormat.RAW_SENSOR
    ConcurrentStillFormat.JPEG_R -> if (Build.VERSION.SDK_INT >= 34) ImageFormat.JPEG_R else null
}

private val queryCallback = object : CameraCaptureSession.StateCallback() {
    override fun onConfigured(session: CameraCaptureSession) = Unit
    override fun onConfigureFailed(session: CameraCaptureSession) = Unit
}

internal fun stillConfiguration(
    surfaces: List<Surface>, executor: Executor = Executor { it.run() },
    callback: CameraCaptureSession.StateCallback = queryCallback,
) = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, surfaces.map { surface ->
    OutputConfiguration(surface).apply { timestampBase = OutputConfiguration.TIMESTAMP_BASE_SENSOR }
}, executor, callback)

internal fun StreamConfigurationMap.stillSizes(format: Int): List<Size> =
    stillOutputSizes(getOutputSizes(format), getHighResolutionOutputSizes(format))
    .sortedByDescending { it.width.toLong() * it.height }

internal fun CameraManager.sizes(id: String, format: Int): List<Size> = getCameraCharacteristics(id)
    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.stillSizes(format).orEmpty()

internal fun Size.reader(format: Int): ImageReader = ImageReader.newInstance(width, height, format, 1)

@SuppressLint("MissingPermission") // Both entry points turn permission revocation into unavailable/rejected.
internal fun CameraManager.accepts(configs: Map<String, SessionConfiguration>): Boolean =
    isConcurrentSessionConfigurationSupported(configs)

/** Negotiates actual back × front sizes (they need not match). Readers are never opened as cameras. */
internal fun CameraManager.findStillSizes(pair: ConcurrentPair, format: Int, checkActive: () -> Unit = {}): Pair<Size, Size>? {
    if (getCameraCharacteristics(pair.backId)[CameraCharacteristics.LENS_FACING] != CameraCharacteristics.LENS_FACING_BACK ||
        getCameraCharacteristics(pair.frontId)[CameraCharacteristics.LENS_FACING] != CameraCharacteristics.LENS_FACING_FRONT) return null
    val deadline = SystemClock.elapsedRealtime() + 5_000
    val frontSizes = sizes(pair.frontId, format)
    if (frontSizes.isEmpty()) return null
    for (back in sizes(pair.backId, format)) back.reader(format).use { backReader ->
        val backConfig = stillConfiguration(listOf(backReader.surface))
        for (front in frontSizes) front.reader(format).use { frontReader ->
            checkActive()
            if (SystemClock.elapsedRealtime() >= deadline) throw TimeoutException("Camera2 size query timed out")
            if (accepts(mapOf(
                pair.backId to backConfig, pair.frontId to stillConfiguration(listOf(frontReader.surface)),
            ))) return back to front
        }
    }
    return null
}

/** All supported OS versions have CameraManager's whole-pair query (API 30). */
class ConcurrentFormatProbe(context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)

    fun queryAvailable(pair: ConcurrentPair): Boolean = queryOrNull {
        manager?.concurrentCameraIds?.any { pair.backId != pair.frontId && pair.backId in it && pair.frontId in it }
    } == true

    fun query(pair: ConcurrentPair, jpegSize: ImageSize): ConcurrentQueryResult {
        val camera = manager ?: return ConcurrentQueryResult.UNAVAILABLE
        if (!queryAvailable(pair)) return ConcurrentQueryResult.UNAVAILABLE
        return ConcurrentQueryResult(
            jpeg = queryOrNull { queryJpeg(camera, pair, jpegSize) },
            raw = queryOrNull { camera.findStillSizes(pair, ImageFormat.RAW_SENSOR) != null },
            ultraHdr = ConcurrentStillFormat.JPEG_R.platformFormat()?.let { format ->
                queryOrNull { camera.findStillSizes(pair, format) != null }
            },
        )
    }

    private fun queryJpeg(camera: CameraManager, pair: ConcurrentPair, size: ImageSize): Boolean {
        val readers = mutableListOf<ImageReader>()
        try {
            val configs = listOf(pair.backId, pair.frontId).associateWith { id ->
                val surfaces = listOf(ImageFormat.PRIVATE to ImageSize(1280, 720), ImageFormat.JPEG to size)
                    .map { (format, target) ->
                        val closest = camera.sizes(id, format).minByOrNull {
                            abs(it.width - target.width) + abs(it.height - target.height)
                        } ?: return false
                        closest.reader(format).also(readers::add).surface
                    }
                stillConfiguration(surfaces)
            }
            return camera.accepts(configs)
        } finally { readers.forEach { it.close() } }
    }

    private inline fun <T> queryOrNull(block: () -> T): T? = try { block() }
    catch (_: CameraAccessException) { null }
    catch (_: TimeoutException) { null }
    catch (_: SecurityException) { null }
    catch (_: IllegalArgumentException) { null }
    catch (_: UnsupportedOperationException) { null }
}

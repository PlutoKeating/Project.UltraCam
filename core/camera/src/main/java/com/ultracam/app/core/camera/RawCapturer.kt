package com.ultracam.app.core.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RAW_CAPTURE_ID_MARKER
import com.ultracam.app.core.model.RAW_DESCRIPTION_PREFIX
import com.ultracam.app.core.model.RawCameraTarget
import com.ultracam.app.core.model.RawCaptureResult
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 顺序双 RAW 在中途失败时抛出，已经拍到的 DNG 必须由调用方保留。
 * 保存每一路的回调在 [RawCapturer.captureDngs] 内即时执行，因此取消或
 * 第二路失败都不会丢掉第一路的成功结果。
 */
enum class RawCaptureFailureStage { CAPTURE, SAVE }

class RawCaptureBatchFailure(
    val captured: List<RawCaptureResult>,
    val failedTarget: RawCameraTarget,
    val stage: RawCaptureFailureStage,
    cause: Throwable? = null,
) : Exception(
    "RAW ${stage.name.lowercase()} 失败：${failedTarget.role}（已成功 ${captured.size} 路）",
    cause,
)

internal fun rawResolutionSelector(): ResolutionSelector = ResolutionSelector.Builder()
    .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
    .build()

/**
 * 顺序执行 RAW 目标。失败只包住当前目标，前面已经成功的结果留在
 * [RawCaptureBatchFailure.captured]；取消继续向上传播，不转成普通失败。
 */
internal suspend fun captureRawSequentially(
    targets: List<RawCameraTarget>,
    capture: suspend (RawCameraTarget) -> RawCaptureResult,
    onCaptured: (suspend (RawCaptureResult) -> Unit)? = null,
): List<RawCaptureResult> {
    val results = ArrayList<RawCaptureResult>(targets.size)
    val saved = ArrayList<RawCaptureResult>(targets.size)
    for (target in targets) {
        val result = try {
            capture(target)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            throw RawCaptureBatchFailure(saved.toList(), target, RawCaptureFailureStage.CAPTURE, error)
        }
        try {
            onCaptured?.invoke(result)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // 第二路落库失败时，第一路已经保存；批次失败必须携带已保存的结果。
            throw RawCaptureBatchFailure(saved.toList(), target, RawCaptureFailureStage.SAVE, error)
        }
        results += result
        saved += result
    }
    return results
}

/**
 * RAW 拍摄：CameraX 只把 RAW_SENSOR 原始缓冲交给我们，DNG 需要自己用
 * [DngCreator] 封装。封装必须使用**同一帧**的 [TotalCaptureResult]：
 * `ImageProxy.getImageInfo().getTimestamp()` 与 `SENSOR_TIMESTAMP` 精确配对，
 * 先到的结果暂存、后到的结果唤醒等待者，超时则放弃这一路而不是拿最近结果顶替。
 */
@OptIn(ExperimentalCamera2Interop::class)
class RawCapturer(
    private val context: Context,
    private val session: CameraSession,
) {

    private val cameraManager: CameraManager? = context.getSystemService(CameraManager::class.java)

    /**
     * 诊断/真机验收钩子：报告 ImageProxy 时间戳与被选中的 TotalCaptureResult
     * 时间戳。生产环境保持 `null`。
     */
    internal var framePairObserver: ((imageTimestampNanos: Long, resultTimestampNanos: Long) -> Unit)? = null

    suspend fun captureDng(target: RawCameraTarget, captureId: String? = null): RawCaptureResult = session.withLease {
        captureDngLocked(target, captureId)
    }

    private suspend fun captureDngLocked(target: RawCameraTarget, captureId: String?): RawCaptureResult {
        val provider = session.provider()
        provider.unbindAll()
        val owner = ResumedOwner()
        val characteristics = try {
            cameraManager?.getCameraCharacteristics(target.cameraId)
        } catch (error: Throwable) {
            throw CaptureFailure("无法读取相机 ${target.cameraId} 的特性", error, recoverable = true)
        } ?: throw CaptureFailure("无法读取相机 ${target.cameraId} 的特性", recoverable = true)

        val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val rawSizes = rawOutputSizes(
            regular = streamMap?.getOutputSizes(ImageFormat.RAW_SENSOR),
            highResolution = streamMap?.getHighResolutionOutputSizes(ImageFormat.RAW_SENSOR),
        )
        if (rawSizes.isEmpty()) {
            throw CaptureFailure("相机 ${target.cameraId} 不支持 RAW 输出", recoverable = true)
        }

        val results = CaptureResultIndex<TotalCaptureResult>()
        val builder = ImageCapture.Builder()
            .setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW)
            .setResolutionSelector(rawResolutionSelector())
            .setTargetRotation(Surface.ROTATION_0)
        Camera2Interop.Extender(builder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    val timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: run {
                        Log.w(TAG, "RAW 结果缺少 SENSOR_TIMESTAMP，无法配对")
                        return
                    }
                    val admission = results.put(target.cameraId, timestamp, result)
                    if (admission != CaptureResultAdmission.STORED) {
                        Log.w(TAG, "RAW 结果 $admission：camera=${target.cameraId} ts=$timestamp")
                    }
                }
            },
        )
        val imageCapture = builder.build()
        val selector = Camera2Interop.getCameraSelectorFromCameraId(target.cameraId)

        return try {
            provider.bindToLifecycle(owner, selector, imageCapture)
            withContext(Dispatchers.Default) {
                val image = takeRaw(imageCapture)
                try {
                    val timestamp = image.imageInfo.timestamp
                    val result = try {
                        results.await(target.cameraId, timestamp, RESULT_WAIT_MS)
                    } catch (error: CaptureResultTimeoutException) {
                        throw CaptureFailure(
                            "相机 ${target.cameraId} 没有给出这一帧的拍摄结果，未生成 DNG",
                            error,
                            recoverable = true,
                        )
                    }
                    val matchedTimestamp = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: timestamp
                    framePairObserver?.invoke(timestamp, matchedTimestamp)

                    val dng = ByteArrayOutputStream()
                    val creator = DngCreator(characteristics, result)
                    try {
                        creator.setDescription(descriptionFor(captureId))
                        val buffer = image.planes[0].buffer
                        creator.writeByteBuffer(dng, Size(image.width, image.height), buffer, 0)
                    } finally {
                        creator.close()
                    }
                    RawCaptureResult(
                        dng = dng.toByteArray(),
                        cameraId = target.cameraId,
                        role = target.role,
                        timestampNanos = timestamp,
                        size = ImageSize(image.width, image.height),
                    )
                } finally {
                    image.close()
                }
            }
        } finally {
            provider.unbindAll()
        }
    }

    /**
     * 按目标顺序采集；任一目标失败时保留已经成功的 DNG 并抛出
     * [RawCaptureBatchFailure]。`onCaptured` 在每一路成功后立刻执行，
     * 调用方据此逐路落库，取消时也不会丢掉已保存的产物。
     *
     * `captureIdFor` 在 DNG 写出前提供 captureId，DngCreator 会把它写进
     * ImageDescription；DNG 不支持事后 `saveAttributes`，这是 RAW 的 EXIF 链接。
     */
    suspend fun captureDngs(
        targets: List<RawCameraTarget>,
        onCaptured: (suspend (RawCaptureResult) -> Unit)? = null,
        captureIdFor: (RawCameraTarget) -> String? = { null },
    ): List<RawCaptureResult> = captureRawSequentially(
        targets = targets,
        capture = { target -> captureDng(target, captureIdFor(target)) },
        onCaptured = onCaptured,
    )

    /** Caller holds CameraSession's lease across all targets (including any pre-submit fallback). */
    suspend fun captureDngsLocked(
        targets: List<RawCameraTarget>, captureIds: Map<LensRole, String>,
        onCaptured: suspend (RawCaptureResult) -> Unit,
    ) = captureRawSequentially(targets, { captureDngLocked(it, captureIds.getValue(it.role)) }, onCaptured)

    private suspend fun takeRaw(imageCapture: ImageCapture): ImageProxy = try {
        withTimeout(RAW_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                imageCapture.takePicture(
                    java.util.concurrent.Executor { runnable -> runnable.run() },
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            if (continuation.isActive) {
                                continuation.resume(image)
                            } else {
                                image.close()
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    CaptureFailure("RAW 拍摄失败：${exception.message}", exception, true),
                                )
                            }
                        }
                    },
                )
            }
        }
    } catch (error: CaptureFailure) {
        throw error
    } catch (error: TimeoutCancellationException) {
        throw CaptureFailure("RAW 拍摄超时：${error.message}", error, recoverable = true)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        throw CaptureFailure("RAW 拍摄超时：${error.message}", error, recoverable = true)
    }

    private class ResumedOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.RESUMED
        }

        override val lifecycle: Lifecycle get() = registry
    }

    private fun descriptionFor(captureId: String?): String = if (captureId.isNullOrBlank()) {
        RAW_DESCRIPTION_PREFIX
    } else {
        "$RAW_DESCRIPTION_PREFIX $RAW_CAPTURE_ID_MARKER$captureId"
    }

    companion object {
        private const val TAG = "RawCapturer"
        private const val RAW_TIMEOUT_MS = 20_000L
        private const val RESULT_WAIT_MS = 2_000L
    }
}

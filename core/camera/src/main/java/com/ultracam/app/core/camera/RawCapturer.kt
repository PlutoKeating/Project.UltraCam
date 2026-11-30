package com.ultracam.app.core.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * RAW 拍摄：CameraX 只把 RAW_SENSOR 原始缓冲交给我们，DNG 需要自己用
 * [DngCreator] 封装。封装时必须拿到这一帧的 [TotalCaptureResult]，
 * 因此通过 Camera2Interop 注册一个会话级 CaptureCallback 来配对。
 */
@OptIn(ExperimentalCamera2Interop::class)
class RawCapturer(
    private val context: Context,
    private val session: CameraSession,
) {

    private val cameraManager: CameraManager? = context.getSystemService(CameraManager::class.java)

    suspend fun captureDng(): ByteArray = withContext(Dispatchers.Main) {
        val provider = session.provider()
        provider.unbindAll()
        val owner = ResumedOwner()
        val backInfo = provider.availableCameraInfos
            .firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            ?: throw CaptureFailure("没有可用的后置相机，无法拍摄 RAW", recoverable = true)
        val cameraId = Camera2CameraInfo.from(backInfo).cameraId
        val characteristics = cameraManager?.getCameraCharacteristics(cameraId)
            ?: throw CaptureFailure("读取相机特性失败", recoverable = true)

        val rawSizes = characteristics
            .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.RAW_SENSOR)
            .orEmpty()
        if (rawSizes.isEmpty()) {
            throw CaptureFailure("本机后置相机不支持 RAW 输出", recoverable = true)
        }

        val completedResult = java.util.concurrent.atomic.AtomicReference<TotalCaptureResult?>(null)
        val builder = ImageCapture.Builder()
            .setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW)
            .setTargetRotation(Surface.ROTATION_0)
        Camera2Interop.Extender(builder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    completedResult.set(result)
                }
            },
        )
        val imageCapture = builder.build()

        try {
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, imageCapture)
            withContext(Dispatchers.Default) {
                val image = takeRaw(imageCapture)
                try {
                    val result = awaitCaptureResult { completedResult.get() }
                    val dng = ByteArrayOutputStream()
                    val creator = DngCreator(characteristics, result)
                    try {
                        creator.setDescription("UltraCam RAW")
                        val buffer = image.planes[0].buffer
                        creator.writeByteBuffer(dng, Size(image.width, image.height), buffer, 0)
                    } finally {
                        creator.close()
                    }
                    dng.toByteArray()
                } finally {
                    image.close()
                }
            }
        } finally {
            provider.unbindAll()
        }
    }

    private suspend fun takeRaw(imageCapture: ImageCapture): ImageProxy = try {
        withTimeout(RAW_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                imageCapture.takePicture(
                    java.util.concurrent.Executor { runnable -> runnable.run() },
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            continuation.resume(image)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            continuation.resumeWithException(
                                CaptureFailure("RAW 拍摄失败：${exception.message}", exception, true),
                            )
                        }
                    },
                )
            }
        }
    } catch (error: CaptureFailure) {
        throw error
    } catch (error: Throwable) {
        throw CaptureFailure("RAW 拍摄超时：${error.message}", error, recoverable = true)
    }

    private suspend fun awaitCaptureResult(
        supplier: () -> TotalCaptureResult?,
    ): TotalCaptureResult {
        val deadline = System.currentTimeMillis() + RESULT_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            supplier()?.let { return it }
            delay(20)
        }
        throw CaptureFailure("没有拿到这一帧的拍摄结果，无法封装 DNG", recoverable = true)
    }

    private class ResumedOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.RESUMED
        }

        override val lifecycle: Lifecycle get() = registry
    }

    companion object {
        private const val RAW_TIMEOUT_MS = 20_000L
        private const val RESULT_WAIT_MS = 2_000L
    }
}

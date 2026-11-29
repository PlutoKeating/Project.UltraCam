package com.ultracam.app.core.camera

import android.os.Handler
import android.os.Looper
import androidx.camera.core.Camera
import androidx.camera.core.CameraState
import androidx.lifecycle.Observer
import com.ultracam.app.core.model.DegradeReason

/**
 * 会话看门狗：监听 CameraX 的相机状态，把「设备级失败」翻译成降级原因。
 *
 * 双摄并发在部分机型上会让 HAL 报 ERROR_CAMERA_DEVICE（社区已有先例），
 * 所以这条路径必须当成常态处理：一旦触发就切到顺序拍摄，并记录原因。
 */
class SessionWatchdog {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var attachedCamera: Camera? = null
    private var observer: Observer<CameraState>? = null
    private var degradeNotified = false
    private var onDegrade: ((DegradeReason) -> Unit)? = null

    fun watch(camera: Camera, onDegrade: (DegradeReason) -> Unit) {
        stop()
        attachedCamera = camera
        this.onDegrade = onDegrade
        degradeNotified = false
        val stateObserver = Observer<CameraState> { state ->
            if (state.type == CameraState.Type.CLOSED && state.error != null) {
                notify(mapError(state.error!!.code))
            }
        }
        observer = stateObserver
        mainHandler.post { camera.cameraInfo.cameraState.observeForever(stateObserver) }
    }

    fun stop() {
        val camera = attachedCamera
        val stateObserver = observer
        if (camera != null && stateObserver != null) {
            mainHandler.post { camera.cameraInfo.cameraState.removeObserver(stateObserver) }
        }
        attachedCamera = null
        observer = null
        onDegrade = null
        degradeNotified = false
    }

    private fun mapError(code: Int): DegradeReason = when (code) {
        CameraState.ERROR_CAMERA_IN_USE -> DegradeReason.BIND_FAILED
        CameraState.ERROR_MAX_CAMERAS_IN_USE -> DegradeReason.BIND_FAILED
        CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> DegradeReason.PROVIDER_RESTART
        CameraState.ERROR_CAMERA_REMOVED -> DegradeReason.CAMERA_DEVICE_ERROR
        CameraState.ERROR_STREAM_CONFIG -> DegradeReason.CAMERA_DEVICE_ERROR
        else -> DegradeReason.CAMERA_DEVICE_ERROR
    }

    private fun notify(reason: DegradeReason) {
        if (degradeNotified) return
        degradeNotified = true
        onDegrade?.invoke(reason)
    }
}

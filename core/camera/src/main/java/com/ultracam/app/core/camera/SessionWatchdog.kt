package com.ultracam.app.core.camera

import android.os.Handler
import android.os.Looper
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraState
import androidx.lifecycle.Observer
import com.ultracam.app.core.model.DegradeReason

/**
 * 会话看门狗：监听本会话真正绑定的物理相机状态，把「设备级失败」翻译成降级原因。
 *
 * CameraX 1.7 的 `ConcurrentCamera.cameras` 只有一个适配器 Camera，
 * 所以必须分别观察选中的前置/后置 [CameraInfo]。错误码到 [DegradeReason]
 * 的映射留在 Android 层，是否降级由纯 [WatchdogPolicy] 裁决。
 */
class SessionWatchdog {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val attached = mutableListOf<CameraInfo>()
    private val observers = mutableListOf<Observer<CameraState>>()
    private val cameraStates = mutableMapOf<CameraInfo, WatchdogCameraState>()
    private var degradeNotified = false
    private var onDegrade: ((DegradeReason) -> Unit)? = null

    fun watch(cameraInfos: List<CameraInfo>, onDegrade: (DegradeReason) -> Unit) {
        stop()
        this.onDegrade = onDegrade
        degradeNotified = false
        cameraInfos.forEach { info ->
            cameraStates[info] = WatchdogCameraState(closed = false, reason = null)
        }
        cameraInfos.forEach { info ->
            val observer = Observer<CameraState> { state ->
                cameraStates[info] = WatchdogCameraState(
                    closed = state.type == CameraState.Type.CLOSED,
                    reason = state.error?.let { mapError(it.code) },
                )
                WatchdogPolicy.reasonFor(cameraStates.values.toList())?.let(::notify)
            }
            attached += info
            observers += observer
            mainHandler.post { info.cameraState.observeForever(observer) }
        }
    }

    fun stop() {
        val toDetach = attached.zip(observers)
        mainHandler.post {
            toDetach.forEach { (info, observer) -> info.cameraState.removeObserver(observer) }
        }
        attached.clear()
        observers.clear()
        cameraStates.clear()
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

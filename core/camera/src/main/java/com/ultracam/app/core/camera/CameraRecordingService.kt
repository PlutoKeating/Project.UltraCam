package com.ultracam.app.core.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.ultracam.app.core.model.RecordingPhase
import kotlinx.coroutines.launch

/**
 * 录像前台 Service：它是 CameraX 绑定的 LifecycleOwner，页面退出不再带走录制。
 * startForeground 先于任何相机绑定；START_NOT_STICKY 且 null intent 不恢复录制。
 */
class CameraRecordingService : LifecycleService() {

    private var observing = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // LifecycleService 需要 super 调用来分发 ON_START 事件。
        super.onStartCommand(intent, flags, startId)
        val locator = RecordingServiceRegistry.instance ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        ) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        // 必须先成为前台服务再绑定相机。
        ServiceCompat.startForeground(
            this,
            locator.notifications.notificationId,
            locator.notifications.create(locator.coordinator.state.value),
            type,
        )
        if (!observing) {
            observing = true
            observeState(locator)
        }
        if (intent?.action == ACTION_STOP) {
            // 已经终态时 stop() 是空操作；不主动 stopSelf 会把 FGS 一直挂在通知栏。
            if (RecordingStateReducer.isTerminal(locator.coordinator.state.value.phase)) {
                stopSelf()
            } else {
                lifecycleScope.launch { locator.coordinator.stop() }
            }
            return START_NOT_STICKY
        }
        if (intent != null) {
            lifecycleScope.launch { locator.coordinator.start(this@CameraRecordingService) }
        }
        return START_NOT_STICKY
    }

    private fun observeState(locator: RecordingServiceLocator) {
        lifecycleScope.launch {
            var wasActive = false
            locator.coordinator.state.collect { state ->
                locator.notifications.update(state)
                wasActive = wasActive || when (state.phase) {
                    RecordingPhase.STARTING,
                    RecordingPhase.RECORDING,
                    RecordingPhase.FINALIZING,
                    -> true

                    else -> false
                }
                if (wasActive && RecordingStateReducer.isTerminal(state.phase)) {
                    stopSelf()
                }
            }
        }
    }

    companion object {
        const val ACTION_STOP = "com.ultracam.app.action.STOP_RECORDING"
    }
}

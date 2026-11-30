package com.ultracam.app

import android.app.Application
import android.util.Log
import com.ultracam.app.core.camera.RecordingServiceRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class UltraCamApplication : Application() {

    lateinit var graph: AppGraph
        private set

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        RecordingServiceRegistry.install(graph.recordingLocator)
        ioScope.launch {
            runCatching { graph.recordingPersistence.recover() }
                .onSuccess(graph::submitRecoveries)
                .onFailure { Log.e(TAG, "录像恢复失败", it) }
        }
        ioScope.launch {
            runCatching { graph.recordingPersistence.recoverCaptures() }
                .onSuccess(graph::submitCaptureRecovery)
                .onFailure { Log.e(TAG, "照片恢复失败", it) }
        }
    }

    private companion object {
        const val TAG = "UltraCamApplication"
    }
}

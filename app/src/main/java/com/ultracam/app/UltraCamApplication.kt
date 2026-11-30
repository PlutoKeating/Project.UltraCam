package com.ultracam.app

import android.app.Application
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
            graph.submitRecoveries(graph.recordingPersistence.recover())
        }
    }
}

package com.ultracam.app.core.camera

import android.app.Activity
import android.os.Bundle
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

class CapturePreviewActivity : Activity(), LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    lateinit var preview: PreviewView
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        setContentView(preview)
        lifecycle.currentState = Lifecycle.State.CREATED
    }

    override fun onStart() { super.onStart(); lifecycle.currentState = Lifecycle.State.STARTED }
    override fun onResume() { super.onResume(); lifecycle.currentState = Lifecycle.State.RESUMED }
    override fun onPause() { lifecycle.currentState = Lifecycle.State.STARTED; super.onPause() }
    override fun onStop() { lifecycle.currentState = Lifecycle.State.CREATED; super.onStop() }
    override fun onDestroy() { lifecycle.currentState = Lifecycle.State.DESTROYED; super.onDestroy() }
}

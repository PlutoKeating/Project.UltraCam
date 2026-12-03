package com.ultracam.app.core.camera

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES20.glDeleteTextures
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ImageSize
import java.util.concurrent.Executor
import kotlinx.coroutines.CompletableDeferred

internal inline fun runDualVideoCallback(onFailure: (Throwable) -> Unit, block: () -> Unit) {
    try {
        block()
    } catch (error: Throwable) {
        onFailure(error)
    }
}

internal fun releaseDualVideoResources(vararg releases: () -> Unit) {
    var failure: Throwable? = null
    releases.forEach { release ->
        try {
            release()
        } catch (error: Throwable) {
            failure?.addSuppressed(error) ?: run { failure = error }
        }
    }
    failure?.let { throw it }
}

internal class DualVideoFailure(
    private val onFirstFailure: (Throwable) -> Unit = {},
) {
    private val completion = CompletableDeferred<Throwable>()

    @Volatile
    private var cause: Throwable? = null

    fun record(error: Throwable): Boolean {
        val recorded = synchronized(this) {
            if (cause != null) return@synchronized false
            cause = error
            completion.complete(error)
        }
        if (recorded) onFirstFailure(error)
        return recorded
    }

    fun current(): Throwable? = cause

    suspend fun await(): Throwable = completion.await()
}

internal class DualVideoInputProvision {
    var provided: Boolean = false
        private set

    fun markProvided() {
        provided = true
    }
}

internal inline fun runDualVideoInputProvision(
    reject: () -> Unit,
    block: (DualVideoInputProvision) -> Unit,
) {
    val provision = DualVideoInputProvision()
    try {
        block(provision)
    } catch (error: Throwable) {
        if (!provision.provided) {
            try {
                reject()
            } catch (rejection: Throwable) {
                error.addSuppressed(rejection)
            }
        }
        throw error
    }
}

/** Default CameraEffect output option: one processed frame, then CameraX fans it out to both children. */
internal class DualVideoEffect(val processor: DualVideoProcessor) : CameraEffect(
    PREVIEW or VIDEO_CAPTURE, DualVideoProcessor.executor, processor,
    { error -> processor.fail(error) },
)

internal class DualVideoProcessor(
    @Volatile var layout: CompositeLayout,
    onFailure: (Throwable) -> Unit = {},
) : SurfaceProcessor {
    private val wired = CompletableDeferred<Unit>()
    private val failures = DualVideoFailure(onFailure)
    suspend fun awaitWiring() = wired.await()
    suspend fun awaitFailure(): Throwable = failures.await()
    fun failureOrNull(): Throwable? = failures.current()

    private var renderer: DualVideoGl? = null
    private var closed = false
    private var inputs = 0
    private var currentInput: SurfaceTexture? = null
    private val outputs = mutableMapOf<SurfaceOutput, EGLSurface>()
    private val textureTransform = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val outputTransform = FloatArray(16)

    private fun gl(): DualVideoGl = renderer ?: DualVideoGl().also { renderer = it }

    override fun onInputSurface(request: SurfaceRequest) {
        if (closed) {
            runDualVideoCallback(::fail) { request.willNotProvideSurface() }
            return
        }
        runDualVideoCallback(::fail) { provideInput(request) }
    }

    override fun onOutputSurface(output: SurfaceOutput) {
        if (closed) {
            runDualVideoCallback(::fail) { output.close() }
            return
        }
        runDualVideoCallback(::fail) { provideOutput(output) }
    }

    private fun provideInput(request: SurfaceRequest) = runDualVideoInputProvision(
        reject = { request.willNotProvideSurface() },
    ) { provision ->
        var gl: DualVideoGl? = null
        var id = 0
        var texture: SurfaceTexture? = null
        var surface: Surface? = null
        var counted = false
        try {
            val activeGl = gl().also { gl = it }
            activeGl.activate()
            id = activeGl.texture()
            texture = SurfaceTexture(id)
            val size = ImageSize(request.resolution.width, request.resolution.height)
            texture.setDefaultBufferSize(size.width, size.height)
            surface = Surface(texture)
            currentInput = texture
            inputs++
            counted = true
            val ownedTexture = texture
            val ownedSurface = surface
            request.provideSurface(ownedSurface, executor) {
                runDualVideoCallback(::fail) {
                    releaseInput(activeGl, ownedSurface, ownedTexture, id)
                }
            }
            provision.markProvided()
            texture.setOnFrameAvailableListener({
                if (closed || texture !== currentInput) return@setOnFrameAvailableListener
                runDualVideoCallback(::fail) {
                    activeGl.activate()
                    texture.updateTexImage()
                    texture.getTransformMatrix(textureTransform)
                    val snapshot = layout
                    for ((out, window) in outputs) {
                        out.updateTransformMatrix(outputTransform, identity)
                        activeGl.draw(window, out.size.width, out.size.height, size, id, snapshot,
                            outputTransform, textureTransform, texture.timestamp)
                    }
                }
            }, handler)
            if (outputs.isNotEmpty()) wired.complete(Unit)
        } catch (error: Throwable) {
            if (!provision.provided) {
                try {
                    releaseDualVideoResources(
                        { if (id != 0) { gl?.activate(); glDeleteTextures(1, intArrayOf(id), 0) } },
                        { surface?.release() },
                        { texture?.release() },
                        {
                            if (currentInput === texture) currentInput = null
                            if (counted) inputs--
                            releaseIfIdle()
                        },
                    )
                } catch (cleanup: Throwable) {
                    error.addSuppressed(cleanup)
                }
            }
            throw error
        }
    }

    private fun releaseInput(
        gl: DualVideoGl,
        surface: Surface,
        texture: SurfaceTexture,
        id: Int,
    ) {
        if (currentInput === texture) currentInput = null
        releaseDualVideoResources(
            { texture.setOnFrameAvailableListener(null) },
            { gl.activate(); glDeleteTextures(1, intArrayOf(id), 0) },
            { surface.release() },
            { texture.release() },
            { inputs--; releaseIfIdle() },
        )
    }

    private fun provideOutput(output: SurfaceOutput) {
        try {
            val surface = output.getSurface(executor) {
                runDualVideoCallback(::fail) { remove(output) }
            }
            outputs[output] = gl().window(surface)
            if (inputs != 0) wired.complete(Unit)
        } catch (error: Throwable) {
            try {
                output.close()
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    private fun remove(output: SurfaceOutput) {
        val window = outputs.remove(output)
        releaseDualVideoResources(
            { if (window != null) renderer?.remove(window) },
            { output.close() },
        )
    }

    fun fail(error: Throwable) {
        report(error)
        close()
    }

    private fun report(error: Throwable) {
        failures.record(error)
        Log.e("UltraCam:DualVideo", "Composition processor failed", error)
        wired.completeExceptionally(error)
    }

    fun close() = executor.execute {
        runDualVideoCallback(::report) {
            closed = true
            releaseDualVideoResources(
                *outputs.keys.toList().map { output -> { remove(output) } }.toTypedArray(),
                { releaseIfIdle() },
            )
        }
    }

    private fun releaseIfIdle() {
        if (closed && inputs == 0) {
            val retiring = renderer
            renderer = null
            retiring?.close()
        }
    }

    companion object {
        // A retiring input may still receive CameraX's completion callback after the next bind.
        private val handler = Handler(HandlerThread("UltraCam-DualVideo").apply { start() }.looper)
        val executor = Executor { handler.post(it) }
    }
}

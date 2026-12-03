package com.ultracam.app.core.camera

import com.ultracam.app.core.model.LensRole
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Callback and owner share a serial dispatcher. A timed-out callback still owns what it delivers. */
internal class StillResource<T : AutoCloseable> : AutoCloseable {
    private val ready = CompletableDeferred<T>()
    var value: T? = null
        private set
    private var closed = false
    private var keepWaitingAfterFailure = false
    val waiting: Boolean get() = !closed && !ready.isCompleted

    fun accept(resource: T) {
        if (!waiting) { resource.close(); return }
        value = resource
        ready.complete(resource)
    }

    fun keepWaitingAfterFailure() {
        if (waiting) keepWaitingAfterFailure = true
    }

    fun fail(error: Exception) {
        if (!keepWaitingAfterFailure) ready.completeExceptionally(error)
    }
    suspend fun await(): T = ready.await()
    override fun close() {
        closed = true
        value?.close()
        value = null
    }
}

internal interface ConcurrentStillLeg {
    val role: LensRole
    suspend fun open()
    suspend fun configure()
    fun submit()
    suspend fun frame(): ConcurrentStillFrame
    fun close()
    /** Non-null once openCamera returned, even if onOpened is still pending. */
    val pendingClose: Deferred<Unit>?
}

internal fun stillCaptureFailed(
    format: ConcurrentStillFormat, wasImageCaptured: Boolean, metadata: CompletableDeferred<*>,
    image: StillResource<*>, error: Exception,
) {
    metadata.completeExceptionally(error)
    // Camera2 can lose the result metadata and still deliver a JPEG_R buffer afterwards.
    if (wasImageCaptured && format == ConcurrentStillFormat.JPEG_R) image.keepWaitingAfterFailure()
    else image.fail(error)
}

internal fun <T> stillOutputSizes(regular: Array<T>?, highResolution: Array<T>?): List<T> =
    (regular?.asList().orEmpty() + highResolution?.asList().orEmpty()).distinct()

private suspend fun <T : Any> bounded(ms: Long, action: suspend () -> T): T =
    withTimeoutOrNull(ms) { action() } ?: throw TimeoutException("Camera2 callback timed out")

internal suspend fun runStillBatch(
    legs: List<ConcurrentStillLeg>,
    fence: StillCloseRegistry,
    onFramesReady: ConcurrentStillFramesReady = ConcurrentStillFramesReady.IGNORE,
): ConcurrentStillResult {
    if (!fence.awaitClear()) return ConcurrentStillResult(emptySet(), emptyMap(), closeConfirmed = false)
    val outcomeLock = Any()
    val submitted = mutableSetOf<LensRole>()
    val failures = mutableMapOf<LensRole, Exception>()
    val frames = mutableMapOf<LensRole, ConcurrentStillFrame>()
    var framesDelivered = false
    fun recordFailure(role: LensRole, error: Exception) {
        synchronized(outcomeLock) { failures[role] = error }
    }
    fun deliverFrames() {
        val snapshot = synchronized(outcomeLock) {
            if (framesDelivered || frames.isEmpty()) null
            else {
                framesDelivered = true
                ConcurrentStillFramesSnapshot(submitted, frames, failures)
            }
        }
        snapshot?.let(onFramesReady::onFramesReady)
    }
    suspend fun collect() {
        for (stage in listOf(ConcurrentStillLeg::open, ConcurrentStillLeg::configure)) {
            for (leg in legs) {
                try {
                    bounded(5_000) { stage(leg) }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { recordFailure(leg.role, error); return }
            }
        }
        for (leg in legs) {
            currentCoroutineContext().ensureActive()
            try {
                leg.submit()
                synchronized(outcomeLock) { submitted += leg.role }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                recordFailure(leg.role, error)
                if (synchronized(outcomeLock) { submitted.isEmpty() }) return
            }
        }
        val submittedSnapshot = synchronized(outcomeLock) { submitted.toSet() }
        coroutineScope {
            legs.filter { it.role in submittedSnapshot }.map { leg -> async {
                try {
                    val frame = bounded(15_000) { leg.frame() }
                    synchronized(outcomeLock) { frames[leg.role] = frame }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { recordFailure(leg.role, error) }
            } }.awaitAll()
        }
    }
    val closeConfirmed: Boolean
    try {
        collect()
        deliverFrames()
    } finally {
        try {
            deliverFrames()
        } finally {
            legs.mapNotNull { it.pendingClose }.forEach(fence::track)
            legs.forEach { it.close() }
            closeConfirmed = withContext(NonCancellable) { fence.awaitClear() }
        }
    }
    val outcome = synchronized(outcomeLock) {
        ConcurrentStillResult(submitted.toSet(), frames.toMap(), failures.toMap(), closeConfirmed)
    }
    return outcome
}

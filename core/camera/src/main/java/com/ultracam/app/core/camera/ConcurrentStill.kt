package com.ultracam.app.core.camera

import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole

enum class ConcurrentStillFormat { RAW, JPEG_R }

data class ConcurrentStillFrame(
    val role: LensRole,
    val cameraId: String,
    val timestampNanos: Long,
    val size: ImageSize,
    val bytes: ByteArray,
)

/** Detached, structurally immutable capture outcome. Frame payloads are transferred as read-only bytes. */
class ConcurrentStillFramesSnapshot internal constructor(
    submittedRoles: Set<LensRole>,
    frames: Map<LensRole, ConcurrentStillFrame>,
    failures: Map<LensRole, Exception>,
) {
    val submittedRoles: Set<LensRole> = submittedRoles.toSet()
    val frames: Map<LensRole, ConcurrentStillFrame> = frames.toMap()
    val failures: Map<LensRole, Exception> = failures.toMap()
}

fun interface ConcurrentStillFramesReady {
    /**
     * Called synchronously at most once, before device-close waiting, and only for a nonempty frame map.
     * Normal capture waits for every submitted leg; cancellation or failure delivers the legs completed so far.
     * Return immediately; launch durable persistence in an independently owned job.
     */
    fun onFramesReady(snapshot: ConcurrentStillFramesSnapshot)

    companion object {
        val IGNORE = ConcurrentStillFramesReady {}
    }
}

data class ConcurrentStillResult(
    /** Empty only if no capture request was accepted; never re-shoot a nonempty batch. */
    val submittedRoles: Set<LensRole>,
    val frames: Map<LensRole, ConcurrentStillFrame>,
    val failures: Map<LensRole, Exception> = emptyMap(),
    /** Snapshot at return. A timeout leaves the process close fence armed, including across cancellation. */
    val closeConfirmed: Boolean = true,
) {
    val canFallback: Boolean get() = submittedRoles.isEmpty() && closeConfirmed
}

/** Caller owns the CameraX lease, preview handoff and restoration. */
interface ConcurrentStillCapture {
    suspend fun capture(
        pair: ConcurrentPair,
        format: ConcurrentStillFormat,
        captureIds: Map<LensRole, String> = emptyMap(),
        onFramesReady: ConcurrentStillFramesReady = ConcurrentStillFramesReady.IGNORE,
    ): ConcurrentStillResult
}

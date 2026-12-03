package com.ultracam.app.core.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CameraHandoffTest {
    @Test fun closureTimeoutNeverOpensCamera2() = runTest {
        val events = mutableListOf<String>()
        val failure = runCatching {
            afterCameraClose(listOf("back", "front"), 2, { events += "release" }, {
                if (it == "front") kotlinx.coroutines.awaitCancellation()
                events += it
            }) { events += "capture" }
        }.exceptionOrNull()
        assertEquals(IllegalStateException::class.java, failure?.javaClass)
        assertEquals(listOf("release", "back"), events)
    }
    @Test fun pageReentryWhileFrontStillClosingCannotStartOldCaptureOrRestoreOldOwner() = runBlocking {
        val pages = CameraHandoffPages()
        val old = Any()
        val replacement = Any()
        val front = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val work = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                afterCameraClose(listOf("back", "front"), 2, {}, { if (it == "front") front.await() }) {
                    if (pages.current(old)) calls += "old capture"
                }
            } finally { if (pages.current(old)) calls += "old restore" }
        }
        pages.attach(old) { work.cancel() }
        pages.attach(replacement)
        front.complete(Unit)
        work.join()
        if (pages.current(replacement)) calls += "new preview"
        assertEquals(listOf("new preview"), calls)
    }
    @Test fun bothDevicesMustCloseUnderOneLeaseBeforeTakeover() = runBlocking {
        val lease = CameraSessionLease()
        val events = mutableListOf<String>()
        val front = CompletableDeferred<Unit>()
        val handoff = async(start = CoroutineStart.UNDISPATCHED) {
            lease.withLease {
                afterCameraClose(
                    listOf("back", "front"), 2, release = { events += "release" },
                    awaitClosed = { if (it == "front") front.await(); events += it },
                ) { events += "capture" }
            }
        }
        val otherOwner = async(start = CoroutineStart.UNDISPATCHED) { lease.withLease { events += "next" } }
        assertFalse(handoff.isCompleted)
        assertFalse(otherOwner.isCompleted)
        front.complete(Unit)
        handoff.await()
        otherOwner.await()
        assertEquals(listOf("release", "back", "front", "capture", "next"), events)
    }
}

package com.ultracam.app.core.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraHandoffTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun closureTimeoutBlocksNextCameraXBindUntilBothDevicesReallyClose() = runTest {
        val events = mutableListOf<String>()
        val fence = StillCloseRegistry()
        val closed = mapOf("back" to CompletableDeferred<Unit>(), "front" to CompletableDeferred())
        val handoff = async {
            runCatching {
                afterCameraClose(
                    listOf("back", "front"), 2, { events += "release" },
                    observeClosed = {
                        events += "observe:$it"
                        closed.getValue(it)
                    },
                    fence = fence,
                ) { events += "capture" }
            }.exceptionOrNull()
        }
        runCurrent()
        advanceTimeBy(4_000)
        runCurrent()
        val failure = handoff.await()
        assertEquals(IllegalStateException::class.java, failure?.javaClass)
        assertEquals(listOf("observe:back", "observe:front", "release"), events)

        var bindCount = 0
        val nextBind = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitStillClose(fence)
            bindCount++
        }
        closed.getValue("back").complete(Unit)
        runCurrent()
        assertEquals(0, bindCount)
        closed.getValue("front").complete(Unit)
        nextBind.join()
        assertEquals(1, bindCount)
    }

    @Test fun cancelledHandoffBlocksNextCameraXBindUntilBothDevicesReallyClose() = runTest {
        val fence = StillCloseRegistry()
        val back = CompletableDeferred<Unit>()
        val front = CompletableDeferred<Unit>()
        val handoff = launch(start = CoroutineStart.UNDISPATCHED) {
            afterCameraClose(
                listOf(back, front), 2, release = {},
                observeClosed = { it }, fence = fence,
            ) { error("capture must not run") }
        }
        handoff.cancelAndJoin()
        assertTrue(handoff.isCancelled)

        var bindCount = 0
        val nextBind = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitStillClose(fence)
            bindCount++
        }
        back.complete(Unit)
        assertEquals(0, bindCount)
        front.complete(Unit)
        nextBind.join()
        assertEquals(1, bindCount)
    }
    @Test fun pageReentryWhileFrontStillClosingCannotStartOldCaptureOrRestoreOldOwner() = runBlocking {
        val pages = CameraHandoffPages()
        val old = Any()
        val replacement = Any()
        val front = CompletableDeferred<Unit>()
        val fence = StillCloseRegistry()
        val calls = mutableListOf<String>()
        val work = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                afterCameraClose(
                    listOf("back", "front"), 2, {},
                    observeClosed = { if (it == "front") front else CompletableDeferred(Unit) },
                    fence = fence,
                ) {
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
        val back = CompletableDeferred<Unit>()
        val front = CompletableDeferred<Unit>()
        val fence = StillCloseRegistry()
        val handoff = async(start = CoroutineStart.UNDISPATCHED) {
            lease.withLease {
                afterCameraClose(
                    listOf("back", "front"), 2, release = { events += "release" },
                    observeClosed = {
                        if (it == "front") front.apply { invokeOnCompletion { events += "front" } }
                        else back.apply { invokeOnCompletion { events += "back" } }
                    },
                    fence = fence,
                ) { events += "capture" }
            }
        }
        val otherOwner = async(start = CoroutineStart.UNDISPATCHED) { lease.withLease { events += "next" } }
        assertFalse(handoff.isCompleted)
        assertFalse(otherOwner.isCompleted)
        back.complete(Unit)
        front.complete(Unit)
        handoff.await()
        otherOwner.await()
        assertEquals(listOf("release", "back", "front", "capture", "next"), events)
    }
}

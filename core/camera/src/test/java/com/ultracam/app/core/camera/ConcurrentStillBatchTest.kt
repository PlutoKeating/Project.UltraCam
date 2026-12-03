package com.ultracam.app.core.camera

import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ConcurrentStillBatchTest {
    @Test fun lateResourceAfterCloseIsDisposedAndPreviouslyDeliveredResourceClosesOnlyOnce() = runTest {
        val holder = StillResource<AutoCloseable>()
        val closed = mutableListOf<String>()
        val initial = AutoCloseable { closed += "first" }
        holder.accept(initial)
        assertEquals(initial, holder.await())
        holder.close()
        holder.close()
        holder.accept(AutoCloseable { closed += "late" })
        assertEquals(listOf("first", "late"), closed)
    }

    private val events = mutableListOf<String>()
    private var fail = ""
    private val fence = StillCloseRegistry()
    private val lateClose = CompletableDeferred<Unit>()
    private var delayFrontClose = false
    private inner class Leg(override val role: LensRole) : ConcurrentStillLeg {
        private fun step(name: String) {
            events += "$name:$role"
            if (events.last() == fail) throw IllegalStateException(fail)
        }
        override suspend fun open() = step("open")
        override suspend fun configure() {
            step("config")
            if (fail == "hold-config:$role") awaitCancellation()
        }
        override fun submit() = step("send")
        override suspend fun frame(): ConcurrentStillFrame {
            step("read")
            if (fail == "timeout:$role") awaitCancellation()
            if (fail == "metadata:$role") {
                val image = StillResource<AutoCloseable>()
                val metadata = CompletableDeferred<String>()
                val payload = AutoCloseable {}
                stillCaptureFailed(ConcurrentStillFormat.JPEG_R, true, metadata, image, IllegalStateException())
                image.fail(IllegalStateException("sequence aborted after captured failure"))
                image.accept(payload) // JPEG_R buffer arrived after onCaptureFailed(wasImageCaptured=true).
                check(image.await() === payload)
                check(metadata.isCancelled)
                image.close()
            }
            return ConcurrentStillFrame(role, role.name, 20L, ImageSize(1, 1), byteArrayOf(1))
        }
        override fun close() = step("close")
        override val pendingClose get() = lateClose.takeIf { role == LensRole.FRONT && delayFrontClose }
    }
    private suspend fun shoot(
        onFramesReady: ConcurrentStillFramesReady = ConcurrentStillFramesReady.IGNORE,
    ) = runStillBatch(listOf(Leg(LensRole.BACK), Leg(LensRole.FRONT)), fence, onFramesReady)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun framesAreDeliveredOnceBeforeCloseFenceWaitAndSurviveCallerCancellation() = runTest {
        delayFrontClose = true
        val snapshots = mutableListOf<ConcurrentStillFramesSnapshot>()
        val capture = launch { shoot(ConcurrentStillFramesReady(snapshots::add)) }
        runCurrent()

        assertEquals(1, snapshots.size)
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), snapshots.single().submittedRoles)
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), snapshots.single().frames.keys)
        assertTrue(snapshots.single().failures.isEmpty())

        capture.cancel()
        advanceTimeBy(3_000)
        runCurrent()
        capture.join()
        assertEquals(1, snapshots.size)

        events.clear()
        val blocked = shoot(ConcurrentStillFramesReady(snapshots::add))
        assertTrue(!blocked.closeConfirmed && events.isEmpty())
        assertEquals(1, snapshots.size)
        lateClose.complete(Unit)
        assertTrue(fence.awaitClear())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun completedBackFrameIsDeliveredWhenFrontWaitIsCancelled() = runTest {
        fail = "timeout:FRONT"
        delayFrontClose = true
        val snapshots = mutableListOf<ConcurrentStillFramesSnapshot>()
        val capture = launch { shoot(ConcurrentStillFramesReady(snapshots::add)) }
        runCurrent()

        assertTrue("正常聚合窗口不能在首帧完成时提前交付", snapshots.isEmpty())
        assertEquals(setOf("read:BACK", "read:FRONT"), events.filter { it.startsWith("read:") }.toSet())

        capture.cancel()
        runCurrent()
        advanceTimeBy(3_000)
        runCurrent()
        capture.join()

        assertEquals(1, snapshots.size)
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), snapshots.single().submittedRoles)
        assertEquals(setOf(LensRole.BACK), snapshots.single().frames.keys)
        assertTrue(snapshots.single().failures.isEmpty())

        events.clear()
        val blocked = shoot(ConcurrentStillFramesReady(snapshots::add))
        assertTrue(!blocked.closeConfirmed && !blocked.canFallback && events.isEmpty())
        assertEquals(1, snapshots.size)
        lateClose.complete(Unit)
        assertTrue(fence.awaitClear())
    }

    @Test fun jpegImageAfterFailedMetadataSurvivesWithOneRequestPerLeg() = runTest {
        fail = "metadata:FRONT"
        val result = shoot()
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), result.frames.keys)
        assertEquals(listOf("send:BACK", "send:FRONT"), events.filter { it.startsWith("send:") })
        assertTrue(!result.canFallback)
    }

    @Test fun lostRawMetadataOrMissingJpegImageRejectsLateBuffer() = runTest {
        for ((format, captured) in listOf(ConcurrentStillFormat.RAW to true, ConcurrentStillFormat.JPEG_R to false)) {
            val image = StillResource<AutoCloseable>()
            val error = IllegalStateException("capture failed")
            stillCaptureFailed(format, captured, CompletableDeferred<Unit>(), image, error)
            var disposed = false
            image.accept(AutoCloseable { disposed = true })
            assertTrue(disposed)
            val failure = runCatching { image.await() }.exceptionOrNull()
            assertTrue(generateSequence(failure) { it.cause }.any { it === error })
        }
    }

    @Test fun unsubmittedTimeoutBlocksNextOpenUntilRealClose() = runTest {
        fail = "config:FRONT"; delayFrontClose = true
        val result = shoot()
        assertTrue(result.submittedRoles.isEmpty() && !result.closeConfirmed && !result.canFallback)
        events.clear()
        assertTrue(!shoot().canFallback && events.isEmpty())
        lateClose.complete(Unit)
        assertTrue(fence.awaitClear())
        assertTrue(shoot().canFallback && events.contains("open:BACK"))
    }

    @Test fun pendingCloseDoesNotDiscardAlreadyReadFrames() = runTest {
        delayFrontClose = true
        val result = shoot()
        assertTrue(!result.closeConfirmed && !result.canFallback)
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), result.frames.keys)
    }

    @Test fun highResolutionOnlyAndOverlappingSizesAreNegotiableExactlyOnce() {
        val large = ImageSize(4000, 3000); val small = ImageSize(640, 480)
        assertEquals(listOf(large), stillOutputSizes(null, arrayOf(large)))
        assertEquals(listOf(small, large), stillOutputSizes(arrayOf(small), arrayOf(large, small)))
    }

    @Test fun bothSubmissionsPrecedeEitherRead() = runTest {
        val result = shoot()
        assertEquals(listOf("open:BACK", "open:FRONT", "config:BACK", "config:FRONT", "send:BACK", "send:FRONT"), events.take(6))
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), result.frames.keys)
        assertEquals(result.frames.keys, result.submittedRoles)
    }

    @Test fun secondOpenOrConfigurationFailureClosesBothAndPermitsFallback() = runTest {
        for (point in listOf("open:FRONT", "config:FRONT")) {
            events.clear(); fail = point
            var deliveries = 0
            val result = shoot(ConcurrentStillFramesReady { deliveries++ })
            assertTrue(result.submittedRoles.isEmpty())
            assertEquals(setOf(LensRole.FRONT), result.failures.keys)
            assertEquals(0, deliveries)
            assertTrue(events.none { it.startsWith("send") })
            assertEquals(setOf("close:BACK", "close:FRONT"), events.takeLast(2).toSet())
        }
    }

    @Test fun secondSubmitFailurePreservesFirstOutputAndForbidsFallback() = runTest {
        fail = "send:FRONT"
        val snapshots = mutableListOf<ConcurrentStillFramesSnapshot>()
        val result = shoot(ConcurrentStillFramesReady(snapshots::add))
        assertEquals(setOf(LensRole.BACK), result.submittedRoles)
        assertEquals(setOf(LensRole.BACK), result.frames.keys)
        assertEquals(setOf(LensRole.FRONT), result.failures.keys)
        assertEquals(1, snapshots.size)
        assertEquals(result.submittedRoles, snapshots.single().submittedRoles)
        assertEquals(result.frames, snapshots.single().frames)
        assertEquals(result.failures, snapshots.single().failures)
    }

    @Test fun callbackExceptionIsNotRetriedAndResourcesStillClose() = runTest {
        val expected = IllegalStateException("handoff failed")
        var deliveries = 0
        val actual = runCatching {
            shoot(ConcurrentStillFramesReady {
                deliveries++
                throw expected
            })
        }.exceptionOrNull()
        assertSame(expected, actual)
        assertEquals(1, deliveries)
        assertEquals(setOf("close:BACK", "close:FRONT"), events.takeLast(2).toSet())
    }

    @Test fun missingFirstFrameTimesOutWithoutLosingSecond() = runTest {
        fail = "timeout:BACK"
        val result = shoot()
        assertEquals(setOf(LensRole.BACK, LensRole.FRONT), result.submittedRoles)
        assertEquals(setOf(LensRole.FRONT), result.frames.keys)
        assertEquals(setOf(LensRole.BACK), result.failures.keys)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun cancelDuringConfigurationDoesNotSubmitOrConvertCancellationToFallback() = runTest {
        fail = "hold-config:FRONT"; delayFrontClose = true
        var returned = false
        val job = launch { shoot(); returned = true }
        runCurrent()
        assertEquals("config:FRONT", events.last())
        job.cancelAndJoin()
        assertTrue(!returned && events.none { it.startsWith("send") })
        assertEquals(setOf("close:BACK", "close:FRONT"), events.takeLast(2).toSet())
        assertTrue(!fence.awaitClear())
        lateClose.complete(Unit)
        assertTrue(fence.awaitClear())
    }
}

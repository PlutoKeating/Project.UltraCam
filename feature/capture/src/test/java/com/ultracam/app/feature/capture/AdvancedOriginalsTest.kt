package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.ConcurrentStillFrame
import com.ultracam.app.core.camera.ConcurrentStillResult
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.render.HdrInspection
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AdvancedOriginalsTest {
    private val back = frame(LensRole.BACK)
    private val front = frame(LensRole.FRONT)
    private fun frame(role: LensRole) = ConcurrentStillFrame(role, role.name, 12L, ImageSize(2, 2), byteArrayOf(role.ordinal.toByte()))

    @Test fun oneGainMapStillProducesTwoSdrInputsAndOnlyOneOriginal() = runBlocking {
        val saved = mutableListOf<LensRole>()
        val result = settleHdr(mapOf(back.role to back, front.role to front),
            inspect = { HdrInspection(it === front.bytes, 2, 2) }, save = { saved += it.role })
        assertEquals(listOf(front.role), saved)
        assertEquals(setOf(back.role, front.role), result.shots.keys)
        assertEquals(mapOf(back.role to OriginalIssue.NO_GAIN_MAP), result.issues)
    }

    @Test fun failedOriginalSaveDoesNotPreventTheOtherOriginalOrEitherSdrInput() = runBlocking {
        val saved = mutableListOf<LensRole>()
        val result = settleHdr(mapOf(back.role to back, front.role to front),
            inspect = { HdrInspection(true, 2, 2) }, save = {
                if (it.role == back.role) throw java.io.IOException()
                saved += it.role
            })
        assertEquals(listOf(front.role), saved)
        assertEquals(setOf(back.role, front.role), result.shots.keys)
        assertEquals(mapOf(back.role to OriginalIssue.SAVE_FAILED), result.issues)
    }

    @Test fun failedInspectionDoesNotPreventTheOtherOriginalOrSingleSdrInput() = runBlocking {
        val saved = mutableListOf<LensRole>()
        val result = settleHdr(
            mapOf(back.role to back, front.role to front),
            inspect = {
                if (it === back.bytes) throw java.io.IOException("back inspect failed")
                HdrInspection(true, 2, 2)
            },
            save = { saved += it.role },
        )

        assertEquals(listOf(LensRole.FRONT), saved)
        assertEquals(setOf(LensRole.FRONT), result.shots.keys)
        assertEquals(mapOf(LensRole.BACK to OriginalIssue.INSPECT_FAILED), result.issues)
    }

    @Test fun absentOrUndecodableRoleIsReportedAndExcludedFromSdr() = runBlocking {
        for (frames in listOf(mapOf(front.role to front), mapOf(front.role to front, back.role to back))) {
            val result = settleHdr(frames, inspect = { if (it === front.bytes) HdrInspection(true, 2, 2) else HdrInspection(false) }, save = {})
            assertEquals(setOf(front.role), result.shots.keys)
            assertEquals(mapOf(back.role to OriginalIssue.MISSING), result.issues)
        }
    }

    @Test fun onlyAnEntirelyUnsubmittedBatchCanFallback() = runBlocking {
        var fallbacks = 0
        var settlements = 0
        for (roles in listOf(emptySet(), setOf(back.role), setOf(front.role, back.role))) {
            routeStill(
                ConcurrentStillResult(roles, emptyMap()),
                onUnsubmitted = { fallbacks++ },
                onSubmitted = { settlements++ },
                onCloseUnconfirmed = {},
            )
        }
        assertEquals(1, fallbacks)
        assertEquals(2, settlements)
    }

    @Test fun unsubmittedUnconfirmedCloseNeitherFallsBackNorSettlesMissingFrames() = runBlocking {
        var fallbacks = 0
        var settlements = 0
        var closeTimeouts = 0

        routeStill(
            ConcurrentStillResult(emptySet(), emptyMap(), closeConfirmed = false),
            onUnsubmitted = { fallbacks++ },
            onSubmitted = { settlements++ },
            onCloseUnconfirmed = { closeTimeouts++ },
        )

        assertEquals(0, fallbacks)
        assertEquals(0, settlements)
        assertEquals(1, closeTimeouts)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun queuedSettlementSurvivesParentCancellationBeforeFirstDispatch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val parent = SupervisorJob()
        var settled = false
        val settlement = DurableSettlement<Unit>(CoroutineScope(parent + dispatcher)) {
            settled = true
        }

        assertTrue(settlement.launch(Unit))
        parent.cancel()
        assertFalse(settled)

        runCurrent()

        assertTrue(settled)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun unawaitedSettlementReportsFailureOnceAfterParentCancellation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val parent = SupervisorJob()
        val failures = mutableListOf<String>()
        val settlement = DurableSettlement<Unit>(
            CoroutineScope(parent + dispatcher),
            onFailure = { failures += checkNotNull(it.message) },
        ) {
            error("settlement failed")
        }

        settlement.launch(Unit)
        parent.cancel()
        runCurrent()
        settlement.launchOrAwait(Unit)

        assertEquals(listOf("settlement failed"), failures)
    }
}

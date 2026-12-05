package com.ultracam.app.feature.capture

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CameraHandoff
import com.ultracam.app.core.camera.CameraPreviewHost
import com.ultracam.app.core.camera.ConcurrentStillCapture
import com.ultracam.app.core.camera.ConcurrentStillFormat
import com.ultracam.app.core.camera.ConcurrentStillFrame
import com.ultracam.app.core.camera.ConcurrentStillFramesReady
import com.ultracam.app.core.camera.ConcurrentStillFramesSnapshot
import com.ultracam.app.core.camera.ConcurrentStillResult
import com.ultracam.app.core.camera.DualVideoProcessingFailure
import com.ultracam.app.core.camera.CaptureSessionState
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RecordingSessionCoordinator
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.FormatCapability
import com.ultracam.app.core.model.CapturePairResult
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Negotiation
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.Shot
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.style.CubeLut
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.ui.R
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 真正驱动 [CaptureViewModel] 的 JVM 单测：只 mock 端口，不重写状态决策。
 *
 * 覆盖双击快门只拍一次、视频版式只提交一次、不支持版式不提交也不开录、
 * 录像 SAVED/FAILED 的状态投影，以及失败提示可关闭后重试。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CaptureViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        CameraCapabilityState.reset()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        CameraCapabilityState.reset()
    }

    @Test
    fun selectAndAdjustWhileBackgroundLutReadIsPaused() {
        val h = harness()
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val ui = Thread.currentThread()
            every { h.styleRepository.importedLuts() } answers {
                check(Thread.currentThread() !== ui) { "Index queried on the UI thread" }
                listOf(LutEntry("a", "Film", 33, 0))
            }
            runBlocking { h.viewModel.refreshStyleEntries() }
            coEvery { h.styleRepository.preload(any()) } coAnswers {
                withContext(Dispatchers.IO) {
                    reading.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    mapOf("a" to CubeLut.identity(2))
                }
            }
            h.viewModel.onVisibleStyleEntries(listOf("lut:a"))
            assertTrue(reading.await(10, TimeUnit.SECONDS))
            h.viewModel.setPreset("lut:a")
            h.viewModel.setIntensity(0.3f)
            assertEquals("a", h.viewModel.state.value.style.lutId)
            assertEquals(0.3f, h.viewModel.state.value.style.intensity)
            assertTrue(h.viewModel.state.value.loadedLuts.isEmpty())
        } finally {
            h.close()
            release.countDown()
        }
    }

    @Test
    fun scrollDropsOldLutsBeforeNewWindowCompletesWithoutChangingSelection() {
        val h = harness()
        try {
            every { h.styleRepository.importedLuts() } returns (1..6).map { LutEntry("$it", "$it", 33, 0) }
            runBlocking { h.viewModel.refreshStyleEntries() }
            val lut = CubeLut.identity(2)
            val next = CompletableDeferred<Map<String, CubeLut>>()
            coEvery { h.styleRepository.preload(any()) } coAnswers {
                val ids = firstArg<Set<String>>()
                if ("5" in ids) next.await() else ids.associateWith { lut }
            }
            h.viewModel.setPreset("lut:1")
            h.viewModel.onVisibleStyleEntries(listOf("lut:2", "lut:3"))
            assertEquals(setOf("1", "2", "3", "4"), h.viewModel.state.value.loadedLuts.keys)
            h.viewModel.onVisibleStyleEntries(listOf("lut:5"))
            h.viewModel.setIntensity(0.4f)
            verify(exactly = 1) { h.styleRepository.importedLuts() }
            assertEquals(setOf("1"), h.viewModel.state.value.loadedLuts.keys)
            assertEquals("lut:1", h.viewModel.state.value.selectedEntryId)
            next.complete(mapOf("5" to lut, "6" to lut, "1" to lut))
            assertEquals(setOf("1", "5", "6"), h.viewModel.state.value.loadedLuts.keys)
        } finally {
            h.close()
        }
    }

    @Test
    fun lateResultFromFirstVisitCannotReplaceSecondVisitToSameWindow() {
        val h = harness()
        try {
            every { h.styleRepository.importedLuts() } returns listOf(LutEntry("a", "a", 33, 0))
            runBlocking { h.viewModel.refreshStyleEntries() }
            val pending = mutableListOf<Continuation<Map<String, CubeLut>>>()
            coEvery { h.styleRepository.preload(setOf("a")) } coAnswers {
                suspendCoroutine { pending += it }
            }
            h.viewModel.onVisibleStyleEntries(emptyList())
            h.viewModel.setPreset("lut:a")
            h.viewModel.setPreset(com.ultracam.app.core.model.StylePresets.NATURAL_ID)
            h.viewModel.setPreset("lut:a")
            assertEquals(2, pending.size)
            val current = CubeLut.identity(2)
            pending[1].resume(mapOf("a" to current))
            pending[0].resume(mapOf("a" to CubeLut.identity(2)))
            assertEquals(mapOf("a" to current), h.viewModel.state.value.loadedLuts)
        } finally {
            h.close()
        }
    }

    @Test
    fun doubleShutterSubmitsOneCapture() {
        val harness = harness()
        val gate = CompletableDeferred<CapturePairResult>()
        var captures = 0
        coEvery { harness.controller.captureBoth(any()) } coAnswers {
            captures += 1
            gate.await()
        }

        harness.viewModel.shutter()
        harness.viewModel.shutter()

        assertEquals(1, captures)
        assertTrue(harness.viewModel.state.value.shutterPending)
        harness.close()
    }

    @Test
    fun toolsExposeOneExclusivePanelAndToggleClosesTheActivePanel() {
        val h = harness()

        h.viewModel.toggleTools()
        assertEquals(CaptureToolPanel.ROOT, h.viewModel.state.value.toolPanel)
        h.viewModel.openManualTools()
        assertEquals(CaptureToolPanel.MANUAL, h.viewModel.state.value.toolPanel)
        h.viewModel.openLayoutTools()
        assertEquals(CaptureToolPanel.LAYOUT, h.viewModel.state.value.toolPanel)
        h.viewModel.toggleTools()
        assertEquals(CaptureToolPanel.CLOSED, h.viewModel.state.value.toolPanel)

        h.close()
    }

    @Test
    fun busyRecordingAndStagedSequentialStatesCloseOrRejectTools() {
        val busy = harness()
        every { busy.handoff.current(any()) } returns true
        val busyHost = mockk<CameraPreviewHost>()
        every { busyHost.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        val cameraReady = CompletableDeferred<Unit>()
        coEvery { busy.controller.openPhoto(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            cameraReady.await()
            CaptureMode.CONCURRENT
        }
        busy.viewModel.attach(busyHost, mockk(relaxed = true))
        assertTrue(busy.viewModel.state.value.busy)
        busy.viewModel.toggleTools()
        assertEquals(CaptureToolPanel.CLOSED, busy.viewModel.state.value.toolPanel)
        cameraReady.complete(Unit)
        busy.close()

        for (phase in listOf(RecordingPhase.STARTING, RecordingPhase.RECORDING, RecordingPhase.FINALIZING)) {
            val recording = harness()
            recording.viewModel.toggleTools()
            assertEquals(CaptureToolPanel.ROOT, recording.viewModel.state.value.toolPanel)
            recording.coordinatorState.value = RecordingState(phase, 0L, null, null)
            assertEquals("$phase closes tools", CaptureToolPanel.CLOSED, recording.viewModel.state.value.toolPanel)
            recording.viewModel.toggleTools()
            assertEquals("$phase rejects tools", CaptureToolPanel.CLOSED, recording.viewModel.state.value.toolPanel)
            recording.close()
        }

        val staged = harness(sequentialCapabilities())
        coEvery { staged.controller.captureOne(any()) } returns Shot(
            jpeg = ByteArray(4),
            size = ImageSize(1, 1),
            role = LensRole.BACK,
        )
        staged.viewModel.toggleTools()
        staged.viewModel.shutter()
        assertEquals(SequentialStage.AWAITING_FLIP, staged.viewModel.state.value.sequentialStage)
        assertEquals(CaptureToolPanel.CLOSED, staged.viewModel.state.value.toolPanel)
        staged.viewModel.toggleTools()
        assertEquals(CaptureToolPanel.CLOSED, staged.viewModel.state.value.toolPanel)
        staged.close()
    }

    @Test
    fun rawToolClosesRootAndSubmitsExactlyOnce() {
        val h = advancedHarness(CaptureFormat.RAW)
        val frame = ConcurrentStillFrame(LensRole.BACK, "0", 17L, ImageSize(2, 2), byteArrayOf(7))
        coEvery { h.still.capture(any(), ConcurrentStillFormat.RAW, any(), any()) } returns
            ConcurrentStillResult(setOf(LensRole.BACK), mapOf(LensRole.BACK to frame))

        h.viewModel.toggleTools()
        h.viewModel.captureRawFromTools()
        h.viewModel.captureRawFromTools()

        assertEquals(CaptureToolPanel.CLOSED, h.viewModel.state.value.toolPanel)
        coVerify(exactly = 1) { h.still.capture(any(), ConcurrentStillFormat.RAW, any(), any()) }
        h.close()
    }

    @Test
    fun flashLoadsFromSettingsAndEveryCyclePersistsWithoutChangingWatermarkText() {
        val h = harness(initialSettings = SettingsSnapshot(flashMode = "AUTO", watermarkText = "Pluto"))

        assertEquals(com.ultracam.app.core.camera.FlashSetting.AUTO, h.viewModel.state.value.flash)
        h.viewModel.cycleFlash()

        assertEquals(com.ultracam.app.core.camera.FlashSetting.ON, h.viewModel.state.value.flash)
        assertEquals("ON", h.settingsState.value.flashMode)
        assertEquals("Pluto", h.settingsState.value.watermarkText)
        verify(exactly = 1) { h.settings.update(any()) }
        h.close()
    }

    @Test
    fun latestGalleryRefreshesOnAttachAndAfterSuccessfulPhotoSave() {
        val h = harness(singleBackCapabilities())
        val uri = mockk<Uri>()
        val thumbnail = mockk<Bitmap>()
        val item = GalleryItem(uri, "UltraCam_latest.jpg", 2L, 24, 24)
        coEvery { h.gallery.items(1, any()) } returnsMany listOf(emptyList(), listOf(item))
        coEvery { h.gallery.loadThumbnail(uri, any()) } returns thumbnail
        every { h.handoff.current(any()) } returns true
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        coEvery { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), any()) } returns CaptureMode.SINGLE_BACK
        coEvery { h.controller.captureOne(any()) } returns Shot(byteArrayOf(1), ImageSize(2, 2), LensRole.BACK)
        val output = com.ultracam.app.core.render.RenderOutput(byteArrayOf(2), 2, 2, mockk(relaxed = true))
        coEvery { h.pipeline.renderSingle(any(), any(), any(), any(), any(), any(), anyNullable()) } returns output
        coEvery { h.persistence.savePhoto(any(), any(), any(), any()) } returns mockk()

        h.viewModel.attach(host, mockk(relaxed = true))
        h.viewModel.shutter()

        coVerify(exactly = 2) { h.gallery.items(1, any()) }
        coVerify(exactly = 1) { h.gallery.loadThumbnail(uri, any()) }
        assertSame(thumbnail, h.viewModel.state.value.latestGalleryThumbnail)
        assertEquals("UltraCam_latest.jpg", h.viewModel.state.value.latestGalleryName)
        h.close()
    }

    @Test
    fun lateGalleryResultCannotReplaceNewerThumbnail() {
        val h = harness()
        val staleUri = mockk<Uri>()
        val freshUri = mockk<Uri>()
        val staleBitmap = mockk<Bitmap>()
        val freshBitmap = mockk<Bitmap>()
        val pending = mutableListOf<Continuation<List<GalleryItem>>>()
        var query = 0
        coEvery { h.gallery.items(1, any()) } coAnswers {
            query += 1
            if (query == 1) {
                suspendCoroutine { pending += it }
            } else {
                listOf(GalleryItem(freshUri, "fresh.jpg", 2L, 10, 10))
            }
        }
        coEvery { h.gallery.loadThumbnail(staleUri, any()) } returns staleBitmap
        coEvery { h.gallery.loadThumbnail(freshUri, any()) } returns freshBitmap

        h.viewModel.refreshLatestGallery()
        h.viewModel.refreshLatestGallery()
        assertSame(freshBitmap, h.viewModel.state.value.latestGalleryThumbnail)
        pending.single().resume(listOf(GalleryItem(staleUri, "stale.jpg", 1L, 10, 10)))

        assertSame(freshBitmap, h.viewModel.state.value.latestGalleryThumbnail)
        assertEquals("fresh.jpg", h.viewModel.state.value.latestGalleryName)
        h.close()
    }

    @Test
    fun galleryDecodeFailureFallsBackSilentlyWithoutBlockingShutter() {
        val h = harness(singleBackCapabilities())
        val uri = mockk<Uri>()
        val item = GalleryItem(uri, "broken.jpg", 1L, 10, 10)
        coEvery { h.gallery.items(1, any()) } returns listOf(item)
        coEvery { h.gallery.loadThumbnail(uri, any()) } throws java.io.IOException("decode")

        h.viewModel.refreshLatestGallery()

        assertNull(h.viewModel.state.value.latestGalleryThumbnail)
        assertNull(h.viewModel.state.value.latestGalleryName)
        assertNull(h.viewModel.state.value.error)

        val queryPending = mutableListOf<Continuation<List<GalleryItem>>>()
        coEvery { h.gallery.items(1, any()) } coAnswers { suspendCoroutine { queryPending += it } }
        every { h.handoff.current(any()) } returns true
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        coEvery { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), any()) } returns CaptureMode.SINGLE_BACK
        val capturePending = CompletableDeferred<Shot>()
        coEvery { h.controller.captureOne(any()) } coAnswers { capturePending.await() }

        h.viewModel.attach(host, mockk(relaxed = true))
        h.viewModel.shutter()

        coVerify(exactly = 1) { h.controller.captureOne(any()) }
        assertTrue(h.viewModel.state.value.shutterPending)
        capturePending.cancel()
        h.close()
    }

    @Test fun firstVideoProcessingFailureDegradesAndReopensBeforeAcknowledgementWithoutShutter() {
        val h = harness()
        every { h.handoff.current(any()) } returns true
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        val owner = mockk<androidx.lifecycle.LifecycleOwner>()
        h.viewModel.attach(host, owner)
        coEvery { h.controller.openVideo(any(), any(), any()) } returns false
        h.viewModel.setVideoMode(true)
        val failure = DualVideoProcessingFailure(7L, IllegalStateException("first frame failed"))
        every { h.controller.acknowledgeVideoProcessingFailure(failure) } answers {
            assertEquals(com.ultracam.app.core.model.DegradeReason.FRAME_STALL, h.viewModel.state.value.degradeNote)
            true
        }

        h.processingFailure.value = failure

        assertEquals(com.ultracam.app.core.model.DegradeReason.FRAME_STALL, h.viewModel.state.value.degradeNote)
        coVerify(exactly = 1) { h.controller.acknowledgeVideoProcessingFailure(failure) }
        coVerify(exactly = 2) { h.controller.openVideo(owner, any(), any()) }
        h.close()
    }

    @Test fun videoProcessingFailureIsNotHandledBeforeCapabilitiesLoad() {
        val capabilitiesReady = CompletableDeferred<CameraCapabilities>()
        val h = Harness(
            capabilities(),
            object : CameraCapabilityProbe {
                override suspend fun probe(): CameraCapabilities = capabilitiesReady.await()
                override suspend fun refresh(): CameraCapabilities = capabilitiesReady.await()
            },
        )
        val failure = DualVideoProcessingFailure(8L, IllegalStateException("early frame failed"))

        h.processingFailure.value = failure

        assertNull(h.viewModel.state.value.capabilities)
        assertNull(h.viewModel.state.value.degradeNote)
        verify(exactly = 0) { h.controller.acknowledgeVideoProcessingFailure(any()) }
        h.close()
    }

    @Test
    fun submittedRawKeepsWorkingRoleWithoutSequentialReshoot() {
        val h = advancedHarness(CaptureFormat.RAW)
        val frame = ConcurrentStillFrame(LensRole.FRONT, "1", 19L, ImageSize(2, 2), byteArrayOf(11))
        coEvery { h.still.capture(any(), ConcurrentStillFormat.RAW, any(), any()) } returns ConcurrentStillResult(
            setOf(LensRole.BACK, LensRole.FRONT), mapOf(frame.role to frame),
        )
        h.viewModel.captureRaw()
        coVerify(exactly = 1) { h.gallery.saveRaw(frame.bytes, any(), LensRole.FRONT, 19L) }
        coVerify(exactly = 0) { h.rawCapturer.captureDngsLocked(any(), any(), any()) }
        assertEquals(1, h.viewModel.state.value.savedNote?.rawFiles)
        assertEquals(mapOf(LensRole.BACK to OriginalIssue.MISSING), h.viewModel.state.value.error?.originalIssues)
        h.close()
    }

    @Test
    fun unsubmittedHdrRestoresOrdinaryPreviewOnceThenUsesBothJpegShutters() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } returns ConcurrentStillResult(emptySet(), emptyMap())
        coEvery { h.controller.captureBoth(any()) } returns CapturePairResult.Failed
        h.viewModel.shutter()
        coVerify(exactly = 1) { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) }
        coVerify(exactly = 1) { h.controller.captureBoth(any()) }
        // Initial attach plus fallback; finally must not rebind a third time.
        coVerify(exactly = 2) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
        assertEquals(HdrNotice.CAMERA_REJECTED, h.viewModel.state.value.hdrNote)
        h.close()
    }

    @Test fun submittedHdrOriginalWriteFailureStillPublishesOnlyOneCompositeWithoutReshooting() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        val frames = LensRole.entries.associateWith { role ->
            ConcurrentStillFrame(role, role.name, 24L, ImageSize(8, 8), byteArrayOf(role.ordinal.toByte()))
        }
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } returns ConcurrentStillResult(frames.keys, frames)
        coEvery { h.pipeline.inspect(any()) } returns com.ultracam.app.core.render.HdrInspection(true, 8, 8)
        coEvery { h.gallery.saveHdrOriginal(any(), any(), LensRole.BACK) } throws java.io.IOException()
        val output = com.ultracam.app.core.render.RenderOutput(byteArrayOf(33), 8, 8, mockk(relaxed = true))
        coEvery { h.pipeline.render(any<com.ultracam.app.core.model.RawCapturePair>(), any(), any(), any(), anyNullable()) } returns output
        h.viewModel.shutter()
        coVerify(exactly = 1) { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) }
        coVerify(exactly = 1) { h.gallery.saveHdrOriginal(frames.getValue(LensRole.FRONT).bytes, any(), LensRole.FRONT) }
        coVerify(exactly = 1) { h.persistence.savePhoto(output.jpeg, any(), output.sidecar, any()) }
        coVerify(exactly = 0) { h.controller.captureBoth(any()) }
        assertEquals(mapOf(LensRole.BACK to OriginalIssue.SAVE_FAILED), h.viewModel.state.value.error?.originalIssues)
        h.close()
    }

    private fun advancedHarness(format: CaptureFormat): Harness {
        val h = harness(capabilities().copy(formats = mapOf(format to FormatCapability(CapabilityLevel.VERIFIED, "QUERY_VERIFIED"))))
        h.settingsState.value = SettingsSnapshot(ultraHdrPreferred = format == CaptureFormat.ULTRA_HDR)
        every { h.handoff.current(any()) } returns true
        coEvery { h.handoff.take<Any?>(any(), any()) } coAnswers { secondArg<suspend () -> Any?>().invoke() }
        coEvery { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), any()) } returns CaptureMode.CONCURRENT
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        h.viewModel.attach(host, mockk(relaxed = true))
        return h
    }

    @Test fun stagedPairRebindsSecondaryToReturningPageBeforeUnlockingSecondShutter() {
        val h = harness(sequentialCapabilities())
        val first = Shot(byteArrayOf(1), ImageSize(2, 2), LensRole.BACK)
        val second = Shot(byteArrayOf(2), ImageSize(2, 2), LensRole.FRONT)
        every { h.handoff.current(any()) } returns true
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        coEvery { h.controller.openPhoto(any(), any(), any(), anyNullable(), any(), any(), any()) } returns CaptureMode.SEQUENTIAL
        h.viewModel.attach(host, mockk(relaxed = true))
        coEvery { h.controller.captureOne(any()) } returnsMany listOf(first, second)
        h.viewModel.shutter()
        h.viewModel.requestFlip()
        assertEquals(SequentialStage.AWAITING_SECOND_SHUTTER, h.viewModel.state.value.sequentialStage)
        h.viewModel.detach()
        val newOwner = mockk<androidx.lifecycle.LifecycleOwner>()
        val ready = CompletableDeferred<Unit>()
        coEvery { h.controller.bindLens(newOwner, host, LensRole.FRONT, any(), any()) } coAnswers { ready.await() }
        h.viewModel.attach(host, newOwner)
        assertFalse(h.viewModel.state.value.shutterEnabled)
        h.viewModel.shutter()
        coVerify(exactly = 1) { h.controller.captureOne(any()) }
        ready.complete(Unit)
        assertTrue(h.viewModel.state.value.shutterEnabled)
        h.viewModel.shutter()
        coVerify(exactly = 1) { h.pipeline.render(match<com.ultracam.app.core.model.RawCapturePair> {
            it.primary === first && it.secondary === second
        }, any(), any(), any(), anyNullable()) }
        h.close()
    }

    @Test fun stopDuringFlipRebindsSecondaryWithCurrentOwnerBeforeUnlockingShutter() {
        val h = harness(sequentialCapabilities())
        val first = Shot(byteArrayOf(1), ImageSize(2, 2), LensRole.BACK)
        every { h.handoff.current(any()) } returns true
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        coEvery { h.controller.openPhoto(any(), any(), any(), anyNullable(), any(), any(), any()) } returns CaptureMode.SEQUENTIAL
        val oldOwner = mockk<androidx.lifecycle.LifecycleOwner>()
        h.viewModel.attach(host, oldOwner)
        coEvery { h.controller.captureOne(any()) } returns first
        h.viewModel.shutter()

        val oldBinding = CompletableDeferred<Unit>()
        coEvery { h.controller.bindLens(oldOwner, host, LensRole.FRONT, any(), any()) } coAnswers {
            oldBinding.await()
        }
        h.viewModel.requestFlip()
        assertFalse(h.viewModel.state.value.shutterEnabled)
        h.viewModel.detach(host, oldOwner)

        val currentOwner = mockk<androidx.lifecycle.LifecycleOwner>()
        val currentBinding = CompletableDeferred<Unit>()
        coEvery { h.controller.bindLens(currentOwner, host, LensRole.FRONT, any(), any()) } coAnswers {
            currentBinding.await()
        }
        h.viewModel.attach(host, currentOwner)

        assertFalse(h.viewModel.state.value.shutterEnabled)
        coVerify(exactly = 1) { h.controller.bindLens(currentOwner, host, LensRole.FRONT, any(), any()) }
        currentBinding.complete(Unit)
        assertEquals(SequentialStage.AWAITING_SECOND_SHUTTER, h.viewModel.state.value.sequentialStage)
        assertTrue(h.viewModel.state.value.shutterEnabled)
        h.close()
    }

    @Test fun detachDuringEachRawSavePublishesBothDeliveredFramesWithoutRestoringOldOwner() {
        for (paused in LensRole.entries) {
            val h = advancedHarness(CaptureFormat.RAW)
            val frames = LensRole.entries.associateWith { ConcurrentStillFrame(it, it.name, 32L, ImageSize(2, 2), byteArrayOf(7)) }
            coEvery { h.still.capture(any(), any(), any(), any()) } returns ConcurrentStillResult(frames.keys, frames)
            val ready = CompletableDeferred<Unit>()
            val saved = mutableListOf<LensRole>()
            coEvery { h.gallery.saveRaw(any(), any(), any(), any()) } coAnswers {
                val role = thirdArg<LensRole>()
                if (role == paused) ready.await()
                saved += role
                mockk()
            }
            h.viewModel.captureRaw()
            h.viewModel.detach()
            ready.complete(Unit)
            assertEquals(LensRole.entries, saved)
            coVerify(exactly = 1) { h.still.capture(any(), any(), any(), any()) }
            coVerify(exactly = 1) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), any()) }
            h.close()
        }
    }

    @Test fun framesReadyRawSettlementSurvivesDetachAndViewModelCancellation() {
        val h = advancedHarness(CaptureFormat.RAW)
        val frames = LensRole.entries.associateWith {
            ConcurrentStillFrame(it, it.name, 41L, ImageSize(2, 2), byteArrayOf(it.ordinal.toByte()))
        }
        val snapshot = mockk<ConcurrentStillFramesSnapshot>()
        every { snapshot.frames } returns frames
        every { snapshot.submittedRoles } returns frames.keys
        every { snapshot.failures } returns emptyMap()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.RAW, any(), any()) } coAnswers {
            arg<ConcurrentStillFramesReady>(3).onFramesReady(snapshot)
            kotlinx.coroutines.awaitCancellation()
        }
        val firstSave = CompletableDeferred<Unit>()
        coEvery { h.gallery.saveRaw(any(), any(), LensRole.BACK, any()) } coAnswers {
            firstSave.await()
            mockk()
        }

        h.viewModel.captureRaw()
        h.viewModel.detach()
        h.close()
        firstSave.complete(Unit)

        for (role in LensRole.entries) {
            coVerify(exactly = 1) { h.gallery.saveRaw(frames.getValue(role).bytes, any(), role, 41L) }
        }
        coVerify(exactly = 0) { h.rawCapturer.captureDngsLocked(any(), any(), any()) }
    }

    @Test fun framesReadySingleRawSavesOnceWithoutFallbackOrFinalReturn() {
        val h = advancedHarness(CaptureFormat.RAW)
        val back = ConcurrentStillFrame(LensRole.BACK, "0", 43L, ImageSize(2, 2), byteArrayOf(4))
        val snapshot = mockk<ConcurrentStillFramesSnapshot>()
        every { snapshot.frames } returns mapOf(LensRole.BACK to back)
        every { snapshot.submittedRoles } returns LensRole.entries.toSet()
        every { snapshot.failures } returns emptyMap()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.RAW, any(), any()) } coAnswers {
            arg<ConcurrentStillFramesReady>(3).onFramesReady(snapshot)
            kotlinx.coroutines.awaitCancellation()
        }

        h.viewModel.captureRaw()
        h.viewModel.detach()

        coVerify(exactly = 1) { h.gallery.saveRaw(back.bytes, any(), LensRole.BACK, 43L) }
        coVerify(exactly = 0) { h.gallery.saveRaw(any(), any(), LensRole.FRONT, any()) }
        coVerify(exactly = 0) { h.rawCapturer.captureDngsLocked(any(), any(), any()) }
        assertEquals(mapOf(LensRole.FRONT to OriginalIssue.MISSING), h.viewModel.state.value.error?.originalIssues)
        h.close()
    }

    @Test fun framesReadyAndFinalReturnSettleRawExactlyOnce() {
        val h = advancedHarness(CaptureFormat.RAW)
        val frames = LensRole.entries.associateWith {
            ConcurrentStillFrame(it, it.name, 45L, ImageSize(2, 2), byteArrayOf(it.ordinal.toByte()))
        }
        val snapshot = mockk<ConcurrentStillFramesSnapshot>()
        every { snapshot.frames } returns frames
        every { snapshot.submittedRoles } returns frames.keys
        every { snapshot.failures } returns emptyMap()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.RAW, any(), any()) } coAnswers {
            arg<ConcurrentStillFramesReady>(3).onFramesReady(snapshot)
            ConcurrentStillResult(frames.keys, frames)
        }

        h.viewModel.captureRaw()

        for (role in LensRole.entries) {
            coVerify(exactly = 1) { h.gallery.saveRaw(frames.getValue(role).bytes, any(), role, 45L) }
        }
        coVerify(exactly = 0) { h.rawCapturer.captureDngsLocked(any(), any(), any()) }
        h.close()
    }

    @Test fun sequentialFallbackSaveFailureRetainsBackAndReportsFrontWriteFailure() {
        val h = advancedHarness(CaptureFormat.RAW)
        coEvery { h.still.capture(any(), any(), any(), any()) } returns ConcurrentStillResult(emptySet(), emptyMap())
        coEvery { h.rawCapturer.captureDngsLocked(any(), any(), any()) } coAnswers {
            val save = thirdArg<suspend (com.ultracam.app.core.model.RawCaptureResult) -> Unit>()
            firstArg<List<com.ultracam.app.core.model.RawCameraTarget>>().map { target ->
                com.ultracam.app.core.model.RawCaptureResult(byteArrayOf(7), target.cameraId, target.role, 7L, ImageSize(2, 2)).also { save(it) }
            }
        }
        coEvery { h.gallery.saveRaw(any(), any(), LensRole.FRONT, any()) } throws java.io.IOException()
        h.viewModel.captureRaw()
        val state = h.viewModel.state.value
        assertEquals(mapOf(LensRole.FRONT to OriginalIssue.SAVE_FAILED), state.error?.originalIssues)
        assertEquals(true, state.error?.rawSequentialFallback)
        assertEquals(1, state.error?.rawSavedCount)
        assertEquals(1, state.savedNote?.rawFiles)
        assertTrue(state.savedNote!!.kinds.contains(SavedNoteKind.RAW_SEQUENTIAL_FALLBACK))
        coVerify(exactly = 1) { h.still.capture(any(), any(), any(), any()) }
        coVerify(exactly = 1) { h.rawCapturer.captureDngsLocked(any(), any(), any()) }
        coVerify(exactly = 1) { h.gallery.saveRaw(any(), any(), LensRole.BACK, any()) }
        h.close()
    }

    @Test fun sequentialFallbackCaptureFailureKeepsSavedCountAndFallbackExplanation() {
        val h = advancedHarness(CaptureFormat.RAW)
        coEvery { h.still.capture(any(), any(), any(), any()) } returns ConcurrentStillResult(emptySet(), emptyMap())
        coEvery { h.rawCapturer.captureDngsLocked(any(), any(), any()) } coAnswers {
            val targets = firstArg<List<com.ultracam.app.core.model.RawCameraTarget>>()
            val save = thirdArg<suspend (com.ultracam.app.core.model.RawCaptureResult) -> Unit>()
            val back = com.ultracam.app.core.model.RawCaptureResult(
                byteArrayOf(7), targets[0].cameraId, targets[0].role, 7L, ImageSize(2, 2),
            )
            save(back)
            throw com.ultracam.app.core.camera.RawCaptureBatchFailure(
                captured = listOf(back),
                failedTarget = targets[1],
                stage = com.ultracam.app.core.camera.RawCaptureFailureStage.CAPTURE,
                cause = java.io.IOException("front capture failed"),
            )
        }

        h.viewModel.captureRaw()

        val state = h.viewModel.state.value
        assertEquals(CaptureErrorKind.RAW_PARTIAL_FAILED, state.error?.kind)
        assertEquals(LensRole.FRONT, state.error?.rawRole)
        assertEquals(1, state.error?.rawSavedCount)
        assertTrue(state.error!!.rawSequentialFallback)
        assertEquals(1, state.savedNote?.rawFiles)
        assertTrue(state.savedNote!!.kinds.contains(SavedNoteKind.RAW_SEQUENTIAL_FALLBACK))
        coVerify(exactly = 1) { h.gallery.saveRaw(any(), any(), LensRole.BACK, any()) }
        h.close()
    }

    @Test fun rawPartialMessagesIncludeFallbackSaveFailureAndOtherRoleCaptureFailure() {
        val error = CaptureError(
            kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
            rawSavedCount = 0,
            rawRole = LensRole.FRONT,
            originalIssues = mapOf(LensRole.BACK to OriginalIssue.SAVE_FAILED),
            rawSequentialFallback = true,
        )

        val messages = rawPartialMessageResources(error)

        assertEquals(
            listOf(
                R.string.capture_raw_fallback_saved_count,
                R.string.capture_original_save_failed,
                R.string.capture_error_raw_partial,
            ),
            messages.map { it.resourceId },
        )
        assertEquals(LensRole.BACK, messages[1].role)
        assertEquals(LensRole.FRONT, messages[2].role)
    }

    @Test fun recordingFailuresProjectToLocalizedResources() {
        assertEquals(
            R.string.capture_error_recording_code,
            recordingFailureResourceId(RecordingFailure.Camera(7)),
        )
        assertEquals(
            R.string.capture_error_recording_processing,
            recordingFailureResourceId(RecordingFailure.Processing),
        )
        assertEquals(
            R.string.capture_error_recording_timeout,
            recordingFailureResourceId(RecordingFailure.FinalizeTimeout),
        )
        assertEquals(
            R.string.capture_error_recording_storage,
            recordingFailureResourceId(RecordingFailure.Persistence),
        )
        assertEquals(R.string.capture_recording_failed, recordingFailureResourceId(null))
    }

    @Test fun sequentialFallbackPreservesSaveIssueWhenOtherRoleCaptureFails() {
        val h = advancedHarness(CaptureFormat.RAW)
        coEvery { h.still.capture(any(), any(), any(), any()) } returns ConcurrentStillResult(emptySet(), emptyMap())
        coEvery { h.gallery.saveRaw(any(), any(), LensRole.BACK, any()) } throws java.io.IOException("back save failed")
        coEvery { h.rawCapturer.captureDngsLocked(any(), any(), any()) } coAnswers {
            val targets = firstArg<List<com.ultracam.app.core.model.RawCameraTarget>>()
            val save = thirdArg<suspend (com.ultracam.app.core.model.RawCaptureResult) -> Unit>()
            val back = com.ultracam.app.core.model.RawCaptureResult(
                byteArrayOf(7), targets[0].cameraId, targets[0].role, 7L, ImageSize(2, 2),
            )
            save(back)
            throw com.ultracam.app.core.camera.RawCaptureBatchFailure(
                captured = emptyList(),
                failedTarget = targets[1],
                stage = com.ultracam.app.core.camera.RawCaptureFailureStage.CAPTURE,
                cause = java.io.IOException("front capture failed"),
            )
        }

        h.viewModel.captureRaw()

        val error = h.viewModel.state.value.error!!
        assertEquals(CaptureErrorKind.RAW_PARTIAL_FAILED, error.kind)
        assertEquals(mapOf(LensRole.BACK to OriginalIssue.SAVE_FAILED), error.originalIssues)
        assertEquals(LensRole.FRONT, error.rawRole)
        assertTrue(error.rawSequentialFallback)
        assertEquals(
            listOf(
                R.string.capture_raw_fallback_saved_count,
                R.string.capture_original_save_failed,
                R.string.capture_error_raw_partial,
            ),
            rawPartialMessageResources(error).map { it.resourceId },
        )
        h.close()
    }

    @Test fun unconfirmedClosePreventsRawFallbackAndBindsOnlyCurrentOwnerAfterClose() {
        val h = advancedHarness(CaptureFormat.RAW)
        val closed = CompletableDeferred<Unit>()
        coEvery { h.handoff.awaitReady() } coAnswers { closed.await() }
        coEvery { h.still.capture(any(), any(), any(), any()) } returns ConcurrentStillResult(emptySet(), emptyMap(), closeConfirmed = false)
        h.viewModel.captureRaw()
        assertEquals(CaptureErrorKind.CAMERA_RELEASE_TIMEOUT, h.viewModel.state.value.error?.kind)
        assertEquals(
            R.string.capture_error_camera_release_timeout,
            captureErrorResourceId(checkNotNull(h.viewModel.state.value.error)),
        )
        coVerify(exactly = 0) { h.gallery.saveRaw(any(), any(), any(), any()) }
        h.viewModel.detach()
        val host = mockk<CameraPreviewHost>()
        val owner = mockk<androidx.lifecycle.LifecycleOwner>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        h.viewModel.attach(host, owner)
        coVerify(exactly = 1) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
        coVerify(exactly = 0) { h.rawCapturer.captureDngsLocked(any(), any(), any()) }
        assertFalse(h.viewModel.state.value.shutterEnabled)
        closed.complete(Unit)
        coVerify(exactly = 2) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
        coVerify(exactly = 1) { h.controller.openPhoto(owner, host, any(), any(), any(), any(), false) }
        assertTrue(h.viewModel.state.value.shutterEnabled)
        h.close()
    }

    @Test fun unconfirmedClosePreventsHdrFallbackSettlementAndReopenUntilFence() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        val closed = CompletableDeferred<Unit>()
        coEvery { h.handoff.awaitReady() } coAnswers { closed.await() }
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } returns
            ConcurrentStillResult(emptySet(), emptyMap(), closeConfirmed = false)

        h.viewModel.shutter()

        assertEquals(CaptureErrorKind.CAMERA_RELEASE_TIMEOUT, h.viewModel.state.value.error?.kind)
        assertEquals(
            R.string.capture_error_camera_release_timeout,
            captureErrorResourceId(checkNotNull(h.viewModel.state.value.error)),
        )
        coVerify(exactly = 0) { h.gallery.saveHdrOriginal(any(), any(), any()) }
        coVerify(exactly = 0) { h.persistence.savePhoto(any(), any(), any(), any()) }
        coVerify(exactly = 0) { h.controller.captureBoth(any()) }
        assertFalse(h.viewModel.state.value.shutterEnabled)
        coVerify(exactly = 1) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }

        closed.complete(Unit)

        coVerify(exactly = 2) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
        assertTrue(h.viewModel.state.value.shutterEnabled)
        h.close()
    }

    @Test fun hdrSettlementSurvivesDetachDuringEitherOriginalEvenWithUnconfirmedClose() {
        for (paused in LensRole.entries) {
            val h = advancedHarness(CaptureFormat.ULTRA_HDR)
            val frames = LensRole.entries.associateWith { ConcurrentStillFrame(it, it.name, 16L, ImageSize(2, 2), byteArrayOf(8)) }
            coEvery { h.still.capture(any(), any(), any(), any()) } returns ConcurrentStillResult(frames.keys, frames, closeConfirmed = false)
            coEvery { h.pipeline.inspect(any()) } returns com.ultracam.app.core.render.HdrInspection(true, 2, 2)
            val ready = CompletableDeferred<Unit>()
            val saved = mutableListOf<LensRole>()
            coEvery { h.gallery.saveHdrOriginal(any(), any(), any()) } coAnswers {
                val role = thirdArg<LensRole>()
                if (role == paused) ready.await()
                saved += role
                mockk()
            }
            h.viewModel.shutter()
            h.viewModel.detach()
            ready.complete(Unit)
            assertEquals(LensRole.entries, saved)
            coVerify(exactly = 1) { h.still.capture(any(), any(), any(), any()) }
            coVerify(exactly = 0) { h.controller.captureBoth(any()) }
            coVerify(exactly = 1) { h.persistence.savePhoto(any(), any(), any(), any()) }
            coVerify(exactly = 1) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
            h.close()
        }
    }

    @Test fun framesReadyHdrSettlementSurvivesPageJobCancellationAndDoesNotRestoreOldOwner() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        val frames = LensRole.entries.associateWith {
            ConcurrentStillFrame(it, it.name, 51L, ImageSize(2, 2), byteArrayOf(it.ordinal.toByte()))
        }
        val snapshot = mockk<ConcurrentStillFramesSnapshot>()
        every { snapshot.frames } returns frames
        every { snapshot.submittedRoles } returns frames.keys
        every { snapshot.failures } returns emptyMap()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } coAnswers {
            arg<ConcurrentStillFramesReady>(3).onFramesReady(snapshot)
            kotlinx.coroutines.awaitCancellation()
        }
        coEvery { h.pipeline.inspect(any()) } returns com.ultracam.app.core.render.HdrInspection(true, 2, 2)
        val firstSave = CompletableDeferred<Unit>()
        val saved = mutableListOf<LensRole>()
        coEvery { h.gallery.saveHdrOriginal(any(), any(), any()) } coAnswers {
            val role = thirdArg<LensRole>()
            if (role == LensRole.BACK) firstSave.await()
            saved += role
            mockk()
        }
        val output = com.ultracam.app.core.render.RenderOutput(byteArrayOf(9), 2, 2, mockk(relaxed = true))
        coEvery { h.pipeline.render(any<com.ultracam.app.core.model.RawCapturePair>(), any(), any(), any(), anyNullable()) } returns output

        h.viewModel.shutter()
        h.viewModel.detach()
        h.close()
        firstSave.complete(Unit)

        assertEquals(LensRole.entries, saved)
        coVerify(exactly = 1) { h.persistence.savePhoto(output.jpeg, any(), output.sidecar, any()) }
        coVerify(exactly = 1) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
    }

    @Test fun framesReadyHdrInspectionFailureStillSavesOtherRoleAndSingleSdrAfterCallerCancel() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        val frames = LensRole.entries.associateWith {
            ConcurrentStillFrame(it, it.name, 57L, ImageSize(2, 2), byteArrayOf(it.ordinal.toByte()))
        }
        val snapshot = mockk<ConcurrentStillFramesSnapshot>()
        every { snapshot.frames } returns frames
        every { snapshot.submittedRoles } returns frames.keys
        every { snapshot.failures } returns emptyMap()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } coAnswers {
            arg<ConcurrentStillFramesReady>(3).onFramesReady(snapshot)
            kotlinx.coroutines.awaitCancellation()
        }
        coEvery { h.pipeline.inspect(frames.getValue(LensRole.BACK).bytes) } throws java.io.IOException("inspect failed")
        coEvery { h.pipeline.inspect(frames.getValue(LensRole.FRONT).bytes) } returns
            com.ultracam.app.core.render.HdrInspection(true, 2, 2)
        val saveReady = CompletableDeferred<Unit>()
        coEvery { h.gallery.saveHdrOriginal(any(), any(), LensRole.FRONT) } coAnswers {
            saveReady.await()
            mockk()
        }
        val output = com.ultracam.app.core.render.RenderOutput(byteArrayOf(12), 2, 2, mockk(relaxed = true))
        coEvery { h.pipeline.render(match<com.ultracam.app.core.model.RawCapturePair> {
            it.primary.role == LensRole.FRONT && it.secondary == null
        }, any(), any(), any(), anyNullable()) } returns output

        h.viewModel.shutter()
        h.viewModel.detach()
        saveReady.complete(Unit)

        coVerify(exactly = 0) { h.gallery.saveHdrOriginal(any(), any(), LensRole.BACK) }
        coVerify(exactly = 1) { h.gallery.saveHdrOriginal(frames.getValue(LensRole.FRONT).bytes, any(), LensRole.FRONT) }
        coVerify(exactly = 1) { h.persistence.savePhoto(output.jpeg, any(), output.sidecar, any()) }
        coVerify(exactly = 0) { h.controller.captureBoth(any()) }
        assertEquals(
            mapOf(LensRole.BACK to OriginalIssue.INSPECT_FAILED),
            h.viewModel.state.value.error?.originalIssues,
        )
        h.close()
    }

    @Test fun framesReadyAndFinalReturnSettleHdrExactlyOnce() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        val frames = LensRole.entries.associateWith {
            ConcurrentStillFrame(it, it.name, 61L, ImageSize(2, 2), byteArrayOf(it.ordinal.toByte()))
        }
        val snapshot = mockk<ConcurrentStillFramesSnapshot>()
        every { snapshot.frames } returns frames
        every { snapshot.submittedRoles } returns frames.keys
        every { snapshot.failures } returns emptyMap()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } coAnswers {
            arg<ConcurrentStillFramesReady>(3).onFramesReady(snapshot)
            ConcurrentStillResult(frames.keys, frames)
        }
        coEvery { h.pipeline.inspect(any()) } returns com.ultracam.app.core.render.HdrInspection(true, 2, 2)
        val output = com.ultracam.app.core.render.RenderOutput(byteArrayOf(10), 2, 2, mockk(relaxed = true))
        coEvery { h.pipeline.render(any<com.ultracam.app.core.model.RawCapturePair>(), any(), any(), any(), anyNullable()) } returns output

        h.viewModel.shutter()

        for (role in LensRole.entries) {
            coVerify(exactly = 1) { h.gallery.saveHdrOriginal(frames.getValue(role).bytes, any(), role) }
        }
        coVerify(exactly = 1) { h.pipeline.render(any<com.ultracam.app.core.model.RawCapturePair>(), any(), any(), any(), anyNullable()) }
        coVerify(exactly = 1) { h.persistence.savePhoto(output.jpeg, any(), output.sidecar, any()) }
        h.close()
    }

    @Test fun returningWhileCancelledCamera2CleansUpDoesNotRebindOldPage() {
        val h = advancedHarness(CaptureFormat.ULTRA_HDR)
        val cleanup = CompletableDeferred<Unit>()
        coEvery { h.still.capture(any(), ConcurrentStillFormat.JPEG_R, any(), any()) } coAnswers {
            try { kotlinx.coroutines.awaitCancellation() }
            finally { withContext(kotlinx.coroutines.NonCancellable) { cleanup.await() } }
        }
        h.viewModel.shutter()
        assertTrue(h.viewModel.state.value.shutterPending)
        h.viewModel.detach()
        val replacement = mockk<androidx.lifecycle.LifecycleOwner>()
        val host = mockk<CameraPreviewHost>()
        every { host.previewView(any()) } returns mockk(relaxed = true) { every { bitmap } returns null }
        h.viewModel.attach(host, replacement)
        cleanup.complete(Unit)
        coVerify(exactly = 2) { h.controller.openPhoto(any(), any(), any(), any(), any(), any(), false) }
        coVerify(exactly = 1) { h.controller.openPhoto(replacement, host, any(), any(), any(), any(), false) }
        coVerify(exactly = 0) { h.controller.captureBoth(any()) }
        assertFalse(h.viewModel.state.value.busy)
        assertFalse(h.viewModel.state.value.shutterPending)
        h.close()
    }

    @Test
    fun videoLayoutCommitRecordsExactlyOnce() {
        val harness = harness()
        harness.viewModel.setVideoMode(true)
        val next = CompositeLayout.DEFAULT.copy(secondaryScale = 0.42f)

        harness.viewModel.setLayout(next)

        assertEquals(1, harness.recorder.layouts.size)
        assertEquals(0.42f, harness.recorder.layouts.single().secondaryScale)
        assertEquals(next, harness.viewModel.state.value.layout)
        harness.close()
    }

    @Test
    fun everyVideoLayoutIsSubmittedBeforeRecordingAndLockedDuringRecording() {
        val harness = harness()
        harness.viewModel.setVideoMode(true)
        LayoutPreset.entries.forEach { harness.viewModel.setLayoutPreset(it) }
        assertEquals(LayoutPreset.entries, harness.recorder.layouts.map { it.preset })
        harness.coordinatorState.value = RecordingState(RecordingPhase.RECORDING, 0L, null, null)
        harness.viewModel.setLayoutPreset(LayoutPreset.LEFT_RIGHT)
        harness.viewModel.swapPrimary()
        assertEquals(LayoutPreset.entries, harness.recorder.layouts.map { it.preset })
        assertEquals(harness.recorder.layouts.last(), harness.viewModel.state.value.layout)
        harness.close()
    }

    @Test
    fun firstVideoTapRequestsMicrophoneThenNotificationsAndLaunchesWithAudioOnce() {
        val harness = harness()
        harness.audioPermissionGranted = true
        harness.viewModel.setVideoMode(true)
        val launches = mutableListOf<Pair<RecordingPermissionRequest, String>>()

        harness.viewModel.shutter()
        harness.viewModel.shutter()

        val microphone = requireNotNull(harness.viewModel.state.value.recordingPermissionLaunch)
        assertEquals(
            RecordingPermissionRequest.MICROPHONE,
            microphone.request,
        )
        consumeAndLaunchRecordingPermission(
            event = microphone,
            consume = harness.viewModel::consumeRecordingPermissionLaunch,
            launch = { request, permission -> launches += request to permission },
        )
        consumeAndLaunchRecordingPermission(
            event = microphone,
            consume = harness.viewModel::consumeRecordingPermissionLaunch,
            launch = { request, permission -> launches += request to permission },
        )
        assertEquals(
            listOf(RecordingPermissionRequest.MICROPHONE to Manifest.permission.RECORD_AUDIO),
            launches,
        )
        assertNull(harness.viewModel.state.value.recordingPermissionLaunch)
        assertEquals(
            RecordingPermissionPhase.MICROPHONE,
            harness.viewModel.state.value.recordingPermissionPhase,
        )
        assertFalse(harness.viewModel.state.value.shutterEnabled)
        verify(exactly = 0) { harness.coordinator.launch(any(), any(), any(), any()) }

        harness.viewModel.onMicrophonePermissionResult()
        harness.viewModel.onMicrophonePermissionResult()

        val notifications = requireNotNull(harness.viewModel.state.value.recordingPermissionLaunch)
        assertEquals(
            RecordingPermissionRequest.NOTIFICATIONS,
            notifications.request,
        )
        consumeAndLaunchRecordingPermission(
            event = notifications,
            consume = harness.viewModel::consumeRecordingPermissionLaunch,
            launch = { request, permission -> launches += request to permission },
        )
        assertEquals(
            RecordingPermissionRequest.NOTIFICATIONS to Manifest.permission.POST_NOTIFICATIONS,
            launches.last(),
        )
        verify(exactly = 0) { harness.coordinator.launch(any(), any(), any(), any()) }

        harness.viewModel.onNotificationPermissionResult()
        harness.viewModel.onNotificationPermissionResult()

        assertNull(harness.viewModel.state.value.recordingPermissionLaunch)
        assertTrue(harness.viewModel.state.value.recordingWithAudio)
        verify(exactly = 1) { harness.coordinator.launch(any(), any(), any(), true) }
        harness.close()
    }

    @Test
    fun deniedMicrophoneAndNotificationsStillLaunchOneSilentRecording() {
        val harness = harness()
        harness.audioPermissionGranted = false
        harness.viewModel.setVideoMode(true)

        harness.viewModel.shutter()
        harness.consumePermissionLaunch(RecordingPermissionRequest.MICROPHONE)
        harness.viewModel.onMicrophonePermissionResult()
        harness.consumePermissionLaunch(RecordingPermissionRequest.NOTIFICATIONS)
        harness.viewModel.onNotificationPermissionResult()

        assertFalse(harness.viewModel.state.value.recordingWithAudio)
        verify(exactly = 1) { harness.coordinator.launch(any(), any(), any(), false) }
        harness.close()
    }

    @Test
    fun stoppingRecordingDoesNotRequestPermissionsOrLaunchAnotherRecording() {
        val harness = harness()
        harness.viewModel.setVideoMode(true)
        harness.coordinatorState.value = RecordingState(RecordingPhase.RECORDING, 0L, null, null)

        harness.viewModel.shutter()

        assertNull(harness.viewModel.state.value.recordingPermissionLaunch)
        coVerify(exactly = 1) { harness.coordinator.stop() }
        verify(exactly = 0) { harness.coordinator.launch(any(), any(), any(), any()) }
        harness.close()
    }

    @Test
    fun startingAndFinalizingShutterTapsDoNotStopOrRequestPermissions() {
        for (phase in listOf(RecordingPhase.STARTING, RecordingPhase.FINALIZING)) {
            val harness = harness()
            harness.viewModel.setVideoMode(true)
            harness.coordinatorState.value = RecordingState(phase, 0L, null, null)

            assertFalse("$phase shutter must be disabled", harness.viewModel.state.value.shutterEnabled)
            harness.viewModel.shutter()
            harness.viewModel.shutter()

            assertNull(harness.viewModel.state.value.recordingPermissionLaunch)
            coVerify(exactly = 0) { harness.coordinator.stop() }
            verify(exactly = 0) { harness.coordinator.launch(any(), any(), any(), any()) }
            harness.close()
        }
    }

    @Test
    fun consumedPermissionLaunchSurvivesProcessRestoreAndResultsContinueTheSequence() {
        val firstHandle = SavedStateHandle()
        val first = harness(savedStateHandle = firstHandle)
        first.viewModel.setVideoMode(true)
        first.viewModel.shutter()
        first.consumePermissionLaunch(RecordingPermissionRequest.MICROPHONE)
        val afterMicrophoneLaunch = firstHandle.snapshot()
        first.close()

        val afterRotation = harness(savedStateHandle = SavedStateHandle(afterMicrophoneLaunch))
        assertNull("consumed microphone event must not relaunch", afterRotation.viewModel.state.value.recordingPermissionLaunch)
        assertEquals(
            RecordingPermissionPhase.MICROPHONE,
            afterRotation.viewModel.state.value.recordingPermissionPhase,
        )
        afterRotation.viewModel.onMicrophonePermissionResult()
        assertEquals(
            RecordingPermissionPhase.NOTIFICATIONS,
            afterRotation.viewModel.state.value.recordingPermissionPhase,
        )
        afterRotation.consumePermissionLaunch(RecordingPermissionRequest.NOTIFICATIONS)
        val afterNotificationLaunch = afterRotation.savedStateHandle.snapshot()
        afterRotation.close()

        val afterProcessRestore = harness(savedStateHandle = SavedStateHandle(afterNotificationLaunch))
        afterProcessRestore.audioPermissionGranted = false
        assertNull(
            "consumed notification event must await its restored ActivityResult",
            afterProcessRestore.viewModel.state.value.recordingPermissionLaunch,
        )
        afterProcessRestore.viewModel.onNotificationPermissionResult()
        afterProcessRestore.viewModel.onNotificationPermissionResult()

        assertEquals(
            RecordingPermissionPhase.IDLE,
            afterProcessRestore.viewModel.state.value.recordingPermissionPhase,
        )
        verify(exactly = 1) {
            afterProcessRestore.coordinator.launch(any(), any(), any(), false)
        }
        afterProcessRestore.close()
    }

    @Test
    fun completedPromptingPersistsAndLaterRecordingsStartWithoutPermissionLaunches() {
        val savedStateHandle = SavedStateHandle()
        val first = harness(savedStateHandle = savedStateHandle)
        first.viewModel.setVideoMode(true)
        first.viewModel.shutter()
        first.consumePermissionLaunch(RecordingPermissionRequest.MICROPHONE)
        first.viewModel.onMicrophonePermissionResult()
        first.consumePermissionLaunch(RecordingPermissionRequest.NOTIFICATIONS)
        first.viewModel.onNotificationPermissionResult()
        verify(exactly = 1) { first.coordinator.launch(any(), any(), any(), any()) }
        val completedState = savedStateHandle.snapshot()
        first.close()

        val later = harness(savedStateHandle = SavedStateHandle(completedState))
        later.viewModel.setVideoMode(true)

        repeat(2) { index ->
            later.viewModel.shutter()
            assertNull("later recording ${index + 2} must not request permission", later.viewModel.state.value.recordingPermissionLaunch)
            verify(exactly = index + 1) { later.coordinator.launch(any(), any(), any(), any()) }
            later.viewModel.onMicrophonePermissionResult()
            later.viewModel.onNotificationPermissionResult()
            verify(exactly = index + 1) { later.coordinator.launch(any(), any(), any(), any()) }
            later.coordinatorState.value = RecordingState(RecordingPhase.STARTING, 0L, null, null)
            later.coordinatorState.value = RecordingState(RecordingPhase.IDLE, 0L, null, null)
        }
        later.close()
    }

    @Test
    fun splitChosenInPhotoModeIsSentToRecordingEvenWhenPermissionPromptReturns() {
        val harness = harness()
        // 先在拍照模式选分屏，再切到视频：layout 保留，但合成模式无法表达它。
        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        harness.viewModel.setVideoMode(true)

        assertTrue(harness.viewModel.state.value.shutterEnabled)
        harness.viewModel.shutter()
        harness.consumePermissionLaunch(RecordingPermissionRequest.MICROPHONE)
        harness.viewModel.onMicrophonePermissionResult()
        harness.consumePermissionLaunch(RecordingPermissionRequest.NOTIFICATIONS)
        harness.viewModel.onNotificationPermissionResult()
        val layout = harness.viewModel.state.value.layout
        verify(exactly = 1) { harness.coordinator.launch(any(), any(), layout, any()) }
        assertEquals(listOf(layout), harness.recorder.layouts)
        harness.close()
    }

    @Test
    fun singleCameraVideoRejectsLayoutChangesAndStartsRecording() {
        val harness = harness(singleBackCapabilities())
        harness.viewModel.setVideoMode(true)
        assertFalse(harness.viewModel.state.value.composedVideo)

        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))

        assertEquals(LayoutPreset.CORNER_PIP, harness.viewModel.state.value.layout.preset)
        assertTrue(harness.viewModel.state.value.shutterEnabled)

        harness.viewModel.shutter()
        harness.consumePermissionLaunch(RecordingPermissionRequest.MICROPHONE)
        harness.viewModel.onMicrophonePermissionResult()
        harness.consumePermissionLaunch(RecordingPermissionRequest.NOTIFICATIONS)
        harness.viewModel.onNotificationPermissionResult()

        verify(exactly = 1) { harness.coordinator.launch(any(), any(), any(), any()) }
        assertTrue("single-camera video has no composition to record", harness.recorder.layouts.isEmpty())
        harness.close()
    }

    @Test
    fun layoutAvailabilityRequiresTwoPhotoStreamsOrComposedVideo() {
        val split = CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM)
        val concurrentPhoto = CaptureUiState(mode = CaptureMode.CONCURRENT)
        val sequentialPhoto = CaptureUiState(mode = CaptureMode.SEQUENTIAL)
        val singlePhoto = CaptureUiState(mode = CaptureMode.SINGLE_BACK)
        val dualVideo = CaptureUiState(videoMode = true, dualVideoAllowed = true)
        val singleVideo = CaptureUiState(videoMode = true, dualVideoAllowed = false)

        assertEquals(split, concurrentPhoto.withCommittedLayout(split)?.layout)
        assertEquals(split, sequentialPhoto.withCommittedLayout(split)?.layout)
        assertNull(singlePhoto.withCommittedLayout(split))
        assertEquals(
            CaptureToolPanel.ROOT,
            singlePhoto.copy(toolPanel = CaptureToolPanel.ROOT)
                .withToolPanel(CaptureToolPanel.LAYOUT)
                .toolPanel,
        )
        assertEquals(split, dualVideo.withCommittedLayout(split)?.layout)
        assertNull(singleVideo.withCommittedLayout(split))
    }

    @Test
    fun dismissingDegradeNoteKeepsSplitSelection() {
        val harness = harness()
        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        harness.viewModel.setVideoMode(true)
        val selected = harness.viewModel.state.value.layout

        harness.viewModel.clearDegradeNote()

        assertEquals(selected, harness.viewModel.state.value.layout)
        harness.close()
    }

    @Test
    fun splitLayoutSurvivesDualAndSingleSessionChanges() {
        val splitState = CaptureUiState(
            videoMode = true,
            dualVideoAllowed = false,
            layout = CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM),
        ).applySessionState(
            CaptureSessionState(
                negotiation = Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, false),
                videoMode = true,
            ),
        )
        assertFalse(splitState.composedVideo)
        assertTrue(splitState.shutterEnabled)

        val composed = splitState.applySessionState(
            CaptureSessionState(
                negotiation = Negotiation(CaptureMode.CONCURRENT, CaptureHint.DUAL_READY, false),
                videoMode = true,
            ),
        )
        assertTrue(composed.composedVideo)
        assertTrue(composed.shutterEnabled)

        val recovered = composed.applySessionState(
            CaptureSessionState(
                negotiation = Negotiation(CaptureMode.CONCURRENT, CaptureHint.DUAL_READY, false),
                videoMode = false,
            ),
        )
        assertEquals(LayoutPreset.TOP_BOTTOM, recovered.layout.preset)
        assertTrue(recovered.shutterEnabled)
    }

    @Test
    fun settingsChangePreservesSplitSelection() {
        val harness = harness()
        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        harness.viewModel.setVideoMode(true)
        assertTrue(harness.viewModel.state.value.composedVideo)

        // 关闭双摄后合成层消失：既有说明必须自动清除，快门恢复可用。
        harness.settingsState.value = SettingsSnapshot(dualCaptureEnabled = false)
        assertEquals(
            CaptureMode.SINGLE_BACK,
            harness.viewModel.state.value.mode,
        )
        assertEquals(LayoutPreset.TOP_BOTTOM, harness.viewModel.state.value.layout.preset)
        assertTrue(harness.viewModel.state.value.shutterEnabled)
        harness.close()
    }

    @Test
    fun stagedSequentialFrameBlocksRebindingEntries() {
        val harness = harness(sequentialCapabilities())
        coEvery { harness.controller.captureOne(any()) } returns Shot(
            jpeg = ByteArray(4),
            size = ImageSize(1, 1),
            role = LensRole.BACK,
        )

        harness.viewModel.shutter()

        assertEquals(
            SequentialStage.AWAITING_FLIP,
            harness.viewModel.state.value.sequentialStage,
        )
        val staged = harness.viewModel.state.value

        harness.viewModel.captureRaw()
        harness.viewModel.setVideoMode(true)
        harness.viewModel.swapPrimary()

        assertEquals(
            "rebinding entries must not touch a staged sequential frame",
            staged.sequentialStage,
            harness.viewModel.state.value.sequentialStage,
        )
        assertFalse(harness.viewModel.state.value.videoMode)
        assertEquals(staged.layout, harness.viewModel.state.value.layout)
        harness.close()
    }

    @Test
    fun recordingStartedFailureKeepsTypedReason() {
        val harness = harness()

        harness.coordinatorState.value =
            RecordingState(RecordingPhase.STARTING, 0L, null, null)
        harness.coordinatorState.value =
            RecordingState(RecordingPhase.FAILED, 0L, null, "无法开始录制")

        assertEquals(
            CaptureError(
                kind = CaptureErrorKind.RECORDING_START_FAILED,
                recordingFailure = null,
            ),
            harness.viewModel.state.value.error,
        )
        harness.close()
    }

    @Test
    fun recordingSavedAndFailedProjectIntoState() {
        val harness = harness()

        harness.coordinatorState.value =
            RecordingState(RecordingPhase.SAVED, 0L, null, null)
        assertTrue(harness.viewModel.state.value.recordingSaved)

        harness.coordinatorState.value =
            RecordingState(RecordingPhase.FAILED, 0L, null, null)
        assertEquals(
            CaptureError(CaptureErrorKind.RECORDING_FAILED),
            harness.viewModel.state.value.error,
        )

        harness.viewModel.clearSaved()
        assertFalse(harness.viewModel.state.value.recordingSaved)
        assertNull(harness.viewModel.state.value.error)
        harness.close()
    }

    @Test
    fun clearSavedClearsCompanionErrorsForPhotoAndRawPartialSuccess() {
        val states = listOf(
            CaptureUiState(
                error = CaptureError(CaptureErrorKind.SECONDARY_FRAME_FAILED),
                savedNote = SavedNote(kinds = listOf(SavedNoteKind.PRIMARY_ONLY)),
            ),
            CaptureUiState(
                error = CaptureError(
                    kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
                    rawSavedCount = 1,
                    rawRole = LensRole.FRONT,
                ),
                savedNote = SavedNote(rawFiles = 1, rawTotalKb = 384),
            ),
        )

        states.forEach { state ->
            val cleared = state.clearSavedFeedback()
            assertNull(cleared.savedNote)
            assertFalse(cleared.recordingSaved)
            assertNull(cleared.error)
            assertFalse(captureStatusPresentation(cleared).visible)
        }
    }

    @Test
    fun clearSavedKeepsIndependentErrorWhenNothingWasSaved() {
        val error = CaptureError(CaptureErrorKind.CAPTURE_FAILED)

        val cleared = CaptureUiState(error = error).clearSavedFeedback()

        assertEquals(error, cleared.error)
        assertNull(cleared.savedNote)
        assertFalse(cleared.recordingSaved)
        assertTrue(captureStatusPresentation(cleared).showErrorRail)
    }

    @Test
    fun recordingFailureNoticeCanBeDismissedAndRetried() {
        val harness = harness()
        harness.coordinatorState.value =
            RecordingState(RecordingPhase.FAILED, 0L, null, null)
        assertEquals(
            CaptureError(CaptureErrorKind.RECORDING_FAILED),
            harness.viewModel.state.value.error,
        )

        harness.viewModel.clearSaved()
        assertEquals(
            CaptureError(CaptureErrorKind.RECORDING_FAILED),
            harness.viewModel.state.value.error,
        )

        harness.viewModel.clearError()
        assertNull(harness.viewModel.state.value.error)

        harness.viewModel.retryAfterError()
        assertNull(harness.viewModel.state.value.error)
        assertFalse(harness.viewModel.state.value.busy)
        harness.close()
    }

    private fun harness(
        capabilities: CameraCapabilities = capabilities(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        initialSettings: SettingsSnapshot = SettingsSnapshot(),
    ): Harness = Harness(
        capabilities,
        savedStateHandle = savedStateHandle,
        initialSettings = initialSettings,
    )

    private fun SavedStateHandle.snapshot(): Map<String, Any?> =
        keys().associateWith { key -> get<Any?>(key) }

    private fun singleBackCapabilities(): CameraCapabilities = CameraCapabilities(
        hasBack = true,
        hasFront = false,
        concurrentPair = null,
        supportsRealtimeEffect = true,
        supportsUltraHdr = false,
        supportsRaw = true,
        supportsHeif = false,
        cameras = listOf(
            CameraSummary(
                cameraId = "0",
                lensFacing = "BACK",
                maxJpegSize = ImageSize(4032, 3024),
                focalLengthsMm = listOf(24f),
                hardwareLevel = "LIMITED",
            ),
        ),
    )

    /** 有前置但不支持并发：协商结果是 SEQUENTIAL，便于驱动顺序拍摄。 */
    private fun sequentialCapabilities(): CameraCapabilities = CameraCapabilities(
        hasBack = true,
        hasFront = true,
        concurrentPair = null,
        supportsRealtimeEffect = true,
        supportsUltraHdr = false,
        supportsRaw = true,
        supportsHeif = false,
        cameras = listOf(
            CameraSummary(
                cameraId = "0",
                lensFacing = "BACK",
                maxJpegSize = ImageSize(4032, 3024),
                focalLengthsMm = listOf(24f),
                hardwareLevel = "LIMITED",
            ),
        ),
    )

    private fun capabilities(): CameraCapabilities = CameraCapabilities(
        hasBack = true,
        hasFront = true,
        concurrentPair = ConcurrentPair(
            backId = "0",
            frontId = "1",
            backMaxJpeg = ImageSize(4032, 3024),
            frontMaxJpeg = ImageSize(1920, 1080),
        ),
        supportsRealtimeEffect = true,
        supportsUltraHdr = false,
        supportsRaw = true,
        supportsHeif = false,
        cameras = listOf(
            CameraSummary(
                cameraId = "0",
                lensFacing = "BACK",
                maxJpegSize = ImageSize(4032, 3024),
                focalLengthsMm = listOf(24f),
                hardwareLevel = "LIMITED",
            ),
        ),
    )

    private class FakeProbe(
        private val capabilities: CameraCapabilities,
    ) : CameraCapabilityProbe {
        override suspend fun probe(): CameraCapabilities = capabilities

        override suspend fun refresh(): CameraCapabilities = capabilities
    }

    private class RecordingRecorder : CompositionSettingsRecorder {
        val layouts = mutableListOf<CompositeLayout>()

        override suspend fun record(layout: CompositeLayout) {
            layouts += layout
        }
    }

    private class Harness(
        capabilities: CameraCapabilities,
        probe: CameraCapabilityProbe = FakeProbe(capabilities),
        val savedStateHandle: SavedStateHandle = SavedStateHandle(),
        initialSettings: SettingsSnapshot = SettingsSnapshot(),
    ) {
        val handoff = mockk<CameraHandoff>(relaxed = true)
        val still = mockk<ConcurrentStillCapture>(relaxed = true)
        val gallery = mockk<MediaStoreGallery>(relaxed = true)
        val persistence = mockk<PhotoPersistence>(relaxed = true)
        val pipeline = mockk<ImagePipeline>(relaxed = true)
        val controller = mockk<CameraController>(relaxed = true)
        val styleRepository = mockk<StyleRepository>(relaxed = true)
        val coordinator = mockk<RecordingSessionCoordinator>(relaxed = true)
        val rawCapturer = mockk<RawCapturer>(relaxed = true)
        val settingsState = MutableStateFlow(initialSettings)
        val settings = mockk<AppSettings>(relaxed = true)
        val coordinatorState = MutableStateFlow(
            RecordingState(RecordingPhase.IDLE, 0L, null, null),
        )
        val processingFailure = MutableStateFlow<DualVideoProcessingFailure?>(null)
        val recorder = RecordingRecorder()
        var audioPermissionGranted = false
        val viewModel: CaptureViewModel

        init {
            every { settings.snapshot } returns settingsState
            every { settings.update(any()) } answers {
                settingsState.value = firstArg<(SettingsSnapshot) -> SettingsSnapshot>()(settingsState.value)
            }
            every { coordinator.state } returns coordinatorState
            every { controller.videoProcessingFailure } returns processingFailure
            every { controller.acknowledgeVideoProcessingFailure(any()) } returns true
            every { styleRepository.importedLuts() } returns emptyList()
            every { styleRepository.lut(any()) } returns null
            coEvery { styleRepository.preload(any()) } returns emptyMap()
            val context = mockk<Context>(relaxed = true)
            every { context.getString(any<Int>()) } returns "recording failed"

            viewModel = CaptureViewModel(
                probe = probe,
                controller = controller,
                watchdog = mockk<SessionWatchdog>(relaxed = true),
                pipeline = pipeline,
                styleRepository = styleRepository,
                gallery = gallery,
                persistence = persistence,
                storage = mockk<CaptureStorage>(relaxed = true),
                settings = settings,
                heifExporter = mockk<HeifExporter>(relaxed = true),
                rawCapturer = rawCapturer,
                handoff = handoff,
                concurrentStill = still,
                coordinator = coordinator,
                appContext = context,
                compositionRecorder = recorder,
                audioPermissionGranted = { audioPermissionGranted },
                savedStateHandle = savedStateHandle,
            )
        }

        fun consumePermissionLaunch(expected: RecordingPermissionRequest) {
            val event = requireNotNull(viewModel.state.value.recordingPermissionLaunch)
            assertEquals(expected, event.request)
            assertEquals(expected, viewModel.consumeRecordingPermissionLaunch(event.id))
            assertNull(viewModel.state.value.recordingPermissionLaunch)
        }

        fun close() {
            viewModel.viewModelScope.cancel()
        }
    }
}

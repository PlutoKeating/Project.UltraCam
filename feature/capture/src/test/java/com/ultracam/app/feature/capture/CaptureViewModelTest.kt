package com.ultracam.app.feature.capture

import android.content.Context
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.camera.CameraController
import com.ultracam.app.core.camera.CaptureSessionState
import com.ultracam.app.core.camera.RawCapturer
import com.ultracam.app.core.camera.RecordingSessionCoordinator
import com.ultracam.app.core.camera.SessionWatchdog
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CapturePairResult
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.Negotiation
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.model.Shot
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.storage.AppSettings
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.HeifExporter
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.StyleRepository
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun unsupportedVideoLayoutIsNotRecorded() {
        val harness = harness()
        harness.viewModel.setVideoMode(true)
        val initial = harness.recorder.layouts.size

        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))

        assertEquals(initial, harness.recorder.layouts.size)
        assertEquals(LayoutPreset.CORNER_PIP, harness.viewModel.state.value.layout.preset)
        assertEquals(LayoutNotice.VIDEO_UNSUPPORTED, harness.viewModel.state.value.layoutNotice)
        harness.close()
    }

    @Test
    fun unsupportedVideoLayoutRefusesRecordingUntilSupported() {
        val harness = harness()
        // 先在拍照模式选分屏，再切到视频：layout 保留，但合成模式无法表达它。
        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        harness.viewModel.setVideoMode(true)

        assertFalse(harness.viewModel.state.value.shutterEnabled)
        harness.viewModel.shutter()
        verify(exactly = 0) { harness.coordinator.launch(any(), any(), any(), any()) }
        assertTrue(harness.recorder.layouts.isEmpty())
        assertEquals(LayoutNotice.VIDEO_UNSUPPORTED, harness.viewModel.state.value.layoutNotice)

        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.FULL_BLEND))
        assertTrue(harness.viewModel.state.value.shutterEnabled)
        harness.close()
    }

    @Test
    fun singleCameraVideoAllowsSplitAndStartsRecording() {
        val harness = harness(singleBackCapabilities())
        harness.viewModel.setVideoMode(true)
        assertFalse(harness.viewModel.state.value.composedVideo)

        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))

        assertEquals(LayoutPreset.TOP_BOTTOM, harness.viewModel.state.value.layout.preset)
        assertNull(harness.viewModel.state.value.layoutNotice)
        assertTrue(harness.viewModel.state.value.shutterEnabled)

        harness.viewModel.shutter()
        harness.viewModel.onNotificationPermissionResult()

        verify(exactly = 1) { harness.coordinator.launch(any(), any(), any(), any()) }
        assertTrue("single-camera video has no composition to record", harness.recorder.layouts.isEmpty())
        harness.close()
    }

    @Test
    fun dismissingDegradeNoteKeepsLayoutNotice() {
        val harness = harness()
        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        harness.viewModel.setVideoMode(true)
        assertEquals(LayoutNotice.VIDEO_UNSUPPORTED, harness.viewModel.state.value.layoutNotice)

        harness.viewModel.clearDegradeNote()

        assertEquals(LayoutNotice.VIDEO_UNSUPPORTED, harness.viewModel.state.value.layoutNotice)
        harness.close()
    }

    @Test
    fun layoutNoticeTracksComposedVideoProjection() {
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
        assertNull("single-camera video has no composition to refuse", splitState.layoutNotice)
        assertTrue(splitState.shutterEnabled)

        val composed = splitState.applySessionState(
            CaptureSessionState(
                negotiation = Negotiation(CaptureMode.CONCURRENT, CaptureHint.DUAL_READY, false),
                videoMode = true,
            ),
        )
        assertEquals(LayoutNotice.VIDEO_UNSUPPORTED, composed.layoutNotice)
        assertFalse("a split composed video must disable the shutter", composed.shutterEnabled)

        val recovered = composed.applySessionState(
            CaptureSessionState(
                negotiation = Negotiation(CaptureMode.CONCURRENT, CaptureHint.DUAL_READY, false),
                videoMode = false,
            ),
        )
        assertNull("leaving composed video must clear the stale notice", recovered.layoutNotice)
        assertTrue(recovered.shutterEnabled)
    }

    @Test
    fun settingsChangeReconcilesLayoutNotice() {
        val harness = harness()
        harness.viewModel.setLayout(CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM))
        harness.viewModel.setVideoMode(true)
        assertEquals(
            LayoutNotice.VIDEO_UNSUPPORTED,
            harness.viewModel.state.value.layoutNotice,
        )

        // 关闭双摄后合成层消失：既有说明必须自动清除，快门恢复可用。
        harness.settingsState.value = SettingsSnapshot(dualCaptureEnabled = false)
        assertEquals(
            CaptureMode.SINGLE_BACK,
            harness.viewModel.state.value.mode,
        )
        assertNull(harness.viewModel.state.value.layoutNotice)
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
        harness.close()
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

        harness.viewModel.clearError()
        assertNull(harness.viewModel.state.value.error)

        harness.viewModel.retryAfterError()
        assertNull(harness.viewModel.state.value.error)
        assertFalse(harness.viewModel.state.value.busy)
        harness.close()
    }

    private fun harness(capabilities: CameraCapabilities = capabilities()): Harness =
        Harness(capabilities)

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

    private class Harness(capabilities: CameraCapabilities) {
        val controller = mockk<CameraController>(relaxed = true)
        val coordinator = mockk<RecordingSessionCoordinator>(relaxed = true)
        val rawCapturer = mockk<RawCapturer>(relaxed = true)
        val settingsState = MutableStateFlow(SettingsSnapshot())
        val coordinatorState = MutableStateFlow(
            RecordingState(RecordingPhase.IDLE, 0L, null, null),
        )
        val recorder = RecordingRecorder()
        val viewModel: CaptureViewModel

        init {
            val settings = mockk<AppSettings>(relaxed = true)
            every { settings.snapshot } returns settingsState
            every { coordinator.state } returns coordinatorState
            val styleRepository = mockk<StyleRepository>(relaxed = true)
            every { styleRepository.importedLuts() } returns emptyList()
            every { styleRepository.lut(any()) } returns null
            val context = mockk<Context>(relaxed = true)
            every { context.getString(any<Int>()) } returns "recording failed"

            viewModel = CaptureViewModel(
                probe = FakeProbe(capabilities),
                controller = controller,
                watchdog = mockk<SessionWatchdog>(relaxed = true),
                pipeline = mockk<ImagePipeline>(relaxed = true),
                styleRepository = styleRepository,
                gallery = mockk<MediaStoreGallery>(relaxed = true),
                persistence = mockk<PhotoPersistence>(relaxed = true),
                storage = mockk<CaptureStorage>(relaxed = true),
                settings = settings,
                heifExporter = mockk<HeifExporter>(relaxed = true),
                rawCapturer = rawCapturer,
                coordinator = coordinator,
                appContext = context,
                compositionRecorder = recorder,
            )
        }

        fun close() {
            viewModel.viewModelScope.cancel()
        }
    }
}

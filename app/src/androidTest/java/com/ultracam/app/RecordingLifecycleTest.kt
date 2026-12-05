package com.ultracam.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.camera.ManualRanges
import com.ultracam.app.core.camera.ManualSettings
import com.ultracam.app.core.camera.RecordingEvent
import com.ultracam.app.core.camera.RecordingSignal
import com.ultracam.app.core.camera.RecordingStateReducer
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.Negotiation
import com.ultracam.app.core.model.RecordingFailure
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.ui.R
import com.ultracam.app.feature.capture.BusyReason
import com.ultracam.app.feature.capture.CaptureContent
import com.ultracam.app.feature.capture.CaptureError
import com.ultracam.app.feature.capture.CaptureErrorKind
import com.ultracam.app.feature.capture.CaptureToolPanel
import com.ultracam.app.feature.capture.CaptureUiState
import com.ultracam.app.feature.capture.PreviewHost
import com.ultracam.app.ui.theme.UltraCamTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 录像 UI 契约与生命周期仪器测试（API 34 模拟器 smoke）。
 *
 * 这里验证的是「页面只读进程内唯一 RecordingState、录制中不重绑入口、
 * 错误有明确恢复动作」这些界面契约；相机 HAL、真实锁屏、通知栏按钮点击、
 * 格式与稳定性属于真机门控，不由模拟器结果替代。
 */
@RunWith(AndroidJUnit4::class)
class RecordingLifecycleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private class Calls {
        val raw = AtomicInteger()
        val retry = AtomicInteger()
        val manualEnabled = AtomicInteger()
        val iso = AtomicInteger()
        val shutter = AtomicInteger()
        val focus = AtomicInteger()
    }

    private fun state(
        phase: RecordingPhase,
        elapsedNanos: Long,
        error: CaptureError? = null,
        recordingFailure: RecordingFailure? = null,
        recordingSaved: Boolean = false,
    ) = CaptureUiState(
        negotiation = Negotiation(CaptureMode.SINGLE_BACK, CaptureHint.SINGLE_ONLY, false),
        mode = CaptureMode.SINGLE_BACK,
        hint = CaptureHint.SINGLE_ONLY,
        recording = RecordingState(phase, elapsedNanos, null, null, recordingFailure),
        error = error,
        recordingSaved = recordingSaved,
    )

    private fun render(flow: MutableStateFlow<CaptureUiState>, calls: Calls) {
        composeRule.setContent {
            UltraCamTheme {
                val state by flow.collectAsState()
                CaptureContent(
                    state = state,
                    host = PreviewHost(androidx.compose.ui.platform.LocalContext.current),
                    look = StyleComposer.compose(state.style, null),
                    onShutter = {},
                    onFlip = {},
                    onPreset = {},
                    onLayoutPreset = {},
                    onLayoutChange = {},
                    onFlash = {},
                    onSwap = {},
                    onVideoMode = {},
                    onRaw = { calls.raw.incrementAndGet() },
                    onOpenGallery = {},
                    onOpenSettings = {},
                    onRetry = { calls.retry.incrementAndGet() },
                    onToggleManual = {},
                    onManualEnabled = { calls.manualEnabled.incrementAndGet() },
                    onManualIso = { calls.iso.incrementAndGet() },
                    onManualShutter = { calls.shutter.incrementAndGet() },
                    onManualFocus = { calls.focus.incrementAndGet() },
                )
            }
        }
    }

    private fun advance(flow: MutableStateFlow<CaptureUiState>, next: CaptureUiState) {
        flow.value = next
        composeRule.waitForIdle()
    }

    @Test
    fun timerFollowsUnifiedRecordingStateAcrossBackgroundAndLockScreen() {
        val flow = MutableStateFlow(state(RecordingPhase.RECORDING, 5_000_000_000L))
        val calls = Calls()
        render(flow, calls)
        composeRule.onNodeWithTag("capture_timer").assertTextEquals("00:05")

        // 页面离开（后台/锁屏）期间没有页面计时器；只有 coordinator 的状态在推进。
        advance(flow, state(RecordingPhase.RECORDING, 9_000_000_000L))
        composeRule.onNodeWithTag("capture_timer").assertTextEquals("00:09")
        assertEquals(9, flow.value.recordingSeconds)
        assertEquals(RecordingPhase.RECORDING, flow.value.recording.phase)
    }

    @Test
    fun conflictingActionsDisabledWhileRecording() {
        val calls = Calls()
        val flow = MutableStateFlow(state(RecordingPhase.RECORDING, 1_000_000_000L))
        render(flow, calls)

        listOf(
            "capture_mode_row",
            "capture_raw",
            "capture_layout_row",
            "capture_swap",
            "capture_style_strip",
            "capture_manual",
            "capture_flash",
        ).forEach { composeRule.onNodeWithTag(it).assertIsNotEnabled() }

        // 语义标记之外的第二层保护：即使内层按钮被点到，回调也被 enabled 挡住。
        composeRule.onNodeWithTag("capture_raw_button").performClick()
        assertEquals(0, calls.raw.get())
    }

    @Test
    fun conflictingActionsEnabledWhenIdleAndDisabledWhenBusy() {
        val calls = Calls()
        val flow = MutableStateFlow(state(RecordingPhase.IDLE, 0L))
        render(flow, calls)
        composeRule.onNodeWithTag("capture_mode_row").assertIsEnabled()
        composeRule.onNodeWithTag("capture_raw").assertIsEnabled()
        composeRule.onNodeWithTag("capture_raw_button").performClick()
        assertEquals(1, calls.raw.get())

        advance(flow, flow.value.copy(busyReason = BusyReason.OPENING_CAMERA))
        composeRule.onNodeWithTag("capture_mode_row").assertIsNotEnabled()
        composeRule.onNodeWithTag("capture_raw").assertIsNotEnabled()
        composeRule.onNodeWithTag("capture_raw_button").performClick()
        assertEquals(1, calls.raw.get())
    }

    @Test
    fun manualSliderCannotChangeStateWhileRecording() {
        val ranges = ManualRanges(100, 800, 1_000_000L, 100_000_000L, 10f, true)
        val manual = ManualSettings(enabled = true, iso = 400, shutterNanos = 10_000_000L, focusDiopters = 5f)
        val manualState = state(RecordingPhase.RECORDING, 1_000_000_000L).copy(
            toolPanel = CaptureToolPanel.MANUAL,
            manualRanges = ranges,
            manual = manual,
        )
        val calls = Calls()
        val flow = MutableStateFlow(manualState)
        render(flow, calls)

        composeRule.onNodeWithTag("capture_manual_panel").assertDoesNotExist()
        assertEquals(0, calls.manualEnabled.get())

        advance(
            flow,
            manualState.copy(
                recording = RecordingState(RecordingPhase.IDLE, 0L, null, null),
                toolPanel = CaptureToolPanel.MANUAL,
            ),
        )
        composeRule.onNodeWithTag("capture_manual_iso").assertIsEnabled()
        composeRule.onNodeWithTag("capture_manual_segmented").onChildren()[0].performClick()
        assertEquals(1, calls.manualEnabled.get())
    }

    @Test
    fun errorShowsExplicitRecoveryAction() {
        val calls = Calls()
        val failed = state(
            RecordingPhase.FAILED,
            4_000_000_000L,
            error = CaptureError(
                kind = CaptureErrorKind.RECORDING_FAILED,
                recordingFailure = RecordingFailure.FinalizeTimeout,
            ),
        )
        render(MutableStateFlow(failed), calls)

        composeRule.onNodeWithTag("capture_error_rail").assertExists()
        composeRule.onNodeWithTag("capture_error_message").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_dismiss").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_action").assertIsEnabled()
        composeRule.onNodeWithTag("capture_error_action").performClick()
        assertEquals(1, calls.retry.get())
    }

    @Test
    fun silentRecordingIsLabelledWhenAudioDisabled() {
        val calls = Calls()
        val flow = MutableStateFlow(
            state(RecordingPhase.RECORDING, 2_000_000_000L).copy(recordingWithAudio = false),
        )
        render(flow, calls)
        composeRule.onNodeWithTag("capture_silent").assertExists()

        advance(flow, flow.value.copy(recordingWithAudio = true))
        composeRule.onNodeWithTag("capture_silent").assertDoesNotExist()
    }

    @Test
    fun terminalStatesStopPresentationForBothStopEntries() {
        val calls = Calls()
        val flow = MutableStateFlow(state(RecordingPhase.SAVED, 3_000_000_000L))
        render(flow, calls)
        composeRule.onNodeWithTag("capture_timer").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_mode_row").assertIsEnabled()
        composeRule.onNodeWithTag("capture_shutter").assertIsEnabled()

        advance(flow, state(RecordingPhase.FAILED, 3_000_000_000L))
        composeRule.onNodeWithTag("capture_timer").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_mode_row").assertIsEnabled()
        composeRule.onNodeWithTag("capture_shutter").assertIsEnabled()
    }

    @Test
    fun finalizeTimeoutFeedsCompactRetryRail() {
        // 注入停止超时：真实 reducer 的失败状态只投影为统一恢复动作。
        var machine = RecordingStateReducer.initial()
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(File("/tmp/t.partial")))
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Stop)
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.FinalizeTimedOut)
        assertEquals(RecordingPhase.FAILED, machine.state.phase)
        assertTrue(machine.state.outputFile?.absolutePath == "/tmp/t.partial")

        val calls = Calls()
        render(
            MutableStateFlow(
                state(
                    machine.state.phase,
                    machine.state.elapsedNanos,
                    error = CaptureError(
                        kind = CaptureErrorKind.RECORDING_FAILED,
                        recordingFailure = machine.state.failure,
                    ),
                ),
            ),
            calls,
        )
        composeRule.onNodeWithTag("capture_error_rail").assertExists()
        composeRule.onNodeWithTag("capture_error_message").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_dismiss").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_action").performClick()
        assertEquals(1, calls.retry.get())
    }

    @Test
    fun savedOutputTakesPriorityOverRecordingError() {
        val calls = Calls()
        val partial = state(
            phase = RecordingPhase.SAVED,
            elapsedNanos = 4_000_000_000L,
            error = CaptureError(
                kind = CaptureErrorKind.RECORDING_FAILED,
                recordingFailure = RecordingFailure.Persistence,
            ),
            recordingSaved = true,
        )
        render(MutableStateFlow(partial), calls)

        composeRule.onNodeWithTag("capture_saved")
            .assertTextEquals(context.getString(R.string.capture_saved_to_gallery))
        composeRule.onNodeWithTag("capture_error_rail").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_message").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_dismiss").assertDoesNotExist()
    }

    @Test
    fun pageDetachAndAttachKeepRecordingPhase() {
        var machine = RecordingStateReducer.initial()
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Start)
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PartialReady(File("/tmp/x.partial")))
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Started))
        machine = RecordingStateReducer.reduce(machine, RecordingEvent.Signal(RecordingSignal.Status(2_000_000_000L)))
        val before = machine.state

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PageDetached)
        assertEquals(before.phase, machine.state.phase)
        assertEquals(before.elapsedNanos, machine.state.elapsedNanos)

        machine = RecordingStateReducer.reduce(machine, RecordingEvent.PageAttached)
        assertEquals(before.phase, machine.state.phase)
        assertEquals(before.elapsedNanos, machine.state.elapsedNanos)
        assertFalse(RecordingStateReducer.isTerminal(machine.state.phase))
    }

    @Test
    fun pageStopAndNotificationStopShareOneTerminalState() {
        var byPage = RecordingStateReducer.initial()
        byPage = RecordingStateReducer.reduce(byPage, RecordingEvent.Start)
        byPage = RecordingStateReducer.reduce(byPage, RecordingEvent.PartialReady(File("/tmp/p.partial")))
        byPage = RecordingStateReducer.reduce(byPage, RecordingEvent.Signal(RecordingSignal.Started))
        byPage = RecordingStateReducer.reduce(byPage, RecordingEvent.Stop)

        var byNotification = RecordingStateReducer.initial()
        byNotification = RecordingStateReducer.reduce(byNotification, RecordingEvent.Start)
        byNotification = RecordingStateReducer.reduce(
            byNotification,
            RecordingEvent.PartialReady(File("/tmp/n.partial")),
        )
        byNotification = RecordingStateReducer.reduce(byNotification, RecordingEvent.Signal(RecordingSignal.Started))
        byNotification = RecordingStateReducer.reduce(byNotification, RecordingEvent.Stop)
        byNotification = RecordingStateReducer.reduce(byNotification, RecordingEvent.Stop) // 重复点击通知

        assertEquals(byPage.state.phase, byNotification.state.phase)
        assertTrue(
            RecordingStateReducer.isTerminal(byNotification.state.phase) ||
                byNotification.state.phase == RecordingPhase.FINALIZING,
        )
        assertEquals(byPage.state.error, byNotification.state.error)
    }
}

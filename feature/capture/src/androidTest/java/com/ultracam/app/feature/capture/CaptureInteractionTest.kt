package com.ultracam.app.feature.capture

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.camera.ManualRanges
import com.ultracam.app.core.camera.ManualSettings
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.DegradeReason
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.PipCorner
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.UltraCamTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 拍摄页交互与状态反馈的界面契约。
 *
 * 这里驱动真实的 [CaptureContent]，用一个与 `CaptureViewModel` 相同的纯状态决策
 * （[CaptureUiState.beginPhotoShutter]、[CaptureUiState.withCommittedLayout]）来更新状态，
 * 并用注入的 [CompositionSettingsRecorder] fake 断言视频合成设置确实提交过。
 */
@RunWith(AndroidJUnit4::class)
class CaptureInteractionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val capabilities = CameraCapabilities(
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

    private val dualState = CaptureUiState(
        capabilities = capabilities,
        mode = CaptureMode.CONCURRENT,
        dualVideoAllowed = true,
        hint = CaptureHint.DUAL_READY,
    )

    @Test
    fun recordingPermissionProjectionConsumesEachLaunchEventOnce() {
        val launches = mutableListOf<String>()
        val consumed = mutableSetOf<Long>()
        val events = listOf(
            RecordingPermissionLaunchEvent(1L, RecordingPermissionRequest.MICROPHONE),
            RecordingPermissionLaunchEvent(2L, RecordingPermissionRequest.NOTIFICATIONS),
        )

        events.forEach { event ->
            repeat(2) {
                consumeAndLaunchRecordingPermission(
                    event = event,
                    consume = { id -> event.request.takeIf { consumed.add(id) } },
                    launch = { _, permission -> launches += permission },
                )
            }
        }

        assertEquals(
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS),
            launches,
        )
    }

    @Test
    fun repeatedShutterTapsSubmitOnlyOnce() {
        var state by mutableStateOf(dualState)
        var captures = 0
        render(
            state = { state },
            onShutter = {
                state.beginPhotoShutter()?.let { pending ->
                    state = pending
                    captures += 1
                }
            },
        )

        composeRule.onNodeWithTag("capture_shutter").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_shutter").assertIsNotEnabled()
        composeRule.onNodeWithTag("capture_shutter").performClick()
        composeRule.waitForIdle()

        assertEquals("a pending shutter must reject the second tap", 1, captures)
        assertTrue(state.shutterPending)
    }

    @Test
    fun shutterIsDisabledWhileAwaitingFlip() {
        val awaitingFlip = dualState.copy(
            mode = CaptureMode.SEQUENTIAL,
            hint = CaptureHint.SEQUENTIAL,
            sequentialStage = SequentialStage.AWAITING_FLIP,
        )
        var taps = 0
        render(state = { awaitingFlip }, onShutter = { taps += 1 })

        composeRule.onNodeWithTag("capture_shutter").assertIsNotEnabled()
        composeRule.onNodeWithTag("capture_shutter").performClick()
        composeRule.waitForIdle()

        assertEquals(0, taps)
        assertNull(awaitingFlip.beginPhotoShutter())
    }

    @Test
    fun staleThumbnailTaskKeepsNewSelection() {
        val selectedThumb = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val staleThumb = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val state = dualState.copy(
            selectedEntryId = "new-selection",
            thumbnails = mapOf("new-selection" to selectedThumb),
        )

        val stale = state.applyThumbnailUpdate(
            ThumbnailUpdate(generation = 1, thumbnails = mapOf("old" to staleThumb)),
            activeGeneration = 2,
        )
        assertEquals("new-selection", stale.selectedEntryId)
        assertEquals(setOf("new-selection"), stale.thumbnails.keys)
        assertFalse("old" in stale.thumbnails)

        val fresh = state.applyThumbnailUpdate(
            ThumbnailUpdate(generation = 2, thumbnails = mapOf("old" to staleThumb)),
            activeGeneration = 2,
        )
        assertEquals("new-selection", fresh.selectedEntryId)
        assertEquals(setOf("old"), fresh.thumbnails.keys)
    }

    @Test
    fun recordingDisablesConflictEntriesButKeepsStopShutter() {
        val recording = dualState.copy(
            videoMode = true,
            recording = RecordingState(RecordingPhase.RECORDING, 3_000_000_000L, null, null),
        )
        render(state = { recording })

        listOf(
            "capture_mode_row",
            "capture_style_strip",
            "capture_flash",
            "capture_tools",
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertIsNotEnabled()
        }
        composeRule.onNodeWithTag("capture_shutter").assertIsEnabled()
    }

    @Test
    fun everyErrorKindUsesOneCompactRailAndRetryAction() {
        var retries = 0
        var failed by mutableStateOf(dualState.copy(
            error = CaptureError(CaptureErrorKind.CAMERA_UNAVAILABLE),
        ))
        render(state = { failed }, onRetry = { retries += 1 })

        CaptureErrorKind.entries.forEach { kind ->
            composeRule.runOnIdle { failed = failed.copy(error = CaptureError(kind)) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("capture_error_rail").assertIsDisplayed()
            composeRule.onNodeWithTag("capture_error_dot").assertIsDisplayed()
            composeRule.onNodeWithTag("capture_error_action")
                .assertTextEquals(context.getString(R.string.action_retry))
                .assertIsEnabled()
            composeRule.onAllNodesWithText(context.getString(R.string.action_retry)).assertCountEquals(1)
            composeRule.onNodeWithTag("capture_error_signal").assertDoesNotExist()
            composeRule.onNodeWithTag("capture_error_message").assertDoesNotExist()
            composeRule.onNodeWithTag("capture_error_dismiss").assertDoesNotExist()
        }

        composeRule.onNodeWithTag("capture_error_action").performClick()
        composeRule.waitForIdle()
        assertEquals(1, retries)
    }

    @Test
    fun errorActionStaysVisibleAndBottomCaptureControlsRemainInsideTheSafeArea() {
        val failed = dualState.copy(
            error = CaptureError(
                kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
                rawSavedCount = 0,
                rawRole = com.ultracam.app.core.model.LensRole.FRONT,
                originalIssues = mapOf(
                    com.ultracam.app.core.model.LensRole.BACK to OriginalIssue.SAVE_FAILED,
                ),
                rawSequentialFallback = true,
            ),
        )
        render(state = { failed })

        composeRule.onNodeWithTag("capture_error_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_style_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_tool_panel").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_mode_row").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_shutter").assertIsDisplayed()
        val rail = composeRule.onNodeWithTag("capture_error_rail").fetchSemanticsNode().boundsInRoot
        val rootBottom = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(
            "error rail must remain at or below 48dp",
            rail.height <= 48f * context.resources.displayMetrics.density,
        )
        assertTrue(
            "mode controls must remain inside the safe content area",
            composeRule.onNodeWithTag("capture_mode_row").fetchSemanticsNode().boundsInRoot.bottom <= rootBottom,
        )
        assertTrue(
            "shutter must remain inside the safe content area",
            composeRule.onNodeWithTag("capture_shutter").fetchSemanticsNode().boundsInRoot.bottom <= rootBottom,
        )
    }

    @Test
    fun normalSequentialModeDoesNotExposeAStatusRail() {
        val sequential = dualState.copy(
            mode = CaptureMode.SEQUENTIAL,
            hint = CaptureHint.SEQUENTIAL,
            degradeNote = DegradeReason.BIND_FAILED,
            hdrNote = HdrNotice.FORMAT_UNSUPPORTED,
        )
        render(state = { sequential })

        composeRule.onNodeWithTag("capture_status_line").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_error_rail").assertDoesNotExist()
    }

    @Test
    fun sequentialFlipKeepsTheOnlyRequiredContinueAction() {
        val awaitingFlip = dualState.copy(
            mode = CaptureMode.SEQUENTIAL,
            hint = CaptureHint.SEQUENTIAL,
            sequentialStage = SequentialStage.AWAITING_FLIP,
        )
        var flips = 0
        render(state = { awaitingFlip }, onFlip = { flips += 1 })

        composeRule.onNodeWithText(context.getString(R.string.flip_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.flip_action)).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, flips) }
    }

    @Test
    fun partialSuccessShapesUseOnlySavedFeedback() {
        val partials = listOf(
            dualState.copy(
                error = CaptureError(CaptureErrorKind.SECONDARY_FRAME_FAILED),
                savedNote = SavedNote(
                    kinds = listOf(SavedNoteKind.PRIMARY_ONLY),
                    originalsMissing = true,
                    width = 1920,
                    height = 1440,
                ),
            ),
            dualState.copy(
                error = CaptureError(
                    kind = CaptureErrorKind.RAW_PARTIAL_FAILED,
                    rawSavedCount = 1,
                    rawRole = com.ultracam.app.core.model.LensRole.FRONT,
                ),
                savedNote = SavedNote(rawFiles = 1, rawTotalKb = 384),
            ),
        )
        var partial by mutableStateOf(partials.first())
        render(state = { partial })

        partials.forEach { state ->
            composeRule.runOnIdle { partial = state }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("capture_saved")
                .assertTextEquals(context.getString(R.string.capture_saved))
            composeRule.onNodeWithTag("capture_error_rail").assertDoesNotExist()
            composeRule.onNodeWithTag("capture_error_message").assertDoesNotExist()
            composeRule.onNodeWithTag("capture_error_dismiss").assertDoesNotExist()
        }
    }

    @Test
    fun retryActionIsDisabledWhileBusy() {
        val failed = dualState.copy(
            error = CaptureError(CaptureErrorKind.CAPTURE_FAILED),
            busyReason = BusyReason.CAPTURING,
        )
        render(state = { failed })

        composeRule.onNodeWithTag("capture_error_action").assertIsNotEnabled()
    }

    @Test
    fun videoGestureAndSupportedLayoutCommitCompositionOnce() {
        val recorder = RecordingCompositionSettingsRecorder()
        var state by mutableStateOf(
            dualState.copy(
                videoMode = true,
                layout = CompositeLayout.DEFAULT,
                toolPanel = CaptureToolPanel.LAYOUT,
            ),
        )
        render(
            state = { state },
            onLayoutChange = { layout ->
                val next = state.commitLayout(layout) { committed ->
                    runBlocking { recorder.record(committed) }
                } ?: return@render
                state = next
            },
        )

        composeRule.onNodeWithTag("capture_video_pip_gesture").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals("drag should commit exactly once", 1, recorder.recorded.size)
        assertEquals(PipCorner.BOTTOM_LEFT, recorder.recorded.single().corner)

        composeRule.onNodeWithContentDescription(context.getString(R.string.layout_blend))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(2, recorder.recorded.size)
        assertEquals(LayoutPreset.FULL_BLEND, recorder.recorded.last().preset)

        composeRule.onNodeWithContentDescription(context.getString(R.string.layout_top_bottom))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(3, recorder.recorded.size)
        assertEquals(LayoutPreset.TOP_BOTTOM, recorder.recorded.last().preset)
        composeRule.onNodeWithContentDescription(context.getString(R.string.layout_left_right)).performClick()
        composeRule.waitForIdle()
        assertEquals(LayoutPreset.LEFT_RIGHT, recorder.recorded.last().preset)
    }

    @Test
    fun photoLayoutsShowBothLivePreviews() {
        var state by mutableStateOf(dualState)
        render(state = { state })

        LayoutPreset.entries.forEach { preset ->
            state = dualState.copy(layout = CompositeLayout.DEFAULT.copy(preset = preset))
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("capture_preview_${preset.name.lowercase()}")
                .assertIsDisplayed()
            composeRule.onNodeWithTag("capture_preview_main").assertIsDisplayed()
            composeRule.onNodeWithTag("capture_preview_pip").assertIsDisplayed()
        }
    }

    @Test
    fun singleCameraVideoHidesCompositionControlsAndKeepsShutterEnabled() {
        val state = dualState.copy(
            videoMode = true,
            dualVideoAllowed = false,
            toolPanel = CaptureToolPanel.ROOT,
        )
        render(state = { state })

        composeRule.onNodeWithTag("capture_shutter").assertIsEnabled()
        composeRule.onNodeWithTag("capture_layout_row").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_swap").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_tool_layout").assertIsNotEnabled()
        composeRule.onNodeWithTag("capture_video_pip_gesture").assertDoesNotExist()
    }

    @Test
    fun singleCameraPhotoDisablesLayoutToolAndDoesNotCommit() {
        val state = dualState.copy(
            mode = CaptureMode.SINGLE_BACK,
            hint = CaptureHint.SINGLE_ONLY,
            toolPanel = CaptureToolPanel.ROOT,
        )
        var commits = 0
        render(state = { state }, onLayoutChange = { commits += 1 })

        composeRule.onNodeWithTag("capture_tool_root").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_tool_layout").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(0, commits) }
    }

    @Test
    fun photosAndDualVideoKeepCompositionControls() {
        var state by mutableStateOf(dualState.copy(toolPanel = CaptureToolPanel.LAYOUT))
        render(state = { state })

        composeRule.onNodeWithTag("capture_layout_row").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_swap").assertIsDisplayed()

        state = state.copy(videoMode = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_layout_row").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_swap").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_video_pip_gesture").assertIsDisplayed()
    }

    @Test
    fun dualVideoSplitSubmitsShutter() {
        val state = dualState.copy(
            videoMode = true,
            layout = CompositeLayout.DEFAULT.copy(preset = LayoutPreset.TOP_BOTTOM),
        )
        var starts = 0
        render(state = { state }, onShutter = { starts++ })
        composeRule.onNodeWithTag("capture_shutter").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, starts) }
    }

    @Test
    fun recordingStatusUsesUnifiedCopy() {
        var state by mutableStateOf(
            dualState.copy(
                videoMode = true,
                recording = RecordingState(RecordingPhase.FINALIZING, 0L, null, null),
            ),
        )
        render(state = { state })

        composeRule.onNodeWithTag("capture_recording_status")
            .assertTextEquals(context.getString(R.string.capture_recording_saving))

        state = state.copy(
            recording = RecordingState(RecordingPhase.RECORDING, 2_000_000_000L, null, null),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_recording_status")
            .assertTextEquals(context.getString(R.string.capture_recording_active))

        state = state.copy(
            recording = RecordingState(RecordingPhase.SAVED, 0L, null, null),
            recordingSaved = true,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_saved")
            .assertTextEquals(context.getString(R.string.capture_saved_to_gallery))
    }

    @Test
    fun gatedManualSlidersDoNotExposeSetProgress() {
        val ranges = ManualRanges(100, 800, 1_000_000L, 100_000_000L, 10f, true)
        val manual = ManualSettings(
            enabled = true,
            iso = 400,
            shutterNanos = 10_000_000L,
            focusDiopters = 5f,
        )
        var state by mutableStateOf(
            dualState.copy(
                busyReason = BusyReason.OPENING_CAMERA,
                toolPanel = CaptureToolPanel.MANUAL,
                manualRanges = ranges,
                manual = manual,
            ),
        )
        render(state = { state })

        composeRule.onNodeWithTag("capture_manual_panel").assertDoesNotExist()
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .assertCountEquals(0)

        state = state.copy(busyReason = null)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_manual_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_manual_iso").assertIsEnabled()
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .assertCountEquals(3)
    }

    @Test
    fun rootManualAndLayoutReplaceEachOtherAndRawSubmitsOnce() {
        var state by mutableStateOf(dualState)
        var rawCaptures = 0
        render(
            state = { state },
            onToggleTools = {
                state = state.withToolPanel(
                    if (state.toolPanel == CaptureToolPanel.CLOSED) {
                        CaptureToolPanel.ROOT
                    } else {
                        CaptureToolPanel.CLOSED
                    },
                )
            },
            onOpenManualTools = { state = state.withToolPanel(CaptureToolPanel.MANUAL) },
            onOpenLayoutTools = { state = state.withToolPanel(CaptureToolPanel.LAYOUT) },
            onRaw = {
                state = state.copy(toolPanel = CaptureToolPanel.CLOSED)
                rawCaptures += 1
            },
        )

        composeRule.onNodeWithTag("capture_tools").performClick()
        composeRule.onNodeWithTag("capture_tool_root").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_tool_manual").performClick()
        composeRule.onNodeWithTag("capture_manual_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_tool_root").assertDoesNotExist()

        state = state.withToolPanel(CaptureToolPanel.ROOT)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_tool_layout").performClick()
        composeRule.onNodeWithTag("capture_layout_row").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_manual_panel").assertDoesNotExist()

        state = state.withToolPanel(CaptureToolPanel.ROOT)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("capture_tool_raw").performClick()
        composeRule.waitForIdle()
        assertEquals(1, rawCaptures)
        composeRule.onNodeWithTag("capture_tool_panel").assertDoesNotExist()
    }

    @Test
    fun realLatestThumbnailNamesTheGalleryActionAndFallbackStaysActionable() {
        val thumbnail = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        var state by mutableStateOf(
            dualState.copy(
                latestGalleryThumbnail = thumbnail,
                latestGalleryName = "UltraCam_latest.jpg",
            ),
        )
        render(state = { state })

        composeRule.onNodeWithContentDescription(
            context.getString(R.string.capture_open_latest, "UltraCam_latest.jpg"),
        ).assertIsDisplayed()

        state = state.copy(latestGalleryThumbnail = null, latestGalleryName = null)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.capture_open_gallery))
            .assertIsDisplayed()
    }

    private fun render(
        state: () -> CaptureUiState,
        onShutter: () -> Unit = {},
        onFlip: () -> Unit = {},
        onLayoutChange: (CompositeLayout) -> Unit = {},
        onRetry: () -> Unit = {},
        onToggleTools: () -> Unit = {},
        onOpenManualTools: () -> Unit = {},
        onOpenLayoutTools: () -> Unit = {},
        onRaw: () -> Unit = {},
    ) {
        composeRule.setContent {
            val current = state()
            UltraCamTheme {
                CaptureContent(
                    state = current,
                    host = PreviewHost(context),
                    look = StyleComposer.compose(current.style, null),
                    onShutter = onShutter,
                    onFlip = onFlip,
                    onPreset = {},
                    onLayoutPreset = { preset ->
                        onLayoutChange(current.layout.copy(preset = preset))
                    },
                    onLayoutChange = onLayoutChange,
                    onFlash = {},
                    onSwap = {},
                    onVideoMode = {},
                    onRaw = onRaw,
                    onOpenGallery = {},
                    onOpenSettings = {},
                    onRetry = onRetry,
                    onToggleManual = {},
                    onManualEnabled = {},
                    onManualIso = {},
                    onManualShutter = {},
                    onManualFocus = {},
                    onToggleTools = onToggleTools,
                    onOpenManualTools = onOpenManualTools,
                    onOpenLayoutTools = onOpenLayoutTools,
                )
            }
        }
    }

    private class RecordingCompositionSettingsRecorder : CompositionSettingsRecorder {
        val recorded = mutableListOf<CompositeLayout>()

        override suspend fun record(layout: CompositeLayout) {
            recorded += layout
        }
    }
}

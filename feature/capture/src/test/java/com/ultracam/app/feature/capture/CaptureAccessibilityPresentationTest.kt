package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.FlashSetting
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.DegradeReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureAccessibilityPresentationTest {

    @Test
    fun flashAnnouncesAutoOnAndOffAsThreeDistinctStates() {
        assertEquals(FlashA11yState.AUTO, flashA11yState(FlashSetting.AUTO))
        assertEquals(FlashA11yState.ON, flashA11yState(FlashSetting.ON))
        assertEquals(FlashA11yState.OFF, flashA11yState(FlashSetting.OFF))
    }

    @Test
    fun toolsAnnounceCollapsedExpandedAndSelectedPanels() {
        assertEquals(ToolsA11yState.COLLAPSED, toolsA11yState(CaptureToolPanel.CLOSED))
        assertEquals(ToolsA11yState.EXPANDED, toolsA11yState(CaptureToolPanel.ROOT))
        assertEquals(ToolsA11yState.MANUAL_SELECTED, toolsA11yState(CaptureToolPanel.MANUAL))
        assertEquals(ToolsA11yState.LAYOUT_SELECTED, toolsA11yState(CaptureToolPanel.LAYOUT))
    }

    @Test
    fun normalSequentialModeHasNoStatusRail() {
        val presentation = captureStatusPresentation(
            CaptureUiState(
                mode = CaptureMode.SEQUENTIAL,
                hint = CaptureHint.SEQUENTIAL,
                degradeNote = DegradeReason.BIND_FAILED,
                hdrNote = HdrNotice.PAIR_UNSUPPORTED,
            ),
        )

        assertFalse(presentation.visible)
        assertFalse(presentation.showErrorSignal)
        assertFalse(presentation.showSavedSignal)
        assertFalse(presentation.showRecordingStatus)
        assertFalse(presentation.showSilentStatus)
    }

    @Test
    fun everyCaptureErrorUsesTheSameRetryPresentation() {
        val presentations = CaptureErrorKind.entries.map { kind ->
            captureStatusPresentation(CaptureUiState(error = CaptureError(kind)))
        }

        assertEquals(1, presentations.distinct().size)
        assertTrue(presentations.first().visible)
        assertTrue(presentations.first().showErrorSignal)
        assertTrue(presentations.first().retryEnabled)
    }

    @Test
    fun retryPresentationRemainsVisibleButDisabledWhileBusy() {
        val presentation = captureStatusPresentation(
            CaptureUiState(
                error = CaptureError(CaptureErrorKind.CAPTURE_FAILED),
                busyReason = BusyReason.CAPTURING,
            ),
        )

        assertTrue(presentation.visible)
        assertTrue(presentation.showErrorSignal)
        assertFalse(presentation.retryEnabled)
    }
}

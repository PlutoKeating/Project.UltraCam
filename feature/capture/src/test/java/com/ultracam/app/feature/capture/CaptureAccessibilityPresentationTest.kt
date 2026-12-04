package com.ultracam.app.feature.capture

import com.ultracam.app.core.camera.FlashSetting
import org.junit.Assert.assertEquals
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
}

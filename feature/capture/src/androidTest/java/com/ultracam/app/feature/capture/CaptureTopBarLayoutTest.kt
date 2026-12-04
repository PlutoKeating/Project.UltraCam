package com.ultracam.app.feature.capture

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Narrow-layout contract for the reduced Capture chrome. */
@RunWith(AndroidJUnit4::class)
class CaptureTopBarLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val normal = CaptureUiState(
        capabilities = CameraCapabilities(
            hasBack = true,
            hasFront = true,
            concurrentPair = null,
            supportsRealtimeEffect = true,
            supportsUltraHdr = false,
            supportsRaw = true,
            supportsHeif = false,
            cameras = emptyList(),
        ),
        mode = CaptureMode.CONCURRENT,
        hint = CaptureHint.DUAL_READY,
    )

    @Test
    fun topBarAt320DpFontScale1_3ContainsOnlyFlashAndSettings() {
        render(normal, 320, 1.3f)

        assertInsideSafeBounds("capture_flash", 320, 640)
        assertInsideSafeBounds("capture_settings", 320, 640)
        composeRule.onNodeWithTag("capture_top_gallery").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_top_manual").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_mode_label").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_resolution_label").assertDoesNotExist()
        composeRule.onNodeWithTag("capture_hint").assertDoesNotExist()
    }

    @Test
    fun bottomActionsAndExpandedToolsRemainReachableAt320DpFontScale1_3() {
        render(normal.copy(toolPanel = CaptureToolPanel.ROOT), 320, 1.3f)

        listOf(
            "capture_latest_gallery",
            "capture_shutter",
            "capture_tools",
            "capture_tool_manual",
            "capture_tool_raw",
            "capture_tool_layout",
            "capture_mode_row",
        ).forEach { tag -> assertInsideSafeBounds(tag, 320, 640) }
        composeRule.onNodeWithTag("capture_tool_root").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_style_strip").assertIsDisplayed()
    }

    private fun render(state: CaptureUiState, widthDp: Int, fontScale: Float) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                UltraCamTheme {
                    Box(
                        Modifier
                            .width(widthDp.dp)
                            .height(640.dp),
                    ) {
                        CaptureContent(
                            state = state,
                            host = PreviewHost(context),
                            look = StyleComposer.compose(state.style, null),
                            onShutter = {},
                            onFlip = {},
                            onPreset = {},
                            onLayoutPreset = {},
                            onLayoutChange = {},
                            onFlash = {},
                            onSwap = {},
                            onVideoMode = {},
                            onRaw = {},
                            onOpenGallery = {},
                            onOpenSettings = {},
                            onDismissError = {},
                            onDismissNote = {},
                            onRetry = {},
                            onToggleManual = {},
                            onManualEnabled = {},
                            onManualIso = {},
                            onManualShutter = {},
                            onManualFocus = {},
                            onToggleTools = {},
                            onOpenManualTools = {},
                            onOpenLayoutTools = {},
                        )
                    }
                }
            }
        }
    }

    private fun assertInsideSafeBounds(tag: String, widthDp: Int, heightDp: Int) {
        val node = composeRule.onNodeWithTag(tag)
        node.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val contentWidth = with(composeRule.density) { widthDp.dp.toPx() }
        val contentHeight = with(composeRule.density) { heightDp.dp.toPx() }
        assertTrue("$tag starts left of safe bounds: ${bounds.left}", bounds.left >= -1f)
        assertTrue("$tag starts above safe bounds: ${bounds.top}", bounds.top >= -1f)
        assertTrue("$tag ends at ${bounds.right}, expected <= $contentWidth", bounds.right <= contentWidth + 1f)
        assertTrue("$tag ends at ${bounds.bottom}, expected <= $contentHeight", bounds.bottom <= contentHeight + 1f)
    }
}

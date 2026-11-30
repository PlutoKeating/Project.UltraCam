package com.ultracam.app.feature.capture

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CaptureHint
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 顶栏在窄屏（360dp）与常规屏（412dp 级）都必须：
 * 1. 模式与分辨率信息完整显示、不裁剪；
 * 2. 五个操作控件仍保持 >=48dp 且不超出可用宽度。
 *
 * 参考文本用同一 `Mono` 在无宽度约束的行里渲染，比较实际节点宽度与完整文本宽度。
 */
@RunWith(AndroidJUnit4::class)
class CaptureTopBarLayoutTest {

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

    private val sequentialState = CaptureUiState(
        capabilities = capabilities,
        mode = CaptureMode.SEQUENTIAL,
        hint = CaptureHint.SEQUENTIAL,
    )

    private val concurrentState = CaptureUiState(
        capabilities = capabilities,
        mode = CaptureMode.CONCURRENT,
        hint = CaptureHint.DUAL_READY,
    )

    @Test
    fun sequentialHeaderFitsAt360Dp() {
        assertHeaderFits(
            width = 360.dp,
            state = sequentialState,
            modeText = context.getString(R.string.capture_mode_sequential),
            resolutionText = "4032×3024",
        )
    }

    @Test
    fun concurrentHeaderFitsAt360Dp() {
        assertHeaderFits(
            width = 360.dp,
            state = concurrentState,
            modeText = context.getString(R.string.capture_mode_dual),
            resolutionText = "4032×3024 / 1920×1080",
        )
    }

    @Test
    fun sequentialHeaderFitsAt412Dp() {
        assertHeaderFits(
            width = 412.dp,
            state = sequentialState,
            modeText = context.getString(R.string.capture_mode_sequential),
            resolutionText = "4032×3024",
        )
    }

    @Test
    fun concurrentHeaderFitsAt412Dp() {
        assertHeaderFits(
            width = 412.dp,
            state = concurrentState,
            modeText = context.getString(R.string.capture_mode_dual),
            resolutionText = "4032×3024 / 1920×1080",
        )
    }

    private fun assertHeaderFits(
        width: Dp,
        state: CaptureUiState,
        modeText: String,
        resolutionText: String,
    ) {
        composeRule.setContent {
            UltraCamTheme {
                Column {
                    Row {
                        Mono(
                            text = modeText,
                            size = Qz.TypeScale.monoLarge,
                            modifier = Modifier.testTag("ref_mode"),
                        )
                        Mono(
                            text = resolutionText,
                            modifier = Modifier.testTag("ref_resolution"),
                        )
                    }
                    Box(modifier = Modifier.width(width)) {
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
                            onOpenCapabilities = {},
                            onDismissError = {},
                            onDismissNote = {},
                            onRetry = {},
                            onToggleManual = {},
                            onManualEnabled = {},
                            onManualIso = {},
                            onManualShutter = {},
                            onManualFocus = {},
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("capture_mode_label").assertTextEquals(modeText)
        composeRule.onNodeWithTag("capture_resolution_label").assertTextEquals(resolutionText)
        assertNotClipped("capture_mode_label", "ref_mode")
        assertNotClipped("capture_resolution_label", "ref_resolution")

        val contentWidthPx = with(composeRule.density) { width.toPx() }
        listOf(
            "capture_manual",
            "capture_flash",
            "capture_capabilities",
            "capture_settings",
            "capture_gallery",
        ).forEach { tag ->
            val control = composeRule.onNodeWithTag(tag)
            control.assertIsDisplayed()
            control.assertWidthIsAtLeast(48.dp)
            control.assertHeightIsAtLeast(48.dp)
            val right = control.fetchSemanticsNode().boundsInRoot.right
            assertTrue(
                "$tag at ${width.value}dp ends at ${right}px, expected <= ${contentWidthPx}px",
                right <= contentWidthPx + 1f,
            )
        }
    }

    private fun assertNotClipped(tag: String, referenceTag: String) {
        val actual = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.width
        val expected = composeRule.onNodeWithTag(referenceTag).fetchSemanticsNode().boundsInRoot.width
        assertTrue(
            "$tag is clipped: ${actual}px < required ${expected}px",
            actual + 1f >= expected,
        )
    }
}

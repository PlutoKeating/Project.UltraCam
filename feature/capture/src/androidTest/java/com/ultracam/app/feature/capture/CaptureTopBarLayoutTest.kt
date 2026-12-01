package com.ultracam.app.feature.capture

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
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
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 顶栏在窄屏（320dp）与常规屏（360/412dp）、字体 1.0/1.3 下都必须：
 * 1. 模式、分辨率与状态提示完整排版，不出现 ellipsis/裁剪；
 * 2. 五个操作控件仍保持 >=48dp 且不超出可用宽度。
 *
 * 「不裁剪」不比较几何宽度（换行后节点会等于容器宽度），而是直接读取
 * `TextLayoutResult.hasVisualOverflow`：换行可以，丢失字符不行。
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

    private val twoLensCapabilities = capabilities.copy(
        cameras = capabilities.cameras + CameraSummary(
            cameraId = "1",
            lensFacing = "FRONT",
            maxJpegSize = ImageSize(1920, 1080),
            focalLengthsMm = listOf(26f),
            hardwareLevel = "LIMITED",
        ),
    )

    private val sequentialState = CaptureUiState(
        capabilities = capabilities,
        mode = CaptureMode.SEQUENTIAL,
        hint = CaptureHint.SEQUENTIAL,
    )

    private val sequentialTwoLensState = CaptureUiState(
        capabilities = twoLensCapabilities,
        mode = CaptureMode.SEQUENTIAL,
        hint = CaptureHint.SEQUENTIAL,
    )

    private val concurrentState = CaptureUiState(
        capabilities = capabilities,
        mode = CaptureMode.CONCURRENT,
        hint = CaptureHint.DUAL_READY,
    )

    @Test
    fun sequentialHeaderFitsAt320Dp() =
        assertHeaderFits(320.dp, 1f, sequentialState, "4032×3024 / 1920×1440")

    @Test
    fun sequentialTwoLensHeaderFitsAt320Dp() =
        assertHeaderFits(320.dp, 1f, sequentialTwoLensState, "4032×3024 / 1920×1080")

    @Test
    fun sequentialTwoLensHeaderFitsAt412DpFontScale1_3() =
        assertHeaderFits(412.dp, 1.3f, sequentialTwoLensState, "4032×3024 / 1920×1080")

    @Test
    fun concurrentHeaderFitsAt320Dp() =
        assertHeaderFits(320.dp, 1f, concurrentState, "1920×1440 / 1920×1080")

    @Test
    fun sequentialHeaderFitsAt320DpFontScale1_3() =
        assertHeaderFits(320.dp, 1.3f, sequentialState, "4032×3024 / 1920×1440")

    @Test
    fun concurrentHeaderFitsAt320DpFontScale1_3() =
        assertHeaderFits(320.dp, 1.3f, concurrentState, "1920×1440 / 1920×1080")

    @Test
    fun sequentialHeaderFitsAt360Dp() =
        assertHeaderFits(360.dp, 1f, sequentialState, "4032×3024 / 1920×1440")

    @Test
    fun concurrentHeaderFitsAt360Dp() =
        assertHeaderFits(360.dp, 1f, concurrentState, "1920×1440 / 1920×1080")

    @Test
    fun sequentialHeaderFitsAt360DpFontScale1_3() =
        assertHeaderFits(360.dp, 1.3f, sequentialState, "4032×3024 / 1920×1440")

    @Test
    fun concurrentHeaderFitsAt412DpFontScale1_3() =
        assertHeaderFits(412.dp, 1.3f, concurrentState, "1920×1440 / 1920×1080")

    @Test
    fun longStatusTextWrapsAt320DpFontScale1_3() {
        val longStatus = "Concurrency not available, using sequential capture · " +
            "front camera requires a second shutter"
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, 1.3f),
            ) {
                UltraCamTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        Mono(
                            text = longStatus,
                            maxLines = Int.MAX_VALUE,
                            modifier = Modifier.testTag("long_status"),
                        )
                    }
                }
            }
        }

        val layout = textLayout("long_status")
        assertTrue("long status should wrap, got ${layout.lineCount} line(s)", layout.lineCount > 1)
        assertFalse("long status is ellipsized", (0 until layout.lineCount).any(layout::isLineEllipsized))
        assertFalse("long status overflows vertically", layout.didOverflowHeight)
    }

    private fun assertHeaderFits(
        width: Dp,
        fontScale: Float,
        state: CaptureUiState,
        resolutionText: String,
    ) {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
            ) {
                UltraCamTheme {
                    Column {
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
        }

        val modeText = with(context) {
            getString(
                when {
                    state.videoMode -> R.string.capture_mode_video
                    state.mode == CaptureMode.CONCURRENT -> R.string.capture_mode_dual
                    state.mode == CaptureMode.SEQUENTIAL -> R.string.capture_mode_sequential
                    else -> R.string.capture_mode_single
                },
            )
        }
        composeRule.onNodeWithTag("capture_mode_label").assertTextEquals(modeText)
        composeRule.onNodeWithTag("capture_resolution_label").assertTextEquals(resolutionText)
        assertTextComplete("capture_mode_label", width, fontScale)
        assertTextComplete("capture_resolution_label", width, fontScale)
        assertTextComplete("capture_hint", width, fontScale)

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
                "$tag at ${width.value}dp/fontScale $fontScale ends at ${right}px, " +
                    "expected <= ${contentWidthPx}px",
                right <= contentWidthPx + 1f,
            )
        }

        listOf(
            R.string.layout_pip,
            R.string.layout_top_bottom,
            R.string.layout_left_right,
            R.string.layout_blend,
        ).forEach { id ->
            val label = context.getString(id)
            val tab = composeRule.onNodeWithContentDescription(label)
            tab.assertIsDisplayed()
            tab.assertWidthIsAtLeast(48.dp)
            tab.assertHeightIsAtLeast(48.dp)
            val right = tab.fetchSemanticsNode().boundsInRoot.right
            assertTrue(
                "layout tab [$label] at ${width.value}dp/fontScale $fontScale ends at " +
                    "${right}px, expected <= ${contentWidthPx}px",
                right <= contentWidthPx + 1f,
            )
        }
    }

    private fun assertTextComplete(tag: String, width: Dp, fontScale: Float) {
        val layout = textLayout(tag)
        val maxWidth = layout.layoutInput.constraints.maxWidth
        val widestLine = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) } ?: 0f
        val ellipsized = (0 until layout.lineCount).any(layout::isLineEllipsized)
        assertFalse(
            "$tag is visually truncated at ${width.value}dp/fontScale $fontScale " +
                "(lines=${layout.lineCount}, size=${layout.size}, maxWidth=$maxWidth, " +
                "widestLine=$widestLine, ellipsized=$ellipsized, " +
                "overflowHeight=${layout.didOverflowHeight})",
            layout.didOverflowHeight || ellipsized || widestLine > maxWidth + 1f,
        )
    }

    private fun textLayout(tag: String): TextLayoutResult {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        val action = node.config[SemanticsActions.GetTextLayoutResult]
        val layouts = mutableListOf<TextLayoutResult>()
        action.action?.invoke(layouts)
        return layouts.lastOrNull() ?: error("$tag produced no TextLayoutResult")
    }
}

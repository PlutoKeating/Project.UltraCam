package com.ultracam.app.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 设置页在 320dp + 1.3 字体缩放下仍可滚动：页面底部内容初始不可见，
 * 滚动后可见；开关行保持 >=48dp，长说明与 LUT 导入状态不被裁切。
 */
@RunWith(AndroidJUnit4::class)
class SettingsNarrowLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsScrollsToBottomWithoutClippingAt320DpFontScale1_3() {
        setSettingsContent()

        composeRule.onNodeWithTag("settings_dual").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("settings_lut_import").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("settings_about").assertIsNotDisplayed()

        composeRule.onNodeWithTag("settings_scroll")
            .performScrollToNode(hasTestTag("settings_about"))
        composeRule.onNodeWithTag("settings_about").assertIsDisplayed()

        assertTextNotClipped("settings_about")
    }

    @Test
    fun longLutImportMessageWrapsAt320DpFontScale1_3() {
        setSettingsContent(
            lutState = LutUiState(
                message = "my-extra-long-imported-lut-filename-for-a-wide-look-2026.cube · 65³",
            ),
        )

        composeRule.onNodeWithTag("settings_scroll")
            .performScrollToNode(hasTestTag("settings_lut_message"))
        composeRule.onNodeWithTag("settings_lut_message").assertIsDisplayed()

        assertTextNotClipped("settings_lut_message")
    }

    private fun setSettingsContent(lutState: LutUiState = LutUiState()) {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, 1.3f),
            ) {
                UltraCamTheme {
                    Box(
                        modifier = Modifier
                            .width(320.dp)
                            .height(480.dp),
                    ) {
                        SettingsContent(
                            settings = SettingsSnapshot(),
                            lutState = lutState,
                            probeError = null,
                            heifSupported = true,
                            ultraHdrSupported = true,
                            versionName = "1.0.0",
                            onChange = {},
                            onImportLutClick = {},
                            onDeleteLut = {},
                            onBack = {},
                            onOpenCapabilities = {},
                        )
                    }
                }
            }
        }
    }

    private fun assertTextNotClipped(tag: String) {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.lastOrNull() ?: error("$tag has no TextLayoutResult")
        val maxWidth = layout.layoutInput.constraints.maxWidth
        val widestLine = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) } ?: 0f
        val ellipsized = (0 until layout.lineCount).any(layout::isLineEllipsized)
        assertFalse(
            "$tag is clipped (lines=${layout.lineCount}, widestLine=$widestLine, " +
                "maxWidth=$maxWidth, ellipsized=$ellipsized, " +
                "overflowHeight=${layout.didOverflowHeight})",
            layout.didOverflowHeight || ellipsized || widestLine > maxWidth + 1f,
        )
    }
}

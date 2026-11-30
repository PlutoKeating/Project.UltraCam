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
 * 滚动后可见；开关行保持 >=48dp，长说明文本不被裁切。
 */
@RunWith(AndroidJUnit4::class)
class SettingsNarrowLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsScrollsToBottomWithoutClippingAt320DpFontScale1_3() {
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
                            lutState = LutUiState(),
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

        composeRule.onNodeWithTag("settings_dual").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("settings_lut_import").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("settings_about").assertIsNotDisplayed()

        composeRule.onNodeWithTag("settings_scroll")
            .performScrollToNode(hasTestTag("settings_about"))
        composeRule.onNodeWithTag("settings_about").assertIsDisplayed()

        val about = composeRule.onNodeWithTag("settings_about").fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        about.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.lastOrNull() ?: error("settings_about has no TextLayoutResult")
        assertFalse("settings about text is clipped", layout.hasVisualOverflow)
    }
}

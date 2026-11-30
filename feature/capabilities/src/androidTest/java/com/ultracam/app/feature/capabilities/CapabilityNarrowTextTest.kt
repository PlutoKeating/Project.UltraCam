package com.ultracam.app.feature.capabilities

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CapabilityReason
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.FormatCapability
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 能力报告的格式原因在 320dp + fontScale 1.3 下必须换行而不是被 Mono 单行裁切。
 * 长文案取真实本地化资源（QUERY_VERSION_UNAVAILABLE），不是测试专用假字符串。
 */
@RunWith(AndroidJUnit4::class)
class CapabilityNarrowTextTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun longFormatReasonWrapsAt320DpFontScale1_3() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, 1.3f),
            ) {
                UltraCamTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        FormatRow(
                            format = CaptureFormat.RAW,
                            capability = FormatCapability(
                                level = CapabilityLevel.DECLARED,
                                reason = CapabilityReason.QUERY_VERSION_UNAVAILABLE.name,
                            ),
                        )
                    }
                }
            }
        }

        val tag = "capability_format_reason_RAW"
        composeRule.onNodeWithTag(tag).assertIsDisplayed()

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

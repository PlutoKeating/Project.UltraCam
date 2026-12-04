package com.ultracam.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.components.CircleButton
import com.ultracam.app.ui.components.Glyph
import com.ultracam.app.ui.components.GlyphIcon
import com.ultracam.app.ui.components.PermissionScreen
import com.ultracam.app.ui.components.PermissionUiState
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.SegmentedRow
import com.ultracam.app.ui.components.ShutterButton
import com.ultracam.app.ui.components.SliderRow
import com.ultracam.app.ui.components.StyleStrip
import com.ultracam.app.ui.components.ToggleRow
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 无障碍语义契约（API 34 模拟器）。
 *
 * 覆盖三类可发布门控：
 * 1. 图标按钮必须有本地化 contentDescription、Button role 与至少 48dp 命中区域；
 * 2. 开关/分段/风格项必须有 role，选中/开关状态来自原生 toggleable/selectable 语义；
 * 3. 组合后的界面通过 Compose accessibility checks（无标签、触摸目标过小等错误）。
 *
 * TalkBack 的真实朗读顺序仍需真机走查，这些断言只证明语义树与布局尺寸。
 */
@RunWith(AndroidJUnit4::class)
class AccessibilitySemanticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun screenHeaderBackIsLabelledAndHasTouchTarget() {
        composeRule.enableAccessibilityChecks()
        composeRule.setContent {
            UltraCamTheme {
                ScreenHeader(title = "Settings", onBack = {})
            }
        }

        val back = composeRule.onNodeWithTag("screen_header_back")
        back.assertContentDescriptionEquals(context.getString(R.string.action_back))
        back.assertWidthIsAtLeast(48.dp)
        back.assertHeightIsAtLeast(48.dp)
        back.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        back.tryPerformAccessibilityChecks()
    }

    @Test
    fun iconButtonsAreLabelledWithButtonRoleAndTouchTargets() {
        composeRule.enableAccessibilityChecks()
        composeRule.setContent {
            UltraCamTheme {
                Column {
                    CircleButton(
                        onClick = {},
                        label = "Flash",
                        modifier = Modifier.testTag("icon_button"),
                    ) {
                        GlyphIcon(Glyph.FLASH)
                    }
                    ShutterButton(
                        onClick = {},
                        label = "Shutter",
                        modifier = Modifier.testTag("shutter_button"),
                    )
                }
            }
        }

        val icon = composeRule.onNodeWithTag("icon_button")
        icon.assertContentDescriptionEquals("Flash")
        icon.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        icon.assertWidthIsAtLeast(48.dp)
        icon.assertHeightIsAtLeast(48.dp)

        val shutter = composeRule.onNodeWithTag("shutter_button")
        shutter.assertContentDescriptionEquals("Shutter")
        shutter.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        shutter.assertWidthIsAtLeast(48.dp)
        shutter.assertHeightIsAtLeast(48.dp)

        composeRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun toggleRowExposesSwitchRoleAndOnOffState() {
        composeRule.enableAccessibilityChecks()
        composeRule.setContent {
            UltraCamTheme {
                var checked by remember { mutableStateOf(true) }
                ToggleRow(
                    label = "Grid",
                    description = "Compose thirds",
                    checked = checked,
                    onCheckedChange = { checked = it },
                    modifier = Modifier.testTag("toggle_row"),
                )
            }
        }

        val toggle = composeRule.onNodeWithTag("toggle_row")
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        toggle.assert(hasContentDescription("Grid", substring = true))
        toggle.assertIsOn()
        toggle.assertHeightIsAtLeast(48.dp)

        toggle.performClick()

        composeRule.onNodeWithTag("toggle_row").assertIsOff()
        composeRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun segmentedRowExposesTabRoleAndSelection() {
        composeRule.enableAccessibilityChecks()
        composeRule.setContent {
            UltraCamTheme {
                var index by remember { mutableIntStateOf(0) }
                SegmentedRow(
                    options = listOf("Photo", "Video"),
                    selectedIndex = index,
                    onSelect = { index = it },
                    modifier = Modifier.testTag("segmented_row"),
                )
            }
        }

        val photo = composeRule.onNode(hasContentDescription("Photo"))
        photo.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        photo.assertIsSelected()
        photo.assertWidthIsAtLeast(48.dp)
        photo.assertHeightIsAtLeast(48.dp)

        composeRule.onNode(hasContentDescription("Video")).performClick()

        composeRule.onNode(hasContentDescription("Video")).assertIsSelected()
        composeRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun styleStripItemsExposeLocalizedNameRoleAndSelection() {
        composeRule.enableAccessibilityChecks()
        val presets = StylePresets.ALL.take(2)
        composeRule.setContent {
            UltraCamTheme {
                var selectedId by remember { mutableStateOf(presets.first().id) }
                StyleStrip(
                    presets = presets,
                    selectedId = selectedId,
                    chinese = false,
                    onSelect = { selectedId = it.id },
                    modifier = Modifier.testTag("style_strip"),
                )
            }
        }

        val first = composeRule.onNode(hasContentDescription(presets.first().nameEn))
        first.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        first.assertIsSelected()
        first.assertWidthIsAtLeast(48.dp)
        first.assertHeightIsAtLeast(48.dp)

        composeRule.onNode(hasContentDescription(presets[1].nameEn)).performClick()

        composeRule.onNode(hasContentDescription(presets[1].nameEn)).assertIsSelected()
        composeRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun permissionScreenActionsAreLabelledAndTouchable() {
        composeRule.enableAccessibilityChecks()
        composeRule.setContent {
            UltraCamTheme {
                PermissionScreen(
                    state = PermissionUiState.DENIED,
                    onRequest = {},
                    onOpenSettings = {},
                )
            }
        }

        val primary = composeRule.onNodeWithTag("permission_primary_action")
        composeRule.onAllNodesWithTag("permission_primary_action").assertCountEquals(1)
        primary.assertTextEquals(context.getString(R.string.action_retry))
        primary.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        primary.assertWidthIsAtLeast(48.dp)
        primary.assertHeightIsAtLeast(48.dp)

        composeRule.onNodeWithTag("permission_title").assertTextEquals(
            context.getString(R.string.permission_title),
        )
        composeRule.onNodeWithTag("permission_body").assertTextEquals(
            context.getString(R.string.permission_denied_body),
        )
        composeRule.onNodeWithTag("permission_kicker").assertDoesNotExist()
        composeRule.onNodeWithTag("permission_note").assertDoesNotExist()
        composeRule.onNodeWithTag("permission_open_settings_action").assertDoesNotExist()
        composeRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun semanticsTraversalOrderMatchesVisualOrder() {
        composeRule.setContent {
            UltraCamTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    ScreenHeader(title = "Settings", onBack = {})
                    ToggleRow(
                        label = "Grid",
                        description = null,
                        checked = false,
                        onCheckedChange = {},
                        modifier = Modifier.testTag("order_toggle"),
                    )
                    SegmentedRow(
                        options = listOf("Photo", "Video"),
                        selectedIndex = 0,
                        onSelect = {},
                        modifier = Modifier.testTag("order_segmented"),
                    )
                }
            }
        }

        val order = composeRule.onAllNodes(hasClickAction())
            .fetchSemanticsNodes()
            .map { node ->
                node.config[SemanticsProperties.ContentDescription].firstOrNull()
                    ?: node.config[SemanticsProperties.Text].joinToString("") { it.text }
            }

        assertEquals(
            listOf(context.getString(R.string.action_back), "Grid", "Photo", "Video"),
            order,
        )
    }

    @Test
    fun disabledIconButtonExposesDisabledStateAndTouchTarget() {
        composeRule.setContent {
            UltraCamTheme {
                CircleButton(
                    onClick = {},
                    label = "Flash",
                    enabled = false,
                    modifier = Modifier.testTag("disabled_icon"),
                ) {
                    GlyphIcon(Glyph.FLASH)
                }
            }
        }

        val button = composeRule.onNodeWithTag("disabled_icon")
        button.assertContentDescriptionEquals("Flash")
        button.assertIsNotEnabled()
        button.assertWidthIsAtLeast(48.dp)
        button.assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun sliderExposesAdjustableRangeAndTouchHeight() {
        composeRule.setContent {
            UltraCamTheme {
                SliderRow(
                    label = "Intensity",
                    value = 0.5f,
                    formatted = "50%",
                    onValueChange = {},
                )
            }
        }

        val slider = composeRule.onNodeWithContentDescription("Intensity")
        slider.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        slider.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        slider.assertWidthIsAtLeast(48.dp)
        slider.assertHeightIsEqualTo(48.dp)
    }
}

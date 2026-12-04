package com.ultracam.app.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compiled in Task 2; execution remains device-only and is intentionally not run on a VM. */
@RunWith(AndroidJUnit4::class)
class SharedComponentContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun statusSignalKeepsIts48DpLayoutContract() {
        composeRule.setContent {
            UltraCamTheme {
                StatusSignal(
                    label = "AUTOMATIC",
                    tone = StatusTone.AUTOMATIC,
                    modifier = Modifier.testTag("status_signal"),
                )
            }
        }

        composeRule.onNodeWithTag("status_signal")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun cameraShutterKeepsButtonSemanticsAnd48DpFloor() {
        composeRule.setContent {
            UltraCamTheme {
                CameraShutter(
                    onClick = {},
                    label = "Take photo",
                    modifier = Modifier.testTag("camera_shutter"),
                )
            }
        }

        composeRule.onNodeWithTag("camera_shutter")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun modeSelectorKeepsTabSelectionAnd48DpFloor() {
        composeRule.setContent {
            UltraCamTheme {
                ModeSelector(
                    options = listOf("Photo", "Video"),
                    selectedIndex = 1,
                    onSelect = {},
                )
            }
        }

        composeRule.onNode(hasContentDescription("Video"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun styleStripKeepsRadioSelectionAnd48DpFloor() {
        val preset = StylePreset("quiet", "安静", "Quiet", "安静", "Quiet")
        composeRule.setContent {
            UltraCamTheme {
                StyleStrip(
                    presets = listOf(preset),
                    selectedId = preset.id,
                    chinese = false,
                    onSelect = {},
                )
            }
        }

        composeRule.onNode(hasContentDescription("Quiet"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun screenHeaderKeepsBackButtonSemanticsAnd48DpFloor() {
        composeRule.setContent {
            UltraCamTheme {
                ScreenHeader(title = "Settings", onBack = {})
            }
        }

        composeRule.onNodeWithTag("screen_header_back")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }
}

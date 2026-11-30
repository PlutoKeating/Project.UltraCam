package com.ultracam.app.feature.capture

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.style.StyleComposer
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * 风格条必须跟随界面语言，而不是固定显示中文。
 *
 * 这里驱动真实的 [CaptureContent]，并用 Compose 的 Configuration 覆盖模拟
 * 英文/中文环境；断言命中的是风格条实际渲染出来的首项文本。
 */
@RunWith(AndroidJUnit4::class)
class LocalePresetNameTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun render(locale: Locale) {
        composeRule.setContent {
            val base = LocalConfiguration.current
            val configuration = remember(locale) {
                Configuration(base).apply { setLocale(locale) }
            }
            val localizedContext = remember(locale) {
                context.createConfigurationContext(configuration)
            }
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalContext provides localizedContext,
            ) {
                UltraCamTheme {
                    val state = CaptureUiState()
                    CaptureContent(
                        state = state,
                        host = remember(locale) { PreviewHost(localizedContext) },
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

    @Test
    fun englishLocaleShowsEnglishPresetNames() {
        render(Locale.ENGLISH)

        composeRule.onNodeWithText("Natural", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("原色", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun chineseLocaleShowsChinesePresetNames() {
        render(Locale.CHINESE)

        composeRule.onNodeWithText("原色", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Natural", useUnmergedTree = true).assertDoesNotExist()
    }
}

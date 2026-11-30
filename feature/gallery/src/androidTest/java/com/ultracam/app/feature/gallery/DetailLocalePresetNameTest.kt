package com.ultracam.app.feature.gallery

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * 详情页风格条必须和界面文案使用同一套语言回退规则。
 * 这里驱动真实的 [DetailStyleStrip]（DetailScreen 实际使用的那一个），
 * 防止再次出现 gallery 侧写死 `chinese = true`。
 */
@RunWith(AndroidJUnit4::class)
class DetailLocalePresetNameTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(locale: Locale) {
        composeRule.setContent {
            val base = LocalConfiguration.current
            val configuration = remember(locale) {
                Configuration(base).apply { setLocale(locale) }
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                UltraCamTheme {
                    DetailStyleStrip(
                        state = DetailUiState(
                            styleEntries = StylePresets.ALL,
                            selectedEntryId = StylePresets.NATURAL_ID,
                        ),
                        onSelect = {},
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

package com.ultracam.app

import android.Manifest
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 目标 SDK 36 的 edge-to-edge 契约：拍摄页第一行顶栏必须落在状态栏下方，
 * 底部控件必须落在导航栏上方。safeDrawing 只允许在 app 根节点应用一次。
 */
@RunWith(AndroidJUnit4::class)
class WindowInsetsTest {

    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
    )

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun captureChromeStaysInsideSafeDrawing() {
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag("capture_manual").fetchSemanticsNodes().isNotEmpty()
        }

        val insets = ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView)
            ?: error("window insets unavailable")
        val statusBar = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
        val navigationBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        val windowHeight = composeRule.activity.window.decorView.height

        val modeTop = composeRule.onNodeWithTag("capture_mode_label")
            .fetchSemanticsNode().boundsInRoot.top
        val topBarTop = composeRule.onNodeWithTag("capture_manual")
            .fetchSemanticsNode().boundsInRoot.top
        val shutterBottom = composeRule.onNodeWithTag("capture_shutter")
            .fetchSemanticsNode().boundsInRoot.bottom

        assertTrue(
            "capture mode label starts at ${modeTop}px, status bar is ${statusBar}px",
            modeTop >= statusBar,
        )
        assertTrue(
            "capture top bar starts at ${topBarTop}px, status bar is ${statusBar}px",
            topBarTop >= statusBar,
        )
        assertTrue(
            "shutter ends at ${shutterBottom}px, navigation bar starts at " +
                "${windowHeight - navigationBar}px",
            shutterBottom <= windowHeight - navigationBar,
        )
    }

    @Test
    fun settingsRouteStaysInsideSafeDrawing() {
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag("capture_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("capture_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag("settings_scroll").fetchSemanticsNodes().isNotEmpty()
        }

        val insets = ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView)
            ?: error("window insets unavailable")
        val statusBar = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
        val navigationBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        val windowHeight = composeRule.activity.window.decorView.height

        val settingsTop = composeRule.onNodeWithTag("settings_scroll")
            .fetchSemanticsNode().boundsInRoot.top
        val settingsBottom = composeRule.onNodeWithTag("settings_scroll")
            .fetchSemanticsNode().boundsInRoot.bottom

        assertTrue(
            "settings starts at ${settingsTop}px, status bar is ${statusBar}px",
            settingsTop >= statusBar,
        )
        assertTrue(
            "settings ends at ${settingsBottom}px, navigation bar starts at " +
                "${windowHeight - navigationBar}px",
            settingsBottom <= windowHeight - navigationBar + 1f,
        )
    }
}

package com.ultracam.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.components.PermissionScreen
import com.ultracam.app.ui.components.PermissionUiState
import com.ultracam.app.ui.theme.UltraCamTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 权限闸门的界面契约：
 * - 首次进入只显示说明与一个主按钮，组合期间绝不自动发起请求；
 * - 只有点击主按钮才会请求系统权限；
 * - 拒绝后给出可再次请求的说明；
 * - 永久拒绝后唯一的主动作是去系统设置。
 *
 * 系统弹窗本身由 Android 管理，这里验证的是应用侧状态与动作映射。
 */
@RunWith(AndroidJUnit4::class)
class PermissionFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun render(
        state: PermissionUiState,
        onRequest: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
    ) {
        composeRule.setContent {
            UltraCamTheme {
                PermissionScreen(
                    state = state,
                    onRequest = onRequest,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }

    @Test
    fun explainShowsExplanationAndSinglePrimaryActionWithoutAutoRequest() {
        var requests = 0
        render(PermissionUiState.EXPLAIN, onRequest = { requests++ })

        composeRule.onNodeWithTag("permission_body")
            .assertTextEquals(context.getString(R.string.permission_body))
        composeRule.onAllNodesWithTag("permission_primary_action").assertCountEquals(1)
        composeRule.onNodeWithTag("permission_primary_action")
            .assertTextEquals(context.getString(R.string.permission_action))
        composeRule.onNodeWithTag("permission_open_settings_action").assertDoesNotExist()
        assertEquals("composing the screen must not request permission", 0, requests)

        composeRule.onNodeWithTag("permission_primary_action").performClick()
        assertEquals("primary action requests permission exactly once", 1, requests)
    }

    @Test
    fun deniedShowsActionableExplanationAndRetriesOnDemand() {
        var requests = 0
        var settings = 0
        render(
            PermissionUiState.DENIED,
            onRequest = { requests++ },
            onOpenSettings = { settings++ },
        )

        composeRule.onNodeWithTag("permission_body")
            .assertTextEquals(context.getString(R.string.permission_denied_body))
        composeRule.onNodeWithTag("permission_primary_action")
            .assertTextEquals(context.getString(R.string.action_retry))
        composeRule.onNodeWithTag("permission_open_settings_action").assertExists()
        assertEquals(0, requests)

        composeRule.onNodeWithTag("permission_primary_action").performClick()
        assertEquals(1, requests)
        composeRule.onNodeWithTag("permission_open_settings_action").performClick()
        assertEquals(1, settings)
    }

    @Test
    fun permanentlyDeniedOpensSystemSettings() {
        var requests = 0
        var settings = 0
        render(
            PermissionUiState.PERMANENTLY_DENIED,
            onRequest = { requests++ },
            onOpenSettings = { settings++ },
        )

        composeRule.onNodeWithTag("permission_body")
            .assertTextEquals(context.getString(R.string.permission_settings_hint))
        composeRule.onNodeWithTag("permission_primary_action")
            .assertTextEquals(context.getString(R.string.permission_open_settings))
        composeRule.onNodeWithTag("permission_open_settings_action").assertDoesNotExist()

        composeRule.onNodeWithTag("permission_primary_action").performClick()
        assertEquals(1, settings)
        assertEquals(0, requests)
    }

    @Test
    fun requestingDisablesPrimaryAction() {
        render(PermissionUiState.REQUESTING)

        composeRule.onNodeWithTag("permission_primary_action").assertIsNotEnabled()
    }

    @Test
    fun mainActivityStateMappingDistinguishesDeniedFromPermanent() {
        assertEquals(
            PermissionUiState.EXPLAIN,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PermissionUiState.DENIED,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = true,
                shouldShowRationale = true,
            ),
        )
        assertEquals(
            PermissionUiState.PERMANENTLY_DENIED,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = true,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PermissionUiState.GRANTED,
            permissionStateAfterResult(
                cameraGranted = true,
                requested = false,
                shouldShowRationale = false,
            ),
        )
    }
}

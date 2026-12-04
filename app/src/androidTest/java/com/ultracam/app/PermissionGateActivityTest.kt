package com.ultracam.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ultracam.app.core.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 权限闸门的 Activity 级回归：撤掉 CAMERA 后启动 [MainActivity]，必须停在说明页，
 * 组合期间不弹系统框；只有点主按钮才发起系统请求。
 *
 * 系统弹窗本身不属于应用进程，这里通过当前活动窗口的包名确认请求真的启动了。
 * 测试只操作 API 34 模拟器，结束时恢复 CAMERA 权限，避免污染同一套件的其他用例。
 */
@RunWith(AndroidJUnit4::class)
class PermissionGateActivityTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    @Test
    fun initialGatePermissionContractContainsOnlyCamera() {
        assertEquals(Manifest.permission.CAMERA, initialGatePermission())
    }

    @Test
    fun revokedCameraShowsExplanationAndOnlyThenRequestsCameraPermission() {
        val audioWasGranted = hasAudioPermission()
        clearCameraFlags()
        automation.revokeRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        automation.revokeRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        assertFalse("CAMERA must be revoked before launch", hasCameraPermission())
        assertFalse("RECORD_AUDIO must be revoked before launch", hasAudioPermission())

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithTag("permission_title").fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("permission_title")
                .assertTextEquals(context.getString(R.string.permission_title))
            composeRule.onNodeWithTag("permission_primary_action")
                .assertIsEnabled()
                .assertTextEquals(context.getString(R.string.permission_action))
            composeRule.onAllNodesWithTag("permission_primary_action").assertCountEquals(1)
            composeRule.onNodeWithTag("permission_kicker").assertDoesNotExist()
            composeRule.onNodeWithTag("permission_note").assertDoesNotExist()
            composeRule.onNodeWithTag("permission_open_settings_action").assertDoesNotExist()
            // 没有授权就不允许渲染取景页，也没有自动弹出系统授权。
            composeRule.onNodeWithTag("capture_hint").assertDoesNotExist()
            assertFalse("composing must not auto-request", permissionDialogVisible())

            composeRule.onNodeWithTag("permission_primary_action").performClick()

            // 主按钮是唯一的请求入口：点击后系统授权窗口必须真的出现。
            composeRule.waitUntil(timeoutMillis = 15_000) { permissionDialogVisible() }
            assertFalse("initial gate must leave audio denied", hasAudioPermission())
        } finally {
            // 先关页面再取消系统弹窗，最后恢复权限，避免污染同一套件的其他用例。
            scenario.close()
            automation.executeShellCommand("input keyevent 4")
            Thread.sleep(500)
            automation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
            if (audioWasGranted) {
                automation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun permissionDialogVisible(): Boolean {
        val packageName = automation.rootInActiveWindow?.packageName ?: return false
        return packageName.contains("permissioncontroller") || packageName.contains("packageinstaller")
    }

    private fun clearCameraFlags() {
        automation.executeShellCommand(
            "pm clear-permission-flags ${context.packageName} " +
                "${Manifest.permission.CAMERA} user-set user-fixed",
        )
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
}

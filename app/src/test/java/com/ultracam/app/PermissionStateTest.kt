package com.ultracam.app

import com.ultracam.app.ui.components.PermissionUiState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 权限状态映射的真值表（纯 JVM 测试，不依赖 Android）。
 *
 * `shouldShowRequestPermissionRationale` 在「从未请求」与「永久拒绝」时都是 false，
 * 所以必须和已请求标记一起裁决，否则会把首次进入误判成永久拒绝。
 */
class PermissionStateTest {

    @Test
    fun neverRequestedAndNotGrantedExplainsBeforeAsking() {
        assertEquals(
            PermissionUiState.EXPLAIN,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = false,
                shouldShowRationale = false,
            ),
        )
    }

    @Test
    fun deniedWithRationaleCanAskAgain() {
        assertEquals(
            PermissionUiState.DENIED,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = true,
                shouldShowRationale = true,
            ),
        )
    }

    @Test
    fun deniedWithoutRationaleIsPermanent() {
        assertEquals(
            PermissionUiState.PERMANENTLY_DENIED,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = true,
                shouldShowRationale = false,
            ),
        )
    }

    @Test
    fun grantedAlwaysWins() {
        assertEquals(
            PermissionUiState.GRANTED,
            permissionStateAfterResult(
                cameraGranted = true,
                requested = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PermissionUiState.GRANTED,
            permissionStateAfterResult(
                cameraGranted = true,
                requested = true,
                shouldShowRationale = true,
            ),
        )
    }

    @Test
    fun truthTableCoversEveryCombination() {
        assertEquals(
            PermissionUiState.EXPLAIN,
            permissionStateAfterResult(
                cameraGranted = false,
                requested = false,
                shouldShowRationale = true,
            ),
        )
        assertEquals(
            PermissionUiState.GRANTED,
            permissionStateAfterResult(
                cameraGranted = true,
                requested = true,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PermissionUiState.GRANTED,
            permissionStateAfterResult(
                cameraGranted = true,
                requested = false,
                shouldShowRationale = true,
            ),
        )
    }
}

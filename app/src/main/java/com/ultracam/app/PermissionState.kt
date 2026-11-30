package com.ultracam.app

import com.ultracam.app.ui.components.PermissionUiState

/**
 * 区分「还没请求」「拒绝但可再问」「永久拒绝」。
 *
 * `shouldShowRequestPermissionRationale` 在首次请求前也是 false，所以必须配合
 * 已请求标记；否则应用会把从未询问过的状态误判成永久拒绝。
 *
 * 保持无 Android 依赖，权限状态映射在 `app/src/test` 的纯 JVM 测试里验证。
 */
internal fun permissionStateAfterResult(
    cameraGranted: Boolean,
    requested: Boolean,
    shouldShowRationale: Boolean,
): PermissionUiState = when {
    cameraGranted -> PermissionUiState.GRANTED
    !requested -> PermissionUiState.EXPLAIN
    shouldShowRationale -> PermissionUiState.DENIED
    else -> PermissionUiState.PERMANENTLY_DENIED
}

package com.ultracam.app.ui.components

/**
 * 相机权限闸门的界面状态；相机是硬门槛，麦克风只影响录像声音。
 *
 * 保持为无 Android 依赖的纯枚举，权限状态映射可在纯 JVM 测试里验证。
 */
enum class PermissionUiState {
    EXPLAIN,
    REQUESTING,
    DENIED,
    PERMANENTLY_DENIED,
    GRANTED,
}

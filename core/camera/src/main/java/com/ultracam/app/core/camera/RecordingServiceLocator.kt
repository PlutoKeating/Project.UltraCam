package com.ultracam.app.core.camera

/**
 * 进程级注册表：Service 只通过它取依赖，避免把非 Parcelable 的 coordinator
 * 或 PendingRequest 塞进 Intent。由 Application.onCreate 安装。
 */
interface RecordingServiceLocator {
    val coordinator: RecordingSessionCoordinator
    val notifications: RecordingNotificationFactory
}

object RecordingServiceRegistry {

    @Volatile
    private var current: RecordingServiceLocator? = null

    val instance: RecordingServiceLocator? get() = current

    fun install(locator: RecordingServiceLocator) {
        current = locator
    }

    fun clear() {
        current = null
    }
}

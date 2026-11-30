package com.ultracam.app

import com.ultracam.app.core.camera.RecordingNotificationFactory
import com.ultracam.app.core.camera.RecordingServiceLocator
import com.ultracam.app.core.camera.RecordingSessionCoordinator

/** 进程级依赖装配：Service 通过这个对象拿到 coordinator 与通知工厂。 */
class RecordingServiceLocatorImpl(
    override val coordinator: RecordingSessionCoordinator,
    override val notifications: RecordingNotificationFactory,
) : RecordingServiceLocator

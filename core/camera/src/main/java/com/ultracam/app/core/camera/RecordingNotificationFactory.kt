package com.ultracam.app.core.camera

import android.app.Notification
import com.ultracam.app.core.model.RecordingState

/** 前台录像通知的创建/更新/隐藏；应用负责渠道与文案，core:camera 只驱动状态。 */
interface RecordingNotificationFactory {
    val notificationId: Int
    fun create(state: RecordingState): Notification
    fun update(state: RecordingState)
    fun hide()
}

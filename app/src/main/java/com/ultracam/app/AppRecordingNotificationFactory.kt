package com.ultracam.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ultracam.app.core.camera.CameraRecordingService
import com.ultracam.app.core.camera.RecordingNotificationFactory
import com.ultracam.app.core.model.RecordingPhase
import com.ultracam.app.core.model.RecordingState
import com.ultracam.app.core.ui.R

/** 应用侧通知：文案与渠道归 app，状态驱动归 core:camera。 */
class AppRecordingNotificationFactory(private val context: Context) : RecordingNotificationFactory {

    private val manager = NotificationManagerCompat.from(context)

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.recording_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    override val notificationId: Int = 1_001

    override fun create(state: RecordingState): Notification = build(state)

    override fun update(state: RecordingState) {
        if (
            state.phase == RecordingPhase.SAVED ||
            state.phase == RecordingPhase.FAILED
        ) {
            hide()
            return
        }
        if (
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        ) {
            manager.notify(notificationId, build(state))
        }
        // 权限被拒绝时只是没可见通知，录像照常进行（通知仅 Task Manager 可见）。
    }

    override fun hide() {
        manager.cancel(notificationId)
    }

    private fun build(state: RecordingState): Notification {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, CameraRecordingService::class.java).setAction(CameraRecordingService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when (state.phase) {
            RecordingPhase.FINALIZING -> context.getString(R.string.busy_working)
            else -> context.getString(R.string.recording_notification_text)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(context.getString(R.string.recording_notification_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                android.R.drawable.ic_media_pause,
                context.getString(R.string.recording_notification_stop),
                stop,
            )
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "ultracam_recording"
    }
}

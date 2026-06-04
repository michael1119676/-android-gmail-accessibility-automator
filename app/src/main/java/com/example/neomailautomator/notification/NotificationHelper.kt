package com.example.neomailautomator.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.neomailautomator.R

class NotificationHelper(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Neo Mail Automator",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "자동 전송 실패 및 주요 상태 알림"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun notifyFailure(reason: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel()
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
            .setSmallIcon(R.drawable.ic_stat_mail_auto)
            .setContentTitle("Neo Mail Automator")
            .setContentText(reason.take(120))
            .setStyle(Notification.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .build()

        manager.notify(FAILURE_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CHANNEL_ID = "neo_mail_automation"
        private const val FAILURE_NOTIFICATION_ID = 2001
    }
}

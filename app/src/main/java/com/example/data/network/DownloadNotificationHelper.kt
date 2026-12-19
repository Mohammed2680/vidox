package com.example.data.network

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.example.MainActivity
import com.example.R

class DownloadNotificationHelper(private val context: Context) {

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                "تقدم التحميلات",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "يعرض تقدم التحميل النشط في الخلفية"
            }

            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                "تنبيهات اكتمال التحميل",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "إشعارات عند اكتمال أو فشل التحميلات"
            }

            manager.createNotificationChannel(progressChannel)
            manager.createNotificationChannel(alertsChannel)
        }
    }

    fun createForegroundInfo(
        recordId: Long,
        title: String,
        progressPercent: Int = -1
    ): ForegroundInfo {
        val openAppIntent = PendingIntent.getActivity(
            context,
            recordId.toInt(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val indeterminate = progressPercent < 0
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("جاري التحميل")
            .setContentText(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .build()

        val notificationId = FOREGROUND_BASE_ID + (recordId % 1000).toInt()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    fun showResultNotification(
        recordId: Long,
        title: String,
        success: Boolean,
        detailText: String? = null
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            (recordId + 5000).toInt(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (success) "اكتمل التحميل" else "تعذر إكمال التحميل")
            .setContentText(detailText ?: title)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(ALERT_BASE_ID + (recordId % 10000).toInt(), notification)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val CHANNEL_PROGRESS = "safi_download_progress"
        const val CHANNEL_ALERTS = "safi_download_alerts"
        private const val FOREGROUND_BASE_ID = 20_000
        private const val ALERT_BASE_ID = 30_000
    }
}

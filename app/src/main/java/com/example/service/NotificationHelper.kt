package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {

    const val CHANNEL_COMPLETE = "halo_completion_alerts"
    const val MONITOR_NOTIF_ID = 1001
    const val COMPLETE_NOTIF_ID = 1002
    const val IDLE_TIMEOUT_NOTIF_ID = 1003
    const val EXTRA_FROM_COMPLETION_NOTIF = "extra_from_completion_notif"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE,
                context.getString(R.string.notif_channel_complete_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_complete_desc)
                enableVibration(true)
            }
            manager.createNotificationChannel(completeChannel)
        }
    }

    fun clearStaleTrayNotifications(context: Context) {
        runCatching {
            val mgr = NotificationManagerCompat.from(context)
            mgr.cancel(MONITOR_NOTIF_ID)
        }
    }

    fun showCompletionNotification(
        context: Context,
        summaryText: String,
        durationMs: Long,
        sourceTitle: String = "AI Response Ready"
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        clearStaleTrayNotifications(context)

        val openIntent = createOpenAppIntent(context, requestCode = 2)
        val durationLabel = if (durationMs > 0L) {
            String.format(" • %.1fs", durationMs / 1000.0)
        } else {
            ""
        }
        val body = summaryText.ifBlank {
            "Finished generating while you were away. Tap to open HALO."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("$sourceTitle$durationLabel")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(openIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(COMPLETE_NOTIF_ID, notification)
        }
    }

    fun showIdleTimeoutNotification(
        context: Context,
        promptPreview: String,
        elapsedMs: Long
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        clearStaleTrayNotifications(context)

        val openIntent = createOpenAppIntent(context, requestCode = 3)
        val minutes = (elapsedMs / 60_000L).coerceAtLeast(1L)
        val body = if (promptPreview.isNotBlank()) {
            "Active run stayed open for ${minutes}m without finishing: \"${promptPreview.take(80)}\". Background guard paused fetches to protect data."
        } else {
            "Active AI run exceeded ${minutes}m idle timeout. Tap to resume or check status."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("HALO Run Idle Timeout")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(IDLE_TIMEOUT_NOTIF_ID, notification)
        }
    }

    private fun createOpenAppIntent(context: Context, requestCode: Int): PendingIntent {
        return PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_FROM_COMPLETION_NOTIF, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}

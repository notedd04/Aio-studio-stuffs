package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Legacy service retained only to cleanly cancel older ongoing foreground notifications
 * if triggered, so HALO never leaves a persistent tray icon running in the status bar.
 */
class RunMonitorService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationHelper.clearStaleTrayNotifications(this)
        stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        fun stop(context: Context) {
            NotificationHelper.clearStaleTrayNotifications(context)
            runCatching {
                context.stopService(Intent(context, RunMonitorService::class.java))
            }
        }
    }
}

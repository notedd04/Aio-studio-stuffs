package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.StudioPulseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class RunMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == NotificationHelper.ACTION_STOP_MONITOR) {
            stopCleanly()
            return START_NOT_STICKY
        }

        val app = application as? StudioPulseApp
        if (app == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        NotificationHelper.ensureChannels(this)
        val promptPreview = app.container.networkGovernor.aiRunStatus.value.promptPreview
        val notification = NotificationHelper.buildMonitorNotification(this, promptPreview)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.MONITOR_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NotificationHelper.MONITOR_NOTIF_ID, notification)
        }

        startWatchingRun(app)
        return START_NOT_STICKY
    }

    private fun startWatchingRun(app: StudioPulseApp) {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            val governor = app.container.networkGovernor
            var sawRunning = governor.aiRunStatus.value.isRunning

            launch {
                // Safety auto-stop if a run hangs for > 12 minutes to protect battery
                delay(12 * 60 * 1000L)
                stopCleanly()
            }

            governor.aiRunStatus.collectLatest { status ->
                if (status.isRunning) {
                    sawRunning = true
                } else if (sawRunning) {
                    if (governor.settings.value.notifyOnCompletion) {
                        NotificationHelper.showCompletionNotification(
                            context = this@RunMonitorService,
                            summaryText = status.responsePreview,
                            durationMs = status.lastDurationMs
                        )
                    }
                    stopCleanly()
                }
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopCleanly()
    }

    private fun stopCleanly() {
        monitorJob?.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun startIfRunning(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, RunMonitorService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, RunMonitorService::class.java))
            }
        }
    }
}

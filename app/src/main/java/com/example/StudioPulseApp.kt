package com.example

import android.app.Application
import com.example.data.DownloadManagerEngine
import com.example.data.SettingsStore
import com.example.data.StudioPulseDatabase
import com.example.data.StudioPulseRepository
import com.example.network.ConnectivityObserver
import com.example.network.CooldownScheduler
import com.example.network.ImmutableAssetCache
import com.example.network.MediaMetaComparator
import com.example.network.NetworkGovernor
import com.example.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val connectivityObserver = ConnectivityObserver(app)
    val settingsStore = SettingsStore(app)
    val database = StudioPulseDatabase.build(app)
    val repository = StudioPulseRepository(database)
    val assetCache = ImmutableAssetCache(app)
    val scheduler = CooldownScheduler(appScope)
    val networkGovernor = NetworkGovernor(
        connectivityObserver = connectivityObserver,
        scheduler = scheduler,
        assetCache = assetCache,
        scope = appScope
    )
    val downloadManager = DownloadManagerEngine(
        context = app,
        governor = networkGovernor,
        repository = repository,
        scope = appScope
    )
    val mediaComparator = MediaMetaComparator(networkGovernor)

    init {
        appScope.launch {
            val savedSettings = settingsStore.settingsFlow.first()
            networkGovernor.updateSettings(savedSettings)

            val savedUsage = settingsStore.dailyUsageFlow.first()
            networkGovernor.seedPersistedUsage(
                cellularBytesUsed = savedUsage.cellularBytes,
                savedBytesUsed = savedUsage.savedBytes
            )
        }
        appScope.launch {
            repository.domainRules.collect { rules ->
                networkGovernor.updateDomainRules(rules.associate { it.hostPattern to it.policy })
            }
        }
        appScope.launch {
            var lastSavedTotal = -1L
            networkGovernor.telemetry.collect { snap ->
                val combined = snap.cellularBytesConsumed + snap.estimatedBytesSaved
                if (combined > 0L && kotlin.math.abs(combined - lastSavedTotal) >= 8_192L) {
                    lastSavedTotal = combined
                    settingsStore.saveDailyUsage(
                        cellularBytes = snap.cellularBytesConsumed,
                        savedBytes = snap.estimatedBytesSaved
                    )
                }
            }
        }
    }
}

class StudioPulseApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        container = AppContainer(this)
    }
}

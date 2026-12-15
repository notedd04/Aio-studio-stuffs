package com.example.ui

import android.app.Application
import android.net.Uri
import android.webkit.ValueCallback
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.StudioPulseApp
import com.example.browser.BrowserEngineController
import com.example.browser.BrowserUiState
import com.example.data.BrowserTabEntity
import com.example.data.DomainRuleEntity
import com.example.data.RunAlertEntity
import com.example.network.AiRunStatus
import com.example.network.CornerAnchor
import com.example.network.GovernorMode
import com.example.network.GovernorSettings
import com.example.network.NetworkType
import com.example.network.QueuedRequestItem
import com.example.network.TelemetrySnapshot
import com.example.network.TrafficEvent
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DrawerSection(val label: String) {
    GUARD("Guard"),
    QUEUE("Queue"),
    BROWSER("Tabs"),
    ALERTS("Alerts")
}

data class StudioPulseUiState(
    val settings: GovernorSettings = GovernorSettings(),
    val networkType: NetworkType = NetworkType.WIFI_UNMETERED,
    val telemetry: TelemetrySnapshot = TelemetrySnapshot(),
    val queuedRequests: List<QueuedRequestItem> = emptyList(),
    val recentEvents: List<TrafficEvent> = emptyList(),
    val aiRunStatus: AiRunStatus = AiRunStatus(),
    val browser: BrowserUiState = BrowserUiState(),
    val tabs: List<BrowserTabEntity> = emptyList(),
    val alerts: List<RunAlertEntity> = emptyList(),
    val latestUnreadAlert: RunAlertEntity? = null,
    val domainRules: List<DomainRuleEntity> = emptyList(),
    val isDrawerOpen: Boolean = false,
    val activeSection: DrawerSection = DrawerSection.GUARD,
    val showCompletionBanner: Boolean = false
)

class StudioPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val container: AppContainer = (application as StudioPulseApp).container
    private val governor = container.networkGovernor
    private val settingsStore = container.settingsStore
    private val repository = container.repository

    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null
    var onRequestFilePicker: ((Array<String>) -> Unit)? = null

    val browserController = BrowserEngineController(
        context = application,
        governor = governor,
        repository = repository,
        scope = viewModelScope,
        onLaunchFileChooser = { callback, acceptTypes ->
            pendingFileChooserCallback?.onReceiveValue(null)
            pendingFileChooserCallback = callback
            onRequestFilePicker?.invoke(acceptTypes)
        }
    )

    private val isDrawerOpen = MutableStateFlow(false)
    private val activeSection = MutableStateFlow(DrawerSection.GUARD)
    private val showCompletionBanner = MutableStateFlow(false)

    private val baseDataFlow = combine(
        governor.settings,
        governor.networkType,
        governor.telemetry,
        governor.queuedRequests,
        governor.recentEvents
    ) { settings, netType, telemetry, queued, events ->
        BaseGovernorSlice(settings, netType, telemetry, queued, events)
    }

    private val browserAndDbFlow = combine(
        governor.aiRunStatus,
        browserController.state,
        repository.tabs,
        repository.alerts,
        repository.latestUnreadAlert
    ) { aiStatus, browserState, tabs, alerts, latestUnread ->
        BrowserDbSlice(aiStatus, browserState, tabs, alerts, latestUnread)
    }

    val uiState: StateFlow<StudioPulseUiState> = combine(
        baseDataFlow,
        browserAndDbFlow,
        repository.domainRules,
        isDrawerOpen,
        activeSection,
        showCompletionBanner
    ) { args ->
        val base = args[0] as BaseGovernorSlice
        val brDb = args[1] as BrowserDbSlice
        @Suppress("UNCHECKED_CAST")
        val rules = args[2] as List<DomainRuleEntity>
        val drawerOpen = args[3] as Boolean
        val section = args[4] as DrawerSection
        val banner = args[5] as Boolean

        StudioPulseUiState(
            settings = base.settings,
            networkType = base.networkType,
            telemetry = base.telemetry,
            queuedRequests = base.queued,
            recentEvents = base.events,
            aiRunStatus = brDb.aiStatus,
            browser = brDb.browser,
            tabs = brDb.tabs,
            alerts = brDb.alerts,
            latestUnreadAlert = brDb.latestUnread,
            domainRules = rules,
            isDrawerOpen = drawerOpen,
            activeSection = section,
            showCompletionBanner = banner || (brDb.latestUnread != null && !brDb.aiStatus.isRunning)
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StudioPulseUiState()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val existingTabs = repository.getTabsOnce()
            if (existingTabs.isEmpty()) {
                repository.upsertTab(
                    BrowserTabEntity(
                        id = BrowserUiState.DEFAULT_TAB_ID,
                        title = "Google AI Studio",
                        url = BrowserUiState.AI_STUDIO_URL,
                        isActive = true
                    )
                )
            } else {
                val active = existingTabs.firstOrNull { it.isActive } ?: existingTabs.first()
                viewModelScope.launch(Dispatchers.Main) {
                    browserController.switchToTab(active)
                }
            }
        }
    }

    fun handleFileChooserResult(uris: Array<Uri>?) {
        pendingFileChooserCallback?.onReceiveValue(uris)
        pendingFileChooserCallback = null
    }

    fun setDrawerOpen(open: Boolean) {
        isDrawerOpen.value = open
    }

    fun selectSection(section: DrawerSection) {
        activeSection.value = section
    }

    fun updateSettings(transform: (GovernorSettings) -> GovernorSettings) {
        val updated = transform(governor.settings.value)
        governor.updateSettings(updated)
        browserController.syncJsPolicy(updated.blockMediaStreams, updated.blockTelemetry)
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveSettings(updated)
        }
    }

    fun setBudgetMb(mb: Float) {
        updateSettings { it.copy(dataBudgetMb = mb.coerceIn(10f, 2048f)) }
    }

    fun setCooldownSeconds(seconds: Float) {
        val ms = (seconds.coerceIn(0f, 30f) * 1000f).toLong()
        updateSettings { it.copy(cooldownIntervalMs = ms) }
    }

    fun setGovernorMode(mode: GovernorMode) {
        updateSettings { it.copy(mode = mode) }
    }

    fun setCornerAnchor(anchor: CornerAnchor) {
        updateSettings { it.copy(cornerAnchor = anchor) }
    }

    fun toggleDesktopUa(enabled: Boolean) {
        updateSettings { it.copy(desktopUserAgent = enabled) }
        browserController.applyDesktopUserAgent(enabled)
    }

    fun grantGraceBurst() {
        governor.grantGraceBurst(25f)
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveSettings(governor.settings.value)
        }
    }

    fun cutActiveStreams() {
        governor.abortAllActiveStreams()
    }

    fun releaseQueued(id: String) = governor.releaseQueuedRequest(id)

    fun cancelQueued(id: String) = governor.cancelQueuedRequest(id)

    fun releaseAllQueued() = governor.releaseAllQueued()

    fun resetSessionCounters() {
        governor.resetSessionCounters()
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveDailyUsage(0L, 0L)
        }
    }

    fun addDomainRule(hostPattern: String, policy: String) {
        if (hostPattern.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertDomainRule(hostPattern, policy)
        }
    }

    fun deleteDomainRule(hostPattern: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteDomainRule(hostPattern)
        }
    }

    fun openUrl(url: String) {
        browserController.loadUrl(url)
        isDrawerOpen.value = false
    }

    fun createNewTab(url: String = BrowserUiState.AI_STUDIO_URL, title: String = "New Workspace") {
        val newTab = BrowserTabEntity(
            id = "tab_${UUID.randomUUID().toString().take(8)}",
            title = title,
            url = url,
            isActive = true
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertTab(newTab)
            repository.setActiveTab(newTab.id)
        }
        browserController.switchToTab(newTab)
        isDrawerOpen.value = false
    }

    fun switchTab(tab: BrowserTabEntity) {
        browserController.switchToTab(tab)
        isDrawerOpen.value = false
    }

    fun closeTab(tabId: String) {
        val currentTabs = uiState.value.tabs
        if (currentTabs.size <= 1) {
            browserController.loadUrl(BrowserUiState.AI_STUDIO_URL)
            return
        }
        browserController.closeTab(tabId)
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteTab(tabId)
            val remaining = repository.getTabsOnce()
            remaining.firstOrNull()?.let { next ->
                viewModelScope.launch(Dispatchers.Main) {
                    browserController.switchToTab(next)
                }
            }
        }
    }

    fun onCompletionNotificationOpened() {
        showCompletionBanner.value = true
    }

    fun dismissUnreadAlerts() {
        showCompletionBanner.value = false
        viewModelScope.launch(Dispatchers.IO) {
            repository.markAlertsRead()
        }
    }

    fun clearAlertHistory() {
        showCompletionBanner.value = false
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAlerts()
        }
    }

    fun onForegroundChanged(isBackgrounded: Boolean) {
        governor.setAppBackgrounded(isBackgrounded)
        browserController.onForegroundChanged(isBackgrounded)
    }

    override fun onCleared() {
        browserController.destroyAll()
        super.onCleared()
    }

    private data class BaseGovernorSlice(
        val settings: GovernorSettings,
        val networkType: NetworkType,
        val telemetry: TelemetrySnapshot,
        val queued: List<QueuedRequestItem>,
        val events: List<TrafficEvent>
    )

    private data class BrowserDbSlice(
        val aiStatus: AiRunStatus,
        val browser: BrowserUiState,
        val tabs: List<BrowserTabEntity>,
        val alerts: List<RunAlertEntity>,
        val latestUnread: RunAlertEntity?
    )
}

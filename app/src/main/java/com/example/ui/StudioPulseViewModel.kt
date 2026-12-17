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
import com.example.data.DownloadItemEntity
import com.example.data.RunAlertEntity
import com.example.network.AiRunStatus
import com.example.network.GovernorMode
import com.example.network.GovernorSettings
import com.example.network.MediaCollectionMetadata
import com.example.network.MediaComparisonResult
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

enum class SheetTab(val label: String) {
    EXPLORE("Orb"),
    SHIELD("Ledger"),
    QUEUE("Feed"),
    TOOLS("Tools")
}

enum class ToolsSubTab(val label: String) {
    DOWNLOADS("Downloads"),
    COMPARE("Compare"),
    ALERTS("Alerts")
}

data class QuickSite(
    val name: String,
    val url: String,
    val tag: String
)

val CuratedQuickSites = listOf(
    QuickSite("AI Studio", "https://aistudio.google.com/", "AI"),
    QuickSite("YouTube", "https://m.youtube.com/", "Hush"),
    QuickSite("Spotify", "https://open.spotify.com/", "Lite"),
    QuickSite("GitHub", "https://github.com/", "Code"),
    QuickSite("ChatGPT", "https://chatgpt.com/", "AI"),
    QuickSite("Gemini Docs", "https://ai.google.dev/gemini-api/docs", "Docs"),
    QuickSite("Wikipedia", "https://en.m.wikipedia.org/", "Wiki"),
    QuickSite("DuckDuckGo", "https://duckduckgo.com/", "Web")
)

data class CompareUiState(
    val isFetching: Boolean = false,
    val error: String? = null,
    val slotA: MediaCollectionMetadata? = null,
    val slotB: MediaCollectionMetadata? = null,
    val diff: MediaComparisonResult? = null,
    val statusNote: String? = null
)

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
    val downloads: List<DownloadItemEntity> = emptyList(),
    val compare: CompareUiState = CompareUiState(),
    val isSheetOpen: Boolean = false,
    val activeTab: SheetTab = SheetTab.EXPLORE,
    val toolsSubTab: ToolsSubTab = ToolsSubTab.DOWNLOADS,
    val showCompletionBanner: Boolean = false,
    val isPageFrozen: Boolean = false,
    val isStillwaterActive: Boolean = false,
    val relayTestStatus: String? = null
)

class StudioPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val container: AppContainer = (application as StudioPulseApp).container
    private val governor = container.networkGovernor
    private val settingsStore = container.settingsStore
    private val repository = container.repository
    private val downloadManager = container.downloadManager
    private val mediaComparator = container.mediaComparator

    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null
    var onRequestFilePicker: ((Array<String>) -> Unit)? = null

    val browserController = BrowserEngineController(
        context = application,
        governor = governor,
        repository = repository,
        downloadManager = downloadManager,
        scope = viewModelScope,
        onLaunchFileChooser = { callback, acceptTypes ->
            pendingFileChooserCallback?.onReceiveValue(null)
            pendingFileChooserCallback = callback
            onRequestFilePicker?.invoke(acceptTypes)
        },
        onDownloadEnqueued = { _ ->
            activeTab.value = SheetTab.TOOLS
            toolsSubTab.value = ToolsSubTab.DOWNLOADS
            isSheetOpen.value = true
        }
    )

    private val isSheetOpen = MutableStateFlow(false)
    private val activeTab = MutableStateFlow(SheetTab.EXPLORE)
    private val toolsSubTab = MutableStateFlow(ToolsSubTab.DOWNLOADS)
    private val showCompletionBanner = MutableStateFlow(false)
    private val compareState = MutableStateFlow(CompareUiState())
    private val relayTestStatus = MutableStateFlow<String?>(null)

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

    private val extraDataFlow = combine(
        repository.domainRules,
        repository.downloads,
        compareState,
        activeTab,
        toolsSubTab
    ) { rules, downloads, compare, tab, subTab ->
        ExtraSlice(rules, downloads, compare, tab, subTab)
    }

    private val uiControlFlow = combine(
        isSheetOpen,
        showCompletionBanner,
        governor.isPageFrozen,
        governor.isStillwaterActive,
        relayTestStatus
    ) { sheetOpen, banner, pageFrozen, stillwaterActive, relayStatus ->
        UiControlsSlice(sheetOpen, banner, pageFrozen, stillwaterActive, relayStatus)
    }

    val uiState: StateFlow<StudioPulseUiState> = combine(
        baseDataFlow,
        browserAndDbFlow,
        extraDataFlow,
        uiControlFlow
    ) { base, brDb, extra, controls ->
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
            domainRules = extra.rules,
            downloads = extra.downloads,
            compare = extra.compare,
            isSheetOpen = controls.sheetOpen,
            activeTab = extra.tab,
            toolsSubTab = extra.subTab,
            showCompletionBanner = controls.banner || (brDb.latestUnread != null && !brDb.aiStatus.isRunning),
            isPageFrozen = controls.pageFrozen,
            isStillwaterActive = controls.stillwaterActive,
            relayTestStatus = controls.relayStatus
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

    fun setSheetOpen(open: Boolean) {
        isSheetOpen.value = open
    }

    fun selectTab(tab: SheetTab) {
        activeTab.value = tab
    }

    fun selectToolsSubTab(subTab: ToolsSubTab) {
        toolsSubTab.value = subTab
    }

    fun saveHandlePosition(xFraction: Float, yFraction: Float) {
        updateSettings {
            it.copy(
                handleXFraction = xFraction.coerceIn(0f, 1f),
                handleYFraction = yFraction.coerceIn(0.08f, 0.90f)
            )
        }
    }

    fun switchRelativeTab(delta: Int) {
        val currentTabs = uiState.value.tabs
        if (currentTabs.size <= 1) return
        val curIndex = currentTabs.indexOfFirst { it.id == uiState.value.browser.activeTabId }
        if (curIndex < 0) return
        val nextIndex = ((curIndex + delta) % currentTabs.size + currentTabs.size) % currentTabs.size
        browserController.switchToTab(currentTabs[nextIndex])
    }

    fun updateSettings(transform: (GovernorSettings) -> GovernorSettings) {
        val updated = transform(governor.settings.value)
        governor.updateSettings(updated)
        browserController.syncJsPolicy(
            updated.blockMediaStreams,
            updated.blockTelemetry,
            updated.saveDataHeaders
        )
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveSettings(updated)
        }
    }

    fun setBudgetMb(mb: Float) {
        updateSettings { it.copy(dataBudgetMb = mb.coerceIn(10f, 2048f)) }
    }

    fun setCooldownSeconds(seconds: Float) {
        val ms = (seconds.coerceIn(0f, 8f) * 1000f).toLong()
        updateSettings { it.copy(cooldownIntervalMs = ms) }
    }

    fun setGovernorMode(mode: GovernorMode) {
        updateSettings { it.copy(mode = mode) }
    }

    fun toggleDesktopUa(enabled: Boolean) {
        updateSettings { it.copy(desktopUserAgent = enabled) }
        browserController.applyDesktopUserAgent(enabled)
    }

    fun toggleManualFreeze(freeze: Boolean) = browserController.toggleManualFreeze(freeze)

    fun setCompressionRelayUrl(url: String) {
        val clean = url.trim()
        updateSettings { it.copy(compressionRelayUrl = clean) }
        relayTestStatus.value = if (clean.isBlank()) null else "Saved"
    }

    fun testCompressionRelay(url: String) {
        val clean = url.trim()
        setCompressionRelayUrl(clean)
        if (clean.isBlank()) {
            relayTestStatus.value = "Cleared"
            return
        }
        relayTestStatus.value = "Testing…"
        viewModelScope.launch {
            val res = governor.testCompressionRelay(clean)
            relayTestStatus.value = res.fold(
                onSuccess = { it },
                onFailure = { "Error: ${it.message ?: "Unreachable"}" }
            )
        }
    }

    fun applyUltraLitePreset() {
        updateSettings {
            it.copy(
                dataBudgetMb = 10f,
                cooldownIntervalMs = 5_000L,
                mode = GovernorMode.STRICT_ALL,
                freezeNonEssential = true,
                autoFreezeAfterLoad = true,
                lowQualityGate = true,
                blockMediaStreams = true,
                blockImages = true,
                blockFonts = true,
                blockTelemetry = true,
                deduplicatePolling = true,
                backgroundHoldEnabled = true,
                cacheStaticBundles = true,
                saveDataHeaders = true
            )
        }
    }

    fun applyBalancedPreset() {
        updateSettings {
            it.copy(
                dataBudgetMb = 100f,
                cooldownIntervalMs = 5_000L,
                mode = GovernorMode.ADAPTIVE_CELLULAR,
                freezeNonEssential = true,
                autoFreezeAfterLoad = true,
                lowQualityGate = true,
                blockMediaStreams = true,
                blockImages = false,
                blockFonts = true,
                blockTelemetry = true,
                deduplicatePolling = true,
                backgroundHoldEnabled = true,
                cacheStaticBundles = true,
                saveDataHeaders = true
            )
        }
    }

    fun grantGraceBurst() {
        governor.grantGraceBurst(25f)
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveSettings(governor.settings.value)
        }
    }

    fun cutActiveStreams() = governor.abortAllActiveStreams()
    fun releaseQueued(id: String) = governor.releaseQueuedRequest(id)
    fun cancelQueued(id: String) = governor.cancelQueuedRequest(id)
    fun releaseAllQueued() = governor.releaseAllQueued()
    fun cancelAllQueued() = governor.cancelAllQueued()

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
        isSheetOpen.value = false
    }

    fun createNewTab(url: String = BrowserUiState.AI_STUDIO_URL, title: String = "New Tab") {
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
        isSheetOpen.value = false
    }

    fun switchTab(tab: BrowserTabEntity) {
        browserController.switchToTab(tab)
        isSheetOpen.value = false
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

    fun enqueueDownload(url: String) {
        downloadManager.enqueueDownload(url.trim())
    }

    fun resumeDownload(id: String) = downloadManager.resumeDownload(id)
    fun pauseDownload(id: String) = downloadManager.pauseDownload(id)
    fun deleteDownload(id: String) = downloadManager.deleteDownload(id)

    fun fetchIntoCompareSlot(url: String, isSlotA: Boolean) {
        if (url.isBlank()) return
        compareState.value = compareState.value.copy(isFetching = true, error = null, statusNote = null)
        viewModelScope.launch {
            val result = mediaComparator.fetchLightweightMetadata(url)
            result.fold(
                onSuccess = { meta ->
                    val cur = compareState.value
                    val nextA = if (isSlotA) meta else cur.slotA
                    val nextB = if (!isSlotA) meta else cur.slotB
                    val diff = if (nextA != null && nextB != null) {
                        mediaComparator.compareCollections(nextA, nextB)
                    } else null
                    compareState.value = cur.copy(
                        isFetching = false,
                        slotA = nextA,
                        slotB = nextB,
                        diff = diff,
                        statusNote = "${meta.source}: ${meta.tracks.size} items (${meta.bytesFetched / 1024} KB)"
                    )
                },
                onFailure = { err ->
                    compareState.value = compareState.value.copy(
                        isFetching = false,
                        error = err.message ?: "Metadata fetch failed"
                    )
                }
            )
        }
    }

    fun exportCompareReport() {
        val cur = compareState.value
        val a = cur.slotA ?: return
        val sb = StringBuilder()
        sb.appendLine("HALO Lite Metadata Report")
        sb.appendLine("A: ${a.title} (${a.tracks.size} items)")
        cur.slotB?.let { b ->
            sb.appendLine("B: ${b.title} (${b.tracks.size} items)")
        }
        cur.diff?.let { diff ->
            sb.appendLine("\n--- IN BOTH (${diff.inBoth.size}) ---")
            diff.inBoth.forEach { sb.appendLine("= ${it.title} - ${it.artist}") }
            sb.appendLine("\n--- ONLY IN A (${diff.onlyInA.size}) ---")
            diff.onlyInA.forEach { sb.appendLine("+ ${it.title} - ${it.artist}") }
            sb.appendLine("\n--- ONLY IN B (${diff.onlyInB.size}) ---")
            diff.onlyInB.forEach { sb.appendLine("- ${it.title} - ${it.artist}") }
        } ?: run {
            sb.appendLine("\n--- TRACKS ---")
            a.tracks.forEach { sb.appendLine("• ${it.title} - ${it.artist} ${it.durationLabel}") }
        }

        viewModelScope.launch {
            val uri = downloadManager.saveTextExport(
                "halo_compare_${System.currentTimeMillis()}.txt",
                sb.toString()
            )
            compareState.value = cur.copy(
                statusNote = if (uri != null) "Saved report to Downloads/HALO" else "Export failed"
            )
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

    private data class ExtraSlice(
        val rules: List<DomainRuleEntity>,
        val downloads: List<DownloadItemEntity>,
        val compare: CompareUiState,
        val tab: SheetTab,
        val subTab: ToolsSubTab
    )

    private data class UiControlsSlice(
        val sheetOpen: Boolean,
        val banner: Boolean,
        val pageFrozen: Boolean,
        val stillwaterActive: Boolean,
        val relayStatus: String?
    )
}

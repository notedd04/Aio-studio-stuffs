package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.network.GovernorMode
import com.example.network.GovernorSettings
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "studio_pulse_prefs")

data class PersistedUsage(
    val dayKey: String,
    val cellularBytes: Long,
    val savedBytes: Long
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val DATA_BUDGET_MB = floatPreferencesKey("data_budget_mb")
        val GRACE_BONUS_MB = floatPreferencesKey("grace_bonus_mb")
        val COOLDOWN_MS = longPreferencesKey("cooldown_ms")
        val GOVERNOR_MODE = stringPreferencesKey("governor_mode")
        val FREEZE_NON_ESSENTIAL = booleanPreferencesKey("freeze_non_essential")
        val AUTO_FREEZE_AFTER_LOAD = booleanPreferencesKey("auto_freeze_after_load")
        val LOW_QUALITY_GATE = booleanPreferencesKey("low_quality_gate")
        val BLOCK_MEDIA_STREAMS = booleanPreferencesKey("block_media_streams")
        val BLOCK_IMAGES = booleanPreferencesKey("block_images")
        val BLOCK_FONTS = booleanPreferencesKey("block_fonts")
        val BLOCK_TELEMETRY = booleanPreferencesKey("block_telemetry")
        val DEDUPLICATE_POLLING = booleanPreferencesKey("deduplicate_polling")
        val BACKGROUND_HOLD = booleanPreferencesKey("background_hold")
        val CACHE_STATIC_BUNDLES = booleanPreferencesKey("cache_static_bundles")
        val SAVE_DATA_HEADERS = booleanPreferencesKey("save_data_headers")
        val DESKTOP_UA = booleanPreferencesKey("desktop_ua")
        val NOTIFY_ON_COMPLETION = booleanPreferencesKey("notify_on_completion")
        val COMPRESSION_RELAY_URL = stringPreferencesKey("compression_relay_url")
        val HANDLE_X = floatPreferencesKey("handle_x_fraction")
        val HANDLE_Y = floatPreferencesKey("handle_y_fraction")

        val USAGE_DAY_KEY = stringPreferencesKey("usage_day_key")
        val USAGE_CELLULAR_BYTES = longPreferencesKey("usage_cellular_bytes")
        val USAGE_SAVED_BYTES = longPreferencesKey("usage_saved_bytes")
    }

    val settingsFlow: Flow<GovernorSettings> = context.dataStore.data.map { prefs ->
        GovernorSettings(
            dataBudgetMb = prefs[Keys.DATA_BUDGET_MB] ?: 100f,
            graceBonusMb = prefs[Keys.GRACE_BONUS_MB] ?: 0f,
            cooldownIntervalMs = prefs[Keys.COOLDOWN_MS] ?: 5_000L,
            mode = prefs[Keys.GOVERNOR_MODE]?.let { name ->
                runCatching { GovernorMode.valueOf(name) }.getOrNull()
            } ?: GovernorMode.ADAPTIVE_CELLULAR,
            freezeNonEssential = prefs[Keys.FREEZE_NON_ESSENTIAL] ?: true,
            autoFreezeAfterLoad = prefs[Keys.AUTO_FREEZE_AFTER_LOAD] ?: true,
            lowQualityGate = prefs[Keys.LOW_QUALITY_GATE] ?: true,
            blockMediaStreams = prefs[Keys.BLOCK_MEDIA_STREAMS] ?: true,
            blockImages = prefs[Keys.BLOCK_IMAGES] ?: false,
            blockFonts = prefs[Keys.BLOCK_FONTS] ?: true,
            blockTelemetry = prefs[Keys.BLOCK_TELEMETRY] ?: true,
            deduplicatePolling = prefs[Keys.DEDUPLICATE_POLLING] ?: true,
            backgroundHoldEnabled = prefs[Keys.BACKGROUND_HOLD] ?: true,
            cacheStaticBundles = prefs[Keys.CACHE_STATIC_BUNDLES] ?: true,
            saveDataHeaders = prefs[Keys.SAVE_DATA_HEADERS] ?: true,
            desktopUserAgent = prefs[Keys.DESKTOP_UA] ?: false,
            notifyOnCompletion = prefs[Keys.NOTIFY_ON_COMPLETION] ?: true,
            compressionRelayUrl = prefs[Keys.COMPRESSION_RELAY_URL] ?: "",
            handleXFraction = prefs[Keys.HANDLE_X] ?: 0.94f,
            handleYFraction = prefs[Keys.HANDLE_Y] ?: 0.78f
        )
    }

    val dailyUsageFlow: Flow<PersistedUsage> = context.dataStore.data.map { prefs ->
        val today = LocalDate.now().toString()
        val storedDay = prefs[Keys.USAGE_DAY_KEY] ?: today
        if (storedDay != today) {
            PersistedUsage(today, 0L, 0L)
        } else {
            PersistedUsage(
                dayKey = today,
                cellularBytes = prefs[Keys.USAGE_CELLULAR_BYTES] ?: 0L,
                savedBytes = prefs[Keys.USAGE_SAVED_BYTES] ?: 0L
            )
        }
    }

    suspend fun saveSettings(settings: GovernorSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DATA_BUDGET_MB] = settings.dataBudgetMb
            prefs[Keys.GRACE_BONUS_MB] = settings.graceBonusMb
            prefs[Keys.COOLDOWN_MS] = settings.cooldownIntervalMs
            prefs[Keys.GOVERNOR_MODE] = settings.mode.name
            prefs[Keys.FREEZE_NON_ESSENTIAL] = settings.freezeNonEssential
            prefs[Keys.AUTO_FREEZE_AFTER_LOAD] = settings.autoFreezeAfterLoad
            prefs[Keys.LOW_QUALITY_GATE] = settings.lowQualityGate
            prefs[Keys.BLOCK_MEDIA_STREAMS] = settings.blockMediaStreams
            prefs[Keys.BLOCK_IMAGES] = settings.blockImages
            prefs[Keys.BLOCK_FONTS] = settings.blockFonts
            prefs[Keys.BLOCK_TELEMETRY] = settings.blockTelemetry
            prefs[Keys.DEDUPLICATE_POLLING] = settings.deduplicatePolling
            prefs[Keys.BACKGROUND_HOLD] = settings.backgroundHoldEnabled
            prefs[Keys.CACHE_STATIC_BUNDLES] = settings.cacheStaticBundles
            prefs[Keys.SAVE_DATA_HEADERS] = settings.saveDataHeaders
            prefs[Keys.DESKTOP_UA] = settings.desktopUserAgent
            prefs[Keys.NOTIFY_ON_COMPLETION] = settings.notifyOnCompletion
            prefs[Keys.COMPRESSION_RELAY_URL] = settings.compressionRelayUrl
            prefs[Keys.HANDLE_X] = settings.handleXFraction
            prefs[Keys.HANDLE_Y] = settings.handleYFraction
        }
    }

    suspend fun saveDailyUsage(cellularBytes: Long, savedBytes: Long) {
        val today = LocalDate.now().toString()
        context.dataStore.edit { prefs ->
            prefs[Keys.USAGE_DAY_KEY] = today
            prefs[Keys.USAGE_CELLULAR_BYTES] = cellularBytes
            prefs[Keys.USAGE_SAVED_BYTES] = savedBytes
        }
    }
}

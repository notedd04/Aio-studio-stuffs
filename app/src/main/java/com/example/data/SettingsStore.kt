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
import com.example.network.CornerAnchor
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
        val BLOCK_MEDIA_STREAMS = booleanPreferencesKey("block_media_streams")
        val BLOCK_TELEMETRY = booleanPreferencesKey("block_telemetry")
        val DEDUPLICATE_POLLING = booleanPreferencesKey("deduplicate_polling")
        val BACKGROUND_HOLD = booleanPreferencesKey("background_hold")
        val CORNER_ANCHOR = stringPreferencesKey("corner_anchor")
        val DESKTOP_UA = booleanPreferencesKey("desktop_ua")
        val NOTIFY_ON_COMPLETION = booleanPreferencesKey("notify_on_completion")

        val USAGE_DAY_KEY = stringPreferencesKey("usage_day_key")
        val USAGE_CELLULAR_BYTES = longPreferencesKey("usage_cellular_bytes")
        val USAGE_SAVED_BYTES = longPreferencesKey("usage_saved_bytes")
    }

    val settingsFlow: Flow<GovernorSettings> = context.dataStore.data.map { prefs ->
        GovernorSettings(
            dataBudgetMb = prefs[Keys.DATA_BUDGET_MB] ?: 150f,
            graceBonusMb = prefs[Keys.GRACE_BONUS_MB] ?: 0f,
            cooldownIntervalMs = prefs[Keys.COOLDOWN_MS] ?: 5_000L,
            mode = prefs[Keys.GOVERNOR_MODE]?.let { name ->
                runCatching { GovernorMode.valueOf(name) }.getOrNull()
            } ?: GovernorMode.ADAPTIVE_CELLULAR,
            blockMediaStreams = prefs[Keys.BLOCK_MEDIA_STREAMS] ?: true,
            blockTelemetry = prefs[Keys.BLOCK_TELEMETRY] ?: true,
            deduplicatePolling = prefs[Keys.DEDUPLICATE_POLLING] ?: true,
            backgroundHoldEnabled = prefs[Keys.BACKGROUND_HOLD] ?: true,
            cornerAnchor = prefs[Keys.CORNER_ANCHOR]?.let { name ->
                runCatching { CornerAnchor.valueOf(name) }.getOrNull()
            } ?: CornerAnchor.BOTTOM_RIGHT,
            desktopUserAgent = prefs[Keys.DESKTOP_UA] ?: false,
            notifyOnCompletion = prefs[Keys.NOTIFY_ON_COMPLETION] ?: true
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
            prefs[Keys.BLOCK_MEDIA_STREAMS] = settings.blockMediaStreams
            prefs[Keys.BLOCK_TELEMETRY] = settings.blockTelemetry
            prefs[Keys.DEDUPLICATE_POLLING] = settings.deduplicatePolling
            prefs[Keys.BACKGROUND_HOLD] = settings.backgroundHoldEnabled
            prefs[Keys.CORNER_ANCHOR] = settings.cornerAnchor.name
            prefs[Keys.DESKTOP_UA] = settings.desktopUserAgent
            prefs[Keys.NOTIFY_ON_COMPLETION] = settings.notifyOnCompletion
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

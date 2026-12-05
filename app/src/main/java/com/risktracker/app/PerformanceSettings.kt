package com.risktracker.app

import android.content.Context
import java.util.concurrent.TimeUnit

internal data class PerformanceSettings(
    val mode: String = PerformanceSettingsStore.MODE_BALANCED,
    val refreshIntervalMinutes: Int = 15,
    val signalHistoryDays: Int = 7
) {
    val effectiveRefreshIntervalMinutes: Int
        get() = when (mode) {
            PerformanceSettingsStore.MODE_LIGHTWEIGHT -> maxOf(30, refreshIntervalMinutes)
            PerformanceSettingsStore.MODE_BATTERY_SAVER -> maxOf(60, refreshIntervalMinutes)
            else -> refreshIntervalMinutes
        }
}

/**
 * Resource scheduling and historical retention only. These preferences never alter
 * scanner indicators, scoring, eligibility, confirmation, stops, targets or risk gates.
 */
internal object PerformanceSettingsStore {
    const val MODE_BALANCED = "balanced"
    const val MODE_LIGHTWEIGHT = "lightweight"
    const val MODE_BATTERY_SAVER = "battery_saver"

    private const val PREFS = "performance_settings_v1"

    fun load(context: Context): PerformanceSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", MODE_BALANCED) ?: MODE_BALANCED
        val interval = prefs.getInt("refresh_interval_minutes", 15)
        val retention = prefs.getInt("signal_history_days", 7)
        return PerformanceSettings(
            mode = mode.takeIf { it in setOf(MODE_BALANCED, MODE_LIGHTWEIGHT, MODE_BATTERY_SAVER) }
                ?: MODE_BALANCED,
            refreshIntervalMinutes = interval.takeIf { it in setOf(15, 30, 60) } ?: 15,
            signalHistoryDays = retention.takeIf { it in setOf(7, 30, 90) } ?: 7
        )
    }

    fun save(context: Context, settings: PerformanceSettings) {
        require(settings.mode in setOf(MODE_BALANCED, MODE_LIGHTWEIGHT, MODE_BATTERY_SAVER))
        require(settings.refreshIntervalMinutes in setOf(15, 30, 60))
        require(settings.signalHistoryDays in setOf(7, 30, 90))
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("mode", settings.mode)
            .putInt("refresh_interval_minutes", settings.refreshIntervalMinutes)
            .putInt("signal_history_days", settings.signalHistoryDays)
            .apply()
        pruneSignalHistory(context)
    }

    fun pruneSignalHistory(context: Context, now: Long = System.currentTimeMillis()) {
        val days = load(context).signalHistoryDays
        val cutoff = now - TimeUnit.DAYS.toMillis(days.toLong())
        ScannerSignalSnapshotStore.pruneOlderThan(context, cutoff)
        CoreScannerEmissionSnapshotStore.pruneOlderThan(context, cutoff)
        ConfluenceV4PlanSnapshotStore.pruneOlderThan(context, cutoff)
    }
}

package com.risktracker.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Read-only market monitor. Android WorkManager is periodic/best-effort (not a continuous
 * process); the worker never submits orders and only alerts on completed 15m candles.
 */
object PumpDumpBackgroundMonitor {
    const val PREFS = "pump_dump_background_monitor_v1"
    const val KEY_ENABLED = "enabled"
    private const val UNIQUE_WORK = "pump_dump_background_market_monitor"
    private const val CHANNEL_ID = "pump_dump_market_signals"
    private const val STATE_PREFS = "pump_dump_signal_state_v1"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<PumpDumpBackgroundWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
    }

    internal fun post(context: Context, key: String, title: String, detail: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "Pump & Dump signals", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Early watches and confirmed Pump & Dump setups from public Binance market data" })
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pending = launch?.let { PendingIntent.getActivity(context, key.hashCode(), it,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()
        NotificationManagerCompat.from(context).notify(key.hashCode(), notification)
    }

    internal fun readWatches(context: Context, name: String): Map<String, JSONObject> {
        val raw = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE).getString(name, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let { it.optString("symbol") to it }
        }.toMap()
    }

    internal fun saveWatches(context: Context, name: String, watches: Collection<JSONObject>) {
        val array = JSONArray()
        watches.forEach(array::put)
        context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE).edit().putString(name, array.toString()).apply()
    }

    internal fun notifyOnce(context: Context, key: String, title: String, detail: String) {
        val prefs = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        val active = prefs.getStringSet("notified_keys", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (key !in active) {
            post(context, key, title, detail)
            active.add(key)
            // Bound local de-duplication state.
            prefs.edit().putStringSet("notified_keys", active.toList().takeLast(300).toSet()).apply()
        }
    }
}

class PumpDumpBackgroundWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (!app.getSharedPreferences(PumpDumpBackgroundMonitor.PREFS, Context.MODE_PRIVATE)
                .getBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, false)) return Result.success()
        return try {
            val previousPump = PumpDumpBackgroundMonitor.readWatches(app, "pump_watches")
            val previousDump = PumpDumpBackgroundMonitor.readWatches(app, "dump_watches")

            val pumpResult = EarlyPumpScannerDataSource.scan(EarlyPumpConfig())
            val nextPump = pumpResult.signals.filter { it.stage == EarlyPumpStage.PRE_BREAKOUT }
            nextPump.forEach { signal ->
                val prior = previousPump[signal.symbol]
                if (prior == null) {
                    PumpDumpBackgroundMonitor.notifyOnce(app,
                        "pump-watch-${signal.symbol}-${signal.candleCloseTime}",
                        "EARLY PUMP WATCH · ${signal.symbol}",
                        "Accumulation score ${signal.score}/100. Price ${"%.8f".format(signal.price)}; resistance ${"%.8f".format(signal.resistance)}. Watch only — wait for a later completed 15m candle close above resistance + 0.1%.")
                }
            }
            // A watch must exist from an earlier completed candle. A later completed close
            // through its stored trigger is required before issuing a READY notification.
            previousPump.values.forEach { watch ->
                val symbol = watch.optString("symbol")
                val candle = EarlyPumpScannerDataSource.latestCompletedCandle(symbol)
                val watchedClose = watch.optLong("closeTime")
                val resistance = watch.optDouble("resistance", Double.NaN)
                if (candle != null && candle.closeTime > watchedClose && candle.closeTime - watchedClose <= 60L * 60L * 1000L &&
                    resistance.isFinite() && candle.close >= resistance * 1.001 && candle.close > candle.open) {
                    val entry = resistance * 1.001
                    val stop = watch.optDouble("invalidation", Double.NaN)
                    val risk = entry - stop
                    if (risk.isFinite() && risk > 0.0) {
                        PumpDumpBackgroundMonitor.notifyOnce(app,
                            "pump-ready-${symbol}-${candle.closeTime}",
                            "PUMP READY · ${symbol}",
                            "15m breakout confirmed. Entry trigger ${"%.8f".format(entry)} · stop reference ${"%.8f".format(stop)} · T1 ${"%.8f".format(entry+risk)} · T2 ${"%.8f".format(entry+2*risk)}. Verify live price, spread and risk before any trade.")
                    }
                }
            }
            val pumpWatchJson = nextPump.map { JSONObject()
                .put("symbol",it.symbol).put("score",it.score).put("resistance",it.resistance)
                .put("invalidation",it.invalidation).put("closeTime",it.candleCloseTime) }
            PumpDumpBackgroundMonitor.saveWatches(app, "pump_watches", pumpWatchJson)

            val dumpResult = DumpingScannerDataSource.scan(DumpingConfig())
            val nextDump = dumpResult.signals.filter { it.stage != DumpingStage.DUMP_CONFIRMED }
            nextDump.forEach { signal ->
                val prior = previousDump[signal.symbol]
                if (prior == null || prior.optLong("closeTime") < signal.candleCloseTime) {
                    PumpDumpBackgroundMonitor.notifyOnce(app,
                        "dump-watch-${signal.symbol}-${signal.candleCloseTime}",
                        "EARLY DUMP WATCH · ${signal.symbol}",
                        "Distribution risk ${signal.score}/100. Price ${"%.8f".format(signal.price)}; support ${"%.8f".format(signal.support)}. Watch only — wait for a later completed 15m candle close below support - 0.1%.")
                }
            }
            previousDump.values.forEach { watch ->
                val symbol = watch.optString("symbol")
                val candle = DumpingScannerDataSource.latestCompletedCandle(symbol)
                val watchedClose = watch.optLong("closeTime")
                val support = watch.optDouble("support", Double.NaN)
                if (candle != null && candle.closeTime > watchedClose && candle.closeTime - watchedClose <= 60L * 60L * 1000L &&
                    support.isFinite() && candle.close <= support * 0.999 && candle.close < candle.open) {
                    val entry = support * 0.999
                    val stop = watch.optDouble("invalidation", Double.NaN)
                    val risk = stop - entry
                    if (risk.isFinite() && risk > 0.0 && entry > risk) {
                        PumpDumpBackgroundMonitor.notifyOnce(app,
                            "dump-ready-${symbol}-${candle.closeTime}",
                            "DUMP READY · ${symbol}",
                            "15m support breakdown confirmed. Short trigger ${"%.8f".format(entry)} · stop reference ${"%.8f".format(stop)} · T1 ${"%.8f".format(entry-risk)} · T2 ${"%.8f".format(entry-2*risk)}. Squeeze risk remains high; verify live price and liquidity.")
                    }
                }
            }
            val dumpWatchJson = nextDump.map { JSONObject()
                .put("symbol",it.symbol).put("score",it.score).put("support",it.support)
                .put("invalidation",it.invalidation).put("closeTime",it.candleCloseTime) }
            PumpDumpBackgroundMonitor.saveWatches(app, "dump_watches", dumpWatchJson)
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

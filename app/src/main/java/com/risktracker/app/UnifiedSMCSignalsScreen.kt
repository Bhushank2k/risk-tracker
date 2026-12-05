package com.risktracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private data class UnifiedSMCRow(
    val symbol: String, val side: String, val horizon: String, val score: Int,
    val entryLow: Double, val entryHigh: Double, val stop: Double,
    val target: Double, val rr: Double, val sources: Set<String>,
    val patterns: Set<String>, val status: String, val explanation: String,
    val levelSource: String, val detectedAt: Long, val id: String
)

internal data class UnifiedSMCScanUiState(
    val initialized: Boolean = false,
    val core: List<SMCTradeSetup> = emptyList(),
    val advanced: List<AdvancedSMCSignal> = emptyList(),
    val loading: Boolean = false,
    val progress: String = "Preparing independent SMC scan…",
    val scanned: Int = 0,
    val total: Int = 0,
    val coreUpdatedAt: Long = 0L,
    val advancedUpdatedAt: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val error: String? = null
)

/**
 * Process-owned SMC scan lifecycle. The scan survives switching between Trade Ideas
 * and SMC Signals; the screen only observes this state and never owns the scan job.
 */
internal object UnifiedSMCScanManager {
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(UnifiedSMCScanUiState())
    val state: StateFlow<UnifiedSMCScanUiState> = mutableState
    private var scanJob: Job? = null

    fun initialize(context: android.content.Context) {
        val app = context.applicationContext
        if (mutableState.value.initialized) return

        val core = SMCScanStateStore.loadResults(app)
        val advanced = AdvancedSMCSignalStore.load(app)
        val coreUpdatedAt = SMCScanStateStore.resultsUpdatedAt(app)
        val advancedUpdatedAt = AdvancedSMCSignalStore.resultsUpdatedAt(app)
        val status = SMCScanStateStore.status(app)
        val running = status.optBoolean("running")
        mutableState.value = UnifiedSMCScanUiState(
            initialized = true,
            core = core,
            advanced = advanced,
            loading = running,
            progress = status.optString("message", "Ready · independent SMC scan"),
            scanned = status.optInt("scanned"),
            total = status.optInt("total"),
            coreUpdatedAt = coreUpdatedAt,
            advancedUpdatedAt = advancedUpdatedAt,
            lastAttemptAt = status.optLong("updatedAt")
        )

        // Observe WorkManager results too, so background refreshes appear without
        // requiring the user to leave and reopen the SMC tab.
        managerScope.launch {
            while (true) {
                val latestStatus = SMCScanStateStore.status(app)
                val latestCoreAt = SMCScanStateStore.resultsUpdatedAt(app)
                val latestAdvancedAt = AdvancedSMCSignalStore.resultsUpdatedAt(app)
                val current = mutableState.value
                val coreChanged = latestCoreAt > current.coreUpdatedAt
                val advancedChanged = latestAdvancedAt > current.advancedUpdatedAt
                val latestMessage = latestStatus.optString("message", current.progress)
                val latestAttemptAt = latestStatus.optLong("updatedAt")
                val latestRunning = latestStatus.optBoolean("running") || scanJob?.isActive == true
                val latestError = if (!latestRunning &&
                    (latestMessage.contains("failed", ignoreCase = true) ||
                     latestMessage.contains("incomplete", ignoreCase = true))) latestMessage else null
                val updated = current.copy(
                    core = if (coreChanged) SMCScanStateStore.loadResults(app) else current.core,
                    advanced = if (advancedChanged) AdvancedSMCSignalStore.load(app) else current.advanced,
                    coreUpdatedAt = maxOf(current.coreUpdatedAt, latestCoreAt),
                    advancedUpdatedAt = maxOf(current.advancedUpdatedAt, latestAdvancedAt),
                    lastAttemptAt = maxOf(current.lastAttemptAt, latestAttemptAt),
                    loading = latestRunning,
                    progress = latestMessage,
                    scanned = latestStatus.optInt("scanned"),
                    total = latestStatus.optInt("total"),
                    error = latestError
                )
                if (updated != current) mutableState.value = updated
                delay(3_000)
            }
        }

        // If the cached snapshots are stale when SMC is opened, request a refresh
        // automatically. Existing in-flight scans are respected.
        val staleAfterMs = 15L * 60L * 1000L
        val staleCore = coreUpdatedAt <= 0L || System.currentTimeMillis() - coreUpdatedAt > staleAfterMs
        val staleAdvanced = advancedUpdatedAt <= 0L || System.currentTimeMillis() - advancedUpdatedAt > staleAfterMs
        if (!running && (staleCore || staleAdvanced)) refresh(app)
    }

    fun refresh(context: android.content.Context) {
        val app = context.applicationContext
        if (scanJob?.isActive == true) return
        mutableState.value = mutableState.value.copy(
            loading = true,
            error = null,
            scanned = 0,
            total = 0,
            progress = "Starting unified SMC scan · Trade Ideas continues independently…"
        )
        SMCScanStateStore.update(app, 0, 0, true, "Loading shared SMC market data…")
        scanJob = managerScope.launch {
            try {
                val result = withMarketDataRetry {
                    BinanceMarketScanner.scanUnifiedSmc(
                        progress = { message ->
                            mutableState.value = mutableState.value.copy(progress = message)
                            val old = SMCScanStateStore.status(app)
                            SMCScanStateStore.update(app, old.optInt("scanned"), old.optInt("total"), true, message)
                        },
                        onProgress = { done, count ->
                            mutableState.value = mutableState.value.copy(scanned = done, total = count)
                            val old = SMCScanStateStore.status(app)
                            SMCScanStateStore.update(app, done, count, true, old.optString("message"))
                        }
                    )
                }
                withContext(Dispatchers.IO) {
                    AdvancedSMCSignalStore.save(app, result.advanced)
                    SMCScanStateStore.saveResults(app, result.core)
                }
                val completedCoreAt = SMCScanStateStore.resultsUpdatedAt(app)
                val completedAdvancedAt = AdvancedSMCSignalStore.resultsUpdatedAt(app)
                mutableState.value = mutableState.value.copy(
                    core = result.core,
                    advanced = result.advanced,
                    coreUpdatedAt = completedCoreAt,
                    advancedUpdatedAt = completedAdvancedAt,
                    error = null,
                    progress = "Unified SMC complete · ${result.core.size} Core + ${result.advanced.size} Advanced candidates."
                )
                SMCScanStateStore.update(app, mutableState.value.total, mutableState.value.total, false,
                    "Unified SMC scan complete · ${result.core.size} Core + ${result.advanced.size} Advanced candidates.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e.isDnsResolutionFailure()) {
                    "Binance DNS lookup failed for fapi.binance.com. Check internet/DNS and tap Retry Scan. Saved signals are unchanged."
                } else AppErrorMessage.from(e, "SMC market scan failed. Check your connection and retry.")
                mutableState.value = mutableState.value.copy(error = message, progress = "SMC scan incomplete: $message")
                val old = SMCScanStateStore.status(app)
                SMCScanStateStore.update(app, old.optInt("scanned"), old.optInt("total"), false,
                    "SMC scan failed: $message")
            } finally {
                mutableState.value = mutableState.value.copy(loading = false)
            }
        }
    }
}

@Composable
internal fun UnifiedSMCSignalsScreen(onOpenTradeIdeas: () -> Unit = {}) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scanState by UnifiedSMCScanManager.state.collectAsState()
    val core = scanState.core
    val advanced = scanState.advanced
    val loading = scanState.loading
    val tradeScanState by TradeIdeaScanManager.state.collectAsState()
    val combinedLoading = loading || tradeScanState.loading
    val canStartCombined = !combinedLoading
    val progress = scanState.progress
    val scanned = scanState.scanned
    val total = scanState.total
    var clockNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(60_000); clockNow = System.currentTimeMillis() }
    }
    val coreAgeMs = if (scanState.coreUpdatedAt > 0L) (clockNow - scanState.coreUpdatedAt).coerceAtLeast(0L) else Long.MAX_VALUE
    val advancedAgeMs = if (scanState.advancedUpdatedAt > 0L) (clockNow - scanState.advancedUpdatedAt).coerceAtLeast(0L) else Long.MAX_VALUE
    // Default to actionable SMC confirmations; unconfirmed pattern candidates
    // remain available in a separate diagnostic view.
    var filter by remember { mutableStateOf("Confirmed") }
    var horizon by remember { mutableStateOf("All") }
    var expanded by remember { mutableStateOf<String?>(null) }

    fun scan() = UnifiedMarketScanCoordinator.refresh(context)
    LaunchedEffect(Unit) { UnifiedSMCScanManager.initialize(context) }

    val coreCandidates = remember(core, scanState.coreUpdatedAt) {
        core.map { x ->
            UnifiedSMCCandidate(
                id = x.id, symbol = x.symbol, side = x.side, horizon = x.horizon,
                score = x.score, entryLow = x.entryLow, entryHigh = x.entryHigh,
                stop = x.stop, target = x.target, rewardRisk = x.rewardRisk,
                source = "Core SMC", pattern = "BOS / liquidity sweep / displacement / OB-FVG",
                status = x.status,
                explanation = listOf(x.structure, x.sweep, x.displacement, x.zoneDescription, x.location).joinToString("\n"),
                detectedAt = scanState.coreUpdatedAt
            )
        }
    }
    val advancedCandidates = remember(advanced) {
        advanced.map { x ->
            UnifiedSMCCandidate(
                id = x.id, symbol = x.symbol, side = x.side, horizon = x.horizon,
                score = x.score, entryLow = x.entryLow, entryHigh = x.entryHigh,
                stop = x.stop, target = x.target1, rewardRisk = x.rewardRisk,
                source = "Advanced SMC", pattern = x.signalType, status = x.status,
                explanation = listOfNotNull(
                    x.explanation,
                    x.confirmation,
                    x.btcBias?.let { "BTC EMA bias: $it (context, not a direction guarantee)" },
                    x.adx?.let { "ADX: ${"%.1f".format(Locale.US, it)}" },
                    x.atrPct?.let { "ATR: ${"%.2f".format(Locale.US, it)}%" },
                    x.relativeVolume?.let { "Relative volume: ${"%.2f".format(Locale.US, it)}x" }
                ).joinToString("\n"),
                detectedAt = x.detectedAt
            )
        }
    }
    val rows = remember(coreCandidates, advancedCandidates) {
        mergeUnifiedSMCCandidates(coreCandidates, advancedCandidates).map { signal ->
            UnifiedSMCRow(
                signal.symbol, signal.side, signal.horizon, signal.score,
                signal.entryLow, signal.entryHigh, signal.stop, signal.target,
                signal.rewardRisk, signal.sources, signal.patterns, signal.status,
                signal.explanation, signal.levelSource, signal.detectedAt, signal.id
            )
        }
    }
    val confirmedRows = remember(rows) {
        rows.filter { isUnifiedSmcPatternConfirmed(it.status) }
    }
    val visible = remember(rows, confirmedRows, filter, horizon) {
        val base = if (filter == "Confirmed") confirmedRows else rows
        base.filter { (filter == "All" || filter == "Confirmed" || it.side == filter) &&
            (horizon == "All" || it.horizon == horizon) }
    }


    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Unified SMC Signals", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Core + Advanced patterns · Binance USDT-M perpetuals", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("SMC validation workflow", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("1. Context: check 4H/1H direction and BTC bias before taking a setup. The current screen does not enforce a universal 4H/1H trend-alignment gate.",
                    style = MaterialTheme.typography.bodySmall)
                Text("2. Liquidity + structure: look for a sweep/raid followed by BOS or a clear structure shift.",
                    style = MaterialTheme.typography.bodySmall)
                Text("3. Displacement + zone: inspect the impulse and the OB/FVG, IFVG or breaker zone identified by the signal.",
                    style = MaterialTheme.typography.bodySmall)
                Text("4. Retest + rejection: prefer a completed execution-candle retest/rejection. Keep unconfirmed candidates in All, not Confirmed.",
                    style = MaterialTheme.typography.bodySmall)
                Text("5. Execution: validate spread, depth, volume, funding, stop and net reward/risk in Trade Ideas. SMC confirmation alone is not READY.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(
                "CONFIRMED" to confirmedRows.size,
                "WAITING" to (rows.size - confirmedRows.size).coerceAtLeast(0),
                "CONFLUENCE" to rows.count { it.sources.size > 1 }
            ).forEach { (label, value) ->
                Card(Modifier.weight(1f)) {
                    Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Button(
            onClick = { scan() },
            enabled = canStartCombined,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (combinedLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    combinedLoading -> "Scanning…"
                    scanState.error != null -> "Retry Scan"
                    progress.contains("failed", ignoreCase = true) ||
                        progress.contains("incomplete", ignoreCase = true) -> "Retry Scan"
                    else -> "Scan Now"
                }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Confirmed", "All", "LONG", "SHORT").forEach {
                FilterChip(selected = filter == it, onClick = { filter = it }, label = { Text(it) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All", "Scalp", "Intraday", "Swing").forEach {
                FilterChip(selected = horizon == it, onClick = { horizon = it }, label = { Text(it) })
            }
        }
        if (tradeScanState.loading) Text("Trade Ideas · ${tradeScanState.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loading || total > 0) {
            Text(progress, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { if (total > 0) (scanned.toFloat() / total).coerceIn(0f,1f) else 0f }, modifier = Modifier.fillMaxWidth())
            Text("$scanned / $total active USDT-M perpetual markets checked", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Text(progress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (scanState.error != null) Text("Last refresh failed: ${scanState.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Text("Last attempt: ${scanState.lastAttemptAt.unifiedTimestampLabel()} · Core results: ${scanState.coreUpdatedAt.unifiedTimestampLabel()} · Advanced results: ${scanState.advancedUpdatedAt.unifiedTimestampLabel()}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Core SMC: ${coreAgeMs.unifiedFreshnessLabel()} · Advanced SMC: ${advancedAgeMs.unifiedFreshnessLabel()}",
            color = if (coreAgeMs > 15L * 60L * 1000L || advancedAgeMs > 15L * 60L * 1000L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        Text("${rows.size} candidates · ${visible.size} shown · ${confirmedRows.size} retest-confirmed",
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Text("Confirmed means the engine detected its pattern/retest confirmation. Higher-timeframe alignment is a context check; READY TO ENTER still requires separate live execution/risk checks in Trade Ideas.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(visible, key = { it.id }) { row ->
            val open = expanded == row.id
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${row.side} · ${row.horizon}", style = MaterialTheme.typography.labelMedium,
                                color = if (row.side == "LONG") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                            Text("Highest: ${row.score}/100", Modifier.padding(horizontal = 9.dp, vertical = 6.dp), fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.sources.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                    }
                    row.patterns.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(
                        if (isUnifiedSmcPatternConfirmed(row.status)) "SMC CONFIRMED · RISK CHECK PENDING"
                        else row.status,
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                        color = if (isUnifiedSmcPatternConfirmed(row.status)) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Levels: ${row.levelSource}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Source timestamp: ${row.detectedAt.unifiedSignalAge(clockNow)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column { Text("Entry", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text("${row.entryLow.unifiedPrice()} – ${row.entryHigh.unifiedPrice()}", fontWeight = FontWeight.SemiBold) }
                        Column { Text("Stop", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(row.stop.unifiedPrice(), fontWeight = FontWeight.SemiBold) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column { Text("Target", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(row.target.unifiedPrice(), fontWeight = FontWeight.SemiBold) }
                        Column { Text("Gross R:R", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text("1:${"%.2f".format(Locale.US, row.rr)}", fontWeight = FontWeight.SemiBold) }
                    }
                    TextButton(onClick = { expanded = if (open) null else row.id }, contentPadding = PaddingValues(0.dp)) {
                        Text(if (open) "Hide reasoning" else "Show reasoning")
                    }
                    if (open) {
                        HorizontalDivider()
                        Text("Pattern evidence & market context", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(row.explanation, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (visible.isEmpty() && !loading) Text(
                    if (filter == "Confirmed") "No confirmed SMC patterns at the moment. Waiting for structure + retest/rejection confirmation."
                    else "No qualifying SMC signals at the moment.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = onOpenTradeIdeas, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Trade Ideas for execution validation")
                }
                Text("Signals are candle-derived pattern candidates, not approved entries. READY is intentionally withheld until shared live risk gates (spread, depth, volume, funding, stop validity and net R:R after costs) are verified. Gross R:R is not net R:R.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Confirmation is deliberately separate from READY-to-enter risk qualification. */
internal fun isUnifiedSmcPatternConfirmed(status: String): Boolean {
    val value = status.lowercase(Locale.US)
    return (value.contains("confirmed") || value.contains("ready")) &&
        !value.contains("wait") && !value.contains("risk check required")
}

private fun Long.unifiedFreshnessLabel(): String =
    if (this == Long.MAX_VALUE) "no successful scan" else if (this > 15L * 60L * 1000L) "STALE · ${this / 60000} min ago" else "updated ${this / 60000} min ago"

private fun Long.unifiedSignalAge(now: Long): String =
    if (this <= 0L) "timestamp unavailable"
    else {
        val age = (now - this).coerceAtLeast(0L)
        if (age < 60_000L) "${age / 1000}s ago" else "${age / 60_000L} min ago"
    }

private fun Double.unifiedPrice(): String = when {
    this >= 1000 -> "%.2f".format(Locale.US, this)
    this >= 1 -> "%.4f".format(Locale.US, this)
    else -> "%.6f".format(Locale.US, this)
}

private fun Long.unifiedTimestampLabel(): String = if (this <= 0L) "never" else java.text.SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(java.util.Date(this))

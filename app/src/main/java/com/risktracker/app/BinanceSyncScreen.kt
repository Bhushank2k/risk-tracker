package com.risktracker.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Sync
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone


@Composable
private fun BinanceSyncOverviewCard(hasSaved: Boolean, lastUpdated: Long, dailyRecords: Int) {
    val updatedLabel = if (lastUpdated > 0L) {
        SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(lastUpdated))
    } else {
        "Not synced yet"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                ) {
                    Icon(
                        Icons.Filled.Sync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(10.dp).size(23.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Binance sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(
                        if (hasSaved) "Read-only API credentials saved on this device"
                        else "Connect a read-only API key to get started",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (hasSaved) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        if (hasSaved) "Saved" else "Not connected",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasSaved) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                ) {
                    Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Daily P&L records", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(dailyRecords.toString(), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                ) {
                    Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Data updated", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(updatedLabel, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
fun BinanceSyncScreen(onSynced: () -> Unit, onJournalImported: () -> Unit = {}, onNavigate: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val credentials = remember { BinanceCredentialStore(context) }
    val saved = remember { credentials.read() }
    var apiKey by remember { mutableStateOf(saved?.first ?: "") }
    var secret by remember { mutableStateOf("") }
    var hasSaved by remember { mutableStateOf(saved != null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var historySymbols by remember { mutableStateOf("BTCUSDT, ETHUSDT") }
    var historyMarket by remember { mutableStateOf("USDⓈ-M Futures") }
    var historyStart by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000))) }
    var historyEnd by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
    var historyPreview by remember { mutableStateOf<List<BinanceJournalFill>?>(null) }
    var historyBusy by remember { mutableStateOf(false) }
    val utcDateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") } }
    var incomeBackfillStart by remember { mutableStateOf(utcDateFormat.format(Date(System.currentTimeMillis() - 89L * 24 * 60 * 60 * 1000))) }
    var incomeBackfillEnd by remember { mutableStateOf(utcDateFormat.format(Date())) }
    var incomeBackfillBusy by remember { mutableStateOf(false) }
    var fillCsvMarket by remember { mutableStateOf("USDⓈ-M Futures") }
    var fillCsvPreview by remember { mutableStateOf<BinanceFillCsvReport?>(null) }
    var fillCsvBusy by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf(BinanceSyncData.load(context)) }
    var lastSync by remember { mutableStateOf(BinanceSyncData.lastSync(context)) }
    var selectedYear by remember { mutableStateOf(2026) }
    var pendingImportYear by remember { mutableStateOf(2026) }
    val auditStore = remember { BinanceImportAuditStore(context) }
    var importReport by remember { mutableStateOf(auditStore.load(2026)) }
    val importBackupStore = remember { BinanceYearImportBackupStore(context) }
    var pendingImportReport by remember { mutableStateOf<BinanceIncomeImportReport?>(null) }
    var hasYearBackup by remember { mutableStateOf(importBackupStore.hasBackup(2026)) }
    var showRestoreConfirmation by remember { mutableStateOf(false) }
    var restoreConfirmationYear by remember { mutableStateOf(2026) }
    val exportPrefs = remember { context.getSharedPreferences("binance_income_exports_v1", 0) }
    var exportId by remember { mutableStateOf(exportPrefs.getString("year_2026", null)) }
    val reconciliationPrefs = remember { context.getSharedPreferences("binance_year_reconciliation_v1", 0) }
    var sourceTotalText by remember { mutableStateOf(reconciliationPrefs.getString("source_total_2026", "") ?: "") }
    var reconciliationMessage by remember { mutableStateOf("") }
    var yearMenuExpanded by remember { mutableStateOf(false) }
    val yearRows = rows.filter { it.date.take(4).toIntOrNull() == selectedYear }
    val yearSpot = yearRows.sumOf { it.spotPnl }
    val yearFutures = yearRows.sumOf { it.futuresPnl }
    val fillCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            fillCsvBusy = true
            scope.launch {
                try {
                    val report = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use {
                            BinanceFillCsvImporter.parse(it, fillCsvMarket)
                        } ?: error("Could not open the selected CSV.")
                    }
                    fillCsvPreview = report
                    status = "Trade CSV preview ready. Review it before importing."
                } catch (e: Exception) {
                    status = AppErrorMessage.from(e, "Trade CSV import failed. Check the file format and try again.")
                } finally { fillCsvBusy = false }
            }
        }
    }

    val incomeCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            val importYear = pendingImportYear
            status = "Importing the $importYear Futures income export…"
            scope.launch {
                try {
                    val report = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use {
                            BinanceIncomeCsvImporter.parseWithReport(it, importYear)
                        } ?: error("Could not open the selected file.")
                    }
                    pendingImportYear = importYear
                    pendingImportReport = report
                    status = "Preview ready for $importYear. Review the totals and confirm to replace the yearly Futures data."
                } catch (e: Exception) {
                    status = AppErrorMessage.from(e, "CSV import failed. Check the file format and try again.")
                } finally {
                    busy = false
                }
            }
        }
    }
    

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        BinanceSyncOverviewCard(hasSaved = hasSaved, lastUpdated = lastSync, dailyRecords = rows.size)
        Text("AUTOMATIC JOURNAL SYNC", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        BinanceSyncHealthSection()
        Text("01 · CONNECTION", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Read-only API credentials", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(apiKey, { apiKey = it }, label = { Text("Binance API key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(secret, { secret = it }, label = { Text(if (hasSaved) "API secret (enter again to rotate)" else "Binance API secret") }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
                Button(onClick = {
                    try {
                        if (secret.isNotBlank()) credentials.save(apiKey, secret)
                        else if (!hasSaved) error("Enter the API secret.")
                        BinanceDailyWorker.schedule(context)
                        BinanceStatementWorker.schedule(context)
                        BinanceJournalWorker.schedule(context)
                        BinanceJournalWorker.enqueueImmediate(context)
                        hasSaved = true
                        secret = ""
                        status = "Credentials saved securely. The first trade-history sync has been queued now; background sync will continue about every 15 minutes when Android allows it."
                    } catch (e: Exception) { status = AppErrorMessage.from(e, "Could not save credentials securely.") }
                }, modifier = Modifier.fillMaxWidth()) { Text("Save & enable automatic sync") }
                Text("Use a read-only API key. Keep trading and withdrawals disabled.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        credentials.clear()
                        BinanceDailyWorker.cancel(context)
                        BinanceStatementWorker.cancel(context)
                        BinanceJournalWorker.cancel(context)
                        apiKey = ""; secret = ""; hasSaved = false
                        status = "Credentials cleared and scheduled sync disabled."
                    }, modifier = Modifier.weight(1f)) { Text("Disconnect") }
                    Button(onClick = {
                        if (credentials.read() == null) { status = "Save valid API credentials first."; return@Button }
                        busy = true
                        status = "Syncing Spot and Futures history…"
                        scope.launch {
                            try {
                                BinanceSyncRunner.sync(context)
                                rows = BinanceSyncData.load(context)
                                lastSync = BinanceSyncData.lastSync(context)
                                onSynced()
                                status = "Sync completed. Imported P&L is visible on Daily P&L."
                            } catch (e: Exception) {
                                status = AppErrorMessage.from(e, "Binance sync failed. Check API access and try again.")
                            } finally { busy = false }
                        }
                    }, modifier = Modifier.weight(1f), enabled = !busy) { Text(if (busy) "Syncing…" else "Sync now") }
                }
            }
        }
        Text("02 · TRADE HISTORY", style = MaterialTheme.typography.labelMedium, color = Color(0xFF159B8A), fontWeight = FontWeight.Bold)
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Trade journal sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(historySymbols, { historySymbols = it; historyPreview = null }, label = { Text("Symbols (comma-separated, e.g. BTCUSDT, ETHUSDT)") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = historyMarket == "Spot", onClick = { historyMarket = "Spot"; historyPreview = null }, label = { Text("Spot") })
                    FilterChip(selected = historyMarket == "USDⓈ-M Futures", onClick = { historyMarket = "USDⓈ-M Futures"; historyPreview = null }, label = { Text("USDⓈ-M Futures") })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(historyStart, { historyStart = it; historyPreview = null }, label = { Text("From (YYYY-MM-DD)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(historyEnd, { historyEnd = it; historyPreview = null }, label = { Text("To (YYYY-MM-DD)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Button(enabled = !historyBusy && !busy, onClick = {
                    val credentialsNow = credentials.read()
                    if (credentialsNow == null) {
                        status = "Save Binance read-only API credentials first."
                    } else {
                        historyBusy = true
                        historyPreview = null
                        status = "Fetching execution history for preview…"
                        scope.launch {
                            try {
                                val symbols = historySymbols.split(",").map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotBlank() }.distinct()
                                require(symbols.isNotEmpty()) { "Enter at least one symbol." }
                                require(symbols.size <= 20) { "Preview up to 20 symbols at a time." }
                                val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
                                val startDate = dateFormat.parse(historyStart.trim()) ?: error("Enter a valid start date.")
                                val endDate = dateFormat.parse(historyEnd.trim()) ?: error("Enter a valid end date.")
                                require(!startDate.after(endDate)) { "From date must be on or before To date." }
                                val startMs = startDate.time
                                val endMs = endDate.time + 24L * 60 * 60 * 1000 - 1
                                val rows = withContext(Dispatchers.IO) {
                                    val api = BinanceApi(credentialsNow.first, credentialsNow.second)
                                    symbols.flatMap { symbol ->
                                        if (historyMarket == "Spot") api.spotExecutionHistory(symbol, startMs, endMs)
                                        else api.futuresExecutionHistory(symbol, startMs, endMs)
                                    }.distinctBy { it.id }.sortedByDescending { it.time }
                                }
                                historyPreview = rows
                                status = "Preview ready: ${rows.size} execution fill(s). Nothing has been imported yet."
                            } catch (e: Exception) {
                                status = AppErrorMessage.from(e, "History preview failed. Check the date range and API access.")
                            } finally { historyBusy = false }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (historyBusy) "Fetching preview…" else "Preview historical trades") }
                historyPreview?.let { preview ->
                    val fees = preview.sumOf { if (it.feeAsset in setOf("USDT", "USDC")) it.fee else 0.0 }
                    val realized = preview.mapNotNull { it.realizedPnl }.sum()
                    RiskCard(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Import preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("${preview.size} fills · ${preview.map { it.symbol }.distinct().size} symbols")
                            Text("Fees in USDT/USDC: ${fees.usd()} (fees in other assets are shown per fill and not converted)")
                            if (historyMarket == "USDⓈ-M Futures") Text("Sum of exchange-reported realized P&L: ${realized.usd()}")
                            preview.take(30).forEach { fill ->
                                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(fill.time))
                                Text("${time} · ${fill.symbol} ${fill.side} · Qty ${fill.quantity.num(6)} @ ${fill.price.num(6)} · Fee ${fill.fee.num(6)} ${fill.feeAsset}" +
                                    (fill.realizedPnl?.let { " · Realized ${it.usd()}" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (preview.size > 30) Text("Showing 30 of ${preview.size} fills.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { historyPreview = null; status = "Historical import cancelled. No fills were added." }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                                Button(onClick = {
                                    val inserted = BinanceAutoJournalStore.merge(context, preview)
                                    historyPreview = null
                                    onJournalImported()
                                    status = "Imported ${inserted} new execution fill(s) to the journal. Existing trade IDs were skipped."
                                }, modifier = Modifier.weight(1f)) { Text("Confirm import") }
                            }
                        }
                    }
                }
            }
        }
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Binance trade CSV import", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = fillCsvMarket == "Spot", onClick = { fillCsvMarket = "Spot"; fillCsvPreview = null }, label = { Text("Spot") })
                    FilterChip(selected = fillCsvMarket == "USDⓈ-M Futures", onClick = { fillCsvMarket = "USDⓈ-M Futures"; fillCsvPreview = null }, label = { Text("USDⓈ-M Futures") })
                }
                OutlinedButton(
                    enabled = !fillCsvBusy && !busy,
                    onClick = { fillCsvPreview = null; fillCsvLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel")) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (fillCsvBusy) "Reading CSV…" else "Choose Binance trade CSV") }
                fillCsvPreview?.let { preview ->
                    Text("Preview: ${preview.fills.size} fills · ${preview.fills.map { it.symbol }.distinct().size} symbols · ${preview.duplicateRows} duplicate row(s) skipped · ${preview.ignoredRows} unsupported row(s) ignored")
                    preview.fills.take(12).forEach { fill ->
                        Text("${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(fill.time))} · ${fill.symbol} ${fill.side} · ${fill.quantity.num(6)} @ ${fill.price.num(6)}" +
                            (fill.realizedPnl?.let { " · Realized ${it.usd()}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.fills.size > 12) Text("Showing 12 of ${preview.fills.size} fills.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { fillCsvPreview = null; status = "Trade CSV import cancelled." }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(onClick = {
                            val inserted = BinanceAutoJournalStore.merge(context, preview.fills)
                            fillCsvPreview = null
                            onJournalImported()
                            status = "Imported ${inserted} new Binance CSV fill(s). Existing IDs were skipped and records are stored chronologically."
                        }, modifier = Modifier.weight(1f)) { Text("Confirm import") }
                    }
                }
            }
        }

        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Crypto tax review", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("Import individual trade-history CSV/ZIP files in the tax report. These records are separate from Futures income rows and are not combined automatically.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { onNavigate(9) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Crypto Tax Report")
                }
            }
        }
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Yearly Futures history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Calendar-year totals (Jan–Dec). The Crypto Tax Report uses Indian financial years (1 April–31 March) and a separate trade-history dataset.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Historical daily P&L backfill (API availability: up to 90 days)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(incomeBackfillStart, { incomeBackfillStart = it }, label = { Text("From (UTC date)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(incomeBackfillEnd, { incomeBackfillEnd = it }, label = { Text("To (UTC date)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Text("This fetches Futures income components (realized P&L, commissions, funding and insurance adjustments) for the selected inclusive date range. It preserves Spot history and existing dates. Older periods require official Binance export/CSV import.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(
                    enabled = !incomeBackfillBusy && !busy,
                    onClick = {
                        val credentialsNow = credentials.read()
                        if (credentialsNow == null) {
                            status = "Save Binance read-only API credentials first."
                        } else {
                            try {
                                val start = utcDateFormat.parse(incomeBackfillStart.trim())?.time
                                    ?: error("Enter a valid start date in YYYY-MM-DD format.")
                                val endDay = utcDateFormat.parse(incomeBackfillEnd.trim())?.time
                                    ?: error("Enter a valid end date in YYYY-MM-DD format.")
                                val end = minOf(endDay + 24L * 60 * 60 * 1000 - 1, System.currentTimeMillis())
                                require(start <= end) { "Start date must be on or before end date." }
                                require(end - start <= 90L * 24 * 60 * 60 * 1000) {
                                    "Choose a range of 90 days or less. Older history requires Binance exports."
                                }
                                incomeBackfillBusy = true
                                status = "Backfilling historical Futures income…"
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            BinanceSyncRunner.syncHistoricalFuturesIncome(context, start, end)
                                        }
                                        rows = BinanceSyncData.load(context)
                                        lastSync = BinanceSyncData.lastSync(context)
                                        onSynced()
                                        status = "Historical Futures income backfill completed. Calendar history was updated for the selected range."
                                    } catch (e: Exception) {
                                        status = AppErrorMessage.from(e, "Historical backfill failed. Check API access and date range.")
                                    } finally { incomeBackfillBusy = false }
                                }
                            } catch (e: Exception) {
                                status = AppErrorMessage.from(e, "Invalid historical date range.")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (incomeBackfillBusy) "Backfilling…" else "Backfill selected dates") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { yearMenuExpanded = true }, modifier = Modifier.weight(1f)) {
                        Text("Year: $selectedYear")
                    }
                    DropdownMenu(expanded = yearMenuExpanded, onDismissRequest = { yearMenuExpanded = false }) {
                        (2018..2026).forEach { year ->
                            DropdownMenuItem(
                                text = { Text(year.toString()) },
                                onClick = { selectedYear = year; importReport = auditStore.load(year); exportId = exportPrefs.getString("year_$year", null); sourceTotalText = reconciliationPrefs.getString("source_total_$year", "") ?: ""; reconciliationMessage = ""; hasYearBackup = importBackupStore.hasBackup(year); yearMenuExpanded = false }
                            )
                        }
                    }
                    OutlinedButton(onClick = {
                        rows = BinanceSyncData.load(context)
                        lastSync = BinanceSyncData.lastSync(context)
                    }) { Text("Refresh") }
                }
                Button(
                    onClick = {
                        pendingImportYear = selectedYear
                        incomeCsvLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel"))
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Import historical Futures income CSV for $selectedYear") }
                Text(
                    "Use a complete Binance USDⓈ-M Futures income-history export containing only $selectedYear. The app previews the import first; confirming replaces that years Futures totals and preserves Spot totals and other years.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                pendingImportReport?.takeIf { pendingImportYear == selectedYear }?.let { preview ->
                    val previousDaily = yearRows.filter { kotlin.math.abs(it.futuresPnl) > 0.005 }.associate { it.date to it.futuresPnl }
                    val comparison = BinanceImportDiff.compare(previousDaily, preview.daily)

                    RiskCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Import preview — $selectedYear", style = MaterialTheme.typography.titleSmall)
                            Text("Will replace Futures totals for $selectedYear only.")
                            Text("Daily totals in file: ${preview.daily.size}")
                            Text("Net total in file: ${preview.daily.values.sum().usd()}")
                            Text("Included rows: ${preview.includedRows} · ignored rows: ${preview.ignoredRows} · exact duplicates skipped: ${preview.duplicateRows}")
                            Text("Observed activity: ${preview.firstActivityDate} to ${preview.lastActivityDate}")
                            Text("Existing saved Futures total: ${yearFutures.usd()}")
                            Text("Change vs saved data: ${comparison.delta.usd()}", color = if (kotlin.math.abs(comparison.delta) <= 0.01) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                            Text("Dates: ${comparison.newDates} new · ${comparison.changedDates} changed · ${comparison.removedDates} removed")
                            comparison.changes.sortedByDescending { it.date }.take(10).forEach { change ->
                                val before = change.previousAmount?.usd() ?: "—"
                                val after = change.proposedAmount?.usd() ?: "—"
                                val label = when (change.type) {
                                    BinanceImportChangeType.NEW_DATE -> "NEW"
                                    BinanceImportChangeType.CHANGED_AMOUNT -> "CHANGED"
                                    BinanceImportChangeType.REMOVED_DATE -> "REMOVED"
                                }
                                Text("${change.date} · $label · $before → $after", style = MaterialTheme.typography.bodySmall)
                            }
                            if (comparison.changes.size > 10) Text("Showing 10 of ${comparison.changes.size} dates with changes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            Text("Confirming first saves a local recovery snapshot. Activity dates do not prove export completeness.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { pendingImportReport = null; status = "Import preview cancelled. Saved yearly data was not changed." }, modifier = Modifier.weight(1f), enabled = !busy) { Text("Cancel") }
                                Button(onClick = {
                                    busy = true
                                    status = "Saving recovery snapshot and importing $selectedYear…"
                                    scope.launch {
                                        try {
                                            val report = preview
                                            val year = pendingImportYear
                                            withContext(Dispatchers.IO) {
                                                val existingRows = BinanceSyncData.loadStrict(context)
                                                    .filter { it.date.take(4).toIntOrNull() == year }
                                                val existingDaily = existingRows.associate { it.date to it.futuresPnl }
                                                    .filterValues { it != 0.0 }
                                                // Both snapshots must be durably committed before live records are changed.
                                                auditStore.backup(year)
                                                check(importBackupStore.save(year, existingRows)) {
                                                    "Could not commit the pre-import Futures recovery snapshot."
                                                }
                                                try {
                                                    BinanceSyncData.replaceFuturesYear(context, year, report.daily)
                                                    auditStore.save(year, report)
                                                } catch (failure: Exception) {
                                                    // Restore full daily rows (including income-type breakdowns) and the matching audit.
                                                    BinanceSyncData.replaceFuturesYearRecords(context, year, existingRows)
                                                    check(auditStore.restoreBackup(year)) {
                                                        "P&L was rolled back, but the previous import audit could not be restored."
                                                    }
                                                    throw failure
                                                }
                                            }
                                            rows = BinanceSyncData.load(context)
                                            lastSync = BinanceSyncData.lastSync(context)
                                            if (selectedYear == year) importReport = report
                                            hasYearBackup = importBackupStore.hasBackup(year)
                                            pendingImportReport = null
                                            onSynced()
                                            status = "Imported ${report.daily.size} daily totals for $year. A recovery snapshot is available below."
                                        } catch (e: Exception) { status = AppErrorMessage.from(e, "Import failed. Check the file and available storage.") }
                                        finally { busy = false }
                                    }
                                }, modifier = Modifier.weight(1f), enabled = !busy) { Text("Confirm import") }
                            }
                        }
                    }
                }
                if (hasYearBackup) {
                    OutlinedButton(onClick = {
                        restoreConfirmationYear = selectedYear
                        showRestoreConfirmation = true
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Restore pre-import Futures data for $selectedYear")
                    }
                }
                if (showRestoreConfirmation) {
                    AlertDialog(
                        onDismissRequest = { if (!busy) showRestoreConfirmation = false },
                        title = { Text("Restore previous Futures data?") },
                        text = { Text("This replaces the currently saved Futures values for $restoreConfirmationYear with the local pre-import snapshot and restores its matching audit. Spot values and other years are not changed. Continue?") },
                        confirmButton = {
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    val year = restoreConfirmationYear
                                    showRestoreConfirmation = false
                                    busy = true
                                    status = "Restoring the pre-import Futures snapshot for $year…"
                                    scope.launch {
                                        try {
                                            val backup = withContext(Dispatchers.IO) {
                                                importBackupStore.load(year)
                                            } ?: error("No valid recovery snapshot is available.")
                                            withContext(Dispatchers.IO) {
                                                val current = BinanceSyncData.loadStrict(context)
                                                    .filter { it.date.take(4).toIntOrNull() == year }
                                                try {
                                                    BinanceSyncData.replaceFuturesYearRecords(context, year, backup)
                                                    check(auditStore.restoreBackup(year)) {
                                                        "The saved audit backup is missing or invalid."
                                                    }
                                                } catch (failure: Exception) {
                                                    // Restore the exact current year rows if audit restoration fails.
                                                    BinanceSyncData.replaceFuturesYearRecords(context, year, current)
                                                    throw failure
                                                }
                                            }
                                            if (selectedYear == year) importReport = auditStore.load(year)
                                            rows = BinanceSyncData.load(context)
                                            lastSync = BinanceSyncData.lastSync(context)
                                            hasYearBackup = importBackupStore.hasBackup(selectedYear)
                                            onSynced()
                                            status = "Restored the pre-import Futures snapshot for $year. The snapshot remains available."
                                        } catch (e: Exception) {
                                            status = AppErrorMessage.from(e, "Restore failed. Check that the recovery file is valid.")
                                        } finally { busy = false }
                                    }
                                }
                            ) { Text("Restore data") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showRestoreConfirmation = false }, enabled = !busy) { Text("Cancel") }
                        }
                    )
                }
                importReport?.let { report ->
                    RiskCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Last import audit", style = MaterialTheme.typography.titleSmall)
                            Text("First activity: ${report.firstActivityDate.ifBlank { "—" }} · Last activity: ${report.lastActivityDate.ifBlank { "—" }}")
                            Text("Days with activity: ${report.daily.size} · Included income rows: ${report.includedRows}")
                            Text("Ignored other income rows: ${report.ignoredRows} · Exact duplicate rows skipped: ${report.duplicateRows}")
                            Text("Net imported Futures P&L: ${report.daily.values.sum().usd()}")
                            Text("Rows by income type", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            if (report.rowsByType.isEmpty()) {
                                Text("No income-type breakdown was saved.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                report.rowsByType.toSortedMap().forEach { (type, count) ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(type, style = MaterialTheme.typography.bodySmall)
                                        Text(count.toString(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text("Coverage limitation: these dates describe rows present in the file, not the full coverage of the export. Compare the file with Binance's export period and statements before treating this year as complete.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                Button(
                    onClick = {
                        val pair = credentials.read()
                        if (pair == null) {
                            status = "Save read-only Binance API credentials first."
                        } else {
                            val requestYear = selectedYear
                            busy = true
                            status = "Requesting Binance's historical income export for $requestYear…"
                            scope.launch {
                                try {
                                    val id = withContext(Dispatchers.IO) {
                                        BinanceApi(pair.first, pair.second).requestFuturesIncomeExport(requestYear)
                                    }
                                    exportPrefs.edit().putString("year_$requestYear", id).apply()
                                    if (selectedYear == requestYear) exportId = id
                                    status = "Export request saved for $requestYear (ID: $id). Use Check export status when Binance has prepared it."
                                } catch (e: Exception) {
                                    status = AppErrorMessage.from(e, "Export request failed. Check API access and try again.")
                                } finally { busy = false }
                            }
                        }
                    },
                    enabled = !busy && exportId == null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (exportId == null) "Request official Binance income export for $selectedYear" else "Export request saved for $selectedYear") }
                OutlinedButton(
                    onClick = {
                        val pair = credentials.read()
                        val id = exportId
                        if (pair == null) {
                            status = "Save read-only Binance API credentials first."
                        } else if (id.isNullOrBlank()) {
                            status = "Request an export for $selectedYear first."
                        } else {
                            busy = true
                            status = "Checking Binance export status…"
                            scope.launch {
                                try {
                                    val response = withContext(Dispatchers.IO) {
                                        BinanceApi(pair.first, pair.second).futuresIncomeExportStatus(id)
                                    }
                                    val link = listOf("downloadLink", "url", "link")
                                        .firstNotNullOfOrNull { key -> response.optString(key).takeIf { it.startsWith("https://") } }
                                    if (link != null) {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                                        status = "Opened Binance's export download link. Save/extract the CSV, then import it above. Download links expire; keep this export private."
                                    } else {
                                        val exportStatus = response.optString("status").ifBlank { "not ready" }
                                        status = "Binance export status: $exportStatus. Check again later. Response did not contain a download link yet."
                                    }
                                } catch (e: Exception) {
                                    status = AppErrorMessage.from(e, "Could not check export status. It may still be processing.")
                                } finally { busy = false }
                            }
                        }
                    },
                    enabled = !busy && exportId != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Check export status / open download link") }
                if (exportId != null) {
                    Text("Saved request ID for $selectedYear: $exportId", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Quota warning: Binance limits asynchronous income-export requests to five per month, shared with the website, and each request can cover at most one year. The request ID is saved on this device to avoid requesting the same year again. A download link is temporary.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Text("Spot: " + yearSpot.usd() + " · Futures: " + yearFutures.usd(),
                    color = MaterialTheme.colorScheme.primary)
                Text("Combined total: " + (yearSpot + yearFutures).usd(),
                    style = MaterialTheme.typography.titleMedium,
                    color = pnlColor(yearSpot + yearFutures))
                Spacer(Modifier.height(8.dp))
                Text("Year reconciliation", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Optional cross-check: enter the net Futures income total from a Binance statement/export for exactly $selectedYear and the same income categories. This is a manual comparison, not proof that the underlying file is complete.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = sourceTotalText,
                    onValueChange = { sourceTotalText = it; reconciliationMessage = "" },
                    label = { Text("Binance source net total (USDT)") },
                    placeholder = { Text("e.g. 1234.56") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Button(
                    onClick = {
                        val sourceTotal = sourceTotalText.trim().toDoubleOrNull()
                        if (sourceTotal == null || !sourceTotal.isFinite()) {
                            reconciliationMessage = "Enter a valid numeric source total first."
                        } else {
                            reconciliationPrefs.edit().putString("source_total_$selectedYear", sourceTotal.toString()).apply()
                            val importedTotal = yearFutures
                            val comparison = BinanceYearReconciliation.compare(importedTotal, sourceTotal)
                            val delta = comparison.delta
                            reconciliationMessage = if (comparison.status == BinanceReconciliationStatus.MATCHED_TOTALS) {
                                "Totals match within 0.01 USDT. This confirms only the totals compared, not export completeness."
                            } else {
                                "Discrepancy: imported total differs from source by ${delta.usd()}. Check year, currency, categories and export coverage."
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save & compare $selectedYear totals") }
                if (sourceTotalText.isNotBlank()) {
                    val sourceTotal = sourceTotalText.trim().toDoubleOrNull()
                    if (sourceTotal != null && sourceTotal.isFinite()) {
                        val comparison = BinanceYearReconciliation.compare(yearFutures, sourceTotal)
                        val delta = comparison.delta
                        Text(
                            if (comparison.status == BinanceReconciliationStatus.MATCHED_TOTALS) "Current status: totals match (≤ 0.01 USDT)" else "Current status: discrepancy (${delta.usd()})",
                            color = if (comparison.status == BinanceReconciliationStatus.MATCHED_TOTALS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text("Current status: source total needs a valid number.", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text("Current status: not reconciled", style = MaterialTheme.typography.bodySmall)
                }
                if (reconciliationMessage.isNotBlank()) Text(reconciliationMessage, style = MaterialTheme.typography.bodySmall)
                if (yearRows.isEmpty()) {
                    Text(
                        if (selectedYear < 2026) "No saved rows for $selectedYear. The standard Futures income endpoint cannot backfill old years; import an official Binance historical export to recover unavailable history."
                        else "No imported rows for $selectedYear yet. Run Sync now to retrieve currently available records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    yearRows.sortedByDescending { it.date }.take(31).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(row.date)
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                Text(row.total.usd(), color = pnlColor(row.total))
                                Text("Spot ${row.spotPnl.usd()} · Futures ${row.futuresPnl.usd()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (yearRows.size > 31) {
                        Text("Showing 31 of ${yearRows.size} saved days for $selectedYear.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (status.isNotBlank()) {
            val statusFailed = status.contains("failed", true) || status.contains("error", true) || status.contains("could not", true)
            val statusSucceeded = status.contains("completed", true) || status.contains("saved", true) ||
                status.contains("imported", true) || status.contains("restored", true) || status.contains("ready", true)
            val statusProgress = status.contains("syncing", true) || status.contains("fetching", true) ||
                status.contains("importing", true) || status.contains("requesting", true) || status.contains("checking", true)
            val statusIcon = when {
                statusFailed -> Icons.Filled.Error
                statusSucceeded -> Icons.Filled.CheckCircle
                statusProgress -> Icons.Filled.Sync
                else -> Icons.Filled.Info
            }
            val statusColor = when {
                statusFailed -> MaterialTheme.colorScheme.error
                statusSucceeded -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(18.dp))
                Text(status, color = statusColor, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

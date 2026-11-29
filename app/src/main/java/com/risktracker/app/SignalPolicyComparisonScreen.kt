package com.risktracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal data class SymbolBacktestComparisonRow(val symbol: String, val comparison: TradeIdeaBacktestComparison)
internal data class SignalPolicyComparisonReport(
    val rows: List<SymbolBacktestComparisonRow>, val legacyTrades: Int, val v2Trades: Int,
    val legacyExpectancyR: Double?, val v2ExpectancyR: Double?, val symbolsSkipped: Int
)
internal object SignalPolicyComparisonRunner {
    fun run(context: android.content.Context): SignalPolicyComparisonReport {
        val symbols = ConfluenceV4PlanSnapshotStore.load(context).map { it.symbol }.distinct().sorted()
        val rows = symbols.mapNotNull { symbol ->
            fun candles(interval: String) = HistoricalMarketCandleStore.load(context, symbol, interval).map {
                V2Candle(it.high, it.low, it.close, it.volume, it.closeTime, it.open)
            }
            val h4 = candles("4h"); val h1 = candles("1h"); val m15 = candles("15m"); val m5 = candles("5m")
            if (h4.size < 55 || h1.size < 55 || m15.size < 80 || m5.size < 30) return@mapNotNull null
            SymbolBacktestComparisonRow(symbol, TradeIdeaBacktestComparator.compare(h4, h1, m15, m5))
        }
        val legacyCount = rows.sumOf { it.comparison.legacy.trades }
        val v2Count = rows.sumOf { it.comparison.v2.trades }
        fun weighted(selector: (SymbolBacktestComparisonRow) -> TradeIdeaBacktestStats) =
            rows.map(selector).filter { it.trades > 0 }.let { stats ->
                if (stats.isEmpty()) null else stats.sumOf { it.averageR * it.trades } / stats.sumOf { it.trades }
            }
        return SignalPolicyComparisonReport(rows, legacyCount, v2Count, weighted { it.comparison.legacy },
            weighted { it.comparison.v2 }, symbols.size - rows.size)
    }
}
@Composable
internal fun SignalPolicyComparisonScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<SignalPolicyComparisonReport?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun runComparison() {
        scope.launch {
            loading = true; error = null
            try { report = withContext(Dispatchers.IO) { SignalPolicyComparisonRunner.run(context.applicationContext) } }
            catch (e: Exception) { error = e.message ?: "Comparison failed." }
            finally { loading = false }
        }
    }
    LaunchedEffect(Unit) { runComparison() }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Legacy vs strict V2", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Uses each symbol’s stored candle window. V2 models estimated costs; the legacy exit model differs, so this is a model comparison—not a perfectly isolated rule test.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { runComparison() }, enabled = !loading) { Text(if (loading) "Running…" else "Run comparison") }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        report?.let { r ->
            Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Aggregate · ${r.rows.size} symbols", fontWeight = FontWeight.SemiBold)
                Text("Legacy · ${r.legacyTrades} trades · ${r.legacyExpectancyR?.let(::fmtR) ?: "—"} average R")
                Text("V2 · ${r.v2Trades} trades · ${r.v2ExpectancyR?.let(::fmtR) ?: "—"} average net R")
                Text("${r.symbolsSkipped} symbols skipped (insufficient stored history)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
            if (r.rows.isEmpty()) Text("No complete candle sets yet. Run Trade Ideas scans and collect history, then retry.")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(r.rows, key = { it.symbol }) { row ->
                    Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.symbol, fontWeight = FontWeight.Bold)
                        Text("Legacy · ${row.comparison.legacy.trades} trades · ${fmtR(row.comparison.legacy.averageR)} avg R · PF ${row.comparison.legacy.profitFactor?.let { "%.2f".format(Locale.US, it) } ?: "—"}")
                        Text("V2 · ${row.comparison.v2.trades} trades · ${fmtR(row.comparison.v2.averageR)} avg net R · PF ${row.comparison.v2.profitFactor?.let { "%.2f".format(Locale.US, it) } ?: "—"}")
                        Text("Expectancy delta · ${row.comparison.averageRDelta?.let(::fmtR) ?: "withheld until both models have 30 trades"}", color = MaterialTheme.colorScheme.primary)
                        Text(row.comparison.expectancyLeader?.let { "Preliminary leader: $it" } ?: "No leader assigned · insufficient sample", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                }
            }
        }
    }
}
private fun fmtR(value: Double): String = (if (value >= 0.0) "+" else "") + "%.3f R".format(Locale.US, value)

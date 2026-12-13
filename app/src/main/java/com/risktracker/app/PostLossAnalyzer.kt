package com.risktracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class PostLossFinding(
    val cycle: BinancePositionCycle,
    val adversePriceMovePct: Double?,
    val holdingMinutes: Long,
    val stablecoinFees: Double?,
    val feeToLossPct: Double?,
    val clues: List<String>
)

/** Execution-only clues; these observations are not proof of the market cause of a loss. */
object PostLossAnalyzer {
    fun analyze(cycles: List<BinancePositionCycle>): List<PostLossFinding> =
        cycles.asSequence()
            .filter { !it.isUnclosed && it.realizedPnl?.let { pnl -> pnl.isFinite() && pnl < 0.0 } == true }
            .map { cycle ->
                val entry = cycle.averageEntryPrice?.takeIf { it.isFinite() && it > 0.0 }
                val exit = cycle.averageExitPrice?.takeIf { it.isFinite() && it > 0.0 }
                val direction = cycle.direction.uppercase()
                val move = if (entry != null && exit != null) when {
                    direction.startsWith("LONG") -> (exit - entry) / entry * 100.0
                    direction.startsWith("SHORT") -> (entry - exit) / entry * 100.0
                    else -> null
                } else null
                val minutes = ((cycle.endTime - cycle.startTime).coerceAtLeast(0L) / 60_000L)
                val stableFees = cycle.feeTotals.filterKeys {
                    it.equals("USDT", true) || it.equals("USDC", true) || it.equals("BUSD", true)
                }.values.sum().takeIf { it.isFinite() && it > 0.0 }
                val loss = abs(cycle.realizedPnl ?: 0.0)
                val feeRatio = stableFees?.takeIf { loss > 0.0 }?.let { it / loss * 100.0 }
                val clues = buildList {
                    if (move != null && move < -0.0001) {
                        add("Price moved against the ${if (direction.startsWith("SHORT")) "short" else "long"} entry by ${abs(move).pct(3)}.")
                    } else if (move != null && move > 0.0001) {
                        add("Average exit price was favorable despite negative realized P&L; inspect fees, partial fills and exchange adjustments.")
                    } else {
                        add("Entry/exit price movement was flat or unavailable; direction may be inferred from a partial history.")
                    }
                    if (minutes in 1..5) add("Very short holding period ($minutes min): possible timing or rapid-reversal exposure.")
                    if (minutes == 0L) add("Trade cycle completed within the same minute or timestamps are too coarse to distinguish duration.")
                    if (cycle.fillCount >= 8) add("High execution count (${cycle.fillCount} fills): review scaling, repeated entries and exits.")
                    if (feeRatio != null && feeRatio >= 10.0) {
                        add("Known stablecoin fees equal ${feeRatio.pct(1)} of the absolute realized loss; fees are a material review item.")
                    } else if (stableFees != null) {
                        add("Recorded stablecoin fees: ${stableFees.usd()}. Other fee assets are not converted.")
                    }
                    if (cycle.firstObservedCycle) add("This is the first imported cycle for this symbol; its opening may be missing, so direction and P&L reconstruction can be incomplete.")
                }
                PostLossFinding(cycle, move, minutes, stableFees, feeRatio, clues)
            }
            .sortedByDescending { it.cycle.endTime }
            .toList()
}

@Composable
fun PostLossAnalyzerScreen(exchangeFills: List<BinanceJournalFill>) {
    val cycles = remember(exchangeFills) { BinancePositionJournal.futuresCycles(exchangeFills) }
    val findings = remember(cycles) { PostLossAnalyzer.analyze(cycles) }
    val totalLoss = findings.sumOf { abs(it.cycle.realizedPnl ?: 0.0) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Post-Loss Analyzer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Reviews closed Binance USDⓈ-M Futures position cycles and highlights execution clues.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Losing cycles", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(findings.size.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Absolute realized loss", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(totalLoss.usd(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item {
            Text("What the data can tell you", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("This first version checks entry-to-exit price movement, holding time, fill count and recorded stablecoin fees. It cannot confirm a fake breakout, trend mismatch, volume weakness or stop-loss placement without historical candles and your planned stop/entry.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (findings.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("No reconstructed losing Futures cycles", fontWeight = FontWeight.SemiBold)
                        Text(if (exchangeFills.isEmpty()) "Sync or import Binance Futures fills to begin. Read-only exchange history is used; no trading permission is needed."
                            else "No fully closed losing cycle with complete realized P&L was found. Open positions and incomplete cycles are excluded.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            items(findings, key = { it.cycle.key }) { finding ->
                val cycle = finding.cycle
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(cycle.symbol, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text((cycle.realizedPnl ?: 0.0).usd(), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        }
                        Text("${cycle.direction} · ${SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(cycle.endTime))}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${finding.holdingMinutes} min held · ${cycle.fillCount} fills · entry ${cycle.averageEntryPrice?.let { it.num(6) } ?: "—"} · exit ${cycle.averageExitPrice?.let { it.num(6) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall)
                        Text("Likely review clues", fontWeight = FontWeight.SemiBold)
                        finding.clues.forEach { clue -> Text("• $clue", style = MaterialTheme.typography.bodySmall) }
                        Text("Confidence: limited — these are execution observations, not a confirmed root cause.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Text("Important: Binance realized P&L and fees are shown separately. Fee assets other than USDT/USDC/BUSD are not converted, and this analyzer does not assume fees are already included in realized P&L.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

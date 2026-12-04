package com.risktracker.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyPerformanceTradeDetail(
    val symbol: String,
    val direction: String,
    val realizedPnl: Double,
    val fillCount: Int
)

data class DailyPerformanceRow(
    val date: String,
    val balance: Double?,
    val pnl: Double?,
    val wins: Int,
    val losses: Int,
    val cumulativePnl: Double? = null,
    val tradeCount: Int = 0,
    val source: DailyPnlSource? = null,
    val tradeDetails: List<DailyPerformanceTradeDetail> = emptyList()
) {
    val winRatePercent: Double? get() = if (wins + losses == 0) null else wins * 100.0 / (wins + losses)
}

private fun dailyPerformanceDateLabel(isoDate: String): String {
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
    val date = runCatching { parser.parse(isoDate) }.getOrNull() ?: return isoDate
    return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(date)
}

/**
 * Creates rows from reconciled P&L, actual saved balances and fully observed closed Futures cycles.
 * Cumulative P&L is calculated within the included date range, oldest day to newest day.
 * Missing source values remain null; cycles are counted once and breakeven/incomplete cycles are excluded.
 */
fun buildDailyPerformanceRows(
    dailyPnl: List<ReconciledDailyPnl>,
    closingBalances: Map<String, Double>,
    cycles: List<BinancePositionCycle>,
    includedDates: Set<String>? = null
): List<DailyPerformanceRow> {
    val validCycles = cycles.filter {
        it.unclosedQuantity <= 1e-9 && !it.firstObservedCycle && it.realizedPnl?.isFinite() == true && it.realizedPnl != 0.0
    }
    val cyclesByDate = validCycles.groupBy {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it.endTime))
    }
    val outcomes = cyclesByDate.mapValues { (_, closed) ->
        closed.count { (it.realizedPnl ?: 0.0) > 0.0 } to closed.count { (it.realizedPnl ?: 0.0) < 0.0 }
    }
    val pnlByDate = dailyPnl.filter { it.selectedPnl.isFinite() }.associateBy { it.date }
    val allDates = (pnlByDate.keys + closingBalances.keys + outcomes.keys)
        .filter { includedDates == null || it in includedDates }
        .distinct()
        .sorted()
    var runningPnl = 0.0
    val ascendingRows = allDates.map { date ->
        val pnlRecord = pnlByDate[date]
        val pnl = pnlRecord?.selectedPnl
        if (pnl != null) runningPnl += pnl
        val (wins, losses) = outcomes[date] ?: (0 to 0)
        val dayCycles = cyclesByDate[date].orEmpty()
        DailyPerformanceRow(
            date = date,
            balance = closingBalances[date]?.takeIf { it.isFinite() },
            pnl = pnl,
            wins = wins,
            losses = losses,
            cumulativePnl = if (pnlByDate.isNotEmpty()) runningPnl else null,
            tradeCount = dayCycles.size,
            source = pnlRecord?.source,
            tradeDetails = dayCycles.sortedByDescending { it.endTime }.map {
                DailyPerformanceTradeDetail(
                    symbol = it.symbol,
                    direction = it.direction,
                    realizedPnl = it.realizedPnl!!,
                    fillCount = it.fillCount
                )
            }
        )
    }
    return ascendingRows.asReversed()
}

@Composable
fun DailyPerformanceTable(rows: List<DailyPerformanceRow>) {
    var expandedDate by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Daily P&L history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "Tap a day to inspect closed Futures cycles. Cumulative P&L follows the selected date filter; source labels identify Binance, manual or journal estimates. WL% excludes breakeven and incomplete cycles.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (rows.isEmpty()) {
            Text("No daily records available for this period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Row(Modifier.width(766.dp).padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        TableCell("Sr.", 38.dp, true)
                        TableCell("Date", 94.dp, true)
                        TableCell("Balance", 100.dp, true, Alignment.End)
                        TableCell("DAILY PNL", 108.dp, true, Alignment.End)
                        TableCell("CUM. PNL", 108.dp, true, Alignment.End)
                        TableCell("CYCLES", 66.dp, true, Alignment.End)
                        TableCell("WL %", 70.dp, true, Alignment.End)
                        TableCell("SOURCE", 112.dp, true, Alignment.End)
                    }
                    rows.forEachIndexed { index, row ->
                        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column {
                            Row(
                                Modifier.width(766.dp)
                                    .clickable { expandedDate = if (expandedDate == row.date) null else row.date }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TableCell((index + 1).toString(), 38.dp)
                                TableCell(dailyPerformanceDateLabel(row.date) + if (row.tradeDetails.isNotEmpty()) "  ▾" else "", 94.dp)
                                TableCell(row.balance?.usd() ?: "—", 100.dp, align = Alignment.End)
                                TableCell(row.pnl?.let { (if (it > 0) "+" else "") + it.usd() } ?: "—", 108.dp, align = Alignment.End,
                                    color = row.pnl?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant)
                                TableCell(row.cumulativePnl?.let { (if (it > 0) "+" else "") + it.usd() } ?: "—", 108.dp, align = Alignment.End,
                                    color = row.cumulativePnl?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant)
                                TableCell(row.tradeCount.toString(), 66.dp, align = Alignment.End)
                                TableCell(row.winRatePercent?.pct(1) ?: "—", 70.dp, align = Alignment.End)
                                TableCell(row.source?.dailySourceLabel() ?: "—", 112.dp, align = Alignment.End,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (expandedDate == row.date) {
                                Column(
                                    Modifier.width(766.dp).padding(start = 48.dp, end = 12.dp, bottom = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text("Closed Futures cycles · ${row.tradeDetails.size}", style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (row.tradeDetails.isEmpty()) {
                                        Text("No fully observed closed Futures cycles on this date.", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        row.tradeDetails.forEach { detail ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically) {
                                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                    Text(detail.symbol, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                                    Text("${detail.direction} · ${detail.fillCount} fills", style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Text((if (detail.realizedPnl > 0) "+" else "") + detail.realizedPnl.usd(),
                                                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                                                    color = pnlColor(detail.realizedPnl))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun DailyPnlSource.dailySourceLabel(): String = when (this) {
    DailyPnlSource.BINANCE -> "Binance"
    DailyPnlSource.MANUAL -> "Manual"
    DailyPnlSource.JOURNAL -> "Journal est."
}

@Composable
private fun TableCell(
    text: String,
    width: androidx.compose.ui.unit.Dp,
    header: Boolean = false,
    align: Alignment.Horizontal = Alignment.Start,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Box(Modifier.width(width), contentAlignment = when (align) {
        Alignment.End -> Alignment.CenterEnd
        Alignment.CenterHorizontally -> Alignment.Center
        else -> Alignment.CenterStart
    }) {
        Text(text, style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
            fontWeight = if (header) FontWeight.SemiBold else FontWeight.Medium,
            color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else color, maxLines = 1)
    }
}

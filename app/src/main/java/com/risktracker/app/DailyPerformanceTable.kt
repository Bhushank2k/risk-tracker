package com.risktracker.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyPerformanceRow(val date: String, val balance: Double?, val pnl: Double, val wins: Int, val losses: Int) {
    val winRatePercent: Double? get() = if (wins + losses == 0) null else wins * 100.0 / (wins + losses)
}

fun buildDailyPerformanceRows(dailyPnl: List<ReconciledDailyPnl>, closingBalances: Map<String, Double>, cycles: List<BinancePositionCycle>): List<DailyPerformanceRow> {
    val outcomes = cycles.filter { !it.isUnclosed && !it.firstObservedCycle && it.realizedPnl?.isFinite() == true }
        .groupBy { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it.endTime)) }
        .mapValues { (_, closed) -> closed.count { (it.realizedPnl ?: 0.0) > 0.0 } to closed.count { (it.realizedPnl ?: 0.0) < 0.0 } }
    return dailyPnl.filter { it.selectedPnl.isFinite() }.sortedByDescending { it.date }.map { day ->
        val (wins, losses) = outcomes[day.date] ?: (0 to 0)
        DailyPerformanceRow(day.date, closingBalances[day.date]?.takeIf { it.isFinite() }, day.selectedPnl, wins, losses)
    }
}

@Composable
fun DailyPerformanceTable(rows: List<DailyPerformanceRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Daily P&L history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Balance is shown only when a closing balance was recorded. WL% uses closed Futures cycles with realized P&L; breakeven and first-incomplete inferred cycles are excluded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (rows.isEmpty()) Text("No daily records available for this period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.width(510.dp).padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    TableCell("Sr. No.", 54.dp, true)
                    TableCell("Date", 100.dp, true)
                    TableCell("Balance", 112.dp, true, Alignment.End)
                    TableCell("DAILY PNL", 116.dp, true, Alignment.End)
                    TableCell("WL %", 90.dp, true, Alignment.End)
                }
                rows.forEachIndexed { index, row ->
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.width(510.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TableCell((index + 1).toString(), 54.dp)
                        TableCell(row.date, 100.dp)
                        TableCell(row.balance?.usd() ?: "—", 112.dp, align = Alignment.End)
                        TableCell((if (row.pnl > 0) "+" else "") + row.pnl.usd(), 116.dp, align = Alignment.End, color = pnlColor(row.pnl))
                        TableCell(row.winRatePercent?.pct(1) ?: "—", 90.dp, align = Alignment.End,
                            color = row.winRatePercent?.let { if (it >= 50.0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error })
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(text: String, width: androidx.compose.ui.unit.Dp, header: Boolean = false, align: Alignment.Horizontal = Alignment.Start, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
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

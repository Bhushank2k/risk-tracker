package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class DailyPerformanceTableTest {
    private fun dateMillis(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply { set(year, month - 1, day, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private fun cycle(pnl: Double, end: Long, symbol: String = "BTCUSDT"): BinancePositionCycle = BinancePositionCycle(
        key = "test-$end-$pnl-$symbol", symbol = symbol, market = "USDⓈ-M Futures", direction = "LONG",
        firstObservedCycle = false, startTime = end - 60_000, endTime = end, openedQuantity = 1.0,
        closedQuantity = 1.0, averageEntryPrice = 100.0, averageExitPrice = 101.0, realizedPnl = pnl,
        feeTotals = emptyMap(), fillCount = 2, unclosedQuantity = 0.0, fills = emptyList()
    )

    @Test fun rowsAreNewestFirstAndWinRateExcludesBreakevensAndOpenCycles() {
        val day1 = "2026-11-26"
        val day2 = "2026-11-27"
        val pnlRows = listOf(
            ReconciledDailyPnl(day1, null, null, null, 12.0, DailyPnlSource.MANUAL, null),
            ReconciledDailyPnl(day2, null, null, null, -4.0, DailyPnlSource.BINANCE, null)
        )
        val open = cycle(3.0, dateMillis(2026, 11, 27)).copy(unclosedQuantity = 0.25)
        val closedCycles = listOf(
            cycle(2.0, dateMillis(2026, 11, 26)),
            cycle(-1.0, dateMillis(2026, 11, 26)),
            cycle(0.0, dateMillis(2026, 11, 26)),
            cycle(-3.0, dateMillis(2026, 11, 27)),
            open
        )
        val rows = buildDailyPerformanceRows(pnlRows, mapOf(day1 to 250.0), closedCycles)
        assertEquals(day2, rows[0].date)
        assertEquals(-4.0, rows[0].pnl!!, 0.0)
        assertEquals(0.0, rows[0].winRatePercent!!, 0.0)
        assertEquals(50.0, rows[1].winRatePercent!!, 0.0)
        assertEquals(250.0, rows[1].balance!!, 0.0)
        assertEquals(DailyPnlSource.BINANCE, rows[0].source)
        assertEquals(DailyPnlSource.MANUAL, rows[1].source)
        assertEquals(1, rows[0].tradeCount)
        assertEquals(2, rows[1].tradeCount)
    }

    @Test fun cumulativePnlRunsOldestToNewestInsideSelectedRange() {
        val rows = buildDailyPerformanceRows(
            listOf(
                ReconciledDailyPnl("2026-11-26", null, null, null, 10.0, DailyPnlSource.MANUAL, null),
                ReconciledDailyPnl("2026-11-27", null, null, null, -3.0, DailyPnlSource.BINANCE, null),
                ReconciledDailyPnl("2026-11-28", null, null, null, 5.0, DailyPnlSource.JOURNAL, null)
            ),
            emptyMap(), emptyList(), includedDates = setOf("2026-11-27", "2026-11-28")
        )
        assertEquals("2026-11-28", rows[0].date)
        assertEquals(2.0, rows[0].cumulativePnl!!, 0.0)
        assertEquals(-3.0, rows[1].cumulativePnl!!, 0.0)
        assertEquals(5.0, rows[0].pnl!!, 0.0)
        assertEquals(DailyPnlSource.JOURNAL, rows[0].source)
    }

    @Test fun expandedDetailsIncludeOnlyFullyObservedClosedCycles() {
        val date = dateMillis(2026, 11, 28)
        val complete = cycle(4.5, date, "ETHUSDT")
        val incomplete = cycle(8.0, date, "BTCUSDT").copy(firstObservedCycle = true)
        val open = cycle(2.0, date, "SOLUSDT").copy(unclosedQuantity = 0.5)
        val rows = buildDailyPerformanceRows(emptyList(), emptyMap(), listOf(complete, incomplete, open))
        assertEquals(1, rows.single().tradeDetails.size)
        assertEquals("ETHUSDT", rows.single().tradeDetails.single().symbol)
        assertEquals(4.5, rows.single().tradeDetails.single().realizedPnl, 0.0)
        assertEquals(2, rows.single().tradeDetails.single().fillCount)
    }

    @Test fun cycleOnlyDateIsIncludedWithoutInventingDailyPnlAndPeriodIsRespected() {
        val tradeDate = "2026-11-29"
        val cycle = cycle(5.0, dateMillis(2026, 11, 29))
        val rows = buildDailyPerformanceRows(emptyList(), emptyMap(), listOf(cycle), includedDates = setOf(tradeDate))
        assertEquals(1, rows.size)
        assertEquals(tradeDate, rows.single().date)
        assertNull(rows.single().pnl)
        assertNull(rows.single().cumulativePnl)
        assertEquals(100.0, rows.single().winRatePercent!!, 0.0)
        assertEquals(1, rows.single().tradeCount)
        assertEquals(0, buildDailyPerformanceRows(emptyList(), emptyMap(), listOf(cycle), includedDates = emptySet()).size)
    }

    @Test fun noBalanceOrPnlShowsMissingRatherThanInventedValues() {
        val day = "2026-11-28"
        val rows = buildDailyPerformanceRows(
            listOf(ReconciledDailyPnl(day, null, null, null, 0.0, DailyPnlSource.MANUAL, null)),
            emptyMap(), emptyList()
        )
        assertNull(rows.single().balance)
        assertNull(rows.single().winRatePercent)
        assertEquals(0, rows.single().tradeCount)
    }
}

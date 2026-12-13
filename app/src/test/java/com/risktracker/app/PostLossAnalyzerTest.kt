package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PostLossAnalyzerTest {
    private fun cycle(
        pnl: Double? = -12.0,
        direction: String = "LONG",
        entry: Double? = 100.0,
        exit: Double? = 98.0,
        start: Long = 1_000L,
        end: Long = 181_000L,
        fills: Int = 2,
        fees: Map<String, Double> = emptyMap(),
        open: Double = 0.0
    ) = BinancePositionCycle(
        key = "test-${direction}-$start",
        symbol = "BTCUSDT",
        market = "USDⓈ-M Futures",
        direction = direction,
        firstObservedCycle = false,
        startTime = start,
        endTime = end,
        openedQuantity = 1.0,
        closedQuantity = if (open > 0.0) 0.5 else 1.0,
        averageEntryPrice = entry,
        averageExitPrice = exit,
        realizedPnl = pnl,
        feeTotals = fees,
        fillCount = fills,
        unclosedQuantity = open,
        fills = emptyList()
    )

    @Test
    fun includesOnlyFullyClosedCyclesWithNegativeCompleteRealizedPnl() {
        val results = PostLossAnalyzer.analyze(listOf(
            cycle(pnl = -5.0),
            cycle(pnl = 3.0, start = 2_000L),
            cycle(pnl = null, start = 3_000L),
            cycle(pnl = -7.0, open = 0.2, start = 4_000L)
        ))
        assertEquals(1, results.size)
        assertEquals(-5.0, results.single().cycle.realizedPnl!!, 0.0)
    }

    @Test
    fun detectsAdverseLongAndShortPriceMovement() {
        val long = PostLossAnalyzer.analyze(listOf(cycle(direction = "LONG"))).single()
        val short = PostLossAnalyzer.analyze(listOf(
            cycle(direction = "SHORT", entry = 100.0, exit = 102.0)
        )).single()
        assertTrue(long.adversePriceMovePct!! < 0.0)
        assertTrue(short.adversePriceMovePct!! < 0.0)
    }

    @Test
    fun flagsFastHighFillAndStablecoinFeeCluesWithoutConvertingOtherAssets() {
        val result = PostLossAnalyzer.analyze(listOf(
            cycle(end = 241_000L, fills = 9, fees = mapOf("USDT" to 2.0, "BNB" to 8.0))
        )).single()
        assertTrue(result.clues.any { it.contains("Very short holding period") })
        assertTrue(result.clues.any { it.contains("High execution count") })
        assertEquals(2.0, result.stablecoinFees!!, 0.0)
        assertEquals(2.0 / 12.0 * 100.0, result.feeToLossPct!!, 1e-9)
    }
}

package com.risktracker.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class EarlyPumpScannerEngineTest {
    private fun candles(breakout: Boolean = false): List<MarketCandle> =
        (0 until 80).map { i ->
            val close = 100.0 + i * 0.012 + sin(i * 0.8) * 0.08
            val finalClose = if (i == 79 && breakout) 102.0 else close
            val open = if (i == 79) finalClose - 0.03 else close - 0.01
            val high = if (i == 79) maxOf(finalClose + 0.05, 101.5) else close + 0.25
            val low = close - 0.25
            val quote = if (i >= 76) 1_500_000.0 else 1_000_000.0
            MarketCandle(i * 900_000L,open,high,low,finalClose,quote/finalClose,
                (i+1)*900_000L-1,quote,(quote/finalClose)*0.62,quote*0.62)
        }

    private val context = EarlyPumpContext(
        quoteVolume24h = 25_000_000.0,
        spreadBps = 5.0,
        fundingRate = 0.0001,
        btcChange6hPct = 0.1,
        openInterestChangePct = 3.0,
        orderBookImbalance = 0.25
    )

    @Test fun scoresPreBreakoutAccumulationAndExplainsEvidence() {
        val signal = EarlyPumpScannerEngine.analyze("TESTUSDT",candles(),context,
            EarlyPumpConfig(minimumScore=0))!!
        assertTrue(signal.score in 0..100)
        assertEquals(signal.score,signal.breakdown.total)
        assertTrue(signal.reasons.any { it.contains("taker-buy") })
        assertTrue(signal.price < signal.resistance)
    }

    @Test fun excludesCompletedBreakoutsAndLatePriceChases() {
        assertNull(EarlyPumpScannerEngine.analyze("TESTUSDT",candles(breakout=true),context,
            EarlyPumpConfig(minimumScore=0)))
    }

    @Test fun liquidityAndKnownWideSpreadRemainHardExclusions() {
        assertNull(EarlyPumpScannerEngine.analyze("TESTUSDT",candles(),
            context.copy(quoteVolume24h=100_000.0),EarlyPumpConfig(minimumScore=0)))
        assertNull(EarlyPumpScannerEngine.analyze("TESTUSDT",candles(),
            context.copy(spreadBps=50.0),EarlyPumpConfig(minimumScore=0)))
    }

    @Test fun missingOrderBookAndOiNeverReceivePoints() {
        val signal = EarlyPumpScannerEngine.analyze("TESTUSDT",candles(),
            context.copy(orderBookImbalance=null,openInterestChangePct=null),EarlyPumpConfig(minimumScore=0))!!
        assertEquals(0,signal.breakdown.orderBook)
        assertEquals(0,signal.breakdown.openInterest)
        assertTrue(signal.riskFlags.any { it.contains("Order-book") })
        assertTrue(signal.riskFlags.any { it.contains("open-interest", ignoreCase = true) })
    }
}

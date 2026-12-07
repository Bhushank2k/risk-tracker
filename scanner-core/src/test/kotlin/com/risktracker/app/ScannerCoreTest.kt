package com.risktracker.app

import org.junit.Assert.*
import org.junit.Test

class ScannerCoreTest {
    @Test fun fundingMustBePresentAndNotAdverse() {
        assertTrue(isFundingDataAcceptable("LONG", 0.0001))
        assertTrue(isFundingDataAcceptable("SHORT", -0.0001))
        assertFalse(isFundingDataAcceptable("LONG", null))
        assertFalse(isFundingDataAcceptable("SHORT", null))
        assertFalse(isFundingDataAcceptable("LONG", 0.0011))
        assertFalse(isFundingDataAcceptable("SHORT", -0.0011))
    }

    @Test fun liquidityRequiresFreshCompleteTwoSidedInputs() {
        assertTrue(isTradeIdeaLiquidityAcceptable("LONG", 5.0, 0.2, 20_000.0, 18_000.0))
        assertFalse(isTradeIdeaLiquidityAcceptable("LONG", null, 0.2, 20_000.0, 18_000.0))
        assertFalse(isTradeIdeaLiquidityAcceptable("LONG", 5.0, null, 20_000.0, 18_000.0))
        assertFalse(isTradeIdeaLiquidityAcceptable("LONG", 5.0, 0.2, 14_999.0, 18_000.0))
        assertFalse(isTradeIdeaLiquidityAcceptable("SHORT", 5.0, 0.2, 20_000.0, 18_000.0))
    }

    @Test fun scoringIsBoundedAndTransparent() {
        val score = confluenceScore(true, true, true, 1.5, true, true, false, true, btcContextAvailable = true)
        assertEquals(100, score)
        assertEquals(97, confluenceScore(true, true, true, 1.5, true, true, true, true, btcContextAvailable = true))
        assertEquals(2, confluenceScore(false, false, false, Double.NaN, false, false, true, false, adxConfirmed = false, btcContextAvailable = true))
    }

    @Test fun fundingContextIsAdvisoryAndAllConfiguredHorizonsAreSupported() {
        assertTrue(isConfluenceReady(true, true, true, false, true, true, true, true, true, 100))
        assertTrue(isTradeIdeaHorizonSupported("Scalp"))
        assertTrue(isTradeIdeaHorizonSupported("Intraday"))
        assertTrue(isTradeIdeaHorizonSupported("Swing"))
        assertFalse(isTradeIdeaHorizonSupported("Unknown"))
    }


    @Test fun balancedExecutionVolumeThresholdsAreLessRestrictiveButNotZero() {
        assertEquals(1.20, confluenceExecutionVolumeThreshold("Breakout + retest"), 0.0001)
        assertEquals(0.90, confluenceExecutionVolumeThreshold("Trend pullback"), 0.0001)
    }

    @Test fun balancedPullbackVolumeAllowsNearBaselineParticipation() {
        assertTrue(confluencePullbackVolumeConfirmed(95.0, 92.0, 100.0))
        assertFalse(confluencePullbackVolumeConfirmed(120.0, 110.0, 100.0))
        assertFalse(confluencePullbackVolumeConfirmed(80.0, 80.0, 100.0))
    }


    @Test fun confluenceMomentumDiscoveryCreatesWatchWithoutIndicatorConfluence() {
        val now = 1_800_000_000_000L
        val candles = (0..6).map { i ->
            val close = 100.0 + i * (2.5 / 6.0)
            val open = if (i == 0) 100.0 else 100.0 + (i - 1) * (2.5 / 6.0)
            V2Candle(maxOf(open, close) * 1.001, minOf(open, close) * 0.999, close, 100.0, now - (6 - i) * 15 * 60_000L, open)
        }
        val watch = ConfluenceScannerV4.marketMomentumWatch(
            candles, emptyList(), V2Microstructure(null, null, null, null),
            8_000_000.0, "Intraday", now + 10_000L
        )!!
        assertEquals("LONG", watch.side)
        assertEquals("Market Momentum Watch", watch.setup)
        assertFalse(watch.entryTriggered)
        assertEquals(TradeIdeaSignalTier.WATCH, watch.signalTier)
        assertTrue(watch.warning.contains("WATCH ONLY"))
    }

    @Test fun confluenceMomentumDiscoveryKeepsKnownUnsafeConditionsAvoid() {
        val now = 1_800_000_000_000L
        val candles = (0..6).map { i ->
            val close = 100.0 + i * (3.0 / 6.0)
            val open = if (i == 0) 100.0 else 100.0 + (i - 1) * (3.0 / 6.0)
            V2Candle(maxOf(open, close) * 1.001, minOf(open, close) * 0.999, close, 100.0, now - (6 - i) * 15 * 60_000L, open)
        }
        val watch = ConfluenceScannerV4.marketMomentumWatch(
            candles, emptyList(), V2Microstructure(25.0, 0.1, null, null),
            8_000_000.0, "Intraday", now + 10_000L
        )!!
        assertEquals(TradeIdeaSignalTier.AVOID, watch.signalTier)
        assertTrue(watch.warning.contains("AVOID"))
    }

    @Test fun balancedReadyScoreFloorIsSeventy() {
        assertTrue(isConfluenceReady(true, true, true, true, true, true, true, true, true, 70))
        assertFalse(isConfluenceReady(true, true, true, true, true, true, true, true, true, 69))
    }

    @Test fun riskCodesBlockInvalidPlans() {
        assertTrue(isTradeIdeaRiskValid("LONG", 100.0, 98.0, 104.0, 106.0,
            setOf(TradeIdeaRiskCode.FUNDING_DATA_UNAVAILABLE)))
        assertFalse(isTradeIdeaRiskValid("LONG", 100.0, 98.0, 104.0, 106.0,
            setOf(TradeIdeaRiskCode.LOW_LIQUIDITY)))
        assertTrue(isTradeIdeaRiskValid("LONG", 100.0, 98.0, 104.0, 106.0, emptySet()))
        assertFalse(isTradeIdeaRiskValid("LONG", 100.0, 98.0, 103.9, 106.0, emptySet()))
    }
}

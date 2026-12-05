package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScanPolicyTest {
    @Test fun priorityPrefersMovementAndLiquidityWithoutFilteringMarkets() {
        val active = quickScanMarketPriority(4.0, 8.0, 20_000_000.0)
        val quiet = quickScanMarketPriority(1.0, 1.0, 3_000_000.0)
        assertTrue(active > quiet)
        assertTrue(quickScanMarketPriority(0.5, 0.0, 2_000_000.0).isFinite())
    }

    @Test fun invalidTickerMetricsAreRankedLast() {
        assertEquals(
            Double.NEGATIVE_INFINITY,
            quickScanMarketPriority(Double.NaN, 2.0, 5_000_000.0),
            0.0
        )
        assertEquals(
            Double.NEGATIVE_INFINITY,
            quickScanMarketPriority(1.0, Double.POSITIVE_INFINITY, 5_000_000.0),
            0.0
        )
    }

    @Test fun boundedConcurrencyAndDepthBatchStayWithinStreamCapacity() {
        assertEquals(8, QUICK_SCAN_DEEP_SCAN_CONCURRENCY)
        assertEquals(8, QUICK_SCAN_CANDLE_FETCH_CONCURRENCY)
        assertEquals(80L, QUICK_SCAN_CANDLE_REQUEST_INTERVAL_MS)
        assertEquals(100, QUICK_SCAN_DEEP_MARKET_LIMIT)
        assertEquals(150, QUICK_SCAN_DEPTH_BATCH_SIZE)
        assertTrue(QUICK_SCAN_DEEP_SCAN_CONCURRENCY <= QUICK_SCAN_CANDLE_FETCH_CONCURRENCY)
        assertTrue(QUICK_SCAN_DEEP_SCAN_CONCURRENCY <= QUICK_SCAN_DEPTH_BATCH_SIZE)
    }

    @Test fun timeframeCacheRefreshIntervalsPrioritizeFastAndReuseSlowFeeds() {
        assertEquals(45_000L, quickScanCandleCacheTtlMs("1m"))
        assertEquals(90_000L, quickScanCandleCacheTtlMs("5m"))
        assertEquals(180_000L, quickScanCandleCacheTtlMs("15m"))
        assertEquals(900_000L, quickScanCandleCacheTtlMs("1h"))
        assertEquals(3_600_000L, quickScanCandleCacheTtlMs("4h"))
        assertEquals(21_600_000L, quickScanCandleCacheTtlMs("1d"))
    }

    @Test fun unknownTimeframeUsesConservativeFastRefresh() {
        assertEquals(45_000L, quickScanCandleCacheTtlMs("unknown"))
    }

    @Test fun shortlistRanksBulkTickerCandidatesAndAlwaysKeepsBtcBenchmark() {
        val tickers = listOf(
            ScanTicker("BTCUSDT", 100_000_000.0, 0.2, 60_000.0, 0.5),
            ScanTicker("QUIETUSDT", 1_000_000.0, 0.1, 1.0, 0.2),
            ScanTicker("FASTUSDT", 20_000_000.0, 12.0, 2.0, 8.0),
            ScanTicker("MOVERUSDT", 10_000_000.0, -8.0, 3.0, 6.0)
        )

        val shortlist = quickScanShortlist(tickers, 2)

        assertEquals(2, shortlist.size)
        assertTrue(shortlist.any { it.symbol == "BTCUSDT" })
        assertTrue(shortlist.any { it.symbol == "FASTUSDT" })
    }

    @Test fun shortlistReservesSlotsForBothUpAndDownMovers() {
        val tickers = listOf(
            ScanTicker("BTCUSDT", 100_000_000.0, 0.2, 60_000.0, 0.5),
            ScanTicker("UP1USDT", 20_000_000.0, 12.0, 2.0, 8.0),
            ScanTicker("UP2USDT", 18_000_000.0, 8.0, 2.0, 6.0),
            ScanTicker("DOWN1USDT", 10_000_000.0, -9.0, 3.0, 6.0),
            ScanTicker("DOWN2USDT", 8_000_000.0, -5.0, 3.0, 4.0),
            ScanTicker("QUIETUSDT", 2_000_000.0, 0.2, 1.0, 0.2)
        )
        val selected = quickScanShortlist(tickers, 5)
        assertTrue(selected.any { it.changePct >= QUICK_SCAN_MOVER_CHANGE_THRESHOLD_PCT })
        assertTrue(selected.any { it.changePct <= -QUICK_SCAN_MOVER_CHANGE_THRESHOLD_PCT })
    }

    @Test fun rawDailyMoversBecomeWatchOnlyRowsWithDirection() {
        val micro = MarketMicrostructure(5.0, 0.1, 0.0001, null, 20_000.0, 20_000.0)
        val up = buildMarketMoverWatchIdea(ScanTicker("UPUSDT", 8_000_000.0, 7.0, 2.0, 4.0), micro)!!
        val down = buildMarketMoverWatchIdea(ScanTicker("DOWNUSDT", 8_000_000.0, -6.0, 2.0, 4.0), micro)!!
        assertEquals("LONG", up.side)
        assertEquals("SHORT", down.side)
        assertFalse(up.entryTriggered)
        assertFalse(down.entryTriggered)
        assertEquals(TradeIdeaSignalTier.WATCH, evaluateTradeIdeaEligibility(up, snapshotAgeMs = 0L).tier)
        assertEquals(TradeIdeaSignalTier.WATCH, evaluateTradeIdeaEligibility(down, snapshotAgeMs = 0L).tier)
        assertTrue(up.warning.contains("WATCH ONLY"))
    }

    @Test fun smallMoveAndLowLiquidityDoNotCreateMoverWatchRows() {
        val micro = MarketMicrostructure(null, null, null, null)
        assertTrue(buildMarketMoverWatchIdea(ScanTicker("SMALLUSDT", 8_000_000.0, 2.0, 2.0, 1.0), micro) == null)
        assertTrue(buildMarketMoverWatchIdea(ScanTicker("THINUSDT", 500_000.0, 8.0, 2.0, 4.0), micro) == null)
    }

    @Test fun shortlistDoesNotDiscardMarketsWhenUniverseFitsLimit() {
        val tickers = listOf(
            ScanTicker("BTCUSDT", 10.0, 1.0, 1.0, 1.0),
            ScanTicker("ETHUSDT", 20.0, 2.0, 2.0, 2.0)
        )
        assertEquals(2, quickScanShortlist(tickers, QUICK_SCAN_DEEP_MARKET_LIMIT).size)
    }

    @Test fun shortlistHandlesEmptyAndZeroLimitInputs() {
        assertTrue(quickScanShortlist(emptyList(), 100).isEmpty())
        assertTrue(quickScanShortlist(listOf(ScanTicker("BTCUSDT", 1.0, 1.0, 1.0, 1.0)), 0).isEmpty())
    }

    @Test fun quickSetupTopModeUsesFiftyMostLiquidMarkets() {
        assertEquals(QUICK_SETUP_TOP_MARKET_LIMIT, quickSetupMarketLimit("top"))
    }

    @Test fun fullUniverseModeDoesNotLimitMarketCount() {
        assertTrue(quickSetupMarketLimit("all") == null)
    }

    @Test fun fullUniverseIsTheDefaultAndUnknownMode() {
        assertTrue(quickSetupMarketLimit("unknown") == null)
        assertTrue(quickSetupMarketLimit("") == null)
    }
}

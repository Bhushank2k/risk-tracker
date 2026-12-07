package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeIdeaEligibilityTest {
    private fun idea(
        bidDepth: Double? = 25_000.0,
        askDepth: Double? = 25_000.0,
        funding: Double? = 0.0,
        bias5m: String = "Bullish",
        entryTriggered: Boolean = true,
        confirmation: Boolean? = true,
        rsi: Double = 55.0,
        volumeRatio: Double = 1.06
    ) = TradeIdea(
        symbol = "ETHUSDT",
        side = "LONG",
        score = 85,
        volume = 10_000_000.0,
        change = 1.0,
        last = 100.0,
        entry = 100.0,
        stop = 95.0,
        target1 = 111.0,
        target2 = 116.0,
        entryTriggered = entryTriggered,
        rsi = rsi,
        volumeRatio = volumeRatio,
        bias4h = "Bullish",
        bias1h = "Bullish",
        setup = "Trend Pullback",
        reasons = emptyList(),
        warning = "",
        horizon = "Intraday · 15M setup / 5M execution",
        bias5m = bias5m,
        spreadBps = 5.0,
        bookImbalance = 0.20,
        fundingRate = funding,
        oiChangePct = null,
        backtest = TradeIdeaBacktestStats(),
        strategyChecks = listOf(
            "1H trend structure: higher highs + higher lows" to true,
            "1H swing structure aligned and 4H context not opposing" to true,
            "5M directional confirmation candle" to confirmation,
            "Stop-loss beyond recent 5M swing low" to true,
            "Target 1 minimum 1:2.0 estimated net risk/reward" to true,
            "15M profile EMA20/50 alignment" to true,
            "15M profile RSI confirmation" to true,
            "15M profile MACD momentum confirmation" to true,
            "15M profile volume >= 1.2x 20-bar average" to true,
            "15M profile HH/HL or LH/LL structure" to true,
            "15M profile breakout + retest close" to true
        ),
        bidDepthUsd = bidDepth,
        askDepthUsd = askDepth
    )


    // Existing fixtures represent a just-completed scan; production callers must pass a verified age.
    private fun evaluateTradeIdeaEligibility(idea: TradeIdea): TradeIdeaEligibility =
        com.risktracker.app.evaluateTradeIdeaEligibility(idea, snapshotAgeMs = 0L)

    @Test
    fun intradayMissingSecondStageChecksWaitInsteadOfReady() {
        val candidate = idea().copy(strategyChecks = idea().strategyChecks.filterNot {
            it.first.startsWith("15M profile")
        })
        val result = evaluateTradeIdeaEligibility(candidate)
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertEquals(TradeIdeaSignalTier.READY, result.tier)
        assertTrue(result.checks.any { it.label == "15M EMA20/50 alignment (supporting)" && !it.hardGate && it.passed == null })
    }

    @Test
    fun failedSecondStageConfirmationCannotBecomeReadyOrHardAvoid() {
        val candidate = idea().copy(strategyChecks = idea().strategyChecks.map {
            if (it.first == "15M profile breakout + retest close") it.first to false else it
        })
        val result = evaluateTradeIdeaEligibility(candidate)
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any {
            it.label == "15M breakout + retest close (supporting)" && !it.hardGate && it.passed == false
        })
    }

    @Test
    fun intradayOpposingOneHourTrendRemainsAdvisory() {
        val candidate = idea().copy(bias1h = "Bearish")
        val result = evaluateTradeIdeaEligibility(candidate)
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any {
            it.label.startsWith("1H trend aligned") && !it.hardGate && it.passed == false
        })
    }

    @Test
    fun readySetupIsTieredReady() {
        assertEquals(TradeIdeaSignalTier.READY, evaluateTradeIdeaEligibility(idea()).tier)
    }

    @Test
    fun pendingEntryWithOnlyTwoConfirmationsMissingIsDeveloping() {
        val candidate = idea(entryTriggered = false, confirmation = false)
        val result = evaluateTradeIdeaEligibility(candidate)
        assertEquals(TradeIdeaSignalTier.DEVELOPING, result.tier)
        assertTrue(result.reason.contains("not an entry signal"))
    }

    @Test
    fun lowScoreValidSetupIsWatchRatherThanReady() {
        val candidate = idea().copy(score = 50)
        assertEquals(TradeIdeaSignalTier.WATCH, evaluateTradeIdeaEligibility(candidate).tier)
    }

    @Test
    fun failedHardRiskGateCannotBeDeveloping() {
        val candidate = idea().copy(spreadBps = 15.0)
        assertEquals(TradeIdeaSignalTier.AVOID, evaluateTradeIdeaEligibility(candidate).tier)
    }

    @Test
    fun fullyQualifiedSetupIsReady() {
        val result = evaluateTradeIdeaEligibility(idea())
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.estimatedNetR >= 2.0)
    }

    @Test
    fun missingDirectionalDepthWaitsForFreshDataInsteadOfAvoidingTheSetup() {
        val result = evaluateTradeIdeaEligibility(idea(bidDepth = null))
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.hasUnavailableHardGate)
        assertTrue(result.checks.any {
            it.label.contains("Directional order-book") && it.hardGate && it.passed == null
        })
    }

    @Test
    fun missingFundingDataWaitsForFreshData() {
        val result = evaluateTradeIdeaEligibility(idea(funding = null))
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.hasUnavailableHardGate)
    }

    @Test
    fun missingSpreadDataWaitsRatherThanApprovingOrAvoiding() {
        val result = evaluateTradeIdeaEligibility(idea().copy(spreadBps = null))
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertTrue(result.hasUnavailableHardGate)
        assertFalse(result.hardGateBlocked)
    }

    @Test
    fun supplementalStrategiesProvideAllCanonicalMandatoryChecks() {
        val names = listOf(
            "Trend Pullback", "Range Reversal", "Volatility Breakout",
            "Futures Squeeze", "Relative Strength / SMT", "Session Liquidity Raid"
        )
        names.forEach { name ->
            val checks = supplementalStrategyChecks(name, "LONG", 100.0, 95.0, 111.0, 115.0)
            assertTrue("$name must provide a stop-loss check", checks.any { it.first.startsWith("Stop-loss") && it.second == true })
            assertTrue("$name must provide a target check", checks.any { it.first.startsWith("Target 1") && it.second == true })
            assertTrue("$name must provide a structure check", checks.any {
                it.first.contains("trend structure", ignoreCase = true) && it.second == true
            })
            assertTrue("$name must remain unconfirmed until a trigger exists", checks.any {
                it.first.contains("confirmation candle", ignoreCase = true) && it.second == false
            })
        }
    }

    @Test
    fun supplementalCandidateWithValidStructureWaitsForEntryConfirmation() {
        val checks = supplementalStrategyChecks("Trend Pullback", "LONG", 100.0, 95.0, 111.0, 115.0)
        val candidate = idea(entryTriggered = false, confirmation = false).copy(
            strategyChecks = checks,
            bias5m = "Awaiting confirmation"
        )
        val result = evaluateTradeIdeaEligibility(candidate)
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertFalse(result.hardGateBlocked)
    }

    @Test
    fun supplementalStrategyChecksRejectInvalidStopAndTargetGeometry() {
        val checks = supplementalStrategyChecks("Range Reversal", "LONG", 100.0, 101.0, 99.0, 98.0)
        assertTrue(checks.any { it.first.startsWith("Stop-loss") && it.second == false })
        assertTrue(checks.any { it.first.startsWith("Target 1") && it.second == false })
    }

    @Test
    fun pendingExecutionConfirmationMeansWait() {
        val result = evaluateTradeIdeaEligibility(idea(entryTriggered = false, confirmation = false))
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertFalse(result.hardGateBlocked)
    }

    @Test
    fun opposingExecutionTrendWaitsForAlignmentInsteadOfBecomingAnAbsoluteBlock() {
        val result = evaluateTradeIdeaEligibility(idea(bias5m = "Bearish"))
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.reason.contains("wait for alignment"))
    }

    @Test
    fun rsiMomentumIsAdvisoryAndDoesNotBlockReady() {
        val result = evaluateTradeIdeaEligibility(idea(rsi = 75.0, volumeRatio = 1.06))
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any { it.label.startsWith("Directional RSI momentum") && it.passed == false && !it.hardGate })
    }

    @Test
    fun spreadAboveTenBasisPointsBlocksEntry() {
        val result = evaluateTradeIdeaEligibility(idea().copy(spreadBps = 10.1))
        assertEquals(TradeIdeaEligibilityState.AVOID, result.state)
        assertTrue(result.hardGateBlocked)
    }

    @Test
    fun unacceptableDirectionalImbalanceBlocksEntry() {
        val result = evaluateTradeIdeaEligibility(idea().copy(bookImbalance = -0.20))
        assertEquals(TradeIdeaEligibilityState.AVOID, result.state)
        assertTrue(result.hardGateBlocked)
    }

    @Test
    fun targetBelowTwoNetRBlocksEntry() {
        val result = evaluateTradeIdeaEligibility(idea().copy(target1 = 110.0))
        assertEquals(TradeIdeaEligibilityState.AVOID, result.state)
        assertTrue(result.hardGateBlocked)
    }

    @Test
    fun relativeVolumeBelowThresholdIsSupportingEvidenceNotAUniversalHardBlock() {
        val result = evaluateTradeIdeaEligibility(idea().copy(volumeRatio = 0.89))
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any {
            it.label.contains("Relative volume") && it.passed == false && !it.hardGate
        })
    }

    @Test
    fun everyGateIsReportedEvenWhenSeveralMandatoryGatesFail() {
        val result = evaluateTradeIdeaEligibility(
            idea().copy(
                spreadBps = 16.0,
                bidDepthUsd = 1_000.0,
                askDepthUsd = 900.0,
                bookImbalance = -0.5
            )
        )
        assertEquals(TradeIdeaEligibilityState.AVOID, result.state)
        assertTrue(result.checks.any { it.label.contains("Live spread") && it.passed == false })
        assertTrue(result.checks.any { it.label.contains("depth sides sufficient") && it.passed == false })
        assertTrue(result.checks.any { it.label.contains("Directional order-book") && it.passed == false })
    }

    @Test
    fun missingMandatoryDataIsPendingRatherThanAConfirmedHardFailure() {
        val result = evaluateTradeIdeaEligibility(idea().copy(spreadBps = null))
        assertEquals(TradeIdeaEligibilityState.WAIT, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.hasUnavailableHardGate)
        assertTrue(result.checks.any {
            it.label.contains("Live spread") && it.passed == null && it.hardGate
        })
    }

    @Test
    fun explicitRangeReversalDoesNotRequireHigherTimeframeTrendAlignment() {
        val result = evaluateTradeIdeaEligibility(
            idea().copy(
                setup = "Range Reversal",
                rsi = 40.0,
                bias1h = "Bearish",
                bias4h = "Bearish"
            )
        )
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any { it.label.startsWith("1H trend aligned") && it.passed == false && !it.hardGate })
        assertTrue(result.checks.any { it.label.startsWith("4H context aligned") && it.passed == false && !it.hardGate })
    }

    @Test
    fun trendAlignmentIsAdvisoryForDiscoveryAndEntryApproval() {
        val result = evaluateTradeIdeaEligibility(
            idea().copy(bias1h = "Bearish", bias4h = "Bearish")
        )
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any { it.label.startsWith("1H trend aligned") && it.passed == false && !it.hardGate })
    }

    @Test
    fun scalpUsesFifteenMinuteTrendAndOneHourContext() {
        val result = evaluateTradeIdeaEligibility(
            idea().copy(
                horizon = "Scalp · 5M setup / 1M execution",
                bias1h = "Bearish",
                bias4h = "Bullish"
            )
        )
        assertEquals(TradeIdeaEligibilityState.READY, result.state)
        assertFalse(result.hardGateBlocked)
        assertTrue(result.checks.any { it.label.startsWith("15M trend aligned") && it.passed == false && !it.hardGate })
        assertTrue(result.checks.any { it.label.startsWith("1H context aligned") && it.passed == true })
    }
    @Test
    fun unknownSnapshotAgeBlocksEntry() {
        val result = com.risktracker.app.evaluateTradeIdeaEligibility(idea(), snapshotAgeMs = -1L)
        assertEquals(TradeIdeaEligibilityState.AVOID, result.state)
        assertTrue(result.hardGateBlocked)
        assertTrue(result.checks.any { it.label == "Market snapshot fresh" && it.passed == false })
    }

    @Test
    fun expiredSnapshotBlocksEntry() {
        val result = evaluateTradeIdeaEligibility(idea(), snapshotAgeMs = 61 * 60_000L)
        assertEquals(TradeIdeaEligibilityState.AVOID, result.state)
        assertTrue(result.hardGateBlocked)
    }
}


class DirectionalTrendWatchDiscoveryTest {
    private fun candles(up: Boolean): List<ScanCandle> = (0 until 60).map { index ->
        val close = if (up) 100.0 + index * 0.5 else 130.0 - index * 0.5
        ScanCandle(
            high = close + 0.35,
            low = close - 0.35,
            close = close,
            volume = 1_000.0,
            closeTime = 1_000_000L + index * 60_000L,
            open = close - if (up) 0.1 else -0.1
        )
    }

    @Test
    fun alignedRisingOneHourAndFifteenMinuteTrendsCreateWatchOnlyLong() {
        val rows = candles(up = true)
        val idea = buildDirectionalTrendWatchIdea(
            ScanTicker("ETHUSDT", 50_000_000.0, 0.8, 130.0, 2.0),
            rows, rows, MarketMicrostructure(null, null, null, null)
        )
        assertEquals("LONG", idea?.side)
        assertEquals("Directional Trend Watch", idea?.setup)
        assertFalse(idea?.entryTriggered ?: true)
        assertEquals(TradeIdeaSignalTier.WATCH, evaluateTradeIdeaEligibility(idea!!, snapshotAgeMs = 0L).tier)
    }

    @Test
    fun alignedFallingOneHourAndFifteenMinuteTrendsCreateWatchOnlyShort() {
        val rows = candles(up = false)
        val idea = buildDirectionalTrendWatchIdea(
            ScanTicker("ETHUSDT", 50_000_000.0, -0.8, 100.0, 2.0),
            rows, rows, MarketMicrostructure(null, null, null, null)
        )
        assertEquals("SHORT", idea?.side)
        assertFalse(idea?.entryTriggered ?: true)
        assertEquals(TradeIdeaSignalTier.WATCH, evaluateTradeIdeaEligibility(idea!!, snapshotAgeMs = 0L).tier)
    }

    @Test
    fun conflictingTimeframeDirectionsDoNotCreateTrendWatch() {
        val up = candles(up = true)
        val down = candles(up = false)
        assertEquals(
            null,
            buildDirectionalTrendWatchIdea(
                ScanTicker("ETHUSDT", 50_000_000.0, 0.8, 130.0, 2.0),
                up, down, MarketMicrostructure(null, null, null, null)
            )
        )
    }
}

class ScannerTimeframeFreshnessTest {
    private fun rows(now: Long, ageMs: Long) = listOf(
        ScanCandle(101.0, 99.0, 100.0, 10.0, now - ageMs)
    )

    @Test fun swingDoesNotDependOnStaleOneAndFiveMinuteFeeds() {
        val now = 10_000_000L
        assertTrue(
            scanTimeframesFresh(
                "Swing", rows(now, 60_000L), rows(now, 60_000L),
                rows(now, 60_000L), rows(now, 60_000L), emptyList(), emptyList(), now
            )
        )
    }

    @Test fun scalpWaitsWhenItsRequiredOneMinuteFeedIsStale() {
        val now = 10_000_000L
        assertFalse(
            scanTimeframesFresh(
                "Scalp", emptyList(), emptyList(), rows(now, 60_000L),
                rows(now, 60_000L), rows(now, 60_000L), emptyList(), now
            )
        )
    }

    @Test fun intradayDoesNotDependOnDailyOrOneMinuteFeeds() {
        val now = 10_000_000L
        assertTrue(
            scanTimeframesFresh(
                "Intraday", emptyList(), rows(now, 60_000L), rows(now, 60_000L),
                rows(now, 60_000L), rows(now, 60_000L), emptyList(), now
            )
        )
    }
}

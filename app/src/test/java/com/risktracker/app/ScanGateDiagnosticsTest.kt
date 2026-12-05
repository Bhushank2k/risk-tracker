package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanGateDiagnosticsTest {
    private fun idea(codes: Set<TradeIdeaRiskCode>) = TradeIdea(
        symbol = "BTCUSDT", side = "LONG", score = 70, volume = 1.0, change = 0.0,
        last = 100.0, entry = 100.0, stop = 95.0, target1 = 110.0, target2 = 115.0,
        entryTriggered = false, rsi = 50.0, volumeRatio = 1.0, bias4h = "Bullish",
        bias1h = "Bullish", setup = "Trend pullback", reasons = emptyList(),
        warning = "test", horizon = "Intraday", bias5m = "Mixed", spreadBps = null,
        bookImbalance = null, fundingRate = null, oiChangePct = null,
        backtest = TradeIdeaBacktestStats(), riskCodes = codes,
        strategyChecks = listOf("Target 1 strategy validation" to false)
    )

    @Test
    fun countsRiskCodesAndHardCheckFailures() {
        val diagnostics = ScanGateDiagnostics().record(
            listOf(
                idea(setOf(TradeIdeaRiskCode.LOW_LIQUIDITY, TradeIdeaRiskCode.FUNDING_DATA_UNAVAILABLE)),
                idea(setOf(TradeIdeaRiskCode.LOW_LIQUIDITY, TradeIdeaRiskCode.COSTS_NOT_INCLUDED)),
                idea(emptySet())
            )
        )
        assertEquals(3, diagnostics.evaluatedPlans)
        assertEquals(2, diagnostics.blockedPlans)
        assertEquals(2, diagnostics.gateHits[TradeIdeaRiskCode.LOW_LIQUIDITY])
        assertEquals(1, diagnostics.gateHits[TradeIdeaRiskCode.FUNDING_DATA_UNAVAILABLE])
        assertTrue(diagnostics.failedChecks.containsKey("Target 1 strategy validation"))
        assertTrue(diagnostics.topGateSummary().contains("failed hard gates"))
    }

    @Test
    fun countsMissingHardGateDataAndMarketOutcomes() {
        val diagnostics = ScanGateDiagnostics()
            .record(listOf(idea(emptySet())))
            .recordNoSetupMarket()
            .recordDataFailure()
        assertTrue(diagnostics.unavailableHardChecks.isNotEmpty())
        assertTrue(diagnostics.topGateSummary().contains("no technical setup formed: 1 markets"))
        assertTrue(diagnostics.topGateSummary().contains("market-data errors: 1"))
    }

    @Test
    fun advisoryOnlyCodesDoNotCountAsBlocked() {
        val diagnostics = ScanGateDiagnostics().record(
            listOf(idea(setOf(TradeIdeaRiskCode.COSTS_NOT_INCLUDED, TradeIdeaRiskCode.WAITING_FOR_ENTRY_CONFIRMATION)))
        )
        assertEquals(1, diagnostics.evaluatedPlans)
        assertEquals(0, diagnostics.blockedPlans)
        assertTrue(diagnostics.topGateSummary().contains("failed hard gates"))
    }

    @Test
    fun defaultSummaryIncludesMoreThanThreeGateReasons() {
        val diagnostics = ScanGateDiagnostics(
            evaluatedPlans = 8,
            failedChecks = linkedMapOf(
                "Spread" to 8,
                "Depth" to 7,
                "Funding" to 6,
                "Stop geometry" to 5
            )
        )
        val summary = diagnostics.topGateSummary()
        assertTrue(summary.contains("evaluated plans: 8"))
        assertTrue(summary.contains("Stop geometry: 5"))
        assertTrue(summary.contains("count per plan"))
    }

    @Test
    fun emptyInputDoesNotChangeCounts() {
        val initial = ScanGateDiagnostics().record(listOf(idea(setOf(TradeIdeaRiskCode.INVALID_STOP))))
        assertEquals(initial, initial.record(emptyList()))
    }
}

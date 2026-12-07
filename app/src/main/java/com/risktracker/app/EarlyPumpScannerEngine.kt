package com.risktracker.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class EarlyPumpStage { ACCUMULATING, PRE_BREAKOUT, DEVELOPING }
data class EarlyPumpConfig(
    val minimumQuoteVolumeUsd: Double = 5_000_000.0,
    val maximumSpreadBps: Double = 20.0,
    val minimumScore: Int = 55,
    val lookbackBars: Int = 24,
    val volumeLookbackBars: Int = 20
)
data class EarlyPumpContext(
    val quoteVolume24h: Double,
    val spreadBps: Double?,
    val fundingRate: Double?,
    val btcChange24hPct: Double?,
    val openInterestChangePct: Double?,
    val orderBookImbalance: Double?
)
data class EarlyPumpBreakdown(
    val takerAccumulation: Int,
    val relativeVolume: Int,
    val compression: Int,
    val orderBook: Int,
    val higherLows: Int,
    val momentum: Int,
    val openInterest: Int,
    val relativeStrength: Int
) { val total: Int get() = takerAccumulation + relativeVolume + compression + orderBook + higherLows + momentum + openInterest + relativeStrength }
data class EarlyPumpSignal(
    val symbol: String,
    val score: Int,
    val stage: EarlyPumpStage,
    val price: Double,
    val resistance: Double,
    val invalidation: Double,
    val quoteVolume24h: Double,
    val spreadBps: Double?,
    val fundingRate: Double?,
    val openInterestChangePct: Double?,
    val breakdown: EarlyPumpBreakdown,
    val riskFlags: List<String>,
    val reasons: List<String>,
    val candleCloseTime: Long
)

object EarlyPumpScannerEngine {
    fun analyze(
        symbol: String,
        candles: List<MarketCandle>,
        context: EarlyPumpContext,
        config: EarlyPumpConfig = EarlyPumpConfig()
    ): EarlyPumpSignal? {
        if (!symbol.matches(Regex("[A-Z0-9]{5,20}"))) return null
        val rows = candles.filter { c ->
            listOf(c.open,c.high,c.low,c.close,c.volume,c.quoteVolume,c.takerBuyBaseVolume,c.takerBuyQuoteVolume).all { it.isFinite() } &&
                c.open > 0.0 && c.low > 0.0 && c.close > 0.0 && c.high >= max(c.open,c.close) &&
                c.low <= min(c.open,c.close) && c.volume > 0.0 && c.quoteVolume > 0.0 &&
                c.takerBuyBaseVolume in 0.0..c.volume && c.takerBuyQuoteVolume in 0.0..c.quoteVolume
        }
        val need = max(config.lookbackBars, config.volumeLookbackBars) + 15
        if (rows.size < need) return null
        if (!context.quoteVolume24h.isFinite() || context.quoteVolume24h < config.minimumQuoteVolumeUsd) return null
        val spread = context.spreadBps
        if (spread != null && (!spread.isFinite() || spread < 0.0 || spread > config.maximumSpreadBps)) return null

        val last = rows.last()
        val prior = rows.dropLast(1)
        val base = prior.takeLast(config.lookbackBars)
        val high = base.maxOf { it.high }
        val low = base.minOf { it.low }
        val midpoint = (high + low) / 2.0
        if (midpoint <= 0.0 || high <= low) return null
        val rangePct = (high - low) / midpoint * 100.0
        val distanceToResistancePct = (high - last.close) / last.close * 100.0
        // Only pre-breakout bases are eligible: a completed close above resistance is too late.
        if (last.close >= high || distanceToResistancePct !in 0.0..3.0) return null

        val recent = rows.takeLast(4)
        val priorVolume = prior.takeLast(config.volumeLookbackBars).map { it.quoteVolume }.average()
        val recentVolume = recent.map { it.quoteVolume }.average()
        val relativeVolume = if (priorVolume > 0.0) recentVolume / priorVolume else 0.0
        val takerShare = recent.sumOf { it.takerBuyQuoteVolume } /
            recent.sumOf { it.quoteVolume }.coerceAtLeast(1.0)
        val takerPoints = when {
            takerShare >= 0.60 -> 20
            takerShare >= 0.56 -> 16
            takerShare >= 0.53 -> 12
            takerShare >= 0.50 -> 7
            else -> 0
        }
        val volumePoints = when {
            relativeVolume >= 2.0 -> 15
            relativeVolume >= 1.5 -> 12
            relativeVolume >= 1.2 -> 8
            relativeVolume >= 1.0 -> 4
            else -> 0
        }
        val compressionPoints = when {
            rangePct <= 2.0 -> 15
            rangePct <= 3.5 -> 12
            rangePct <= 5.0 -> 8
            rangePct <= 7.0 -> 4
            else -> 0
        }
        val book = context.orderBookImbalance
        val bookPoints = when {
            book == null || !book.isFinite() -> 0
            book >= 0.30 -> 15
            book >= 0.18 -> 12
            book >= 0.08 -> 8
            book > 0.0 -> 4
            else -> 0
        }
        val lows = base.takeLast(12).chunked(4).mapNotNull { chunk -> chunk.minOfOrNull { it.low } }
        val higherLowPoints = when {
            lows.size >= 3 && lows[2] > lows[1] && lows[1] > lows[0] -> 10
            lows.size >= 2 && lows.last() > lows.first() -> 7
            lows.size >= 2 && lows.last() >= lows.first() -> 3
            else -> 0
        }
        val closes = rows.map { it.close }
        val rsi = rsi(closes, 14)
        val momentumPoints = when {
            rsi != null && rsi in 50.0..65.0 && closes.last() > closes[closes.size - 4] -> 10
            rsi != null && rsi in 45.0..68.0 -> 7
            rsi != null && rsi in 40.0..72.0 -> 3
            else -> 0
        }
        val oi = context.openInterestChangePct
        val oiPoints = when {
            oi == null || !oi.isFinite() -> 0
            oi >= 4.0 -> 10
            oi >= 2.0 -> 8
            oi >= 0.8 -> 5
            oi > 0.0 -> 2
            else -> 0
        }
        val coinMove = (last.close / rows[rows.size - 25].close - 1.0) * 100.0
        val btcMove = context.btcChange24hPct
        val rsPoints = if (btcMove != null && btcMove.isFinite()) when {
            coinMove - btcMove >= 3.0 -> 5
            coinMove - btcMove >= 1.0 -> 3
            coinMove > btcMove -> 1
            else -> 0
        } else 0
        val breakdown = EarlyPumpBreakdown(takerPoints,volumePoints,compressionPoints,bookPoints,higherLowPoints,momentumPoints,oiPoints,rsPoints)
        val score = breakdown.total.coerceIn(0,100)
        if (score < config.minimumScore) return null
        val flags = buildList {
            if (spread == null) add("Spread unavailable")
            if (book == null) add("Order-book depth unavailable; zero points awarded")
            if (oi == null) add("Open-interest history unavailable; zero points awarded")
            if (context.fundingRate == null) add("Funding data unavailable")
            else if (abs(context.fundingRate) >= 0.0008) add("Elevated funding; crowded positioning risk")
            if (rangePct > 5.0) add("Base compression is weak")
        }
        val stage = when {
            score >= 80 -> EarlyPumpStage.PRE_BREAKOUT
            score >= 65 -> EarlyPumpStage.ACCUMULATING
            else -> EarlyPumpStage.DEVELOPING
        }
        val atr = atr(rows.takeLast(15))
        val invalidation = min(low, last.low) - (atr ?: (last.close * 0.01)) * 0.25
        val reasons = buildList {
            add("Recent taker-buy quote share: %.1f%%".format(java.util.Locale.US,takerShare*100.0))
            add("Recent 4-candle volume: %.2f× prior baseline".format(java.util.Locale.US,relativeVolume))
            add("24-candle base range: %.2f%%".format(java.util.Locale.US,rangePct))
            add("Price is %.2f%% below prior resistance".format(java.util.Locale.US,distanceToResistancePct))
            if (book != null) add("Order-book bid imbalance: %+.1f%%".format(java.util.Locale.US,book*100.0))
            if (oi != null) add("Open interest change: %+.2f%%".format(java.util.Locale.US,oi))
            if (rsi != null) add("RSI(14): %.1f".format(java.util.Locale.US,rsi))
        }
        return EarlyPumpSignal(symbol,score,stage,last.close,high,invalidation,context.quoteVolume24h,
            spread,context.fundingRate,oi,breakdown,flags,reasons,last.closeTime)
    }

    private fun rsi(values: List<Double>, period: Int): Double? {
        if (values.size <= period) return null
        val changes = values.takeLast(period + 1).zipWithNext { a,b -> b-a }
        val gains = changes.filter { it > 0.0 }.sum() / period
        val losses = -changes.filter { it < 0.0 }.sum() / period
        return when {
            losses == 0.0 && gains > 0.0 -> 100.0
            losses == 0.0 -> 50.0
            else -> 100.0 - 100.0 / (1.0 + gains/losses)
        }
    }
    private fun atr(rows: List<MarketCandle>): Double? {
        if (rows.size < 2) return null
        return rows.drop(1).mapIndexed { i,c ->
            max(c.high-c.low,max(abs(c.high-rows[i].close),abs(c.low-rows[i].close)))
        }.average().takeIf { it.isFinite() && it > 0.0 }
    }
}

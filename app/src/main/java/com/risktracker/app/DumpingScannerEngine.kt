package com.risktracker.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class DumpingStage { EARLY_DUMP_WATCH, DISTRIBUTION, DUMP_CONFIRMED }
data class DumpingConfig(
    val minimumQuoteVolumeUsd: Double = 5_000_000.0,
    val maximumSpreadBps: Double = 25.0,
    val minimumScore: Int = 55,
    val lookbackBars: Int = 24
)
data class DumpingContext(
    val quoteVolume24h: Double,
    val spreadBps: Double?,
    val btcChange6hPct: Double?,
    val openInterestChangePct: Double?,
    val orderBookImbalance: Double?
)
data class DumpingBreakdown(
    val takerSelling: Int,
    val relativeVolume: Int,
    val priceWeakness: Int,
    val lowerHighs: Int,
    val supportPressure: Int,
    val openInterest: Int,
    val orderBook: Int,
    val btcContext: Int,
    val liquidity: Int
) { val total: Int get() = takerSelling + relativeVolume + priceWeakness + lowerHighs + supportPressure + openInterest + orderBook + btcContext + liquidity }
data class DumpingSignal(
    val symbol: String,
    val score: Int,
    val stage: DumpingStage,
    val price: Double,
    val support: Double,
    val invalidation: Double,
    val quoteVolume24h: Double,
    val spreadBps: Double?,
    val openInterestChangePct: Double?,
    val breakdown: DumpingBreakdown,
    val riskFlags: List<String>,
    val reasons: List<String>,
    val candleCloseTime: Long
)

object DumpingScannerEngine {
    fun analyze(symbol: String, candles: List<MarketCandle>, context: DumpingContext,
                config: DumpingConfig = DumpingConfig()): DumpingSignal? {
        if (!symbol.matches(Regex("[A-Z0-9]{5,20}"))) return null
        val rows = candles.filter { c ->
            listOf(c.open,c.high,c.low,c.close,c.volume,c.quoteVolume,c.takerBuyBaseVolume,c.takerBuyQuoteVolume).all { it.isFinite() } &&
                c.open > 0.0 && c.low > 0.0 && c.close > 0.0 && c.high >= max(c.open,c.close) &&
                c.low <= min(c.open,c.close) && c.volume > 0.0 && c.quoteVolume > 0.0 &&
                c.takerBuyBaseVolume in 0.0..c.volume && c.takerBuyQuoteVolume in 0.0..c.quoteVolume
        }
        if (rows.size < max(config.lookbackBars,20) + 15) return null
        if (!context.quoteVolume24h.isFinite() || context.quoteVolume24h < config.minimumQuoteVolumeUsd) return null
        val spread = context.spreadBps
        if (spread != null && (!spread.isFinite() || spread < 0.0 || spread > config.maximumSpreadBps)) return null
        val last = rows.last()
        val prior = rows.dropLast(1)
        val base = prior.takeLast(config.lookbackBars)
        val support = base.minOf { it.low }
        val resistance = base.maxOf { it.high }
        if (support <= 0.0 || resistance <= support) return null
        val recent = rows.takeLast(4)
        val recentSellShare = recent.sumOf { (it.quoteVolume-it.takerBuyQuoteVolume).coerceAtLeast(0.0) } /
            recent.sumOf { it.quoteVolume }.coerceAtLeast(1.0)
        val baseline = prior.takeLast(20).map { it.quoteVolume }.average()
        val rvol = recent.map { it.quoteVolume }.average() / baseline.coerceAtLeast(1.0)
        val change6h = (last.close / rows[rows.size-25].close - 1.0) * 100.0
        val drawdownFromHigh = (resistance-last.close)/resistance*100.0
        val taker = when { recentSellShare >= .65 -> 20; recentSellShare >= .60 -> 16; recentSellShare >= .56 -> 12; recentSellShare >= .52 -> 7; else -> 0 }
        val volume = when { rvol >= 2.5 -> 15; rvol >= 1.8 -> 12; rvol >= 1.3 -> 8; rvol >= 1.0 -> 4; else -> 0 }
        val weakness = when { change6h <= -5.0 -> 15; change6h <= -3.0 -> 12; change6h <= -1.5 -> 8; change6h < -.5 -> 4; else -> 0 }
        val highs = base.takeLast(12).chunked(4).mapNotNull { it.maxOfOrNull { c -> c.high } }
        val lowerHighs = when {
            highs.size >= 3 && highs[2] < highs[1] && highs[1] < highs[0] -> 10
            highs.size >= 2 && highs.last() < highs.first() -> 7
            highs.size >= 2 && highs.last() <= highs.first() -> 3
            else -> 0
        }
        val supportPressure = when {
            last.close < support -> 10
            drawdownFromHigh >= 2.0 && last.close < last.open -> 8
            drawdownFromHigh >= 1.0 -> 5
            else -> 0
        }
        val oi = context.openInterestChangePct
        val oiPoints = when {
            oi == null || !oi.isFinite() -> 0
            oi >= 4.0 && change6h < 0 -> 10
            oi >= 2.0 && change6h < 0 -> 7
            oi <= -3.0 && change6h < -2.0 -> 5
            else -> 0
        }
        val book = context.orderBookImbalance
        val bookPoints = when {
            book == null || !book.isFinite() -> 0
            book <= -.30 -> 10
            book <= -.18 -> 8
            book <= -.08 -> 5
            book < 0 -> 2
            else -> 0
        }
        val btc = context.btcChange6hPct
        val btcPoints = if (btc != null && btc.isFinite()) when { btc <= -3 -> 5; btc <= -1.5 -> 3; btc < -.5 -> 1; else -> 0 } else 0
        val liquidityPoints = when { spread == null -> 0; spread >= 15 -> 5; spread >= 8 -> 3; else -> 1 }
        val breakdown = DumpingBreakdown(taker,volume,weakness,lowerHighs,supportPressure,oiPoints,bookPoints,btcPoints,liquidityPoints)
        val score = breakdown.total.coerceIn(0,100)
        if (score < config.minimumScore) return null
        val stage = when {
            change6h <= -5.0 || last.close < support -> DumpingStage.DUMP_CONFIRMED
            score >= 75 -> DumpingStage.EARLY_DUMP_WATCH
            else -> DumpingStage.DISTRIBUTION
        }
        val atr = rows.takeLast(15).drop(1).mapIndexed { i,c ->
            max(c.high-c.low,max(abs(c.high-rows.takeLast(15)[i].close),abs(c.low-rows.takeLast(15)[i].close)))
        }.average().takeIf { it.isFinite() && it > 0.0 } ?: last.close*.01
        val flags = buildList {
            if (spread == null) add("Spread unavailable")
            if (book == null) add("Order-book snapshot unavailable; zero points")
            if (oi == null) add("Open-interest history unavailable; zero points")
            if (context.btcChange6hPct == null) add("BTC context unavailable")
            if (stage == DumpingStage.DUMP_CONFIRMED) add("Decline/support break already underway; not an early warning")
        }
        val reasons = listOf(
            "Recent taker-sell share: %.1f%%".format(java.util.Locale.US,recentSellShare*100),
            "Recent volume: %.2f× baseline".format(java.util.Locale.US,rvol),
            "6-hour price change: %+.2f%%".format(java.util.Locale.US,change6h),
            "Distance below prior resistance: %.2f%%".format(java.util.Locale.US,drawdownFromHigh),
            "Prior support: %.8f".format(java.util.Locale.US,support)
        ) + listOfNotNull(oi?.let { "Open interest change: %+.2f%%".format(java.util.Locale.US,it) },
            book?.let { "Order-book imbalance: %+.1f%%".format(java.util.Locale.US,it*100) })
        return DumpingSignal(symbol,score,stage,last.close,support,resistance+atr*.25,
            context.quoteVolume24h,spread,oi,breakdown,flags,reasons,last.closeTime)
    }
}

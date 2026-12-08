package com.risktracker.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class OrderBlockSide { BULLISH, BEARISH }
enum class OrderBlockStatus { READY, FRESH, MITIGATED, INVALIDATED }

data class OrderBlockSignal(
    val symbol: String,
    val side: OrderBlockSide,
    val status: OrderBlockStatus,
    val timeframe: String,
    val zoneLow: Double,
    val zoneHigh: Double,
    val currentPrice: Double,
    val invalidation: Double,
    val structureBreak: Double,
    val displacementPct: Double,
    val relativeVolume: Double,
    val candleCloseTime: Long,
    val entry: Double = 0.0,
    val stop: Double = 0.0,
    val target1: Double = 0.0,
    val target2: Double = 0.0
)

object OrderBlockEngine {
    fun analyze(symbol: String, candles: List<MarketCandle>, timeframe: String): List<OrderBlockSignal> {
        if (!symbol.matches(Regex("[A-Z0-9]{5,20}")) || candles.size < 40) return emptyList()
        val rows = candles.filter { c ->
            listOf(c.open,c.high,c.low,c.close,c.volume,c.quoteVolume).all { it.isFinite() } &&
                c.open > 0 && c.low > 0 && c.close > 0 && c.high >= max(c.open,c.close) &&
                c.low <= min(c.open,c.close) && c.volume > 0
        }
        if (rows.size < 40) return emptyList()
        val found = mutableListOf<OrderBlockSignal>()
        val first = max(12, rows.size - 30)
        for (i in first until rows.lastIndex) {
            val ob = rows[i]
            val next = rows[i+1]
            val swing = rows.subList(max(0,i-12),i).let { it.maxOf { c -> c.high } }
            val swingLow = rows.subList(max(0,i-12),i).let { it.minOf { c -> c.low } }
            val baseVol = rows.subList(max(0,i-20),i).map { it.quoteVolume }.average().coerceAtLeast(1.0)
            val rvol = next.quoteVolume / baseVol
            val bullish = ob.close < ob.open && next.close > next.open &&
                next.close > swing && (next.close-next.open)/next.open*100.0 >= 0.8 && rvol >= 1.2
            val bearish = ob.close > ob.open && next.close < next.open &&
                next.close < swingLow && (next.open-next.close)/next.open*100.0 >= 0.8 && rvol >= 1.2
            if (!bullish && !bearish) continue
            val side = if (bullish) OrderBlockSide.BULLISH else OrderBlockSide.BEARISH
            val low = if (bullish) ob.low else min(ob.open,ob.close)
            val high = if (bullish) max(ob.open,ob.close) else ob.high
            val later = rows.drop(i+2)
            val invalid = if (bullish) later.any { it.close < low } else later.any { it.close > high }
            val touched = if (bullish) later.any { it.low <= high } else later.any { it.high >= low }
            val last = rows.last()
            val retested = if (bullish) last.low <= high && last.high >= low else last.high >= low && last.low <= high
            val rejection = if (bullish) retested && last.close > high && last.close > last.open
                else retested && last.close < low && last.close < last.open
            val status = when {
                invalid -> OrderBlockStatus.INVALIDATED
                rejection -> OrderBlockStatus.READY
                touched -> OrderBlockStatus.MITIGATED
                else -> OrderBlockStatus.FRESH
            }
            if (status == OrderBlockStatus.INVALIDATED) continue
            val entry = if (status == OrderBlockStatus.READY) last.close else 0.0
            val stop = if (bullish) low else high
            val risk = if (bullish) entry - stop else stop - entry
            val target1 = if (risk > 0) entry + (if (bullish) risk else -risk) else 0.0
            val target2 = if (risk > 0) entry + (if (bullish) 2*risk else -2*risk) else 0.0
            found += OrderBlockSignal(symbol,side,status,timeframe,low,high,last.close,
                stop, if (bullish) swing else swingLow,
                abs(next.close-next.open)/next.open*100.0,rvol,next.closeTime,
                entry.takeIf { status == OrderBlockStatus.READY } ?: 0.0,
                stop,target1,target2)
        }
        return found.distinctBy { Triple(it.side,it.zoneLow,it.candleCloseTime) }
            .sortedWith(compareBy<OrderBlockSignal> { if (it.status == OrderBlockStatus.READY) 0 else 1 }.thenByDescending { it.candleCloseTime }).takeLast(3)
    }
}

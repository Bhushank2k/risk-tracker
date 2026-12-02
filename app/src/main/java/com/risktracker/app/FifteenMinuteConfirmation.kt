package com.risktracker.app

import kotlin.math.abs

/**
 * Strict second-stage confirmation for the Intraday (15m) profile.
 * It ranks no candidates and never bypasses the existing execution/liquidity/risk gates.
 */
internal data class FifteenMinuteConfirmation(
    val emaAligned: Boolean?,
    val rsiInBand: Boolean?,
    val macdAligned: Boolean?,
    val volumeConfirmed: Boolean?,
    val structureAligned: Boolean?,
    val breakoutRetestConfirmed: Boolean?
) {
    fun checks(): List<Pair<String, Boolean?>> = listOf(
        "15M profile EMA20/50 alignment" to emaAligned,
        "15M profile RSI confirmation" to rsiInBand,
        "15M profile MACD momentum confirmation" to macdAligned,
        "15M profile volume >= 1.2x 20-bar average" to volumeConfirmed,
        "15M profile HH/HL or LH/LL structure" to structureAligned,
        "15M profile breakout + retest close" to breakoutRetestConfirmed
    )
}

internal object FifteenMinuteConfirmationEngine {
    fun evaluate(rows: List<ScanCandle>, side: String): FifteenMinuteConfirmation {
        if (side !in setOf("LONG", "SHORT") || rows.size < 55) {
            return FifteenMinuteConfirmation(null, null, null, null, null, null)
        }
        val closes = rows.map { it.close }
        val last = rows.last()
        val isLong = side == "LONG"
        val ema20 = ema(closes, 20)
        val ema50 = ema(closes, 50)
        val emaAligned = if (ema20 == null || ema50 == null) null else
            if (isLong) ema20 > ema50 && last.close > ema20 else ema20 < ema50 && last.close < ema20

        val rsi = rsi(closes, 14)
        val rsiOk = rsi?.let { if (isLong) it in 50.0..68.0 else it in 32.0..50.0 }

        val macd = macdHistogram(closes)
        val macdOk = macd?.let { if (isLong) it > 0.0 else it < 0.0 }

        val priorVolume = rows.dropLast(1).takeLast(20).map { it.volume }.average()
        val volumeOk = if (!priorVolume.isFinite() || priorVolume <= 0.0 || !last.volume.isFinite()) null
            else last.volume / priorVolume >= 1.2

        val previous = rows.dropLast(10).takeLast(10)
        val recent = rows.takeLast(10)
        val structureOk = if (previous.size < 10 || recent.size < 10) null else {
            if (isLong) recent.maxOf { it.high } > previous.maxOf { it.high } &&
                recent.minOf { it.low } > previous.minOf { it.low }
            else recent.maxOf { it.high } < previous.maxOf { it.high } &&
                recent.minOf { it.low } < previous.minOf { it.low }
        }

        val range = rows.dropLast(1).takeLast(20)
        val breakoutRetest = if (range.size < 20) null else {
            val level = if (isLong) range.maxOf { it.high } else range.minOf { it.low }
            if (isLong) last.low <= level && last.close > level && last.close > last.open
            else last.high >= level && last.close < level && last.close < last.open
        }
        return FifteenMinuteConfirmation(emaAligned, rsiOk, macdOk, volumeOk, structureOk, breakoutRetest)
    }

    private fun ema(values: List<Double>, period: Int): Double? {
        if (values.size < period || values.any { !it.isFinite() }) return null
        val alpha = 2.0 / (period + 1.0)
        var result = values.take(period).average()
        for (value in values.drop(period)) result += alpha * (value - result)
        return result.takeIf { it.isFinite() }
    }

    private fun rsi(values: List<Double>, period: Int): Double? {
        if (values.size <= period || values.any { !it.isFinite() }) return null
        val changes = values.zipWithNext { a, b -> b - a }
        var gain = changes.take(period).sumOf { it.coerceAtLeast(0.0) } / period
        var loss = changes.take(period).sumOf { (-it).coerceAtLeast(0.0) } / period
        for (change in changes.drop(period)) {
            gain = (gain * (period - 1) + change.coerceAtLeast(0.0)) / period
            loss = (loss * (period - 1) + (-change).coerceAtLeast(0.0)) / period
        }
        if (loss == 0.0) return 100.0
        return (100.0 - 100.0 / (1.0 + gain / loss)).takeIf { it.isFinite() }
    }

    private fun macdHistogram(values: List<Double>): Double? {
        if (values.size < 35 || values.any { !it.isFinite() }) return null
        val fast = emaSeries(values, 12)
        val slow = emaSeries(values, 26)
        val macd = fast.zip(slow) { a, b -> a - b }
        val signal = ema(macd, 9) ?: return null
        return (macd.last() - signal).takeIf { it.isFinite() }
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        var current = values.first()
        return values.mapIndexed { index, value ->
            if (index == 0) current = value else current += alpha * (value - current)
            current
        }
    }
}

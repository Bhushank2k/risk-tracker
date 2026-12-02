package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FifteenMinuteConfirmationEngineTest {
    private fun bars(count: Int = 60, rising: Boolean = true): List<ScanCandle> =
        (0 until count).map { index ->
            val close = if (rising) 100.0 + index * 0.1 else 106.0 - index * 0.1
            val volume = if (index == count - 1) 2_000.0 else 1_000.0
            ScanCandle(
                high = close + 0.5,
                low = close - 0.5,
                close = close,
                volume = volume,
                closeTime = (index + 1) * 900_000L,
                open = close - if (rising) 0.05 else -0.05
            )
        }

    @Test
    fun insufficientHistoryLeavesEveryConfirmationUnavailable() {
        val result = FifteenMinuteConfirmationEngine.evaluate(bars(30), "LONG")
        assertTrue(result.checks().all { it.second == null })
    }

    @Test
    fun risingMarketConfirmsLongTrendMomentumAndVolumeButNotInventedRetest() {
        val result = FifteenMinuteConfirmationEngine.evaluate(bars(), "LONG")
        assertEquals(true, result.emaAligned)
        assertEquals(true, result.macdAligned)
        assertEquals(true, result.volumeConfirmed)
        assertEquals(true, result.structureAligned)
        assertEquals(false, result.breakoutRetestConfirmed)
        assertFalse(result.rsiInBand == true)
    }

    @Test
    fun fallingMarketConfirmsShortTrendMomentumAndVolume() {
        val result = FifteenMinuteConfirmationEngine.evaluate(bars(rising = false), "SHORT")
        assertEquals(true, result.emaAligned)
        assertEquals(true, result.macdAligned)
        assertEquals(true, result.volumeConfirmed)
        assertEquals(true, result.structureAligned)
    }

    @Test
    fun invalidSideDoesNotProduceConfirmation() {
        val result = FifteenMinuteConfirmationEngine.evaluate(bars(), "WAIT")
        assertNull(result.emaAligned)
        assertNull(result.breakoutRetestConfirmed)
    }
}

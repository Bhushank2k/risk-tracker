package com.risktracker.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfluenceReadinessGateTest {
    private fun readiness(structure: Boolean) = isConfluenceReady(
        liquid = true, geometry = true, rewardRisk = true, funding = true,
        volatility = true, notExtended = true, volume = true, momentum = true,
        entryConfirmed = true, score = 85, structureConfirmed = structure, trendStrengthConfirmed = true
    )

    @Test fun unconfirmedStructureCannotBecomeReady() {
        assertFalse(readiness(structure = false))
    }

    @Test fun confirmedStructureCanBecomeReadyWhenMomentumAndTrendStrengthPass() {
        assertTrue(readiness(structure = true))
    }

    @Test fun missingMomentumCannotBecomeReady() {
        assertFalse(isConfluenceReady(true,true,true,true,true,true,true,false,true,90,true,true))
    }

    @Test fun missingStrategySpecificAdxConfirmationCannotBecomeReady() {
        assertFalse(isConfluenceReady(true,true,true,true,true,true,true,true,true,90,true,false))
    }
}

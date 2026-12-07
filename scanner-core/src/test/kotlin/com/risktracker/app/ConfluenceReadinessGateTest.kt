package com.risktracker.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfluenceReadinessGateTest {
    private fun readiness(
        structure: Boolean = true, momentum: Boolean = true, adx: Boolean = true,
        volume: Boolean = true, entry: Boolean = true, score: Int = 85, funding: Boolean = true
    ) = isConfluenceReady(
        liquid = true, geometry = true, rewardRisk = true, funding = funding,
        volatility = true, notExtended = true, volume = volume, momentum = momentum,
        entryConfirmed = entry, score = score, structureConfirmed = structure, trendStrengthConfirmed = adx
    )

    @Test fun supportiveConfirmationsAreNotStackedVetoes() {
        assertTrue(readiness(structure = false, momentum = false, adx = false, volume = false))
    }

    @Test fun entryTriggerStillRequiredForReady() {
        assertFalse(readiness(entry = false))
    }

    @Test fun scoreThresholdStillRequiredForReady() {
        assertFalse(readiness(score = 69))
    }

    @Test fun adverseFundingIsContextNotAStandaloneVeto() {
        assertTrue(readiness(funding = false))
    }

    @Test fun mandatoryRiskGatesStillBlockReady() {
        assertFalse(isConfluenceReady(false,true,true,true,true,true,true,true,true,90,true,true))
        assertFalse(isConfluenceReady(true,false,true,true,true,true,true,true,true,90,true,true))
        assertFalse(isConfluenceReady(true,true,false,true,true,true,true,true,true,90,true,true))
        assertFalse(isConfluenceReady(true,true,true,true,false,true,true,true,true,90,true,true))
        assertFalse(isConfluenceReady(true,true,true,true,true,false,true,true,true,90,true,true))
    }
}

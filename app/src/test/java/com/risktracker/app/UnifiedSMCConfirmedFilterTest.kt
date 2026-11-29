package com.risktracker.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedSMCConfirmedFilterTest {
    @Test
    fun confirmedRetestIsShown() {
        assertTrue(isUnifiedSmcPatternConfirmed("CONFIRMED RETEST"))
    }

    @Test
    fun confirmedButRiskCheckPendingIsNotReady() {
        assertFalse(isUnifiedSmcPatternConfirmed("CONFIRMED — RISK CHECK REQUIRED"))
    }

    @Test
    fun waitingForRetestIsHiddenFromConfirmedFilter() {
        assertFalse(isUnifiedSmcPatternConfirmed("WAIT FOR RETEST"))
    }

    @Test
    fun readyStatusIsAcceptedOnlyIfItDoesNotMentionWaitingOrRiskPending() {
        assertTrue(isUnifiedSmcPatternConfirmed("READY"))
        assertFalse(isUnifiedSmcPatternConfirmed("READY · RISK CHECK REQUIRED"))
    }
}

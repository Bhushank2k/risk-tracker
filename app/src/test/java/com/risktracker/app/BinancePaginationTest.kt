package com.risktracker.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BinancePaginationTest {
    @Test
    fun shortPageStopsPagination() {
        assertFalse(shouldContinueBinanceTradePage(pageSize = 999, lastId = 99L, fromId = null))
    }

    @Test
    fun fullFirstPageContinuesWithoutPriorCursor() {
        assertTrue(shouldContinueBinanceTradePage(pageSize = 1000, lastId = 999L, fromId = null))
    }

    @Test
    fun fullPageContinuesWhenLastIdAdvances() {
        assertTrue(shouldContinueBinanceTradePage(pageSize = 1000, lastId = 200L, fromId = 150L))
    }

    @Test
    fun repeatedOrReversedPageStopsWithoutNullAssertion() {
        assertFalse(shouldContinueBinanceTradePage(pageSize = 1000, lastId = 149L, fromId = 150L))
    }

    @Test
    fun invalidLastIdStopsPagination() {
        assertFalse(shouldContinueBinanceTradePage(pageSize = 1000, lastId = -1L, fromId = null))
    }
}

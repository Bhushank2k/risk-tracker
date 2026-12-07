package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PrimaryNavigationTest {
    @Test fun primaryTabsRouteToMarketIdeasHistoryAndExplore() {
        assertEquals(0, primaryDestinationForNavItem(0))  // Market overview
        assertEquals(21, primaryDestinationForNavItem(1)) // Daily trade ideas
        assertEquals(1, primaryDestinationForNavItem(2))  // Trade history
        assertEquals(29, primaryDestinationForNavItem(3)) // Explore
    }

    @Test fun removedRiskMonitorIsNotAPrimaryNavigationDestination() {
        org.junit.Assert.assertFalse(isPrimaryNavigationDestination(11))
    }

    @Test fun exploreIsASeparateBottomNavigationDestination() {
        assertEquals(29, primaryDestinationForNavItem(3))
        org.junit.Assert.assertFalse(isPrimaryNavigationDestination(29))
    }

    @Test fun secondaryDestinationsAreNeverDuplicatedInPrimaryNavigation() {
        listOf(0, 1, 21).forEach { destination ->
            org.junit.Assert.assertTrue(isPrimaryNavigationDestination(destination))
        }
        listOf(2, 5, 6, 7, 9, 11, 13, 14, 16, 17, 18, 19, 23, 25, 26, 27, 28, 32, 33, 34, 35, 40, 41).forEach { destination ->
            org.junit.Assert.assertFalse(isPrimaryNavigationDestination(destination))
        }
    }
    @Test fun exploreMenuGroupsHaveUniqueStableDestinations() {
        val groups = exploreMenuGroups()
        val destinations = groups.flatMap { it.second }

        assertEquals(destinations.size, destinations.map { it.second }.distinct().size)
        org.junit.Assert.assertTrue(destinations.any { it.first == "Trading analytics" && it.second == 40 })
        org.junit.Assert.assertTrue(destinations.any { it.first == "Cloud READY alerts" && it.second == 41 })
        org.junit.Assert.assertFalse(isPrimaryNavigationDestination(40))
        org.junit.Assert.assertFalse(isPrimaryNavigationDestination(41))
        assertEquals(
            listOf("TRADING & TOOLS", "EXCHANGE & ACCOUNT", "OPTIONAL & REPORTS", "APP"),
            groups.map { it.first }
        )
        val retiredDestinations = setOf(32, 34, 35, 39)
        org.junit.Assert.assertTrue(destinations.none { it.second in retiredDestinations })
        org.junit.Assert.assertTrue(destinations.none { it.first in setOf("Best Opportunities", "Coin Explosion Radar", "Market Activity Lab", "Stored Signal Replay") })
        org.junit.Assert.assertTrue(destinations.any { it.first == "Live positions & orders" && it.second == 16 })
        org.junit.Assert.assertTrue(destinations.any { it.first == "Position & leverage calculator" && it.second == 2 })
        org.junit.Assert.assertTrue(destinations.any { it.first == "Binance Sync & imports" && it.second == 6 })
        org.junit.Assert.assertTrue(destinations.none { it.first in setOf("Automatic daily target & risk", "Forecasts & Market Regime", "P&L Calendar", "India Business Tax Center", "Crypto tax report") && it.second in setOf(0, 1, 21) })
    }

    @Test fun exploreDoesNotDuplicatePrimaryNavigationRoutes() {
        val routes = exploreMenuGroups().flatMap { it.second }.map { it.second }
        listOf(0, 1, 21, 29).forEach { primaryRoute ->
            org.junit.Assert.assertFalse(primaryRoute in routes)
        }
    }
}

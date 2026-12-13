package com.risktracker.app

/**
 * Trading-first Explore structure.
 * Core execution tools are listed first; reporting and tax tools remain available
 * without competing with the primary trading workflow.
 */
internal fun exploreMenuGroups(): List<Pair<String, List<Pair<String, Int>>>> =
    listOf(
        "TRADING & TOOLS" to listOf(
            "Live positions & orders" to 16,
            "Position & leverage calculator" to 2,
            "Pump & Dump Radar" to 41,
            "Order Block Finder" to 43
        ),
        "EXCHANGE & ACCOUNT" to listOf(
            "Binance Sync & imports" to 6,
            "Account activity & statements" to 17,
            "Trading analytics" to 40,
            "Post-Loss Analyzer" to 44
        ),
        "OPTIONAL & REPORTS" to listOf(
            "Automatic daily target & risk" to 37,
            "Forecasts & Market Regime" to 36,
            "P&L Calendar" to 23,
            "India Business Tax Center" to 38,
            "Crypto tax report" to 9
        ),
        "APP" to listOf(
            "Settings" to 7,
            "About Risk Tracker" to 5
        )
    ).map { (group, destinations) ->
        group to destinations.filterNot { isPrimaryNavigationDestination(it.second) }
    }.filter { (_, destinations) -> destinations.isNotEmpty() }

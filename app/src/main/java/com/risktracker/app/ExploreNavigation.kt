package com.risktracker.app

/**
 * Single source of truth for secondary destinations shown in Explore.
 * Keep destination IDs stable for compatibility with screen routing.
 */
internal fun exploreMenuGroups(): List<Pair<String, List<Pair<String, Int>>>> =
    listOf(
        "TRADING & TOOLS" to listOf(
            "Live positions & orders" to 16,
            "Position & leverage calculator" to 2
        ),
        "MARKET INTELLIGENCE" to listOf(
            "Best Opportunities" to 34,
            "Unified SMC Signals" to 33,
            "Coin Explosion Radar" to 32
        ),
        "RESEARCH" to listOf(
            "Market Activity Lab" to 35,
            "Stored Signal Replay" to 39
        ),
        "BUSINESS & TAX" to listOf(
            "India Business Tax Center" to 38,
            "Crypto tax report" to 9
        ),
        "PERFORMANCE & REPORTS" to listOf(
            "Automatic daily target & risk" to 37,
            "Forecasts & Market Regime" to 36,
            "P&L Calendar" to 23
        ),
        "EXCHANGE & ACCOUNT" to listOf(
            "Binance Sync & imports" to 6,
            "Account activity & statements" to 17
        ),
        "APP" to listOf(
            "Settings" to 7,
            "About Risk Tracker" to 5
        )
    ).map { (group, destinations) ->
        group to destinations.filterNot { isPrimaryNavigationDestination(it.second) }
    }.filter { (_, destinations) -> destinations.isNotEmpty() }

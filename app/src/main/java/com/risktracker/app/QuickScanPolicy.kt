package com.risktracker.app

import kotlin.math.abs
import kotlin.math.ln1p

/** Bounded work sizes for the all-market Quick Scan pipeline. */
internal const val QUICK_SCAN_DEEP_SCAN_CONCURRENCY = 4
internal const val QUICK_SCAN_CANDLE_FETCH_CONCURRENCY = 4
internal const val QUICK_SCAN_CANDLE_REQUEST_INTERVAL_MS = 80L
/** Deep candle analysis is limited to the strongest bulk-ticker candidates per cycle. */
internal const val QUICK_SCAN_DEEP_MARKET_LIMIT = 100
internal const val QUICK_SCAN_DEPTH_BATCH_SIZE = 150

/** Refresh cadence for closed-candle data, tuned for balanced scalp and intraday scans. */
internal fun quickScanCandleCacheTtlMs(interval: String): Long = when (interval) {
    "1m" -> 45_000L
    "5m" -> 90_000L
    "15m" -> 3 * 60_000L
    "1h" -> 15 * 60_000L
    "4h" -> 60 * 60_000L
    "1d" -> 6 * 60 * 60_000L
    else -> 45_000L
}

/**
 * Prioritizes deep analysis using bulk 24h ticker data only. The complete market universe
 * is still discovered; only expensive multi-timeframe candle analysis is shortlisted.
 */
internal fun quickScanMarketPriority(
    volatilityPct: Double,
    changePct: Double,
    quoteVolume: Double
): Double {
    if (!volatilityPct.isFinite() || !changePct.isFinite() ||
        !quoteVolume.isFinite() || quoteVolume < 0.0
    ) return Double.NEGATIVE_INFINITY

    return volatilityPct.coerceAtLeast(0.0) +
        abs(changePct) * 0.5 +
        ln1p(quoteVolume / 5_000_000.0) * 0.15
}

/**
 * Selects the strongest markets for expensive candle analysis. BTC is always retained
 * as the benchmark when present, without exceeding the requested cap.
 */
internal const val QUICK_SCAN_MOVER_CHANGE_THRESHOLD_PCT = 3.0

internal fun quickScanShortlist(tickers: List<ScanTicker>, limit: Int): List<ScanTicker> {
    if (tickers.isEmpty() || limit <= 0) return emptyList()
    val ranked = tickers.sortedByDescending {
        quickScanMarketPriority(it.volatilityPct, it.changePct, it.quoteVolume)
    }
    // Reserve deep-scan capacity for both directions so a dominant market trend
    // cannot crowd out sharp losers (or winners). This only prioritizes discovery.
    val moverQuotaPerSide = (limit * 0.4).toInt().coerceAtLeast(1)
    val upMovers = ranked.filter { it.changePct.isFinite() && it.volatilityPct.isFinite() && it.quoteVolume.isFinite() && it.quoteVolume >= MIN_TRADE_QUOTE_VOLUME_USD && it.changePct >= QUICK_SCAN_MOVER_CHANGE_THRESHOLD_PCT }.take(moverQuotaPerSide)
    val downMovers = ranked.filter { it.changePct.isFinite() && it.volatilityPct.isFinite() && it.quoteVolume.isFinite() && it.quoteVolume >= MIN_TRADE_QUOTE_VOLUME_USD && it.changePct <= -QUICK_SCAN_MOVER_CHANGE_THRESHOLD_PCT }.take(moverQuotaPerSide)
    val reserved = (upMovers + downMovers).distinctBy { it.symbol }
    val reservedSymbols = reserved.map { it.symbol }.toSet()
    val selected = (reserved + ranked.filterNot { it.symbol in reservedSymbols })
        .distinctBy { it.symbol }.take(limit).toMutableList()
    val btc = ranked.firstOrNull { it.symbol == "BTCUSDT" }
    if (btc != null && selected.none { it.symbol == "BTCUSDT" }) {
        if (selected.size >= limit) selected.removeAt(selected.lastIndex)
        selected.add(btc)
    }
    return selected.distinctBy { it.symbol }
}

/** Optional top-market cap retained for profiles that explicitly request it. */
internal const val QUICK_SETUP_TOP_MARKET_LIMIT = 50

/** The default and unknown profile modes scan the complete active USDT-M perpetual universe. */
internal fun quickSetupMarketLimit(markets: String): Int? = when (markets) {
    "top" -> QUICK_SETUP_TOP_MARKET_LIMIT
    "all" -> null
    else -> null
}

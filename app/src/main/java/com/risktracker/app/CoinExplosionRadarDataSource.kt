package com.risktracker.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ExplosionUniverse(val symbols: List<String>, val excluded: Int)
data class ExplosionScanResult(val signals: List<ExplosionSignal>, val scanned: Int, val failed: List<String>, val updatedAt: Long)

object CoinExplosionRadarDataSource {
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<MarketCandle>>>()

    private fun get(path: String): String = SharedMarketDataHttpCache.get(path) { getUncached(path) }

    private fun getUncached(path: String): String {
        val request = Request.Builder().url("https://fapi.binance.com$path").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Binance HTTP ${response.code} for $path")
            return response.body?.string() ?: error("Empty Binance response")
        }
    }

    suspend fun scan(config: ExplosionConfig = ExplosionConfig()): ExplosionScanResult = withContext(Dispatchers.IO) {
        val exchange = JSONObject(get("/fapi/v1/exchangeInfo"))
        val tradable = exchange.optJSONArray("symbols") ?: JSONArray()
        val universe = (0 until tradable.length()).mapNotNull { i ->
            val s = tradable.optJSONObject(i) ?: return@mapNotNull null
            val symbol = s.optString("symbol")
            if (s.optString("status") == "TRADING" && s.optString("contractType") == "PERPETUAL" &&
                s.optString("quoteAsset") == "USDT" && symbol.matches(Regex("[A-Z0-9]{5,20}"))) symbol else null
        }.distinct()
        val tickers = JSONArray(get("/fapi/v1/ticker/24hr"))
        val tickerMap = (0 until tickers.length()).mapNotNull { i ->
            val o = tickers.optJSONObject(i) ?: return@mapNotNull null
            val symbol = o.optString("symbol")
            val qv = o.optString("quoteVolume").toDoubleOrNull()
            val change = o.optString("priceChangePercent").toDoubleOrNull()
            val last = o.optString("lastPrice").toDoubleOrNull()
            if (symbol in universe && qv != null && change != null && last != null &&
                qv.isFinite() && change.isFinite() && last.isFinite()) symbol to Triple(qv, change, last) else null
        }.toMap()
        val premium = JSONArray(get("/fapi/v1/premiumIndex"))
        val funding = (0 until premium.length()).mapNotNull { i ->
            val o = premium.optJSONObject(i) ?: return@mapNotNull null
            o.optString("symbol").takeIf { it in universe }?.let { it to o.optString("lastFundingRate").toDoubleOrNull() }
        }.toMap()
        val book = JSONArray(get("/fapi/v1/ticker/bookTicker"))
        val spreads = (0 until book.length()).mapNotNull { i ->
            val o = book.optJSONObject(i) ?: return@mapNotNull null
            val symbol = o.optString("symbol")
            val bid = o.optString("bidPrice").toDoubleOrNull()
            val ask = o.optString("askPrice").toDoubleOrNull()
            if (symbol in universe && bid != null && ask != null && bid > 0.0 && ask >= bid) {
                symbol to ((ask - bid) / ((ask + bid) / 2.0) * 10_000.0)
            } else null
        }.toMap()
        val btcChange = tickerMap["BTCUSDT"]?.second
        val ranked = universe.mapNotNull { symbol -> tickerMap[symbol]?.let { symbol to it } }
        val liquidRanked = ranked.filter { it.second.first >= config.minimumQuoteVolumeUsd }
        // All contracts are discovered from bulk tickers; only high-priority markets
        // consume the expensive per-symbol candle requests.
        val deepSymbols = (
            liquidRanked.sortedByDescending { it.second.first }.take(80) +
            liquidRanked.filter { it.second.second >= 2.0 }.sortedByDescending { it.second.second }.take(25) +
            liquidRanked.filter { it.second.second <= -2.0 }.sortedBy { it.second.second }.take(25) +
            liquidRanked.filter { it.first == "BTCUSDT" }
        ).distinctBy { it.first }.map { it.first }
        val oiEligible = liquidRanked.sortedByDescending { it.second.first }.take(20).map { it.first }.toSet()
        val tickerWatches = ranked.mapNotNull { (symbol, values) ->
            val context = ExplosionMarketContext(
                quoteVolume24h = values.first, spreadBps = spreads[symbol],
                fundingRate = funding[symbol], btcChange24hPct = btcChange,
                openInterestChangePct = null, openInterestAvailable = false,
                symbolChange24hPct = values.second
            )
            CoinExplosionRadarEngine.marketMoverWatch(
                symbol, values.third, values.first, values.second, context, config
            )
        }
        val semaphore = Semaphore(4)
        val failures = java.util.Collections.synchronizedList(mutableListOf<String>())
        val signals = coroutineScope {
            deepSymbols.map { symbol ->
                async {
                    semaphore.withPermit {
                        try {
                            val rows = candles(symbol)
                            val qv = tickerMap[symbol]?.first ?: 0.0
                            val oiChange = if (symbol in oiEligible) {
                                try { openInterestChange(symbol) }
                                catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { null }
                            } else null
                            val context = ExplosionMarketContext(qv, spreads[symbol], funding[symbol], btcChange,
                                oiChange, oiChange != null, tickerMap[symbol]?.second)
                            CoinExplosionRadarEngine.analyze(symbol, rows, context, config)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            failures += symbol + ": " + AppErrorMessage.from(error, "market data unavailable")
                            null
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val detailedSymbols = signals.map { it.symbol }.toSet()
        val combined = signals + tickerWatches.filterNot { it.symbol in detailedSymbols }
        ExplosionScanResult(combined.sortedWith(compareByDescending<ExplosionSignal> { it.score }.thenByDescending { it.quoteVolume24h }),
            universe.size, failures.toList(), System.currentTimeMillis())
    }

    suspend fun replay(symbol: String, config: ExplosionConfig = ExplosionConfig()): ExplosionReplayStats =
        CoinExplosionRadarEngine.replay(candles(symbol, limit = 1500), config)

    private suspend fun candles(symbol: String, limit: Int = 120): List<MarketCandle> = withContext(Dispatchers.IO) {
        require(limit in 30..1500) { "Kline limit must be between 30 and 1500." }
        val now = System.currentTimeMillis()
        val cacheKey = "$symbol:$limit"
        cache[cacheKey]?.takeIf { now - it.first < 60_000L }?.let { return@withContext it.second }
        val rows = JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=1h&limit=$limit"))
        val candles = (0 until rows.length()).mapNotNull { i ->
            val r = rows.optJSONArray(i) ?: return@mapNotNull null
            runCatching { MarketCandle(r.getLong(0), r.getString(1).toDouble(), r.getString(2).toDouble(),
                r.getString(3).toDouble(), r.getString(4).toDouble(), r.getString(5).toDouble(),
                r.getLong(6), r.getString(7).toDouble(), r.getString(9).toDouble(), r.getString(10).toDouble()) }.getOrNull()
        }.filter { it.closeTime < now }
        cache[cacheKey] = now to candles
        candles
    }

    private suspend fun openInterestChange(symbol: String): Double? = withContext(Dispatchers.IO) {
        val rows = JSONArray(get("/futures/data/openInterestHist?symbol=$symbol&period=1h&limit=5"))
        if (rows.length() < 2) return@withContext null
        val first = rows.optJSONObject(0)?.optString("sumOpenInterestValue")?.toDoubleOrNull() ?: return@withContext null
        val last = rows.optJSONObject(rows.length() - 1)?.optString("sumOpenInterestValue")?.toDoubleOrNull() ?: return@withContext null
        if (first <= 0.0) null else (last / first - 1.0) * 100.0
    }
}

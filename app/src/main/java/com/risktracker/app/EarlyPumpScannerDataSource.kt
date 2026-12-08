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

data class EarlyPumpScanResult(
    val signals: List<EarlyPumpSignal>,
    val universeCount: Int,
    val eligibleCount: Int,
    val scannedCount: Int,
    val failedCount: Int,
    val updatedAt: Long
)

object EarlyPumpScannerDataSource {
    private val client = OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build()
    private val cache = java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<MarketCandle>>>()
    private fun get(path:String):String = SharedMarketDataHttpCache.get(path) {
        val request=Request.Builder().url("https://fapi.binance.com$path").build()
        client.newCall(request).execute().use { response ->
            if(!response.isSuccessful) error("Binance HTTP ${response.code}")
            response.body?.string() ?: error("Empty Binance response")
        }
    }

    suspend fun scan(config: EarlyPumpConfig = EarlyPumpConfig()): EarlyPumpScanResult = withContext(Dispatchers.IO) {
        val exchange=JSONObject(get("/fapi/v1/exchangeInfo"))
        val symbols=exchange.optJSONArray("symbols") ?: JSONArray()
        val universe=(0 until symbols.length()).mapNotNull { i ->
            val row=symbols.optJSONObject(i) ?: return@mapNotNull null
            row.optString("symbol").takeIf {
                row.optString("status")=="TRADING" && row.optString("contractType")=="PERPETUAL" &&
                    row.optString("quoteAsset")=="USDT" && it.matches(Regex("[A-Z0-9]{5,20}"))
            }
        }.distinct()
        val tickerRows=JSONArray(get("/fapi/v1/ticker/24hr"))
        val tickers=(0 until tickerRows.length()).mapNotNull { i ->
            val row=tickerRows.optJSONObject(i) ?: return@mapNotNull null
            val symbol=row.optString("symbol")
            val volume=row.optString("quoteVolume").toDoubleOrNull()
            val price=row.optString("lastPrice").toDoubleOrNull()
            if(symbol in universe && volume?.isFinite()==true && price?.isFinite()==true && price>0.0) symbol to (volume to price) else null
        }.toMap()
        val eligible=universe.filter { (tickers[it]?.first ?: 0.0) >= config.minimumQuoteVolumeUsd }
        // Reuse the process-wide Futures WebSocket feeds for live spread, depth and funding context.
        BinanceFuturesStream.start(eligible.take(150))
        val premium=JSONArray(get("/fapi/v1/premiumIndex"))
        val funding=(0 until premium.length()).mapNotNull { i ->
            val row=premium.optJSONObject(i) ?: return@mapNotNull null
            row.optString("symbol").takeIf { it in eligible }?.let { it to row.optString("lastFundingRate").toDoubleOrNull() }
        }.toMap()
        val bookRows=JSONArray(get("/fapi/v1/ticker/bookTicker"))
        val spreads=(0 until bookRows.length()).mapNotNull { i ->
            val row=bookRows.optJSONObject(i) ?: return@mapNotNull null
            val symbol=row.optString("symbol")
            val bid=row.optString("bidPrice").toDoubleOrNull() ?: return@mapNotNull null
            val ask=row.optString("askPrice").toDoubleOrNull() ?: return@mapNotNull null
            if(symbol in eligible && bid>0.0 && ask>=bid) symbol to ((ask-bid)/((ask+bid)/2.0)*10_000.0) else null
        }.toMap()
        val btcChange6h=runCatching {
            val btc=klines("BTCUSDT")
            if(btc.size>=25) (btc.last().close/btc[btc.size-25].close-1.0)*100.0 else null
        }.getOrNull()
        val semaphore=Semaphore(6)
        val failed=java.util.concurrent.atomic.AtomicInteger(0)
        val signals=coroutineScope {
            eligible.map { symbol ->
                async {
                    semaphore.withPermit {
                        try {
                            val candles=klines(symbol)
                            val live = BinanceFuturesStream.microstructure(symbol)
                            val context=EarlyPumpContext(
                                quoteVolume24h=tickers[symbol]?.first ?: 0.0,
                                spreadBps=live.spreadBps ?: spreads[symbol],
                                fundingRate=live.fundingRate ?: funding[symbol],
                                btcChange6hPct=btcChange6h,
                                openInterestChangePct=null,
                                orderBookImbalance=null
                            )
                            EarlyPumpScannerEngine.analyze(symbol,candles,context,config.copy(minimumScore=0))
                        } catch(cancel:CancellationException) { throw cancel }
                        catch(_:Exception) { failed.incrementAndGet(); null }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        // Enrich the best candidates with OI history and live depth; missing enrichment never earns points.
        val enriched=coroutineScope {
            signals.sortedByDescending { it.score }.take(60).map { signal ->
                async {
                    semaphore.withPermit {
                        val oi=runCatching { openInterestChange(signal.symbol) }.getOrNull()
                        val imbalance=runCatching { orderBookImbalance(signal.symbol) }.getOrNull()
                        val candleRows=klines(signal.symbol)
                        val live = BinanceFuturesStream.microstructure(signal.symbol)
                        val ctx=EarlyPumpContext(signal.quoteVolume24h,live.spreadBps ?: signal.spreadBps,
                            live.fundingRate ?: signal.fundingRate,btcChange6h,oi,live.bookImbalance ?: imbalance)
                        EarlyPumpScannerEngine.analyze(signal.symbol,candleRows,ctx,config.copy(minimumScore=0)) ?: signal
                    }
                }
            }.awaitAll()
        }
        val merged=(signals.filterNot { s -> enriched.any { it.symbol==s.symbol } } + enriched)
            .filter { it.score >= config.minimumScore }
            .sortedWith(compareByDescending<EarlyPumpSignal>{it.score}.thenByDescending{it.quoteVolume24h})
        EarlyPumpScanResult(merged,universe.size,eligible.size,eligible.size,failed.get(),System.currentTimeMillis())
    }

    suspend fun latestCompletedCandle(symbol:String):MarketCandle? = klines(symbol).lastOrNull()

    private suspend fun klines(symbol:String):List<MarketCandle> = withContext(Dispatchers.IO) {
        val now=System.currentTimeMillis()
        cache[symbol]?.takeIf { now-it.first < 45_000L }?.let { return@withContext it.second }
        val rows=JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=15m&limit=80"))
        val result=(0 until rows.length()).mapNotNull { i ->
            val r=rows.optJSONArray(i) ?: return@mapNotNull null
            runCatching { MarketCandle(r.getLong(0),r.getString(1).toDouble(),r.getString(2).toDouble(),
                r.getString(3).toDouble(),r.getString(4).toDouble(),r.getString(5).toDouble(),
                r.getLong(6),r.getString(7).toDouble(),r.getString(9).toDouble(),r.getString(10).toDouble()) }.getOrNull()
        }.filter { it.closeTime < now }
        cache[symbol]=now to result
        result
    }

    private suspend fun openInterestChange(symbol:String):Double? = withContext(Dispatchers.IO) {
        val rows=JSONArray(get("/futures/data/openInterestHist?symbol=$symbol&period=15m&limit=5"))
        if(rows.length()<2) return@withContext null
        val first=rows.optJSONObject(0)?.optString("sumOpenInterestValue")?.toDoubleOrNull() ?: return@withContext null
        val last=rows.optJSONObject(rows.length()-1)?.optString("sumOpenInterestValue")?.toDoubleOrNull() ?: return@withContext null
        if(first<=0.0) null else (last/first-1.0)*100.0
    }

    private suspend fun orderBookImbalance(symbol:String):Double? = withContext(Dispatchers.IO) {
        val book=JSONObject(get("/fapi/v1/depth?symbol=$symbol&limit=20"))
        fun notional(rows:JSONArray):Double=(0 until rows.length()).sumOf { i ->
            val level=rows.optJSONArray(i) ?: return@sumOf 0.0
            (level.optString(0).toDoubleOrNull() ?: 0.0)*(level.optString(1).toDoubleOrNull() ?: 0.0)
        }
        val bids=notional(book.optJSONArray("bids") ?: return@withContext null)
        val asks=notional(book.optJSONArray("asks") ?: return@withContext null)
        if(bids+asks<=0.0) null else (bids-asks)/(bids+asks)
    }
}

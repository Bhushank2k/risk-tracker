package com.risktracker.app

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DumpingScanResult(val signals: List<DumpingSignal>, val universeCount: Int, val eligibleCount: Int,
    val failedCount: Int, val updatedAt: Long)

object DumpingScannerDataSource {
    private val client = OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build()
    private val cache = java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<MarketCandle>>>()
    private fun get(path:String):String = SharedMarketDataHttpCache.get(path) {
        val request=Request.Builder().url("https://fapi.binance.com$path").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Binance HTTP ${response.code}")
            response.body?.string() ?: error("Empty Binance response")
        }
    }
    suspend fun scan(config: DumpingConfig = DumpingConfig()): DumpingScanResult = withContext(Dispatchers.IO) {
        val exchange=JSONObject(get("/fapi/v1/exchangeInfo"))
        val symbols=exchange.optJSONArray("symbols") ?: JSONArray()
        val universe=(0 until symbols.length()).mapNotNull { i ->
            val row=symbols.optJSONObject(i) ?: return@mapNotNull null
            row.optString("symbol").takeIf { row.optString("status")=="TRADING" &&
                row.optString("contractType")=="PERPETUAL" && row.optString("quoteAsset")=="USDT" &&
                it.matches(Regex("[A-Z0-9]{5,20}")) }
        }.distinct()
        val tickerRows=JSONArray(get("/fapi/v1/ticker/24hr"))
        val volumes=(0 until tickerRows.length()).mapNotNull { i ->
            val row=tickerRows.optJSONObject(i) ?: return@mapNotNull null
            val s=row.optString("symbol"); val v=row.optString("quoteVolume").toDoubleOrNull()
            if (s in universe && v?.isFinite()==true) s to v else null
        }.toMap()
        val eligible=universe.filter { (volumes[it] ?: 0.0) >= config.minimumQuoteVolumeUsd }
        // One shared stream manager feeds all scanners; depth is limited to the liquid universe.
        BinanceFuturesStream.start(eligible.take(150))
        val premium=JSONArray(get("/fapi/v1/premiumIndex"))
        val btcChange=runCatching { val c=klines("BTCUSDT"); if(c.size>=25) (c.last().close/c[c.size-25].close-1)*100 else null }.getOrNull()
        val semaphore=Semaphore(6)
        val failed=java.util.concurrent.atomic.AtomicInteger(0)
        val initial=coroutineScope {
            eligible.map { symbol -> async {
                semaphore.withPermit {
                    try {
                        val candles=klines(symbol)
                        val rate=(0 until premium.length()).firstNotNullOfOrNull { i ->
                            premium.optJSONObject(i)?.takeIf { it.optString("symbol")==symbol }?.optString("lastFundingRate")?.toDoubleOrNull()
                        }
                        val live = BinanceFuturesStream.microstructure(symbol)
                        DumpingScannerEngine.analyze(symbol,candles,DumpingContext(volumes[symbol] ?: 0.0,
                            live.spreadBps,null,btcChange,null,live.bookImbalance),config.copy(minimumScore=0))
                    } catch (cancel:CancellationException) { throw cancel }
                    catch (_:Exception) { failed.incrementAndGet(); null }
                }
            } }.awaitAll().filterNotNull()
        }
        val books=JSONArray(get("/fapi/v1/ticker/bookTicker"))
        val spreadMap=(0 until books.length()).mapNotNull { i ->
            val r=books.optJSONObject(i) ?: return@mapNotNull null
            val b=r.optString("bidPrice").toDoubleOrNull() ?: return@mapNotNull null
            val a=r.optString("askPrice").toDoubleOrNull() ?: return@mapNotNull null
            if(r.optString("symbol") in eligible && b>0 && a>=b) r.optString("symbol") to ((a-b)/((a+b)/2)*10000) else null
        }.toMap()
        val enriched=coroutineScope {
            initial.sortedByDescending { it.score }.take(60).map { signal -> async {
                semaphore.withPermit {
                    val oi=runCatching { openInterestChange(signal.symbol) }.getOrNull()
                    val book=runCatching { orderBookImbalance(signal.symbol) }.getOrNull()
                    val candles=klines(signal.symbol)
                    val live = BinanceFuturesStream.microstructure(signal.symbol)
                    DumpingScannerEngine.analyze(signal.symbol,candles,DumpingContext(signal.quoteVolume24h,
                        live.spreadBps ?: spreadMap[signal.symbol],btcChange,oi,live.bookImbalance ?: book),config.copy(minimumScore=0)) ?: signal
                }
            } }.awaitAll()
        }
        val merged=(initial.filterNot { s -> enriched.any { it.symbol==s.symbol } }+enriched)
            .filter { it.score>=config.minimumScore }.sortedWith(compareByDescending<DumpingSignal>{it.score}.thenByDescending{it.quoteVolume24h})
        DumpingScanResult(merged,universe.size,eligible.size,failed.get(),System.currentTimeMillis())
    }
    suspend fun latestCompletedCandle(symbol:String):MarketCandle? = klines(symbol).lastOrNull()

    private suspend fun klines(symbol:String):List<MarketCandle> = withContext(Dispatchers.IO) {
        val now=System.currentTimeMillis()
        cache[symbol]?.takeIf { now-it.first<45_000 }?.let { return@withContext it.second }
        val rows=JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=15m&limit=80"))
        val result=(0 until rows.length()).mapNotNull { i ->
            val r=rows.optJSONArray(i) ?: return@mapNotNull null
            runCatching { MarketCandle(r.getLong(0),r.getString(1).toDouble(),r.getString(2).toDouble(),
                r.getString(3).toDouble(),r.getString(4).toDouble(),r.getString(5).toDouble(),
                r.getLong(6),r.getString(7).toDouble(),r.getString(9).toDouble(),r.getString(10).toDouble()) }.getOrNull()
        }.filter { it.closeTime<now }
        cache[symbol]=now to result
        result
    }
    private suspend fun openInterestChange(symbol:String):Double? = withContext(Dispatchers.IO) {
        val rows=JSONArray(get("/futures/data/openInterestHist?symbol=$symbol&period=15m&limit=5"))
        if(rows.length()<2) return@withContext null
        val first=rows.optJSONObject(0)?.optString("sumOpenInterestValue")?.toDoubleOrNull() ?: return@withContext null
        val last=rows.optJSONObject(rows.length()-1)?.optString("sumOpenInterestValue")?.toDoubleOrNull() ?: return@withContext null
        if(first<=0) null else (last/first-1)*100
    }
    private suspend fun orderBookImbalance(symbol:String):Double? = withContext(Dispatchers.IO) {
        val book=JSONObject(get("/fapi/v1/depth?symbol=$symbol&limit=20"))
        fun total(a:JSONArray)= (0 until a.length()).sumOf { i -> val l=a.optJSONArray(i) ?: return@sumOf 0.0
            (l.optString(0).toDoubleOrNull()?:0.0)*(l.optString(1).toDoubleOrNull()?:0.0) }
        val bids=total(book.optJSONArray("bids") ?: return@withContext null)
        val asks=total(book.optJSONArray("asks") ?: return@withContext null)
        if(bids+asks<=0) null else (bids-asks)/(bids+asks)
    }
}

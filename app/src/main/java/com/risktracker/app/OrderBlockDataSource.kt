package com.risktracker.app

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

data class OrderBlockScanResult(val signals: List<OrderBlockSignal>, val universeCount: Int, val scannedCount: Int, val updatedAt: Long)

object OrderBlockDataSource {
    private val client = OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build()
    private fun get(path:String):String = SharedMarketDataHttpCache.get(path) {
        val request=Request.Builder().url("https://fapi.binance.com$path").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Binance HTTP ${response.code}")
            response.body?.string() ?: error("Empty Binance response")
        }
    }
    suspend fun scan(): OrderBlockScanResult = withContext(Dispatchers.IO) {
        val exchange=JSONObject(get("/fapi/v1/exchangeInfo"))
        val symbols=exchange.optJSONArray("symbols") ?: JSONArray()
        val active=(0 until symbols.length()).mapNotNull { i ->
            val row=symbols.optJSONObject(i) ?: return@mapNotNull null
            row.optString("symbol").takeIf { row.optString("status")=="TRADING" &&
                row.optString("contractType")=="PERPETUAL" && row.optString("quoteAsset")=="USDT" }
        }.distinct()
        val ticker=JSONArray(get("/fapi/v1/ticker/24hr"))
        val liquid=(0 until ticker.length()).mapNotNull { i ->
            val row=ticker.optJSONObject(i) ?: return@mapNotNull null
            val symbol=row.optString("symbol")
            val volume=row.optString("quoteVolume").toDoubleOrNull() ?: return@mapNotNull null
            if (symbol in active && volume >= 5_000_000.0) symbol to volume else null
        }.sortedByDescending { it.second }.take(60).map { it.first }
        // Start shared all-market ticker/book feeds and bounded depth streams for this liquid set.
        BinanceFuturesStream.start(liquid.take(150))
        val gate=Semaphore(2)
        val found=coroutineScope {
            liquid.flatMap { symbol -> listOf("5m","15m").map { timeframe -> async {
                gate.withPermit {
                    runCatching {
                        val rows=JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=$timeframe&limit=100"))
                        val now=System.currentTimeMillis()
                        val candles=(0 until rows.length()).mapNotNull { i ->
                            val r=rows.optJSONArray(i) ?: return@mapNotNull null
                            runCatching { MarketCandle(r.getLong(0),r.getString(1).toDouble(),r.getString(2).toDouble(),
                                r.getString(3).toDouble(),r.getString(4).toDouble(),r.getString(5).toDouble(),
                                r.getLong(6),r.getString(7).toDouble(),r.getString(9).toDouble(),r.getString(10).toDouble()) }.getOrNull()
                        }.filter { it.closeTime < now }
                        OrderBlockEngine.analyze(symbol,candles,timeframe)
                    }.getOrDefault(emptyList())
                }
            }} }.awaitAll().flatten()
        }
        OrderBlockScanResult(found.sortedWith(compareBy<OrderBlockSignal>{it.status.ordinal}.thenByDescending{it.candleCloseTime}),
            active.size,liquid.size,System.currentTimeMillis())
    }
}

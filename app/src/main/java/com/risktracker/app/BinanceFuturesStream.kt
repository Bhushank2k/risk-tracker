package com.risktracker.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Public-only Binance USD-M Futures market stream.
 *
 * REST is intentionally not used for live polling. A small, paced REST bootstrap
 * loads historical candles; WebSockets carry subsequent ticker, candle, depth and
 * mark-price/funding updates. No API key or user-data stream is required.
 */

internal fun freshFundingRate(rate: Double, updatedAt: Long, now: Long, maxAgeMs: Long = 60_000L): Double? {
    if (!rate.isFinite() || maxAgeMs < 0L) return null
    return rate.takeIf { now - updatedAt in 0..maxAgeMs }
}

internal object BinanceFuturesStream {
    private const val MARKET_URL = "wss://fstream.binance.com/market/stream?streams="
    private const val PUBLIC_URL = "wss://fstream.binance.com/public/stream?streams="
    private const val MAX_AGE_MS = 15_000L

    private data class Book(
        val bid: Double,
        val ask: Double,
        val bidNotional: Double,
        val askNotional: Double,
        val updatedAt: Long,
        val depthUpdatedAt: Long
    )
    private data class Ticker(
        val last: Double,
        val quoteVolume: Double?,
        val changePct: Double?,
        val updatedAt: Long
    )
    private data class Funding(val rate: Double, val updatedAt: Long)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val books = ConcurrentHashMap<String, Book>()
    private val tickers = ConcurrentHashMap<String, Ticker>()
    private val funding = ConcurrentHashMap<String, Funding>()
    private data class StreamCandle(val payload: JSONObject, val updatedAt: Long)
    private val candles = ConcurrentHashMap<String, StreamCandle>()
    private val marketConnecting = AtomicBoolean(false)
    private val publicConnecting = AtomicBoolean(false)
    private val depthConnecting = AtomicBoolean(false)
    private val klineConnecting = AtomicBoolean(false)
    private val marketReconnects = AtomicInteger(0)
    private val publicReconnects = AtomicInteger(0)
    private val depthReconnects = AtomicInteger(0)
    private val klineReconnects = AtomicInteger(0)
    private val maxDepthSymbols = 150
    @Volatile private var requestedDepthSymbols: List<String> = emptyList()
    @Volatile private var depthSubscriptionGeneration = 0
    @Volatile private var requestedKlineSymbols: List<String> = emptyList()
    @Volatile private var requestedKlineInterval: String? = null
    @Volatile private var klineSubscriptionGeneration = 0
    @Volatile private var marketSocket: WebSocket? = null
    @Volatile private var publicSocket: WebSocket? = null
    @Volatile private var depthSocket: WebSocket? = null
    @Volatile private var pendingDepthSocket: WebSocket? = null
    @Volatile private var klineSocket: WebSocket? = null
    @Volatile private var pendingKlineSocket: WebSocket? = null

    /**
     * Wait until the currently subscribed symbols have fresh order-book depth.
     * A timeout returns the subset that is ready; callers must keep missing depth
     * as a hard liquidity failure rather than silently approving those markets.
     */
    suspend fun awaitDepth(symbols: List<String>, timeoutMs: Long = 5_000L): Set<String> {
        val requested = symbols.map { it.lowercase() }.toSet()
        val deadline = System.currentTimeMillis() + timeoutMs
        var ready = emptySet<String>()
        do {
            val now = System.currentTimeMillis()
            ready = requested.filterTo(mutableSetOf()) { symbol ->
                val book = books[symbol]
                book != null && book.depthUpdatedAt > 0L &&
                    now - book.depthUpdatedAt in 0..MAX_AGE_MS &&
                    book.bidNotional + book.askNotional > 0.0
            }
            if (ready.size == requested.size) return ready
            delay(200L)
        } while (System.currentTimeMillis() < deadline)
        return ready
    }

    @Synchronized
    fun start(requestedSymbols: List<String>, candleInterval: MarketInterval? = null) {
        // Global aggregate streams cover every eligible contract without building
        // oversized per-symbol subscription URLs or exceeding stream-count limits.
        if (marketSocket == null && !marketConnecting.get()) connectMarket()
        if (publicSocket == null && !publicConnecting.get()) connectPublic()
        // Scanner screens share this singleton. Merge requested candidates instead of
        // letting one screen replace another screen's live depth subscriptions.
        val depthSelection = (requestedDepthSymbols + requestedSymbols.map { it.lowercase() })
            .distinct().take(maxDepthSymbols).sorted()
        if (depthSelection.isNotEmpty() && depthSelection != requestedDepthSymbols) {
            requestedDepthSymbols = depthSelection
            depthSubscriptionGeneration++
            depthSocket?.close(1000, "Updating depth subscriptions")
            pendingDepthSocket?.close(1000, "Updating depth subscriptions")
            depthSocket = null
            pendingDepthSocket = null
            depthConnecting.set(false)
            depthReconnects.set(0)
        }
        if (requestedDepthSymbols.isNotEmpty() && depthSocket == null && !depthConnecting.get()) connectDepth()
        if (candleInterval != null) {
            val selection = requestedSymbols.map { it.lowercase() }.distinct().sorted()
            val nextInterval = candleInterval.api
            if (selection != requestedKlineSymbols || nextInterval != requestedKlineInterval) {
                requestedKlineSymbols = selection
                requestedKlineInterval = nextInterval
                klineSubscriptionGeneration++
                klineSocket?.close(1000, "Updating kline subscriptions")
                pendingKlineSocket?.close(1000, "Updating kline subscriptions")
                klineSocket = null
                pendingKlineSocket = null
                klineConnecting.set(false)
                klineReconnects.set(0)
            }
            if (requestedKlineSymbols.isNotEmpty() && requestedKlineInterval != null &&
                klineSocket == null && !klineConnecting.get()) connectKlines()
        }
    }

    private fun connectMarket() {
        if (!marketConnecting.compareAndSet(false, true)) return
        // Aggregate feeds are market-wide, so coverage does not depend on a
        // fixed symbol cap and the combined-stream URL remains small.
        val streamNames = listOf("!ticker@arr", "!markPrice@arr@1s")
        open(MARKET_URL + streamNames.joinToString("/"), isMarket = true)
    }

    private fun connectPublic() {
        if (!publicConnecting.compareAndSet(false, true)) return
        // The all-market book ticker supplies bid/ask spread for every symbol.
        // A separate bounded per-symbol stream supplies depth for the highest-ranked scan candidates.
        val streamNames = listOf("!bookTicker")
        open(PUBLIC_URL + streamNames.joinToString("/"), isMarket = false)
    }

    private fun connectDepth() {
        if (!depthConnecting.compareAndSet(false, true)) return
        val symbols = requestedDepthSymbols
        if (symbols.isEmpty()) {
            depthConnecting.set(false)
            return
        }
        val generation = depthSubscriptionGeneration
        val streams = symbols.map { "$it@depth5@100ms" }
        openDepth(PUBLIC_URL + streams.joinToString("/"), generation)
    }

    private fun connectKlines() {
        if (!klineConnecting.compareAndSet(false, true)) return
        val generation = klineSubscriptionGeneration
        val interval = requestedKlineInterval ?: run { klineConnecting.set(false); return }
        val streams = requestedKlineSymbols.map { "$it@kline_$interval" }
        val request = Request.Builder().url(MARKET_URL + streams.joinToString("/")).build()
        pendingKlineSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation != klineSubscriptionGeneration) {
                    webSocket.close(1000, "Obsolete kline subscription")
                    return
                }
                klineSocket = webSocket
                pendingKlineSocket = null
                klineConnecting.set(false)
                klineReconnects.set(0)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val envelope = JSONObject(text)
                    val batch = envelope.optJSONArray("data")
                    if (batch != null) {
                        for (index in 0 until batch.length()) batch.optJSONObject(index)?.let { consume(it) }
                    } else consume(envelope)
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                disconnectedKlines(webSocket, generation)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                disconnectedKlines(webSocket, generation)
            }
        })
    }

    private fun disconnectedKlines(socket: WebSocket, generation: Int) {
        if (generation != klineSubscriptionGeneration) return
        if (klineSocket === socket) klineSocket = null
        if (pendingKlineSocket === socket) pendingKlineSocket = null
        klineConnecting.set(false)
        val attempts = klineReconnects.incrementAndGet()
        val backoffMs = (1_000L shl attempts.coerceAtMost(6)).coerceAtMost(60_000L)
        scope.launch {
            delay(backoffMs)
            if (generation == klineSubscriptionGeneration && klineSocket == null &&
                pendingKlineSocket == null && requestedKlineSymbols.isNotEmpty() &&
                requestedKlineInterval != null) connectKlines()
        }
    }

    private fun openDepth(url: String, generation: Int) {
        val request = Request.Builder().url(url).build()
        pendingDepthSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation != depthSubscriptionGeneration) {
                    webSocket.close(1000, "Obsolete depth subscription")
                    return
                }
                depthSocket = webSocket
                pendingDepthSocket = null
                depthConnecting.set(false)
                depthReconnects.set(0)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val envelope = JSONObject(text)
                    val batch = envelope.optJSONArray("data")
                    if (batch != null) {
                        for (index in 0 until batch.length()) batch.optJSONObject(index)?.let { consume(it) }
                    } else consume(envelope)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                disconnectedDepth(webSocket, generation)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                disconnectedDepth(webSocket, generation)
            }
        })
    }

    private fun disconnectedDepth(socket: WebSocket, generation: Int) {
        if (generation != depthSubscriptionGeneration) return
        if (depthSocket === socket) depthSocket = null
        if (pendingDepthSocket === socket) pendingDepthSocket = null
        depthConnecting.set(false)
        val attempts = depthReconnects.incrementAndGet()
        val backoffMs = (1_000L shl attempts.coerceAtMost(6)).coerceAtMost(60_000L)
        scope.launch {
            delay(backoffMs)
            if (generation == depthSubscriptionGeneration &&
                depthSocket == null && pendingDepthSocket == null && requestedDepthSymbols.isNotEmpty()) connectDepth()
        }
    }

    private fun open(url: String, isMarket: Boolean) {
        val request = Request.Builder().url(url).build()
        client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isMarket) {
                    marketSocket = webSocket
                    marketConnecting.set(false)
                    marketReconnects.set(0)
                } else {
                    publicSocket = webSocket
                    publicConnecting.set(false)
                    publicReconnects.set(0)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val envelope = JSONObject(text)
                    val batch = envelope.optJSONArray("data")
                    if (batch != null) {
                        for (index in 0 until batch.length()) {
                            batch.optJSONObject(index)?.let { consume(it) }
                        }
                    } else {
                        consume(envelope)
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                disconnected(isMarket, webSocket)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                disconnected(isMarket, webSocket)
            }
        })
    }

    private fun disconnected(isMarket: Boolean, socket: WebSocket) {
        if (isMarket) {
            if (marketSocket === socket) marketSocket = null
            marketConnecting.set(false)
        } else {
            if (publicSocket === socket) publicSocket = null
            publicConnecting.set(false)
        }
        // Exponential reconnect backoff prevents reconnect storms during outages.
        val attempts = if (isMarket) marketReconnects.incrementAndGet() else publicReconnects.incrementAndGet()
        val backoffMs = (1_000L shl attempts.coerceAtMost(6)).coerceAtMost(60_000L)
        scope.launch {
            delay(backoffMs)
            if (isMarket && marketSocket == null) connectMarket()
            if (!isMarket && publicSocket == null) connectPublic()
        }
    }

    private fun consume(envelope: JSONObject) {
        val data = envelope.optJSONObject("data") ?: envelope
        val streamName = envelope.optString("stream")
        val symbol = data.optString("s").ifBlank { streamName.substringBefore("@", "") }.lowercase()
        if (symbol.isBlank()) return
        val now = System.currentTimeMillis()
        when (data.optString("e")) {
            "bookTicker" -> {
                val bid = data.optString("b").toDoubleOrNull() ?: return
                val ask = data.optString("a").toDoubleOrNull() ?: return
                if (bid > 0.0 && ask > bid) {
                    val old = books[symbol]
                    books[symbol] = Book(
                        bid, ask, old?.bidNotional ?: 0.0, old?.askNotional ?: 0.0,
                        now, old?.depthUpdatedAt ?: 0L
                    )
                }
            }
            "24hrTicker" -> {
                val last = data.optString("c").toDoubleOrNull() ?: return
                tickers[symbol] = Ticker(
                    last, data.optString("q").toDoubleOrNull(),
                    data.optString("P").toDoubleOrNull(), now
                )
            }
            "depthUpdate" -> updateDepth(symbol, data, now)
            "markPriceUpdate" -> {
                val rate = data.optString("r").toDoubleOrNull() ?: return
                funding[symbol] = Funding(rate, now)
            }
            "kline" -> {
                val k = data.optJSONObject("k") ?: return
                candles["$symbol:${k.optString("i")}"] = StreamCandle(JSONObject(k.toString()), now)
            }
        }

        // Partial-depth streams are identified by their b/a arrays, not by event type.
        if ((data.optJSONArray("b") != null && data.optJSONArray("a") != null) ||
            (data.optJSONArray("bids") != null && data.optJSONArray("asks") != null)) {
            updateDepth(symbol, data, now)
        }
    }

    private fun updateDepth(symbol: String, data: JSONObject, now: Long) {
        val bids = data.optJSONArray("b") ?: data.optJSONArray("bids") ?: JSONArray()
        val asks = data.optJSONArray("a") ?: data.optJSONArray("asks") ?: JSONArray()
        if (bids.length() == 0 || asks.length() == 0) return
        fun notional(rows: JSONArray): Double = (0 until rows.length()).sumOf { index ->
            val row = rows.optJSONArray(index) ?: return@sumOf 0.0
            val price = row.optString(0).toDoubleOrNull() ?: 0.0
            val quantity = row.optString(1).toDoubleOrNull() ?: 0.0
            price * quantity
        }
        val bidRow = bids.optJSONArray(0) ?: return
        val askRow = asks.optJSONArray(0) ?: return
        val bid = bidRow.optString(0).toDoubleOrNull() ?: return
        val ask = askRow.optString(0).toDoubleOrNull() ?: return
        if (bid > 0.0 && ask > bid) books[symbol] = Book(bid, ask, notional(bids), notional(asks), now, now)
    }

    fun latestTicker(symbol: String): Triple<Double, Double?, Double?>? {
        val key = symbol.lowercase()
        val row = tickers[key]
        if (row != null && System.currentTimeMillis() - row.updatedAt <= MAX_AGE_MS && row.last > 0.0) {
            return Triple(row.last, row.quoteVolume, row.changePct)
        }
        val book = books[key]
        if (book != null && System.currentTimeMillis() - book.updatedAt <= MAX_AGE_MS) {
            return Triple((book.bid + book.ask) / 2.0, null, null)
        }
        return null
    }

    /** Fresh all-market WebSocket ticker values for the scanner's configured symbols. */
    fun tickerSnapshot(symbols: List<String>): Map<String, MarketTicker> =
        symbols.distinct().mapNotNull { requested ->
            val symbol = requested.uppercase()
            val quote = latestTicker(symbol) ?: return@mapNotNull null
            val volume = quote.second ?: return@mapNotNull null
            val change = quote.third ?: return@mapNotNull null
            symbol to MarketTicker(symbol, quote.first, change, volume)
        }.toMap()

    /** Latest completed kline values; partial candles are deliberately excluded. */
    fun closedCandleSnapshot(symbols: List<String>, interval: MarketInterval): Map<String, MarketCandle> =
        symbols.distinct().mapNotNull { requested ->
            val symbol = requested.uppercase()
            val payload = candles["${symbol.lowercase()}:${interval.api}"]?.payload ?: return@mapNotNull null
            if (!payload.optBoolean("x", false)) return@mapNotNull null
            val candle = runCatching {
                MarketCandle(
                    payload.getLong("t"), payload.getString("o").toDouble(),
                    payload.getString("h").toDouble(), payload.getString("l").toDouble(),
                    payload.getString("c").toDouble(), payload.getString("v").toDouble(),
                    payload.getLong("T"), payload.getString("q").toDouble(),
                    payload.optString("V").toDoubleOrNull() ?: 0.0,
                    payload.optString("Q").toDoubleOrNull() ?: 0.0
                )
            }.getOrNull()?.takeIf {
                it.open > 0.0 && it.close > 0.0 && it.high >= maxOf(it.open, it.close) &&
                    it.low <= minOf(it.open, it.close) && it.volume >= 0.0
            } ?: return@mapNotNull null
            symbol to candle
        }.toMap()

    fun microstructure(symbol: String): MarketMicrostructure {
        val key = symbol.lowercase()
        val book = books[key]?.takeIf { System.currentTimeMillis() - it.updatedAt <= MAX_AGE_MS }
        if (book == null) {
            val rate = funding[key]?.let { freshFundingRate(it.rate, it.updatedAt, System.currentTimeMillis()) }
            return MarketMicrostructure(null, null, rate, null, null, null)
        }
        val spread = ((book.ask - book.bid) / ((book.ask + book.bid) / 2.0)) * 10_000.0
        val depthFresh = book.depthUpdatedAt > 0L && System.currentTimeMillis() - book.depthUpdatedAt in 0..MAX_AGE_MS
        val total = book.bidNotional + book.askNotional
        val imbalance = if (depthFresh && total > 0.0) (book.bidNotional - book.askNotional) / total else null
        val rate = funding[key]?.let { freshFundingRate(it.rate, it.updatedAt, System.currentTimeMillis()) }
        return MarketMicrostructure(
            spread.takeIf { it.isFinite() }, imbalance?.takeIf { it.isFinite() }, rate, null,
            book.bidNotional.takeIf { depthFresh && it.isFinite() && it > 0.0 },
            book.askNotional.takeIf { depthFresh && it.isFinite() && it > 0.0 }
        )
    }

}

package com.risktracker.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale

import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Continue user-trade pagination only when the page is full and its last ID advances. */
internal fun shouldContinueBinanceTradePage(
    pageSize: Int,
    lastId: Long,
    fromId: Long?,
    pageLimit: Int = 1000
): Boolean {
    require(pageLimit > 0) { "Page limit must be positive." }
    return pageSize >= pageLimit && lastId >= 0L && (fromId == null || lastId >= fromId)
}


data class BinancePortfolioBalance(val valueUsdt: Double, val assetsHeld: Int, val unpricedAssets: Int, val fetchedAt: Long)
data class BinanceFuturesAssetBalance(
    val asset: String,
    val walletBalance: Double,
    val unrealizedPnl: Double,
    val marginBalance: Double,
    val availableBalance: Double
)
data class BinanceFuturesAccountBalance(
    val walletBalance: Double,
    val unrealizedPnl: Double,
    val totalEquity: Double,
    val availableBalance: Double,
    val assets: List<BinanceFuturesAssetBalance>,
    val fetchedAt: Long
)
data class BinanceLiveTrade(val id: String, val symbol: String, val market: String, val side: String, val quantity: Double, val entryPrice: Double, val markPrice: Double, val unrealizedPnl: Double, val leverage: Int, val liquidationPrice: Double, val status: String)

internal const val BINANCE_INCOME_MAX_RANGE_MILLIS = 90L * 24 * 60 * 60 * 1000

/** Validates a bounded historical income request before network calls or persistence. */
internal fun validateBinanceIncomeRange(startTime: Long, endTime: Long) {
    require(startTime > 0L && endTime >= startTime) { "Income history range is invalid." }
    require(endTime - startTime <= BINANCE_INCOME_MAX_RANGE_MILLIS) {
        "Binance Futures income API supports at most a 90-day range per sync. Import an official export for older history."
    }
}

data class BinanceDailyResult(
    val date: String,
    val spotPnl: Double,
    val futuresPnl: Double,
    val futuresIncomeByType: Map<String, Double> = emptyMap()
) {
    val total: Double get() = spotPnl + futuresPnl
}

/** Accepts only real calendar dates in the canonical UTC yyyy-MM-dd representation. */
internal fun isValidBinanceCalendarDate(value: String): Boolean {
    if (!value.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return false
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val position = java.text.ParsePosition(0)
    val parsed = format.parse(value, position) ?: return false
    return position.index == value.length && format.format(parsed) == value
}

/** Rejects incomplete or ambiguous daily history before any write can replace persisted records. */
internal fun validateBinanceDailyHistory(rows: List<BinanceDailyResult>) {
    require(rows.all { isValidBinanceCalendarDate(it.date) &&
        it.spotPnl.isFinite() && it.futuresPnl.isFinite() &&
        it.futuresIncomeByType.values.all(Double::isFinite) }) {
        "Binance daily history contains an invalid date or non-finite amount."
    }
    require(rows.map { it.date }.distinct().size == rows.size) {
        "Binance daily history contains duplicate dates."
    }
}

data class BinanceAccountSnapshot(
    val spot: BinancePortfolioBalance,
    val futures: BinanceFuturesAccountBalance,
    val savedAt: Long
)

/** Keeps the last successful read-only account snapshot visible when a later refresh fails or the device is offline. */
class BinanceAccountSnapshotStore(context: Context) {
    private val prefs = context.getSharedPreferences("binance_account_snapshot_v1", Context.MODE_PRIVATE)

    fun save(spot: BinancePortfolioBalance, futures: BinanceFuturesAccountBalance) {
        val root = JSONObject()
            .put("savedAt", System.currentTimeMillis())
            .put("spotValueUsdt", spot.valueUsdt)
            .put("spotAssetsHeld", spot.assetsHeld)
            .put("spotUnpricedAssets", spot.unpricedAssets)
            .put("spotFetchedAt", spot.fetchedAt)
            .put("futuresWalletBalance", futures.walletBalance)
            .put("futuresUnrealizedPnl", futures.unrealizedPnl)
            .put("futuresTotalEquity", futures.totalEquity)
            .put("futuresAvailableBalance", futures.availableBalance)
            .put("futuresFetchedAt", futures.fetchedAt)
        val assets = JSONArray()
        futures.assets.forEach { asset ->
            assets.put(JSONObject()
                .put("asset", asset.asset)
                .put("walletBalance", asset.walletBalance)
                .put("unrealizedPnl", asset.unrealizedPnl)
                .put("marginBalance", asset.marginBalance)
                .put("availableBalance", asset.availableBalance))
        }
        root.put("futuresAssets", assets)
        prefs.edit().putString("snapshot", root.toString()).apply()
    }

    fun load(): BinanceAccountSnapshot? = runCatching {
        val root = JSONObject(prefs.getString("snapshot", null) ?: return null)
        val spotFetchedAt = root.optLong("spotFetchedAt")
        val futuresFetchedAt = root.optLong("futuresFetchedAt")
        val spot = BinancePortfolioBalance(
            valueUsdt = root.optDouble("spotValueUsdt"),
            assetsHeld = root.optInt("spotAssetsHeld"),
            unpricedAssets = root.optInt("spotUnpricedAssets"),
            fetchedAt = spotFetchedAt
        )
        val assetsJson = root.optJSONArray("futuresAssets") ?: JSONArray()
        val assets = (0 until assetsJson.length()).map { index ->
            val asset = assetsJson.getJSONObject(index)
            BinanceFuturesAssetBalance(
                asset = asset.optString("asset"),
                walletBalance = asset.optDouble("walletBalance"),
                unrealizedPnl = asset.optDouble("unrealizedPnl"),
                marginBalance = asset.optDouble("marginBalance"),
                availableBalance = asset.optDouble("availableBalance")
            )
        }
        val futures = BinanceFuturesAccountBalance(
            walletBalance = root.optDouble("futuresWalletBalance"),
            unrealizedPnl = root.optDouble("futuresUnrealizedPnl"),
            totalEquity = root.optDouble("futuresTotalEquity"),
            availableBalance = root.optDouble("futuresAvailableBalance"),
            assets = assets,
            fetchedAt = futuresFetchedAt
        )
        val savedAt = root.optLong("savedAt", maxOf(spotFetchedAt, futuresFetchedAt))
        BinanceAccountSnapshot(spot, futures, savedAt)
    }.getOrNull()
}

/** Encrypted with an Android Keystore AES-GCM key; credentials are never logged or exported. */
class BinanceCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("binance_credentials_v1", Context.MODE_PRIVATE)
    private val alias = "risk_tracker_binance_aes_v1"

    private fun key(): java.security.Key {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? java.security.Key)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }

    fun save(apiKey: String, secret: String) {
        require(apiKey.isNotBlank() && secret.isNotBlank()) { "Enter both API key and secret." }
        prefs.edit().putString("api_key_enc", encrypt(apiKey.trim()))
            .putString("secret_enc", encrypt(secret.trim())).apply()
    }

    fun read(): Pair<String, String>? {
        return try {
            val a = prefs.getString("api_key_enc", null) ?: return null
            val s = prefs.getString("secret_enc", null) ?: return null
            decrypt(a) to decrypt(s)
        } catch (_: Exception) { null }
    }

    fun clear() { prefs.edit().clear().apply() }
}

class BinanceApi(private val apiKey: String, private val secret: String) {
    private fun signedRequest(base: String, path: String, params: List<Pair<String, String>>): String {
        val all = params + ("timestamp" to System.currentTimeMillis().toString()) + ("recvWindow" to "10000")
        val query = all.joinToString("&") { (k, v) -> "${k}=${URLEncoder.encode(v, "UTF-8")}" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = mac.doFinal(query.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        val conn = (URL("$base$path?$query&signature=$signature").openConnection() as HttpURLConnection)
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.requestMethod = "GET"
        conn.setRequestProperty("X-MBX-APIKEY", apiKey)
        try {
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (status !in 200..299) {
                val message = runCatching { JSONObject(body).optString("msg") }.getOrDefault("HTTP $status")
                throw IllegalStateException("Binance API error ($status): $message")
            }
            return body
        } finally { conn.disconnect() }
    }


    /** Estimated Spot account valuation in USDT using current public ticker prices. */
    fun spotPortfolioBalance(): BinancePortfolioBalance {
        val account = signedGetObject("https://api.binance.com", "/api/v3/account", emptyList())
        val balances = account.optJSONArray("balances") ?: JSONArray()
        val tickerRows = publicGetArray("https://api.binance.com/api/v3/ticker/price")
        val prices = (0 until tickerRows.length()).associate { i ->
            val row = tickerRows.getJSONObject(i)
            row.optString("symbol") to (row.optString("price").toDoubleOrNull() ?: 0.0)
        }
        val stable = setOf("USDT", "USDC", "FDUSD", "BUSD", "TUSD", "USDP", "DAI")
        var total = 0.0
        var held = 0
        var unpriced = 0
        for (i in 0 until balances.length()) {
            val row = balances.getJSONObject(i)
            val asset = row.optString("asset")
            val amount = (row.optString("free").toDoubleOrNull() ?: 0.0) +
                (row.optString("locked").toDoubleOrNull() ?: 0.0)
            if (asset.isBlank() || amount <= 0.0) continue
            held++
            val price = when {
                asset in stable -> 1.0
                prices.containsKey(asset + "USDT") -> prices[asset + "USDT"] ?: 0.0
                prices.containsKey(asset + "USDC") -> prices[asset + "USDC"] ?: 0.0
                else -> 0.0
            }
            if (price > 0.0 && price.isFinite()) total += amount * price else unpriced++
        }
        return BinancePortfolioBalance(total, held, unpriced, System.currentTimeMillis())
    }

    /** Full read-only USDⓈ-M Futures account balances, including per-asset wallet and unrealized P&L. */
    fun futuresAccountBalance(): BinanceFuturesAccountBalance {
        val account = signedGetObject("https://fapi.binance.com", "/fapi/v3/account", emptyList())
        val assetsJson = account.optJSONArray("assets") ?: JSONArray()
        val assets = (0 until assetsJson.length()).mapNotNull { i ->
            val row = assetsJson.getJSONObject(i)
            val asset = row.optString("asset")
            val wallet = row.optString("walletBalance").toDoubleOrNull() ?: row.optDouble("walletBalance")
            val unrealized = row.optString("unrealizedProfit").toDoubleOrNull() ?: row.optDouble("unrealizedProfit")
            val margin = row.optString("marginBalance").toDoubleOrNull() ?: row.optDouble("marginBalance", wallet + unrealized)
            val available = row.optString("availableBalance").toDoubleOrNull() ?: row.optDouble("availableBalance")
            if (asset.isBlank() || (kotlin.math.abs(wallet) < 1e-12 && kotlin.math.abs(unrealized) < 1e-12 && kotlin.math.abs(available) < 1e-12)) null
            else BinanceFuturesAssetBalance(asset, wallet, unrealized, margin, available)
        }.sortedWith(compareByDescending<BinanceFuturesAssetBalance> { it.marginBalance }.thenBy { it.asset })
        return BinanceFuturesAccountBalance(
            walletBalance = account.optString("totalWalletBalance").toDoubleOrNull() ?: account.optDouble("totalWalletBalance"),
            unrealizedPnl = account.optString("totalUnrealizedProfit").toDoubleOrNull() ?: account.optDouble("totalUnrealizedProfit"),
            totalEquity = account.optString("totalMarginBalance").toDoubleOrNull() ?: account.optDouble("totalMarginBalance"),
            availableBalance = account.optString("availableBalance").toDoubleOrNull() ?: account.optDouble("availableBalance"),
            assets = assets,
            fetchedAt = System.currentTimeMillis()
        )
    }

    /** Read-only USDⓈ-M Futures positions only; suitable for lightweight Dashboard polling. */
    fun futuresPositions(): List<BinanceLiveTrade> {
        val positions = signedGetArray("https://fapi.binance.com", "/fapi/v2/positionRisk", emptyList())
        return (0 until positions.length()).mapNotNull { i ->
            val p = positions.getJSONObject(i)
            val amount = p.optString("positionAmt").toDoubleOrNull() ?: p.optDouble("positionAmt")
            if (kotlin.math.abs(amount) < 1e-12) return@mapNotNull null
            BinanceLiveTrade(
                id = "futures:" + p.optString("symbol") + ":" + p.optString("positionSide"),
                symbol = p.optString("symbol"), market = "USDⓈ-M Futures",
                side = if (amount > 0) "LONG" else "SHORT",
                quantity = kotlin.math.abs(amount),
                entryPrice = p.optString("entryPrice").toDoubleOrNull() ?: p.optDouble("entryPrice"),
                markPrice = p.optString("markPrice").toDoubleOrNull() ?: p.optDouble("markPrice"),
                unrealizedPnl = p.optString("unRealizedProfit").toDoubleOrNull() ?: p.optDouble("unRealizedProfit"),
                leverage = p.optString("leverage").toIntOrNull() ?: p.optInt("leverage"),
                liquidationPrice = p.optString("liquidationPrice").toDoubleOrNull() ?: p.optDouble("liquidationPrice"),
                status = "OPEN"
            )
        }.sortedBy { it.symbol }
    }

    /** Read-only snapshot of open USDⓈ-M Futures positions and Spot open orders. */
    fun liveTrades(): List<BinanceLiveTrade> {
        val result = futuresPositions().toMutableList()
        val orders = signedGetArray("https://api.binance.com", "/api/v3/openOrders", emptyList())
        for (i in 0 until orders.length()) {
            val o = orders.getJSONObject(i)
            result += BinanceLiveTrade(
                id = "spot-order:" + o.optString("symbol") + ":" + o.optString("orderId"),
                symbol = o.optString("symbol"),
                market = "Spot order",
                side = o.optString("side"),
                quantity = o.optString("origQty").toDoubleOrNull() ?: o.optDouble("origQty"),
                entryPrice = o.optString("price").toDoubleOrNull() ?: o.optDouble("price"),
                markPrice = 0.0,
                unrealizedPnl = 0.0,
                leverage = 1,
                liquidationPrice = 0.0,
                status = o.optString("status", "NEW")
            )
        }
        return result.sortedWith(compareBy<BinanceLiveTrade> { it.market }.thenBy { it.symbol })
    }

    /** Fetches available Spot trade history. P&L is FIFO matched across imported fills. */
    fun spotDailyPnl(): Map<String, Double> {
        val fills = mutableListOf<JSONObject>()
        // Binance Spot myTrades requires a symbol; discover account symbols via read-only account endpoint.
        val account = signedGetObject("https://api.binance.com", "/api/v3/account", emptyList())
        val balances = account.optJSONArray("balances") ?: JSONArray()
        val symbols = (0 until balances.length()).mapNotNull { i ->
            val b = balances.getJSONObject(i)
            val asset = b.optString("asset")
            if (asset.isNotBlank() && (b.optString("free").toDoubleOrNull() ?: 0.0) + (b.optString("locked").toDoubleOrNull() ?: 0.0) > 0.0 && asset !in setOf("USDT", "USDC", "FDUSD", "BUSD", "TUSD", "USDP", "DAI")) asset else null
        }.distinct().take(100)
        // Use exchangeInfo to find quote pairs for held assets. Only symbols with a supported USDT quote are queried.
        val info = publicGet("https://api.binance.com/api/v3/exchangeInfo")
        val tradable = mutableListOf<String>()
        val allSymbols = info.optJSONArray("symbols") ?: JSONArray()
        for (i in 0 until allSymbols.length()) {
            val s = allSymbols.getJSONObject(i)
            if (s.optString("status") == "TRADING" && s.optString("quoteAsset") in setOf("USDT", "USDC") && s.optString("baseAsset") in symbols) tradable += s.optString("symbol")
        }
        for (symbol in tradable.take(80)) {
            var cursor: Long? = null
            var more = true
            var pages = 0
            while (more && pages < 100) {
                pages++
                val p = mutableListOf("symbol" to symbol, "limit" to "1000")
                if (cursor != null) p += "fromId" to cursor.toString()
                val page = signedGetArray("https://api.binance.com", "/api/v3/myTrades", p)
                if (page.length() == 0) {
                    more = false
                } else {
                    for (i in 0 until page.length()) fills += page.getJSONObject(i).put("_symbol", symbol)
                    val lastId = page.getJSONObject(page.length() - 1).optLong("id", -1)
                    if (page.length() < 1000 || lastId < 0) more = false else cursor = lastId + 1
                }
            }
        }
        // FIFO cost basis per pair. Only closed quantity contributes realized P&L; commissions are deducted.
        data class Lot(var qty: Double, val cost: Double)
        val lots = mutableMapOf<String, ArrayDeque<Lot>>()
        val daily = mutableMapOf<String, Double>()
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fills.sortedBy { it.optLong("time") }.forEach { f ->
            val symbol = f.optString("_symbol")
            val qty = f.optString("qty").toDoubleOrNull() ?: f.optDouble("qty")
            val price = f.optString("price").toDoubleOrNull() ?: f.optDouble("price")
            val quote = f.optString("quoteQty").toDoubleOrNull() ?: f.optDouble("quoteQty", qty * price)
            val commission = f.optString("commission").toDoubleOrNull() ?: f.optDouble("commission")
            val commissionAsset = f.optString("commissionAsset")
            val day = sdf.format(Date(f.optLong("time")))
            val queue = lots.getOrPut(symbol) { ArrayDeque() }
            val isBuy = f.optBoolean("isBuyer")
            if (isBuy) queue.addLast(Lot(qty, price))
            else {
                var remaining = qty
                var realized = 0.0
                while (remaining > 1e-12 && queue.isNotEmpty()) {
                    val lot = queue.first()
                    val used = minOf(remaining, lot.qty)
                    realized += used * (price - lot.cost)
                    remaining -= used
                    lot.qty -= used
                    if (lot.qty <= 1e-12) queue.removeFirst()
                }
                // Include quote-denominated commission; other commission assets are not silently converted.
                val fee = if (commissionAsset in setOf("USDT", "USDC")) commission else 0.0
                daily[day] = (daily[day] ?: 0.0) + realized - fee
            }
            // Deduct base-asset commission on buys by reducing received quantity.
            if (isBuy && commissionAsset == symbol.removeSuffix("USDT") && queue.isNotEmpty()) queue.last().qty = maxOf(0.0, queue.last().qty - commission)
        }
        return daily
    }

    /** Raw Spot execution fills for a selected symbol and time range. */
    fun spotExecutionHistory(symbol: String, startTime: Long, endTime: Long): List<BinanceJournalFill> {
        require(symbol.matches(Regex("[A-Z0-9]{4,30}"))) { "Enter a valid Binance symbol, such as BTCUSDT." }
        require(startTime <= endTime) { "Start date must be before end date." }
        val output = mutableListOf<BinanceJournalFill>()
        var windowStart = startTime
        var windows = 0
        val windowSize = 24L * 60 * 60 * 1000
        while (windowStart <= endTime && windows++ < 4000) {
            val windowEnd = minOf(endTime, windowStart + windowSize - 1)
            var fromId: Long? = null
            var pages = 0
            while (pages++ < 100) {
                val params = mutableListOf(
                    "symbol" to symbol, "startTime" to windowStart.toString(),
                    "endTime" to windowEnd.toString(), "limit" to "1000"
                )
                fromId?.let { params += "fromId" to it.toString() }
                val page = signedGetArray("https://api.binance.com", "/api/v3/myTrades", params)
                if (page.length() == 0) break
                var lastId = -1L
                for (i in 0 until page.length()) {
                    val row = page.getJSONObject(i)
                    val id = row.optLong("id", -1)
                    lastId = maxOf(lastId, id)
                    val time = row.optLong("time")
                    if (time !in windowStart..windowEnd) continue
                    output += BinanceJournalFill(
                        id = "binance:spot:$symbol:$id", exchange = "Binance", market = "Spot", symbol = symbol,
                        side = if (row.optBoolean("isBuyer")) "BUY" else "SELL",
                        quantity = row.optString("qty").toDoubleOrNull() ?: row.optDouble("qty"),
                        price = row.optString("price").toDoubleOrNull() ?: row.optDouble("price"),
                        quoteAmount = row.optString("quoteQty").toDoubleOrNull() ?: row.optDouble("quoteQty"),
                        fee = row.optString("commission").toDoubleOrNull() ?: row.optDouble("commission"),
                        feeAsset = row.optString("commissionAsset"), realizedPnl = null,
                        time = time, orderId = row.optString("orderId")
                    )
                }
                if (!shouldContinueBinanceTradePage(page.length(), lastId, fromId)) break
                fromId = lastId + 1
            }
            windowStart = windowEnd + 1
        }
        return output.distinctBy { it.id }.sortedBy { it.time }
    }

    /** Raw USDⓈ-M Futures execution fills; realized P&L and commission come from Binance. */
    fun futuresExecutionHistory(symbol: String, startTime: Long, endTime: Long): List<BinanceJournalFill> {
        require(symbol.matches(Regex("[A-Z0-9]{4,30}"))) { "Enter a valid Binance symbol, such as BTCUSDT." }
        require(startTime <= endTime) { "Start date must be before end date." }
        val output = mutableListOf<BinanceJournalFill>()
        var windowStart = startTime
        var windows = 0
        val windowSize = 7L * 24 * 60 * 60 * 1000
        while (windowStart <= endTime && windows++ < 600) {
            val windowEnd = minOf(endTime, windowStart + windowSize - 1)
            var fromId: Long? = null
            var pages = 0
            while (pages++ < 100) {
                val params = mutableListOf(
                    "symbol" to symbol, "startTime" to windowStart.toString(),
                    "endTime" to windowEnd.toString(), "limit" to "1000"
                )
                fromId?.let { params += "fromId" to it.toString() }
                val page = signedGetArray("https://fapi.binance.com", "/fapi/v1/userTrades", params)
                if (page.length() == 0) break
                var lastId = -1L
                for (i in 0 until page.length()) {
                    val row = page.getJSONObject(i)
                    val id = row.optLong("id", -1)
                    lastId = maxOf(lastId, id)
                    val time = row.optLong("time")
                    if (time !in windowStart..windowEnd) continue
                    output += BinanceJournalFill(
                        id = "binance:futures:$symbol:$id", exchange = "Binance", market = "USDⓈ-M Futures", symbol = symbol,
                        side = row.optString("side").uppercase(Locale.ROOT),
                        quantity = row.optString("qty").toDoubleOrNull() ?: row.optDouble("qty"),
                        price = row.optString("price").toDoubleOrNull() ?: row.optDouble("price"),
                        quoteAmount = row.optString("quoteQty").toDoubleOrNull() ?: row.optDouble("qty") * row.optDouble("price"),
                        fee = row.optString("commission").toDoubleOrNull() ?: row.optDouble("commission"),
                        feeAsset = row.optString("commissionAsset"),
                        realizedPnl = row.optString("realizedPnl").toDoubleOrNull() ?: row.optDouble("realizedPnl"),
                        time = time, orderId = row.optString("orderId")
                    )
                }
                if (!shouldContinueBinanceTradePage(page.length(), lastId, fromId)) break
                fromId = lastId + 1
            }
            windowStart = windowEnd + 1
        }
        return output.distinctBy { it.id }.sortedBy { it.time }
    }

    /**
     * Discover currently tradable Spot pairs for assets present in the account.
     * Binance Spot trade history is symbol-scoped; this is the safest automatic discovery
     * available without brute-forcing every listed market or asking the user to type symbols.
     */
    fun recentSpotSymbols(): Set<String> {
        val account = signedGetObject("https://api.binance.com", "/api/v3/account", emptyList())
        val balances = account.optJSONArray("balances") ?: JSONArray()
        val assets = (0 until balances.length()).mapNotNull { i ->
            val row = balances.getJSONObject(i)
            val asset = row.optString("asset")
            val total = (row.optString("free").toDoubleOrNull() ?: 0.0) +
                (row.optString("locked").toDoubleOrNull() ?: 0.0)
            asset.takeIf { it.isNotBlank() && total > 0.0 &&
                it !in setOf("USDT", "USDC", "FDUSD", "BUSD", "TUSD", "USDP", "DAI") }
        }.toSet()
        if (assets.isEmpty()) return emptySet()
        val info = publicGet("https://api.binance.com/api/v3/exchangeInfo")
        val preferredQuotes = listOf("USDT", "USDC", "BTC", "ETH", "BNB", "FDUSD", "EUR")
        val rows = info.optJSONArray("symbols") ?: JSONArray()
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            val base = row.optString("baseAsset")
            val quote = row.optString("quoteAsset")
            row.optString("symbol").takeIf {
                row.optString("status") == "TRADING" && base in assets && quote in preferredQuotes
            }?.let { Triple(preferredQuotes.indexOf(quote), it, base) }
        }.sortedWith(compareBy<Triple<Int, String, String>> { it.first }.thenBy { it.second })
            .map { it.second }.take(100).toSet()
    }

    /**
     * Requests Binance's official asynchronous USDⓈ-M Futures transaction-history export.
     * This endpoint is quota-limited (five requests per month) and accepts at most one year.
     * The caller must persist the returned download ID and avoid duplicate requests.
     */
    fun requestFuturesIncomeExport(year: Int): String {
        require(year in 2018..2026) { "Select a year from 2018 through 2026." }
        val utc = TimeZone.getTimeZone("UTC")
        val start = java.util.Calendar.getInstance(utc).apply {
            clear()
            set(year, java.util.Calendar.JANUARY, 1, 0, 0, 0)
        }.timeInMillis
        val end = java.util.Calendar.getInstance(utc).apply {
            clear()
            set(year + 1, java.util.Calendar.JANUARY, 1, 0, 0, 0)
        }.timeInMillis
        val response = signedGetObject(
            "https://fapi.binance.com",
            "/fapi/v1/income/asyn",
            listOf("startTime" to start.toString(), "endTime" to end.toString())
        )
        return response.optString("downloadId").takeIf { it.isNotBlank() }
            ?: error("Binance did not return a download ID. Try checking the API permissions and request status.")
    }

    /** Fetches status/link for an existing export request; does not consume a new export request. */
    fun futuresIncomeExportStatus(downloadId: String): JSONObject {
        require(downloadId.isNotBlank()) { "No saved export request ID for this year." }
        return signedGetObject(
            "https://fapi.binance.com",
            "/fapi/v1/income/asyn/id",
            listOf("downloadId" to downloadId)
        )
    }

    /** Discover Futures symbols with recent income events, including positions already closed. */
    fun recentFuturesSymbols(startTime: Long, endTime: Long): Set<String> {
        val symbols = mutableSetOf<String>()
        var cursor = startTime
        var pages = 0
        while (cursor <= endTime && pages++ < 100) {
            val page = signedGetArray("https://fapi.binance.com", "/fapi/v1/income", listOf(
                "startTime" to cursor.toString(), "endTime" to endTime.toString(), "limit" to "1000"
            ))
            if (page.length() == 0) break
            var maxTime = cursor
            for (i in 0 until page.length()) {
                val row = page.getJSONObject(i)
                row.optString("symbol").takeIf { it.isNotBlank() }?.let { symbols += it }
                maxTime = maxOf(maxTime, row.optLong("time"))
            }
            if (page.length() < 1000 || maxTime <= cursor) break
            cursor = maxTime + 1
        }
        return symbols
    }

    /** Fetches the official USDⓈ-M income ledger and retains each P&L component by UTC day. */
    fun futuresDailyIncomeByType(
        startTime: Long = System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000,
        endTime: Long = System.currentTimeMillis()
    ): Map<String, Map<String, Double>> {
        validateBinanceIncomeRange(startTime, endTime)
        val daily = mutableMapOf<String, MutableMap<String, Double>>()
        val includedTypes = setOf("REALIZED_PNL", "COMMISSION", "FUNDING_FEE", "INSURANCE_CLEAR")
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        // Callers may request a narrow recent window for fast foreground reconciliation.
        var cursor = startTime
        var more = true
        var pages = 0
        while (more && pages < 100) {
            pages++
            val page = signedGetArray("https://fapi.binance.com", "/fapi/v1/income", listOf("startTime" to cursor.toString(), "endTime" to endTime.toString(), "limit" to "1000"))
            if (page.length() == 0) {
                more = false
            } else {
                var maxTime = cursor
                for (i in 0 until page.length()) {
                    val row = page.getJSONObject(i)
                    val type = row.optString("incomeType")
                    val value = row.optString("income").toDoubleOrNull() ?: row.optDouble("income")
                    if (type in includedTypes && value.isFinite()) {
                        val day = sdf.format(Date(row.optLong("time")))
                        val byType = daily.getOrPut(day) { mutableMapOf() }
                        byType[type] = (byType[type] ?: 0.0) + value
                    }
                    maxTime = maxOf(maxTime, row.optLong("time"))
                }
                if (page.length() < 1000 || maxTime <= cursor) more = false else cursor = maxTime + 1
            }
        }
        return daily.mapValues { (_, values) -> values.toMap() }
    }

    /** Net Futures P&L includes realized P&L, commissions, funding and insurance adjustments. */
    fun futuresDailyPnl(): Map<String, Double> =
        futuresDailyIncomeByType().mapValues { (_, values) -> values.values.sum() }

    private fun signedGetArray(base: String, path: String, params: List<Pair<String, String>>): JSONArray =
        JSONArray(signedRequest(base, path, params))

    private fun signedGetObject(base: String, path: String, params: List<Pair<String, String>>): JSONObject =
        JSONObject(signedRequest(base, path, params))


    private fun publicGetArray(url: String): JSONArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("Could not load Binance market prices.")
            return JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    private fun publicGet(url: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 20000
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("Could not load Binance market symbols.")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }
}

object BinanceSyncData {
    private const val PREFS = "binance_import_v1"

    private fun toJson(row: BinanceDailyResult): JSONObject {
        val breakdown = JSONObject()
        row.futuresIncomeByType.forEach { (type, amount) -> breakdown.put(type, amount) }
        return JSONObject().put("date", row.date).put("spotPnl", row.spotPnl)
            .put("futuresPnl", row.futuresPnl).put("futuresIncomeByType", breakdown)
    }

    private fun fromJson(row: JSONObject): BinanceDailyResult {
        val breakdownJson = row.optJSONObject("futuresIncomeByType")
        val breakdown = mutableMapOf<String, Double>()
        if (breakdownJson != null) {
            val keys = breakdownJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val amount = breakdownJson.optDouble(key, Double.NaN)
                if (amount.isFinite()) breakdown[key] = amount
            }
        }
        return BinanceDailyResult(
            row.getString("date"), row.optDouble("spotPnl"), row.optDouble("futuresPnl"), breakdown
        )
    }

    /**
     * Merge only dates returned by each source. Recent API refreshes do not erase older history.
     * The Futures income components are retained separately so the net total can be audited.
     */
    fun merge(
        context: Context,
        spot: Map<String, Double>,
        futures: Map<String, Double>,
        futuresIncomeByType: Map<String, Map<String, Double>> = emptyMap()
    ) {
        val incomingDates = spot.keys + futures.keys + futuresIncomeByType.keys
        require(incomingDates.all { isValidBinanceCalendarDate(it) } &&
            spot.values.all(Double::isFinite) && futures.values.all(Double::isFinite) &&
            futuresIncomeByType.values.all { components -> components.values.all(Double::isFinite) }) {
            "Binance sync returned invalid daily dates or non-finite income values."
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val merged = loadStrict(context).associateBy { it.date }.toMutableMap()
        (spot.keys + futures.keys + futuresIncomeByType.keys).forEach { day ->
            val previous = merged[day]
            merged[day] = BinanceDailyResult(
                date = day,
                spotPnl = spot[day] ?: previous?.spotPnl ?: 0.0,
                futuresPnl = futures[day] ?: previous?.futuresPnl ?: 0.0,
                futuresIncomeByType = futuresIncomeByType[day] ?: if (day in futures.keys) emptyMap()
                    else previous?.futuresIncomeByType.orEmpty()
            )
        }
        val array = JSONArray()
        merged.values.sortedBy { it.date }.forEach { array.put(toJson(it)) }
        prefs.edit().putString("daily", array.toString()).putLong("last_sync", System.currentTimeMillis()).apply()
    }

    /** Replaces the selected year's Futures totals from a complete export; component detail is not in this importer. */
    fun replaceFuturesYear(context: Context, year: Int, daily: Map<String, Double>) {
        require(year in 2018..2026) { "Select a year from 2018 through 2026." }
        require(daily.all { isValidBinanceCalendarDate(it.key) && it.key.startsWith("$year-") && it.value.isFinite() }) {
            "Imported Binance daily values must have valid dates and finite amounts in the selected year."
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val merged = loadStrict(context).associateBy { it.date }.toMutableMap()
        val yearPrefix = "$year-"
        merged.keys.filter { it.startsWith(yearPrefix) }.toList().forEach { day ->
            val previous = merged.getValue(day)
            merged[day] = previous.copy(futuresPnl = daily[day] ?: 0.0, futuresIncomeByType = emptyMap())
        }
        daily.forEach { (day, amount) ->
            val previous = merged[day]
            merged[day] = BinanceDailyResult(day, previous?.spotPnl ?: 0.0, amount)
        }
        val array = JSONArray()
        merged.values.sortedBy { it.date }.forEach { array.put(toJson(it)) }
        prefs.edit().putString("daily", array.toString()).putLong("last_sync", System.currentTimeMillis()).apply()
    }

    /** Restores a full pre-import year snapshot, including income-type detail, while retaining current Spot values. */
    fun replaceFuturesYearRecords(context: Context, year: Int, backup: List<BinanceDailyResult>) {
        require(year in 2018..2026) { "Select a year from 2018 through 2026." }
        require(backup.all { isValidBinanceCalendarDate(it.date) && it.date.startsWith("$year-") &&
            it.spotPnl.isFinite() && it.futuresPnl.isFinite() && it.futuresIncomeByType.values.all(Double::isFinite) }) {
            "Recovery snapshot contains invalid rows."
        }
        require(backup.map { it.date }.distinct().size == backup.size) { "Recovery snapshot contains duplicate dates." }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val merged = loadStrict(context).associateBy { it.date }.toMutableMap()
        merged.keys.filter { it.startsWith("$year-") }.toList().forEach { day ->
            val previous = merged.getValue(day)
            merged[day] = previous.copy(futuresPnl = 0.0, futuresIncomeByType = emptyMap())
        }
        backup.distinctBy { it.date }.forEach { saved ->
            val current = merged[saved.date]
            merged[saved.date] = saved.copy(spotPnl = current?.spotPnl ?: saved.spotPnl)
        }
        val array = JSONArray()
        merged.values.sortedBy { it.date }.forEach { array.put(toJson(it)) }
        check(prefs.edit().putString("daily", array.toString()).commit()) {
            "Could not commit restored Binance Futures records."
        }
    }

    /** Replace the complete saved daily import during an explicit backup restore. */
    fun replaceAll(context: Context, data: List<BinanceDailyResult>) {
        validateBinanceDailyHistory(data)
        val array = JSONArray()
        data.distinctBy { it.date }.sortedBy { it.date }.forEach { array.put(toJson(it)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("daily", array.toString()).putLong("last_sync", System.currentTimeMillis()).apply()
    }

    /** Backward-compatible save for callers that provide complete combined daily rows. */
    fun save(context: Context, data: List<BinanceDailyResult>) {
        // Validate before merging so this compatibility write path cannot bypass strict history checks.
        validateBinanceDailyHistory(data)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val merged = loadStrict(context).associateBy { it.date }.toMutableMap()
        data.forEach { merged[it.date] = it }
        validateBinanceDailyHistory(merged.values.toList())
        val array = JSONArray()
        merged.values.sortedBy { it.date }.forEach { array.put(toJson(it)) }
        check(prefs.edit().putString("daily", array.toString()).putLong("last_sync", System.currentTimeMillis()).commit()) {
            "Could not commit Binance daily history."
        }
    }

    /**
     * Strict reader for write paths. Unlike the display-oriented load(), this never turns
     * corrupt or partially invalid persisted history into an empty list.
     */
    fun loadStrict(context: Context): List<BinanceDailyResult> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("daily", "[]")
            ?: "[]"
        val array = JSONArray(raw)
        val rows = (0 until array.length()).map { index ->
            val json = array.getJSONObject(index)
            val date = json.getString("date")
            require(isValidBinanceCalendarDate(date)) { "Saved Binance history contains an invalid date." }
            val spot = json.getDouble("spotPnl")
            val futures = json.getDouble("futuresPnl")
            require(spot.isFinite() && futures.isFinite()) { "Saved Binance history contains a non-finite P&L value." }
            val breakdownJson = if (json.has("futuresIncomeByType")) {
                json.getJSONObject("futuresIncomeByType")
            } else JSONObject()
            val breakdown = buildMap {
                val keys = breakdownJson.keys()
                while (keys.hasNext()) {
                    val type = keys.next()
                    val amount = breakdownJson.getDouble(type)
                    require(amount.isFinite()) { "Saved Binance history contains an invalid income component." }
                    put(type, amount)
                }
            }
            BinanceDailyResult(date, spot, futures, breakdown)
        }
        validateBinanceDailyHistory(rows)
        return rows
    }

    /** Read-only UI fallback. Mutation paths must use loadStrict(). */
    fun load(context: Context): List<BinanceDailyResult> = try {
        loadStrict(context)
    } catch (_: Exception) {
        emptyList()
    }

    /** Explicitly clears imported/synced daily P&L history; manual journal entries are stored elsewhere. */
    fun clear(context: Context) {
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()) {
            "Could not clear saved Binance daily history."
        }
    }

    fun lastSync(context: Context): Long = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("last_sync", 0L)

    fun lastFastRefresh(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("last_fast_refresh", 0L)

    fun markFastRefresh(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("last_fast_refresh", System.currentTimeMillis()).apply()
    }
}

object BinanceAccountSnapshotRunner {
    /** Refreshes live Spot valuation and USDⓈ-M Futures equity without changing the P&L journal. */
    suspend fun refresh(context: Context): BinanceAccountSnapshot = withContext(Dispatchers.IO) {
        val credentials = BinanceCredentialStore(context).read()
            ?: error("Connect a read-only Binance API key to load account balance.")
        val api = BinanceApi(credentials.first, credentials.second)
        val spot = api.spotPortfolioBalance()
        val futures = api.futuresAccountBalance()
        BinanceAccountSnapshotStore(context).save(spot, futures)
        BinanceAccountSnapshotStore(context).load()
            ?: error("Binance balance was fetched but could not be saved.")
    }
}

object BinanceSyncRunner {
    suspend fun sync(context: Context) = withContext(Dispatchers.IO) {
        val credentials = BinanceCredentialStore(context).read() ?: error("Save Binance read-only API credentials first.")
        BinanceAccountSnapshotRunner.refresh(context)
        val api = BinanceApi(credentials.first, credentials.second)
        val spot = api.spotDailyPnl()
        val futuresIncome = api.futuresDailyIncomeByType()
        val futures = futuresIncome.mapValues { (_, values) -> values.values.sum() }
        BinanceSyncData.merge(context, spot, futures, futuresIncome)
    }

    /** Date-range Futures income backfill; preserves saved Spot rows and other dates. */
    suspend fun syncHistoricalFuturesIncome(context: Context, startTime: Long, endTime: Long) =
        withContext(Dispatchers.IO) {
            val credentials = BinanceCredentialStore(context).read()
                ?: error("Save Binance read-only API credentials first.")
            val income = BinanceApi(credentials.first, credentials.second)
                .futuresDailyIncomeByType(startTime, endTime)
            val totals = income.mapValues { (_, components) -> components.values.sum() }
            BinanceSyncData.merge(context, emptyMap(), totals, income)
        }

    /**
     * Lightweight foreground reconciliation: refreshes the current and previous UTC income days
     * without re-fetching Spot history or the account-balance endpoints.
     */
    suspend fun refreshRecentFuturesPnl(context: Context) = withContext(Dispatchers.IO) {
        val credentials = BinanceCredentialStore(context).read()
            ?: error("Save Binance read-only API credentials first.")
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, -1)
        }
        val api = BinanceApi(credentials.first, credentials.second)
        val fetched = api.futuresDailyIncomeByType(utc.timeInMillis).toMutableMap()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val yesterday = dateFormat.format(Date(utc.timeInMillis))
        val today = dateFormat.format(Date())
        fetched.putIfAbsent(yesterday, emptyMap())
        fetched.putIfAbsent(today, emptyMap())
        val totals = fetched.mapValues { (_, values) -> values.values.sum() }
        BinanceSyncData.merge(context, emptyMap(), totals, fetched)
    }
}

class BinanceDailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (BinanceCredentialStore(applicationContext).read() == null) Result.success()
        else { BinanceSyncRunner.sync(applicationContext); Result.success() }
    } catch (_: Exception) { Result.retry() }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<BinanceDailyWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("binance_daily_trade_sync", ExistingPeriodicWorkPolicy.UPDATE, request)
        }
        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork("binance_daily_trade_sync")
    }
}

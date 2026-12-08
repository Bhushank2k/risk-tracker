package com.risktracker.app

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Small process-wide cache for public Binance Futures GET responses.
 *
 * The same endpoint/path is shared by Daily Trade Ideas, Unified SMC and Coin
 * Explosion Radar. Entries are only served inside their endpoint-specific TTL;
 * there is deliberately no stale-on-error fallback for safety-sensitive market data.
 */
internal class BoundedMarketDataCache(
    private val maxEntries: Int = 96,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class Entry(val fetchedAt: Long, val body: String)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val inFlight = ConcurrentHashMap<String, CompletableFuture<String>>()

    init {
        require(maxEntries > 0)
    }

    fun get(path: String, ttlMs: Long, loader: () -> String): String {
        require(path.isNotBlank())
        val now = clock()
        if (ttlMs > 0L) {
            entries[path]?.let { cached ->
                if (now - cached.fetchedAt in 0..ttlMs) return cached.body
                entries.remove(path, cached)
            }
        }

        val pending = CompletableFuture<String>()
        val existing = inFlight.putIfAbsent(path, pending)
        if (existing != null) return await(existing)

        try {
            // Re-check after becoming the single-flight owner.
            val afterWait = clock()
            if (ttlMs > 0L) {
                entries[path]?.let { cached ->
                    if (afterWait - cached.fetchedAt in 0..ttlMs) {
                        pending.complete(cached.body)
                        return cached.body
                    }
                }
            }
            val body = loader()
            // Avoid retaining unusually large payloads; they are still returned to the caller.
            if (ttlMs > 0L && body.length <= MAX_CACHEABLE_RESPONSE_CHARS) {
                entries[path] = Entry(clock(), body)
                trim()
            }
            pending.complete(body)
            return body
        } catch (error: Throwable) {
            pending.completeExceptionally(error)
            throw error
        } finally {
            inFlight.remove(path, pending)
        }
    }

    private fun await(future: CompletableFuture<String>): String = try {
        future.get()
    } catch (error: java.util.concurrent.ExecutionException) {
        val cause = error.cause ?: error
        when (cause) {
            is RuntimeException -> throw cause
            is Error -> throw cause
            else -> throw IllegalStateException("Shared market-data request failed", cause)
        }
    }

    private fun trim() {
        val overflow = entries.size - maxEntries
        if (overflow <= 0) return
        entries.entries.sortedBy { it.value.fetchedAt }.take(overflow).forEach { oldest ->
            entries.remove(oldest.key, oldest.value)
        }
    }

    internal fun clearForTests() {
        entries.clear()
        inFlight.clear()
    }

    internal fun sizeForTests(): Int = entries.size

    companion object {
        private const val MAX_CACHEABLE_RESPONSE_CHARS = 2_000_000
    }
}

/** TTLs are intentionally short for live market data and longer only for static metadata. */
internal object SharedMarketDataHttpCache {
    private val cache = BoundedMarketDataCache()
    private val requestLock = Any()
    @Volatile private var nextRequestAtMs: Long = 0L
    @Volatile private var cooldownUntilMs: Long = 0L

    fun get(path: String, loader: () -> String): String =
        cache.get(path, ttlFor(path)) {
            waitForRequestSlot()
            try {
                loader()
            } catch (error: Throwable) {
                val message = error.message.orEmpty()
                val cooldownMs = when {
                    message.contains("HTTP 418") -> 15 * 60_000L
                    message.contains("HTTP 429") -> 2 * 60_000L
                    else -> 0L
                }
                if (cooldownMs > 0L) {
                    synchronized(requestLock) {
                        cooldownUntilMs = maxOf(cooldownUntilMs, System.currentTimeMillis() + cooldownMs)
                    }
                }
                throw error
            }
        }

    private fun waitForRequestSlot() {
        synchronized(requestLock) {
            val now = System.currentTimeMillis()
            val waitMs = maxOf(cooldownUntilMs - now, nextRequestAtMs - now, 0L)
            if (waitMs > 0L) Thread.sleep(waitMs)
            nextRequestAtMs = System.currentTimeMillis() + 150L
        }
    }

    internal fun ttlFor(path: String): Long = when {
        path.startsWith("/fapi/v1/exchangeInfo") -> 6 * 60 * 60_000L
        path.startsWith("/fapi/v1/ticker/24hr") -> 5_000L
        path.startsWith("/fapi/v1/premiumIndex") -> 3_000L
        path.startsWith("/fapi/v1/ticker/bookTicker") -> 1_500L
        path.startsWith("/futures/data/openInterestHist") -> 15_000L
        path.startsWith("/fapi/v1/klines") -> candleTtl(path)
        else -> 0L
    }

    private fun candleTtl(path: String): Long {
        val interval = Regex("(?:^|[?&])interval=([^&]+)").find(path)?.groupValues?.getOrNull(1)
        return when (interval) {
            "1m" -> 20_000L
            "5m" -> 4 * 60_000L
            "15m" -> 4 * 60_000L
            "1h" -> 2 * 60_000L
            "4h" -> 10 * 60_000L
            "1d" -> 30 * 60_000L
            else -> 0L
        }
    }
}

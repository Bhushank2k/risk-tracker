package com.risktracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SharedMarketDataCacheTest {
    @Test fun reusesOnlyFreshResponses() {
        var now = 1_000L
        val cache = BoundedMarketDataCache(clock = { now })
        var loads = 0
        val first = cache.get("/fapi/v1/ticker/24hr", 5_000L) { loads++; "snapshot-1" }
        val second = cache.get("/fapi/v1/ticker/24hr", 5_000L) { loads++; "snapshot-2" }
        assertEquals("snapshot-1", first)
        assertEquals(first, second)
        assertEquals(1, loads)

        now += 5_001L
        val refreshed = cache.get("/fapi/v1/ticker/24hr", 5_000L) { loads++; "snapshot-2" }
        assertEquals("snapshot-2", refreshed)
        assertEquals(2, loads)
    }

    @Test fun doesNotCacheFailedResponses() {
        val cache = BoundedMarketDataCache()
        assertThrows(IllegalStateException::class.java) {
            cache.get("/fapi/v1/ticker/24hr", 5_000L) { error("network down") }
        }
        assertEquals(0, cache.sizeForTests())
        assertEquals("recovered", cache.get("/fapi/v1/ticker/24hr", 5_000L) { "recovered" })
    }

    @Test fun boundsRetainedEntries() {
        val cache = BoundedMarketDataCache(maxEntries = 2)
        cache.get("a", 10_000L) { "a" }
        cache.get("b", 10_000L) { "b" }
        cache.get("c", 10_000L) { "c" }
        assertEquals(2, cache.sizeForTests())
    }

    @Test fun sharesConcurrentRequestsForTheSamePath() {
        val cache = BoundedMarketDataCache()
        val loads = AtomicInteger()
        val enteredLoader = CountDownLatch(1)
        val releaseLoader = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit<String> {
                cache.get("same", 10_000L) {
                    loads.incrementAndGet()
                    enteredLoader.countDown()
                    releaseLoader.await(2, TimeUnit.SECONDS)
                    "shared"
                }
            }
            enteredLoader.await(2, TimeUnit.SECONDS)
            val second = pool.submit<String> { cache.get("same", 10_000L) { loads.incrementAndGet(); "duplicate" } }
            releaseLoader.countDown()
            assertEquals("shared", first.get(2, TimeUnit.SECONDS))
            assertEquals("shared", second.get(2, TimeUnit.SECONDS))
            assertEquals(1, loads.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun liveAndCandleEndpointsUseShortBoundedTtls() {
        assertEquals(5_000L, SharedMarketDataHttpCache.ttlFor("/fapi/v1/ticker/24hr"))
        assertEquals(1_500L, SharedMarketDataHttpCache.ttlFor("/fapi/v1/ticker/bookTicker"))
        assertEquals(120_000L, SharedMarketDataHttpCache.ttlFor("/fapi/v1/klines?symbol=BTCUSDT&interval=1h&limit=120"))
        assertEquals(0L, SharedMarketDataHttpCache.ttlFor("/fapi/v1/unknown"))
    }
}

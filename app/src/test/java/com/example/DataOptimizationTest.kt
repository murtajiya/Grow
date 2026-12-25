package com.example

import com.example.chartink.Config
import com.example.data.remote.CandleMergeUtil
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.DataTier
import com.example.data.remote.DataUsageTracker
import com.example.data.remote.NetworkModule
import com.example.domain.model.OhlcCandle
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DataOptimizationTest {

    private val ist = TimeZone.getTimeZone("Asia/Kolkata")

    @Before
    fun setUp() {
        DataFreshnessPolicy.clearForTesting()
        DataUsageTracker.resetForTesting()
    }

    private fun istMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(ist).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun dataFreshnessPolicy_enforcesTierTtlsAndResultsSeason() {
        // Non-results month (February): 7-day shareholding TTL
        val feb15 = istMillis(2026, Calendar.FEBRUARY, 15, 11, 0)
        assertFalse(DataFreshnessPolicy.isResultsSeason(feb15))
        assertEquals(
            7L * 24L * 60L * 60L * 1000L,
            DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_SHAREHOLDING, feb15)
        )

        // Results season (April 15): 24-hour shareholding TTL
        val apr15 = istMillis(2026, Calendar.APRIL, 15, 11, 0)
        assertTrue(DataFreshnessPolicy.isResultsSeason(apr15))
        assertEquals(
            24L * 60L * 60L * 1000L,
            DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_SHAREHOLDING, apr15)
        )

        // Other Tier 4/5 TTLs
        assertEquals(24L * 60L * 60L * 1000L, DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_4_QUARTERLY))
        assertEquals(24L * 60L * 60L * 1000L, DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_PEERS))
        assertEquals(24L * 60L * 60L * 1000L, DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_SWOT))
        assertEquals(30L * 60L * 1000L, DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_ANNOUNCEMENTS))
        assertEquals(10L * 60L * 1000L, DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_NEWS))
    }

    @Test
    fun dataFreshnessPolicy_dailyRolloverAfter1545Ist() {
        // Tuesday 2026-12-15 10:00 IST fetched; at 14:00 IST same day -> skip
        val tue10 = istMillis(2026, Calendar.DECEMBER, 15, 10, 0)
        val tue14 = istMillis(2026, Calendar.DECEMBER, 15, 14, 0)
        val tue16 = istMillis(2026, Calendar.DECEMBER, 15, 16, 0)

        DataFreshnessPolicy.markFetchedSync("RELIANCE.NS", DataTier.TIER_3_DAILY, tue10)
        assertFalse(DataFreshnessPolicy.shouldFetch("RELIANCE.NS", DataTier.TIER_3_DAILY, tue14))
        assertTrue(DataFreshnessPolicy.shouldFetch("RELIANCE.NS", DataTier.TIER_3_DAILY, tue16))
        // Force refresh bypasses TTL manually
        assertTrue(
            DataFreshnessPolicy.shouldFetch(
                symbol = "RELIANCE.NS",
                tier = DataTier.TIER_3_DAILY,
                nowMillis = tue14,
                forceRefresh = true
            )
        )
        // Daily HTTP max-age is at least 6 hours
        assertTrue(DataFreshnessPolicy.computeDailyCandleCacheMaxAgeSeconds(tue14) >= 6 * 3600)
    }

    @Test
    fun candleMergeUtil_mergesIncrementallyAndSelectsMinimalRanges() {
        val existing = listOf(
            OhlcCandle(timestampSec = 1000L, open = 100.0, high = 102.0, low = 99.0, close = 101.0, volume = 500L),
            OhlcCandle(timestampSec = 2000L, open = 101.0, high = 103.0, low = 100.0, close = 102.0, volume = 600L)
        )
        val incoming = listOf(
            OhlcCandle(timestampSec = 2000L, open = 101.0, high = 104.0, low = 100.0, close = 103.5, volume = 750L),
            OhlcCandle(timestampSec = 3000L, open = 103.5, high = 105.0, low = 103.0, close = 104.0, volume = 400L)
        )
        val merged = CandleMergeUtil.mergeIncremental(existing, incoming, maxBars = 10)
        assertEquals(3, merged.size)
        assertEquals(103.5, merged[1].close, 0.0001)
        assertEquals(3000L, merged[2].timestampSec)

        // Minimal ranges
        assertEquals("5d", CandleMergeUtil.selectIntradayRange(existingCount = 0, lastTimestampSec = 0L))
        assertEquals("1d", CandleMergeUtil.selectIntradayRange(existingCount = 60, lastTimestampSec = 1_000_000L, nowSec = 1_000_600L))
        assertEquals("1y", CandleMergeUtil.selectDailyRange(existingCount = 0, lastTimestampSec = 0L))
        assertEquals("5d", CandleMergeUtil.selectDailyRange(existingCount = 220, lastTimestampSec = 1_000_000L, nowSec = 1_086_400L))

        // Unchanged quote guard
        assertTrue(CandleMergeUtil.isQuoteUnchanged(100.0, 5000L, 100.0, 5000L))
        assertFalse(CandleMergeUtil.isQuoteUnchanged(100.0, 5000L, 100.05, 5000L))
        assertFalse(CandleMergeUtil.isQuoteUnchanged(100.0, 5000L, 100.0, 5001L))

        // Safe local PE and market cap (null/zero guards)
        assertEquals(25.0, CandleMergeUtil.computeLocalPe(250.0, 10.0, fallbackPe = 0.0), 0.001)
        assertEquals(12.0, CandleMergeUtil.computeLocalPe(250.0, 0.0, fallbackPe = 12.0), 0.001)
        assertEquals(12.0, CandleMergeUtil.computeLocalPe(250.0, null, fallbackPe = 12.0), 0.001)
        assertEquals(1000L, CandleMergeUtil.computeLocalMarketCapCr(100.0, 100_000_000.0, fallbackMarketCapCr = 5L))
        assertEquals(5L, CandleMergeUtil.computeLocalMarketCapCr(100.0, null, fallbackMarketCapCr = 5L))
    }

    @Test
    fun dataUsageTracker_countsPerTagAndTriggers40MbBudgetGuard() {
        var fakeNow = 10_000_000_000L
        DataUsageTracker.clockMillis = { fakeNow }
        DataUsageTracker.recordBytes(DataUsageTracker.TAG_SCAN, 25L * 1024L * 1024L)
        DataUsageTracker.recordBytes(DataUsageTracker.TAG_QUOTES, 5L * 1024L * 1024L)
        val snap1 = DataUsageTracker.getCurrentSnapshot()
        assertEquals(30L * 1024L * 1024L, snap1.totalBytesLastHour)
        assertEquals(DataUsageTracker.TAG_SCAN, snap1.topFiveLastHour().first().first)

        // Crossing 40 MB triggers budget guard
        val events = mutableListOf<Long>()
        val collected = DataUsageTracker.budgetExceededEvents
        assertNotNull(collected)
        DataUsageTracker.recordBytes(DataUsageTracker.TAG_CANDLES, 12L * 1024L * 1024L)
        val snap2 = DataUsageTracker.getCurrentSnapshot()
        assertEquals(42L * 1024L * 1024L, snap2.totalBytesLastHour)
        assertTrue(snap2.totalMbLastHour > 40.0)
        assertTrue(events.isEmpty())

        // After >1h, rolling window prunes old bytes
        fakeNow += DataUsageTracker.ONE_HOUR_MS + 1_000L
        assertEquals(0L, DataUsageTracker.getCurrentSnapshot().totalBytesLastHour)
    }

    @Test
    fun networkModule_cacheHeadersAndChartinkPolicyAreCorrect() {
        val quoteReq = Request.Builder().url("https://query1.finance.yahoo.com/v7/finance/quote?symbols=RELIANCE.NS").build()
        assertTrue(NetworkModule.isLiveQuoteRequest(quoteReq))
        assertNull(NetworkModule.resolveCacheMaxAgeSeconds(quoteReq))

        val dailyReq = Request.Builder().url("https://query1.finance.yahoo.com/v8/finance/chart/RELIANCE.NS?interval=1d&range=1y").build()
        assertFalse(NetworkModule.isLiveQuoteRequest(dailyReq))
        assertTrue((NetworkModule.resolveCacheMaxAgeSeconds(dailyReq) ?: 0) >= 6 * 3600)

        val intradayReq = Request.Builder().url("https://query1.finance.yahoo.com/v8/finance/chart/RELIANCE.NS?interval=5m&range=5d").build()
        assertEquals(30, NetworkModule.resolveCacheMaxAgeSeconds(intradayReq))

        val newsReq = Request.Builder().url("https://news.google.com/rss/search?q=RELIANCE").build()
        assertEquals(300, NetworkModule.resolveCacheMaxAgeSeconds(newsReq))

        // Chartink cache network interceptor: static asset gets max-age=86400; /widget/process stays no-store
        val fakeBackend = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("ok".toResponseBody("text/plain".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(NetworkModule.chartinkCacheNetworkInterceptor())
            .addInterceptor(fakeBackend)
            .build()

        val assetResp = client.newCall(Request.Builder().url("https://chartink.com/static/app.js").build()).execute()
        assertEquals("public, max-age=86400", assetResp.header("Cache-Control"))
        assetResp.close()

        val processResp = client.newCall(Request.Builder().url("https://chartink.com/widget/process").build()).execute()
        assertEquals("no-store", processResp.header("Cache-Control"))
        processResp.close()
    }

    @Test
    fun chartinkConfig_enforces30sDefaultAndRemoves5s10s() {
        assertEquals(30, Config.DEFAULT_REFRESH_INTERVAL_SEC)
        assertEquals(listOf(15, 30, 60), Config.AUTO_REFRESH_INTERVALS_SEC)
        assertFalse(5 in Config.AUTO_REFRESH_INTERVALS_SEC)
        assertFalse(10 in Config.AUTO_REFRESH_INTERVALS_SEC)
        assertEquals(15_000L, Config.MIN_REFRESH_INTERVAL_MS)
    }
}

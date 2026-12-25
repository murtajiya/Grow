package com.example.data.remote

import com.example.data.local.TierFreshnessDao
import com.example.data.local.TierFreshnessEntity
import com.example.util.MarketHoursUtil
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class DataTier(val key: String) {
    TIER_1_LIVE("tier1_live"),
    TIER_2_INTRADAY("tier2_intraday"),
    TIER_3_DAILY("tier3_daily"),
    TIER_4_QUARTERLY("tier4_quarterly"),
    TIER_5_SHAREHOLDING("tier5_shareholding"),
    TIER_5_ANNOUNCEMENTS("tier5_announcements"),
    TIER_5_PEERS("tier5_peers"),
    TIER_5_SWOT("tier5_swot"),
    TIER_5_NEWS("tier5_news")
}

/**
 * Single authoritative Data Tiering Policy enforcing TTLs and persisting per-symbol `fetchedAt`
 * timestamps in Room so freshness survives app restarts.
 *
 * - TIER 1 (LIVE): 10s Data Saver / 3s Live mode (QuoteHub only)
 * - TIER 2 (INTRADAY): bar-close incremental (30s HTTP cache)
 * - TIER 3 (DAILY): once per trading day after 15:45 IST (or >24h at first launch)
 * - TIER 4 (QUARTERLY): 24h per symbol
 * - TIER 5 (FILINGS): shareholding 7d (daily during results season Jan/Apr/Jul/Oct 10–25),
 *   announcements 30m, peers 24h, SWOT 24h, news 10m
 */
object DataFreshnessPolicy {
    const val TIER_1_LIVE_SAVER_MS = 10_000L
    const val TIER_1_LIVE_FAST_MS = 3_000L
    const val TIER_2_INTRADAY_TTL_MS = 5L * 60L * 1000L
    const val TIER_3_DAILY_FALLBACK_TTL_MS = 24L * 60L * 60L * 1000L
    const val TIER_4_QUARTERLY_TTL_MS = 24L * 60L * 60L * 1000L
    const val TIER_5_SHAREHOLDING_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    const val TIER_5_SHAREHOLDING_RESULTS_TTL_MS = 24L * 60L * 60L * 1000L
    const val TIER_5_ANNOUNCEMENTS_TTL_MS = 30L * 60L * 1000L
    const val TIER_5_PEERS_TTL_MS = 24L * 60L * 60L * 1000L
    const val TIER_5_SWOT_TTL_MS = 24L * 60L * 60L * 1000L
    const val TIER_5_NEWS_TTL_MS = 10L * 60L * 1000L

    // HTTP Cache-Control max-age seconds
    const val HTTP_MAX_AGE_DAILY_CANDLES_MIN_SEC = 6 * 60 * 60 // 6h minimum
    const val HTTP_MAX_AGE_INTRADAY_CANDLES_SEC = 30
    const val HTTP_MAX_AGE_FUNDAMENTALS_SEC = 15 * 60
    const val HTTP_MAX_AGE_NEWS_SEC = 5 * 60
    const val HTTP_MAX_AGE_INSTRUMENT_MASTER_SEC = 24 * 60 * 60

    const val UNIVERSE_KEY = "__UNIVERSE__"

    private val memoryFetchedAt = ConcurrentHashMap<String, Long>()
    @Volatile
    private var tierFreshnessDao: TierFreshnessDao? = null
    @Volatile
    private var hydratedFromDb = false

    fun attachDao(dao: TierFreshnessDao) {
        tierFreshnessDao = dao
    }

    suspend fun hydrateFromRoom() {
        val dao = tierFreshnessDao ?: return
        if (hydratedFromDb) return
        val rows = runCatching { dao.getAll() }.getOrDefault(emptyList())
        for (row in rows) {
            memoryFetchedAt[cacheKey(row.symbol, row.tier)] = row.fetchedAtMillis
        }
        hydratedFromDb = true
    }

    private fun cacheKey(symbol: String, tierKey: String): String =
        "${symbol.trim().uppercase(Locale.US)}|$tierKey"

    fun normalizeSymbolKey(symbol: String): String {
        val trimmed = symbol.trim().uppercase(Locale.US)
        if (trimmed == UNIVERSE_KEY) return UNIVERSE_KEY
        return trimmed.substringBefore('.').ifBlank { trimmed }
    }

    fun isResultsSeason(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val cal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
        }
        val month = cal.get(Calendar.MONTH) // 0-based
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val isQuarterlyResultsMonth = month == Calendar.JANUARY ||
            month == Calendar.APRIL ||
            month == Calendar.JULY ||
            month == Calendar.OCTOBER
        return isQuarterlyResultsMonth && day in 10..25
    }

    fun ttlMillisFor(tier: DataTier, nowMillis: Long = System.currentTimeMillis()): Long = when (tier) {
        DataTier.TIER_1_LIVE -> TIER_1_LIVE_SAVER_MS
        DataTier.TIER_2_INTRADAY -> TIER_2_INTRADAY_TTL_MS
        DataTier.TIER_3_DAILY -> TIER_3_DAILY_FALLBACK_TTL_MS
        DataTier.TIER_4_QUARTERLY -> TIER_4_QUARTERLY_TTL_MS
        DataTier.TIER_5_SHAREHOLDING -> if (isResultsSeason(nowMillis)) {
            TIER_5_SHAREHOLDING_RESULTS_TTL_MS
        } else {
            TIER_5_SHAREHOLDING_TTL_MS
        }
        DataTier.TIER_5_ANNOUNCEMENTS -> TIER_5_ANNOUNCEMENTS_TTL_MS
        DataTier.TIER_5_PEERS -> TIER_5_PEERS_TTL_MS
        DataTier.TIER_5_SWOT -> TIER_5_SWOT_TTL_MS
        DataTier.TIER_5_NEWS -> TIER_5_NEWS_TTL_MS
    }

    fun getLastFetchedMillis(symbol: String, tier: DataTier): Long {
        val key = cacheKey(normalizeSymbolKey(symbol), tier.key)
        return memoryFetchedAt[key] ?: 0L
    }

    /**
     * Single synchronous freshness gate checking in-memory + Room-hydrated timestamps.
     * For [DataTier.TIER_3_DAILY], returns true once per trading day after 15:45 IST
     * (or if older than 24 hours / never fetched).
     */
    fun shouldFetch(
        symbol: String,
        tier: DataTier,
        nowMillis: Long = System.currentTimeMillis(),
        forceRefresh: Boolean = false,
        lastFetchedOverride: Long? = null
    ): Boolean {
        if (forceRefresh) return true
        val norm = normalizeSymbolKey(symbol)
        val stored = memoryFetchedAt[cacheKey(norm, tier.key)] ?: 0L
        val lastFetched = maxOf(stored, lastFetchedOverride ?: 0L)
        if (lastFetched <= 0L) return true
        val age = nowMillis - lastFetched
        if (age < 0L) return true

        return when (tier) {
            DataTier.TIER_3_DAILY -> shouldFetchDaily(lastFetched, nowMillis)
            else -> age >= ttlMillisFor(tier, nowMillis)
        }
    }

    suspend fun shouldFetchPersistent(
        symbol: String,
        tier: DataTier,
        nowMillis: Long = System.currentTimeMillis(),
        forceRefresh: Boolean = false,
        lastFetchedOverride: Long? = null
    ): Boolean {
        if (forceRefresh) return true
        val norm = normalizeSymbolKey(symbol)
        val key = cacheKey(norm, tier.key)
        if (!memoryFetchedAt.containsKey(key)) {
            val fromDb = runCatching {
                tierFreshnessDao?.getFetchedAt(norm, tier.key)
            }.getOrNull()
            if (fromDb != null && fromDb > 0L) {
                memoryFetchedAt[key] = fromDb
            }
        }
        return shouldFetch(
            symbol = norm,
            tier = tier,
            nowMillis = nowMillis,
            forceRefresh = false,
            lastFetchedOverride = lastFetchedOverride
        )
    }

    suspend fun markFetched(
        symbol: String,
        tier: DataTier,
        fetchedAtMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbolKey(symbol)
        val key = cacheKey(norm, tier.key)
        memoryFetchedAt[key] = fetchedAtMillis
        runCatching {
            tierFreshnessDao?.upsert(
                TierFreshnessEntity(
                    symbol = norm,
                    tier = tier.key,
                    fetchedAtMillis = fetchedAtMillis
                )
            )
        }
    }

    fun markFetchedSync(
        symbol: String,
        tier: DataTier,
        fetchedAtMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbolKey(symbol)
        memoryFetchedAt[cacheKey(norm, tier.key)] = fetchedAtMillis
    }

    fun shouldFetchDaily(lastFetchedMillis: Long, nowMillis: Long): Boolean {
        if (lastFetchedMillis <= 0L) return true
        val age = nowMillis - lastFetchedMillis
        if (age >= TIER_3_DAILY_FALLBACK_TTL_MS) return true
        val lastCloseBoundary = latestPassedDailyCloseMillis(nowMillis)
        return lastCloseBoundary > 0L && lastFetchedMillis < lastCloseBoundary
    }

    /**
     * Returns the most recent weekday 15:45 IST timestamp that is <= [nowMillis].
     */
    fun latestPassedDailyCloseMillis(nowMillis: Long): Long {
        val cal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 45)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis > nowMillis) {
            cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        while (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
            cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
        ) {
            cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        return cal.timeInMillis
    }

    /**
     * Computes HTTP `max-age` seconds for daily candles: at least 6 hours, extending until
     * the next trading day's 15:45 IST close.
     */
    fun computeDailyCandleCacheMaxAgeSeconds(nowMillis: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 45)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        while (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
            cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
        ) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        val secondsUntilClose = ((cal.timeInMillis - nowMillis) / 1_000L).toInt()
        return secondsUntilClose.coerceIn(HTTP_MAX_AGE_DAILY_CANDLES_MIN_SEC, 72 * 60 * 60)
    }

    fun clearForTesting() {
        memoryFetchedAt.clear()
        hydratedFromDb = false
        tierFreshnessDao = null
    }
}

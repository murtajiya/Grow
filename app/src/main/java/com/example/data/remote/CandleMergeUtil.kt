package com.example.data.remote

import com.example.domain.model.OhlcCandle

/**
 * Pure utilities for incremental OHLC candle merging, range selection, and safe local
 * valuation computation from persisted Tier 3/4 `eps` and `sharesOutstanding` fields.
 */
object CandleMergeUtil {

    /**
     * Merges [incoming] bars into [existing] bars deduplicated by `timestampSec`, sorted
     * ascending, and capped to the newest [maxBars] bars. Newer incoming bars replace
     * same-timestamp bars so the latest developing bar stays accurate.
     */
    fun mergeIncremental(
        existing: List<OhlcCandle>,
        incoming: List<OhlcCandle>,
        maxBars: Int = 260
    ): List<OhlcCandle> {
        if (existing.isEmpty()) return incoming.sortedBy { it.timestampSec }.takeLast(maxBars)
        if (incoming.isEmpty()) return existing.sortedBy { it.timestampSec }.takeLast(maxBars)
        val byTs = LinkedHashMap<Long, OhlcCandle>(existing.size + incoming.size)
        for (bar in existing) {
            if (bar.timestampSec > 0L) byTs[bar.timestampSec] = bar
        }
        for (bar in incoming) {
            if (bar.timestampSec > 0L) byTs[bar.timestampSec] = bar
        }
        val merged = byTs.values.sortedBy { it.timestampSec }
        return if (merged.size > maxBars) merged.takeLast(maxBars) else merged
    }

    /**
     * Selects the minimal Yahoo Finance `range` needed to fetch only bars newer than the
     * last stored timestamp in Room.
     */
    fun selectIntradayRange(
        existingCount: Int,
        lastTimestampSec: Long,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        if (existingCount >= 30 && lastTimestampSec > 0L) {
            val ageSec = (nowSec - lastTimestampSec).coerceAtLeast(0L)
            return if (ageSec <= 2L * 24L * 3600L) "1d" else "5d"
        }
        return "5d"
    }

    /**
     * Selects the minimal daily `range`: `1y` for cold fetch (unless a screener explicitly
     * requires deeper history), `5d`/`1mo` for incremental daily bar appends.
     */
    fun selectDailyRange(
        existingCount: Int,
        lastTimestampSec: Long,
        needsDeepHistory: Boolean = false,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        if (needsDeepHistory && existingCount < 400) return "2y"
        if (existingCount >= 200 && lastTimestampSec > 0L) {
            val ageDays = ((nowSec - lastTimestampSec) / 86_400L).coerceAtLeast(0L)
            return when {
                ageDays <= 4L -> "5d"
                ageDays <= 25L -> "1mo"
                ageDays <= 80L -> "3mo"
                else -> "1y"
            }
        }
        return "1y"
    }

    /**
     * Returns true if quote price and volume are unchanged within negligible tick noise,
     * allowing Room writes and state emissions to be skipped completely.
     */
    fun isQuoteUnchanged(
        oldPrice: Double,
        oldVolume: Long,
        newPrice: Double,
        newVolume: Long
    ): Boolean = kotlin.math.abs(oldPrice - newPrice) < 0.0001 && oldVolume == newVolume

    /**
     * Safe local P/E calculation (`price / eps`) guarding against null, zero, or non-finite values.
     */
    fun computeLocalPe(price: Double, eps: Double?, fallbackPe: Double = 0.0): Double {
        if (!price.isFinite() || price <= 0.0) return fallbackPe
        if (eps == null || !eps.isFinite() || kotlin.math.abs(eps) < 1e-6) return fallbackPe
        val pe = price / eps
        return if (pe.isFinite() && pe in -1000.0..5000.0) pe else fallbackPe
    }

    /**
     * Safe local Market Cap (in Crores INR) calculation (`price * sharesOutstanding / 1e7`).
     */
    fun computeLocalMarketCapCr(price: Double, sharesOutstanding: Double?, fallbackMarketCapCr: Long = 0L): Long {
        if (!price.isFinite() || price <= 0.0) return fallbackMarketCapCr
        if (sharesOutstanding == null || !sharesOutstanding.isFinite() || sharesOutstanding <= 0.0) {
            return fallbackMarketCapCr
        }
        val mcapCr = (price * sharesOutstanding) / 10_000_000.0
        return if (mcapCr.isFinite() && mcapCr >= 1.0) mcapCr.toLong() else fallbackMarketCapCr
    }
}

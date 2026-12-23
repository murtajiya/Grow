package com.example.domain.indicator

import com.example.domain.model.OhlcCandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class SupportResistanceLevel(
    val label: String,
    val price: Double,
    val touches: Int,
    val isResistance: Boolean,
    val score: Double = 0.0
)

data class SupportResistanceOverlay(
    val supports: List<SupportResistanceLevel> = emptyList(),
    val resistances: List<SupportResistanceLevel> = emptyList()
) {
    val isEmpty: Boolean get() = supports.isEmpty() && resistances.isEmpty()
}

/**
 * Single shared Support & Resistance engine across Screener Charts, Watchlist Charts,
 * Portfolio Charts, and the Single-Stock Full Chart view.
 *
 * Scans the last 80–120 candles on the active timeframe for swing-pivot highs and lows,
 * clusters nearby levels (~0.4%–0.8% tolerance) with >= 2 historical touches/rejections
 * weighted by volume confirmation and recency, and returns ONLY the top 1–2 strongest
 * Resistance zones (`R1`, `R2`) above LTP and 1–2 strongest Support zones (`S1`, `S2`) below LTP.
 */
object SupportResistanceEngine {

    private const val MAX_CACHE_ENTRIES = 240
    private val cache = ConcurrentHashMap<String, SupportResistanceOverlay>()

    fun buildCacheKey(
        symbol: String,
        timeframeLabel: String,
        candles: List<OhlcCandle>,
        referencePrice: Double
    ): String {
        val last = candles.lastOrNull()
        val normSym = symbol.trim().uppercase(Locale.US)
        val normTf = timeframeLabel.trim().uppercase(Locale.US)
        val priceBucket = if (referencePrice.isFinite() && referencePrice > 0.0) {
            (referencePrice * 2.0).toLong()
        } else {
            0L
        }
        return "$normSym|$normTf|${candles.size}|${last?.timestampSec ?: 0L}|$priceBucket"
    }

    /**
     * Returns cached levels immediately if already computed for this `symbol + timeframe`,
     * or computes them strictly on [Dispatchers.Default] and caches the result.
     */
    suspend fun getOrCompute(
        symbol: String,
        timeframeLabel: String,
        candles: List<OhlcCandle>,
        referencePrice: Double? = null,
        lookbackCount: Int = 110
    ): SupportResistanceOverlay {
        if (candles.size < 10) return SupportResistanceOverlay()
        val effRef = referencePrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: candles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return SupportResistanceOverlay()
        val key = buildCacheKey(symbol, timeframeLabel, candles, effRef)
        cache[key]?.let { return it }
        return withContext(Dispatchers.Default) {
            cache[key]?.let { return@withContext it }
            val computed = compute(candles = candles, referencePrice = effRef, lookbackCount = lookbackCount)
            putCached(key, computed)
            computed
        }
    }

    /**
     * Synchronous computation helper intended to be called from [Dispatchers.Default]
     * (e.g., inside `buildCachedChartSeries`) and optionally cached under `symbol + timeframe`.
     */
    fun computeCached(
        symbol: String,
        timeframeLabel: String,
        candles: List<OhlcCandle>,
        referencePrice: Double? = null,
        lookbackCount: Int = 110
    ): SupportResistanceOverlay {
        if (candles.size < 10) return SupportResistanceOverlay()
        val effRef = referencePrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: candles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return SupportResistanceOverlay()
        val key = buildCacheKey(symbol, timeframeLabel, candles, effRef)
        cache[key]?.let { return it }
        val computed = compute(candles = candles, referencePrice = effRef, lookbackCount = lookbackCount)
        putCached(key, computed)
        return computed
    }

    fun getCached(
        symbol: String,
        timeframeLabel: String,
        candles: List<OhlcCandle>,
        referencePrice: Double? = null
    ): SupportResistanceOverlay? {
        if (candles.size < 10) return null
        val effRef = referencePrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: candles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return null
        val key = buildCacheKey(symbol, timeframeLabel, candles, effRef)
        return cache[key]
    }

    private fun putCached(key: String, value: SupportResistanceOverlay) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            val iter = cache.keys.iterator()
            var removed = 0
            while (iter.hasNext() && removed < 60) {
                iter.next()
                iter.remove()
                removed++
            }
        }
        cache[key] = value
    }

    fun compute(
        candles: List<OhlcCandle>,
        referencePrice: Double? = null,
        lookbackCount: Int = 110
    ): SupportResistanceOverlay {
        val window = if (candles.size > lookbackCount) {
            candles.subList(candles.size - lookbackCount, candles.size)
        } else {
            candles
        }
        if (window.size < 10) return SupportResistanceOverlay()

        val ltp = referencePrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: window.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return SupportResistanceOverlay()

        var rangeSum = 0.0
        var rangeCount = 0
        var volSum = 0.0
        var volCount = 0
        for (c in window) {
            val r = c.high - c.low
            if (r.isFinite() && r > 0.0) {
                rangeSum += r
                rangeCount++
            }
            if (c.volume > 0L) {
                volSum += c.volume.toDouble()
                volCount++
            }
        }
        val avgRange = if (rangeCount > 0) rangeSum / rangeCount else ltp * 0.008
        val avgVolume = if (volCount > 0) volSum / volCount else 1.0

        // Tolerance clamped around ~0.4%–0.8% (scaled gently for wide/narrow volatility)
        val volScaledTol = avgRange * 0.35
        val clusterTolerance = volScaledTol.coerceIn(ltp * 0.004, ltp * 0.008)

        data class SwingPivot(
            val price: Double,
            val index: Int,
            val volRatio: Double,
            val isHigh: Boolean
        )

        val pivots = ArrayList<SwingPivot>(32)
        val lastCheck = window.size - 3
        for (i in 2..lastCheck) {
            val c = window[i]
            val volRatio = if (avgVolume > 0.0 && c.volume > 0L) {
                (c.volume.toDouble() / avgVolume).coerceIn(0.4, 3.0)
            } else {
                1.0
            }
            val isHigh = c.high >= window[i - 1].high &&
                c.high >= window[i - 2].high &&
                c.high >= window[i + 1].high &&
                c.high >= window[i + 2].high
            val isLow = c.low <= window[i - 1].low &&
                c.low <= window[i - 2].low &&
                c.low <= window[i + 1].low &&
                c.low <= window[i + 2].low
            if (isHigh && c.high.isFinite() && c.high > 0.0) {
                pivots.add(SwingPivot(price = c.high, index = i, volRatio = volRatio, isHigh = true))
            }
            if (isLow && c.low.isFinite() && c.low > 0.0) {
                pivots.add(SwingPivot(price = c.low, index = i, volRatio = volRatio, isHigh = false))
            }
        }

        if (pivots.isEmpty()) return SupportResistanceOverlay()

        data class ZoneCluster(
            var weightedPriceSum: Double,
            var weightSum: Double,
            var touches: Int,
            var volumeBoostSum: Double,
            var latestIdx: Int
        ) {
            val avgPrice: Double get() = weightedPriceSum / weightSum
        }

        val sortedPivots = pivots.sortedBy { it.price }
        val clusters = ArrayList<ZoneCluster>()
        for (p in sortedPivots) {
            val match = clusters.firstOrNull { abs(it.avgPrice - p.price) <= clusterTolerance }
            val w = p.volRatio
            if (match != null) {
                match.weightedPriceSum += p.price * w
                match.weightSum += w
                match.touches += 1
                match.volumeBoostSum += p.volRatio
                if (p.index > match.latestIdx) match.latestIdx = p.index
            } else {
                clusters.add(
                    ZoneCluster(
                        weightedPriceSum = p.price * w,
                        weightSum = w,
                        touches = 1,
                        volumeBoostSum = p.volRatio,
                        latestIdx = p.index
                    )
                )
            }
        }

        // Score clusters: strong preference for >= 2–3 touches, volume confirmation, and recency
        val minZoneGap = maxOf(clusterTolerance * 1.4, ltp * 0.0055)
        fun scoreCluster(cl: ZoneCluster): Double {
            val touchBonus = when {
                cl.touches >= 4 -> cl.touches * 130.0
                cl.touches == 3 -> cl.touches * 115.0
                else -> cl.touches * 85.0
            }
            val avgVolBoost = (cl.volumeBoostSum / cl.touches.coerceAtLeast(1)) * 30.0
            val recencyBonus = (cl.latestIdx.toDouble() / window.size.coerceAtLeast(1)) * 28.0
            val distPct = abs(cl.avgPrice - ltp) / ltp
            val proximityPenalty = (distPct * 120.0).coerceAtMost(90.0)
            return touchBonus + avgVolBoost + recencyBonus - proximityPenalty
        }

        fun selectTopLevels(
            isResistance: Boolean,
            prefix: String
        ): List<SupportResistanceLevel> {
            val eligible = clusters.filter { cl ->
                cl.touches >= 2 && if (isResistance) {
                    cl.avgPrice > ltp * 1.0012
                } else {
                    cl.avgPrice < ltp * 0.9988
                }
            }.sortedByDescending(::scoreCluster)

            val selected = ArrayList<ZoneCluster>(2)
            for (cl in eligible) {
                if (selected.none { abs(it.avgPrice - cl.avgPrice) < minZoneGap }) {
                    selected.add(cl)
                    if (selected.size == 2) break
                }
            }

            // Fallback: if no >=2 touch zone exists on one side, pick the single strongest extreme pivot
            if (selected.isEmpty()) {
                val singleFallback = clusters
                    .filter { cl ->
                        if (isResistance) cl.avgPrice > ltp * 1.0015 else cl.avgPrice < ltp * 0.9985
                    }
                    .sortedByDescending { cl ->
                        val vol = cl.volumeBoostSum / cl.touches.coerceAtLeast(1)
                        vol * 40.0 + (cl.latestIdx.toDouble() / window.size.coerceAtLeast(1)) * 25.0 -
                            (abs(cl.avgPrice - ltp) / ltp) * 80.0
                    }
                    .firstOrNull()
                if (singleFallback != null) {
                    selected.add(singleFallback)
                }
            }

            val ordered = if (isResistance) {
                selected.sortedBy { it.avgPrice }
            } else {
                selected.sortedByDescending { it.avgPrice }
            }
            return ordered.mapIndexed { idx, cl ->
                SupportResistanceLevel(
                    label = "$prefix${idx + 1}",
                    price = cl.avgPrice,
                    touches = cl.touches,
                    isResistance = isResistance,
                    score = scoreCluster(cl)
                )
            }
        }

        return SupportResistanceOverlay(
            supports = selectTopLevels(isResistance = false, prefix = "S"),
            resistances = selectTopLevels(isResistance = true, prefix = "R")
        )
    }
}

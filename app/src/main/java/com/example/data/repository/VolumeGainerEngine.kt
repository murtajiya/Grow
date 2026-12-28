package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.remote.NetworkModule
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Selectable Volume Gainer metrics shared by the Portfolio VG card, Table view dropdown,
 * and Watchlist dropdown.
 */
enum class VolumeGainerMetric(
    val label: String,
    val shortLabel: String,
    val tableSubLabel: String,
    val periodDays: Int
) {
    PREV("Prev Vol Change %", "Prev", "Prev", 1),
    SMA_5("Volume (SMA 5)", "SMA 5", "SMA 5", 5),
    SMA_10("Volume (SMA 10)", "SMA 10", "SMA 10", 10),
    SMA_20("Volume (SMA 20)", "SMA 20", "SMA 20", 20),
    SMA_30("Volume (SMA 30)", "SMA 30", "SMA 30", 30),
    SMA_50("Volume (SMA 50)", "SMA 50", "SMA 50", 50),
    SMA_100("Volume (SMA 100)", "SMA 100", "SMA 100", 100),
    SMA_200("Volume (SMA 200)", "SMA 200", "SMA 200", 200)
}

enum class VolumeGainerBand(val label: String) {
    SPIKE("Spike"),
    HIGH("High"),
    NORMAL("Normal"),
    LOW("Low")
}

@Immutable
data class VolumeGainerResult(
    val symbol: String,
    val currentVolume: Long = 0L,
    val prevChangePct: Double? = null,
    val sma5ChangePct: Double? = null,
    val sma10ChangePct: Double? = null,
    val sma20ChangePct: Double? = null,
    val sma30ChangePct: Double? = null,
    val sma50ChangePct: Double? = null,
    val sma100ChangePct: Double? = null,
    val sma200ChangePct: Double? = null,
    val vgScore: Int = 0,
    val band: VolumeGainerBand = VolumeGainerBand.NORMAL,
    val availableMetricsCount: Int = 0,
    val completedDaysCount: Int = 0,
    val updatedAtMillis: Long = 0L
) {
    val hasData: Boolean get() = availableMetricsCount > 0

    fun changePercentFor(metric: VolumeGainerMetric): Double? = when (metric) {
        VolumeGainerMetric.PREV -> prevChangePct
        VolumeGainerMetric.SMA_5 -> sma5ChangePct
        VolumeGainerMetric.SMA_10 -> sma10ChangePct
        VolumeGainerMetric.SMA_20 -> sma20ChangePct
        VolumeGainerMetric.SMA_30 -> sma30ChangePct
        VolumeGainerMetric.SMA_50 -> sma50ChangePct
        VolumeGainerMetric.SMA_100 -> sma100ChangePct
        VolumeGainerMetric.SMA_200 -> sma200ChangePct
    }
}

/** Daily volume bar stored in memory and persisted on disk (`timestampSec:volume`). */
data class DailyVolumeBar(
    val timestampSec: Long,
    val volume: Long
)

private data class CachedDailyVolumeSeries(
    val istDay: Long,
    val fetchedAtMillis: Long,
    val bars: List<DailyVolumeBar>
)

/**
 * Single source of truth for Volume Gainer (`VG`) metrics across Portfolio Cards, Table views
 * (Portfolio, Screener, Watchlist), and Watchlist Cards.
 *
 * Automatically fetches 1-year daily OHLCV volume bars (`range=1y&interval=1d` via Yahoo Finance,
 * `.NS` with `.BO` fallback) in the background on [Dispatchers.IO] for Portfolio, Watchlist, and
 * visible Screener symbols whenever missing or stale from a previous trading day, persists them
 * locally in a dedicated `SharedPreferences` disk cache keyed by `symbol + date`, filters invalid
 * (`<= 0`) bars, excludes today's incomplete/live bar from SMA denominators, and emits updated
 * [VolumeGainerResult] entries reactively on [results].
 */
object VolumeGainerEngine {

    private const val TAG = "VolumeGainerEngine"
    private const val CACHE_PREFS_NAME = "volume_gainer_daily_cache_v1"
    private const val KEY_PREFIX_BARS = "vg_bars_"
    private const val KEY_PREFIX_DAY = "vg_day_"
    private const val KEY_PREFIX_TS = "vg_ts_"

    private const val IST_OFFSET_SEC = 19_800L
    private const val SECONDS_PER_DAY = 86_400L
    private const val RETRY_BACKOFF_MS = 10 * 60_000L
    private const val MAX_CONCURRENT_FETCHES = 4
    private const val MAX_STORED_DAILY_BARS = 260
    private const val MIN_MEANINGFUL_YEAR_BARS = 80

    private const val WEIGHT_PREV = 0.15
    private const val WEIGHT_SMA_5 = 0.18
    private const val WEIGHT_SMA_10 = 0.16
    private const val WEIGHT_SMA_20 = 0.16
    private const val WEIGHT_SMA_30 = 0.12
    private const val WEIGHT_SMA_50 = 0.10
    private const val WEIGHT_SMA_100 = 0.07
    private const val WEIGHT_SMA_200 = 0.06

    private val computeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchSemaphore = Semaphore(MAX_CONCURRENT_FETCHES)

    private val _results = MutableStateFlow<Map<String, VolumeGainerResult>>(emptyMap())
    val results: StateFlow<Map<String, VolumeGainerResult>> = _results.asStateFlow()
    val resultsFlow: StateFlow<Map<String, VolumeGainerResult>> get() = results

    /** In-memory store of daily volume bars (hydrated from disk cache + 1Y network fetches). */
    private val dailyBarsCache = ConcurrentHashMap<String, CachedDailyVolumeSeries>(256)

    /** Latest known live volume & fallback previous volume per normalized symbol. */
    private val latestLiveVolume = ConcurrentHashMap<String, Long>(512)
    private val latestFallbackPrevVolume = ConcurrentHashMap<String, Long>(512)
    private val latestUpdatedMillis = ConcurrentHashMap<String, Long>(512)

    private val lastStockSignature = ConcurrentHashMap<String, String>(512)
    private val inFlightFetches = ConcurrentHashMap.newKeySet<String>()
    private val lastFailedFetchMillis = ConcurrentHashMap<String, Long>(128)
    private val batchRunning = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private val quotesBindingStarted = AtomicBoolean(false)

    @Volatile
    private var cachePrefs: SharedPreferences? = null

    @Volatile
    private var pendingStockBatch: List<IntradayStock>? = null

    private const val QUOTE_REACT_THROTTLE_MS = 350L

    /**
     * Subscribes directly to [MarketDataHub.quotesFlow] on [Dispatchers.Default] using
     * `conflate()` + a lightweight `350ms` throttle so live volume changes immediately recompute
     * `VG %` (`Prev`, `SMA 5`–`SMA 200`, `VG Score`) and push a new immutable map to UI collectors.
     */
    fun bindToQuotesFlow(quotesFlow: StateFlow<Map<String, IntradayStock>>) {
        if (!quotesBindingStarted.compareAndSet(false, true)) return
        computeScope.launch {
            quotesFlow
                .collect { quotesMap ->
                    if (quotesMap.isEmpty()) return@collect
                    processStockBatch(quotesMap.values.toList())
                    delay(QUOTE_REACT_THROTTLE_MS)
                }
        }
    }

    /**
     * Injectable daily fetcher for unit testing; defaults to Yahoo Finance
     * `v8/finance/chart/{symbol}?range=1y&interval=1d` (`.NS` then `.BO` fallback).
     */
    @Volatile
    internal var dailyVolumeFetcher: suspend (rawSymbol: String) -> List<DailyVolumeBar> =
        ::fetchYearDailyVolumeFromYahoo

    fun normalizeSymbol(rawSymbol: String): String {
        val trimmed = rawSymbol.trim().uppercase(Locale.US)
        if (trimmed.isEmpty()) return ""
        return trimmed.substringAfter(':').substringBefore('.').trim()
    }

    /**
     * Initializes the persistent disk cache once and immediately hydrates cached daily volume
     * bars on [Dispatchers.IO] so `SMA 5..200` populate on cold start without repeating API calls.
     */
    fun initIfNeeded(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
        cachePrefs = prefs
        ioScope.launch {
            runCatching { hydrateFromDiskCache(prefs) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "Failed to hydrate VG disk cache: ${err.message}")
                }
        }
    }

    fun resolve(
        snapshot: Map<String, VolumeGainerResult>,
        symbol: String
    ): VolumeGainerResult? {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty()) return null
        return snapshot[norm]
    }

    fun get(symbol: String): VolumeGainerResult? = resolve(_results.value, symbol)

    fun getResult(symbol: String): VolumeGainerResult? = get(symbol)

    fun bandForScore(score: Int): VolumeGainerBand = when {
        score >= 80 -> VolumeGainerBand.SPIKE
        score >= 60 -> VolumeGainerBand.HIGH
        score >= 40 -> VolumeGainerBand.NORMAL
        else -> VolumeGainerBand.LOW
    }

    /**
     * Publishes a batch of stocks from [MarketDataHub] ([QuoteHub]) on [Dispatchers.Default],
     * coalescing rapid bursts so only the latest snapshot is processed.
     */
    fun updateFromStocks(stocks: List<IntradayStock>) {
        if (stocks.isEmpty()) return
        pendingStockBatch = stocks
        if (!batchRunning.compareAndSet(false, true)) return
        computeScope.launch {
            try {
                while (true) {
                    val batch = pendingStockBatch ?: break
                    pendingStockBatch = null
                    processStockBatch(batch)
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                batchRunning.set(false)
                if (pendingStockBatch != null) {
                    val next = pendingStockBatch
                    pendingStockBatch = null
                    if (!next.isNullOrEmpty()) updateFromStocks(next)
                }
            }
        }
    }

    /**
     * Ensures 1-year daily volume history (`range=1y&interval=1d`) is loaded locally for each
     * supplied symbol (Portfolio, Watchlist, or visible Screener rows). Any symbol missing daily
     * history or stale from a previous IST trading day is fetched automatically on [Dispatchers.IO].
     */
    fun ensureDailyHistory(
        symbols: Collection<String>,
        liveVolumesBySymbol: Map<String, Long> = emptyMap(),
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        if (symbols.isEmpty()) return
        val todayIst = istDay(referenceTimeMillis / 1000L)
        val seenNorm = HashSet<String>(symbols.size * 2)

        for (raw in symbols) {
            val cleanedRaw = raw.trim().uppercase(Locale.US)
            val norm = normalizeSymbol(cleanedRaw)
            if (norm.isEmpty() || !seenNorm.add(norm)) continue

            val liveVol = liveVolumesBySymbol[cleanedRaw]
                ?: liveVolumesBySymbol[norm]
                ?: 0L
            if (liveVol > 0L) {
                latestLiveVolume[norm] = liveVol
            }

            if (!needsRemoteRefresh(norm, todayIst, referenceTimeMillis)) continue
            if (!inFlightFetches.add(norm)) continue

            ioScope.launch {
                try {
                    fetchSemaphore.withPermit {
                        // Re-check staleness inside permit in case another update populated it
                        if (!needsRemoteRefresh(norm, todayIst, System.currentTimeMillis())) {
                            return@withPermit
                        }
                        val fetchedBars = dailyVolumeFetcher(cleanedRaw)
                        val normalized = normalizeDailyVolumeBars(fetchedBars)
                            .takeLast(MAX_STORED_DAILY_BARS)
                        if (normalized.isNotEmpty()) {
                            val nowMillis = System.currentTimeMillis()
                            val nowIst = istDay(nowMillis / 1000L)
                            val existing = dailyBarsCache[norm]
                            val merged = if (existing != null && existing.bars.size > normalized.size) {
                                mergeDailyVolumeBars(existing.bars, normalized).takeLast(MAX_STORED_DAILY_BARS)
                            } else {
                                normalized
                            }
                            val entry = CachedDailyVolumeSeries(
                                istDay = nowIst,
                                fetchedAtMillis = nowMillis,
                                bars = merged
                            )
                            dailyBarsCache[norm] = entry
                            lastFailedFetchMillis.remove(norm)
                            lastStockSignature.remove(norm)
                            persistToDiskCache(norm, entry)
                            publishComputedResult(
                                norm = norm,
                                bars = merged,
                                referenceTimeMillis = maxOf(latestUpdatedMillis[norm] ?: 0L, nowMillis)
                            )
                        } else {
                            lastFailedFetchMillis[norm] = System.currentTimeMillis()
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    lastFailedFetchMillis[norm] = System.currentTimeMillis()
                    Log.w(TAG, "1y daily volume fetch failed for $norm: ${t.message}")
                } finally {
                    inFlightFetches.remove(norm)
                }
            }
        }
    }

    /**
     * Suspend entry point used by [com.example.service.DailyMaintenanceWorker] so daily 1-year
     * volume history caching completes inside WorkManager's battery/network-constrained execution.
     */
    suspend fun refreshDailyHistoryNow(
        symbols: Collection<String>,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        if (symbols.isEmpty()) return
        val todayIst = istDay(referenceTimeMillis / 1000L)
        val seenNorm = HashSet<String>(symbols.size * 2)

        for (raw in symbols) {
            val cleanedRaw = raw.trim().uppercase(Locale.US)
            val norm = normalizeSymbol(cleanedRaw)
            if (norm.isEmpty() || !seenNorm.add(norm)) continue
            if (!needsRemoteRefresh(norm, todayIst, referenceTimeMillis)) continue
            if (!inFlightFetches.add(norm)) continue
            try {
                fetchSemaphore.withPermit {
                    if (!needsRemoteRefresh(norm, todayIst, System.currentTimeMillis())) {
                        return@withPermit
                    }
                    val fetchedBars = dailyVolumeFetcher(cleanedRaw)
                    val normalized = normalizeDailyVolumeBars(fetchedBars)
                        .takeLast(MAX_STORED_DAILY_BARS)
                    if (normalized.isNotEmpty()) {
                        val nowMillis = System.currentTimeMillis()
                        val nowIst = istDay(nowMillis / 1000L)
                        val existing = dailyBarsCache[norm]
                        val merged = if (existing != null && existing.bars.size > normalized.size) {
                            mergeDailyVolumeBars(existing.bars, normalized).takeLast(MAX_STORED_DAILY_BARS)
                        } else {
                            normalized
                        }
                        val entry = CachedDailyVolumeSeries(
                            istDay = nowIst,
                            fetchedAtMillis = nowMillis,
                            bars = merged
                        )
                        dailyBarsCache[norm] = entry
                        lastFailedFetchMillis.remove(norm)
                        lastStockSignature.remove(norm)
                        persistToDiskCache(norm, entry)
                        publishComputedResult(
                            norm = norm,
                            bars = merged,
                            referenceTimeMillis = maxOf(latestUpdatedMillis[norm] ?: 0L, nowMillis)
                        )
                    } else {
                        lastFailedFetchMillis[norm] = System.currentTimeMillis()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastFailedFetchMillis[norm] = System.currentTimeMillis()
                Log.w(TAG, "Daily worker 1y volume fetch failed for $norm: ${t.message}")
            } finally {
                inFlightFetches.remove(norm)
            }
        }
    }

    /**
     * Absorbs a richer daily OHLCV candle series (e.g., 1Y chart load in Wide Charts or Stock Detail)
     * so `SMA 100` and `SMA 200` populate automatically and persist to disk with zero extra calls.
     */
    fun updateForDailyCandles(
        symbol: String,
        dailyCandles: List<OhlcCandle>,
        liveVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty() || dailyCandles.size < 2) return
        if (liveVolume > 0L) {
            latestLiveVolume[norm] = liveVolume
        }
        computeScope.launch {
            val incoming = normalizeDailyVolumeBars(dailyCandles.map { DailyVolumeBar(it.timestampSec, it.volume) })
            if (incoming.isEmpty()) return@launch

            val existing = dailyBarsCache[norm]
            val merged = mergeDailyVolumeBars(existing?.bars.orEmpty(), incoming).takeLast(MAX_STORED_DAILY_BARS)
            val nowIst = istDay(referenceTimeMillis / 1000L)
            val entry = CachedDailyVolumeSeries(
                istDay = maxOf(existing?.istDay ?: 0L, nowIst),
                fetchedAtMillis = referenceTimeMillis,
                bars = merged
            )
            dailyBarsCache[norm] = entry
            lastStockSignature.remove(norm)
            if (merged.size >= MIN_MEANINGFUL_YEAR_BARS || existing == null || merged.size > existing.bars.size) {
                persistToDiskCache(norm, entry)
            }
            publishComputedResult(
                norm = norm,
                bars = merged,
                referenceTimeMillis = referenceTimeMillis
            )
        }
    }

    /**
     * Synchronous computation from an [IntradayStock] (used as instant fallback before the
     * background StateFlow emission lands on cold start).
     */
    fun computeImmediate(stock: IntradayStock): VolumeGainerResult {
        val norm = normalizeSymbol(stock.metadata.symbol)
        val stockDaily = extractDailyVolumeBars(stock)
        val cachedDaily = dailyBarsCache[norm]?.bars
        val effectiveDaily = mergeDailyVolumeBars(cachedDaily.orEmpty(), stockDaily)
        val currentVol = stock.volume.takeIf { it > 0L } ?: latestLiveVolume[norm] ?: 0L
        return computeFromDailyVolumeBars(
            symbol = norm,
            rawDailyBars = effectiveDaily,
            currentVolume = currentVol,
            fallbackPrevVolume = stock.oneDayAgoVolume,
            referenceTimeMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    /**
     * Pure deterministic calculation over [OhlcCandle] daily bars (kept for compatibility).
     */
    fun computeFromDailyBars(
        symbol: String,
        rawDailyCandles: List<OhlcCandle>,
        currentVolume: Long,
        fallbackPrevVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): VolumeGainerResult = computeFromDailyVolumeBars(
        symbol = symbol,
        rawDailyBars = rawDailyCandles.map { DailyVolumeBar(it.timestampSec, it.volume) },
        currentVolume = currentVolume,
        fallbackPrevVolume = fallbackPrevVolume,
        referenceTimeMillis = referenceTimeMillis
    )

    /**
     * Pure deterministic calculation strictly over daily (`1d`) volume bars:
     * - Filters out invalid bars (`volume <= 0L` or `timestampSec <= 0L`).
     * - Excludes today's incomplete/live bar from SMA denominators.
     * - Computes `Prev` = `((currentVol - prevVol) / prevVol) * 100`.
     * - Computes `SMA N` = `((currentVol - smaN) / smaN) * 100` for `N` in `5, 10, 20, 30, 50, 100, 200`,
     *   where `smaN` averages the last `N` completed valid trading days' volume.
     * - Returns `null` cleanly when `completedBars.size < N` or `smaN <= 0`.
     */
    fun computeFromDailyVolumeBars(
        symbol: String,
        rawDailyBars: List<DailyVolumeBar>,
        currentVolume: Long,
        fallbackPrevVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): VolumeGainerResult {
        val norm = normalizeSymbol(symbol)
        val dailyBars = normalizeDailyVolumeBars(rawDailyBars)

        val todayIstDay = istDay(referenceTimeMillis / 1000L)
        val dow = ((((todayIstDay + 4L) % 7L) + 7L) % 7L).toInt() // 0=Sun..6=Sat (1970-01-01 was Thu)
        val isTradingWeekday = dow in 1..5
        val isMarketOpenNow = MarketHoursUtil.isIndianMarketOpen(referenceTimeMillis)

        var effectiveCurrentVol = currentVolume.coerceAtLeast(0L)
        val completedVolumes: List<Long> = if (dailyBars.isNotEmpty()) {
            val lastBar = dailyBars.last()
            val lastBarIstDay = istDay(lastBar.timestampSec)
            when {
                lastBarIstDay >= todayIstDay -> {
                    // Exclude today's incomplete/live bar from both Prev and SMA denominators.
                    // Trust live positive currentVolume instead of overwriting it with a possibly
                    // stale or poisoned today bar volume copied from yesterday.
                    if (effectiveCurrentVol <= 0L) {
                        effectiveCurrentVol = lastBar.volume
                    }
                    val priorBars = dailyBars.subList(0, dailyBars.lastIndex)
                    // Extra guard: if live volume is still unavailable (<= 0) and today's bar
                    // was poisoned with yesterday's exact volume, step back one bar rather than
                    // emitting a bogus 0.0%.
                    if (currentVolume <= 0L && priorBars.size >= 2 &&
                        lastBar.volume == priorBars.last().volume
                    ) {
                        priorBars.subList(0, priorBars.lastIndex).map { it.volume }
                    } else {
                        priorBars.map { it.volume }
                    }
                }
                isMarketOpenNow && effectiveCurrentVol > 0L -> {
                    // During active market hours, lastBar (istDay < today) IS the previous trading
                    // day's completed candle. Never drop it even if live volume happens to equal it.
                    dailyBars.map { it.volume }
                }
                (!isTradingWeekday || effectiveCurrentVol <= 0L || effectiveCurrentVol == lastBar.volume) &&
                    dailyBars.size >= 2 -> {
                    // Weekend, holiday, or pre-open snapshot where last completed bar IS the latest session
                    if (effectiveCurrentVol <= 0L) {
                        effectiveCurrentVol = lastBar.volume
                    }
                    dailyBars.subList(0, dailyBars.lastIndex).map { it.volume }
                }
                else -> {
                    dailyBars.map { it.volume }
                }
            }
        } else {
            emptyList()
        }

        val prevVol: Double? = when {
            completedVolumes.isNotEmpty() -> completedVolumes.last().takeIf { it > 0L }?.toDouble()
            fallbackPrevVolume > 0L -> fallbackPrevVolume.toDouble()
            else -> null
        }

        val prevPct = pctChange(effectiveCurrentVol, prevVol)
        val sma5Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 5))
        val sma10Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 10))
        val sma20Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 20))
        val sma30Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 30))
        val sma50Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 50))
        val sma100Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 100))
        val sma200Pct = pctChange(effectiveCurrentVol, smaOfLastCompleted(completedVolumes, 200))

        val weightedTerms = arrayOf(
            prevPct to WEIGHT_PREV,
            sma5Pct to WEIGHT_SMA_5,
            sma10Pct to WEIGHT_SMA_10,
            sma20Pct to WEIGHT_SMA_20,
            sma30Pct to WEIGHT_SMA_30,
            sma50Pct to WEIGHT_SMA_50,
            sma100Pct to WEIGHT_SMA_100,
            sma200Pct to WEIGHT_SMA_200
        )

        var weightedSum = 0.0
        var totalWeight = 0.0
        var availableCount = 0
        for ((pct, weight) in weightedTerms) {
            if (pct != null && pct.isFinite()) {
                weightedSum += subScoreForPctChange(pct) * weight
                totalWeight += weight
                availableCount++
            }
        }

        val score = if (totalWeight > 0.0) {
            (weightedSum / totalWeight).roundToInt().coerceIn(0, 100)
        } else {
            0
        }

        return VolumeGainerResult(
            symbol = norm,
            currentVolume = effectiveCurrentVol,
            prevChangePct = prevPct,
            sma5ChangePct = sma5Pct,
            sma10ChangePct = sma10Pct,
            sma20ChangePct = sma20Pct,
            sma30ChangePct = sma30Pct,
            sma50ChangePct = sma50Pct,
            sma100ChangePct = sma100Pct,
            sma200ChangePct = sma200Pct,
            vgScore = score,
            band = bandForScore(score),
            availableMetricsCount = availableCount,
            completedDaysCount = completedVolumes.size,
            updatedAtMillis = referenceTimeMillis
        )
    }

    /**
     * Maps a volume % change into a smooth, monotonic `0..100` sub-score aligned with:
     * - `0–39`: Low (well below average)
     * - `40–59`: Normal (around average to +25%)
     * - `60–79`: High (+25% to +100%)
     * - `80–100`: Spike (> +100%)
     */
    internal fun subScoreForPctChange(pct: Double): Double {
        if (!pct.isFinite()) return 45.0
        return when {
            pct <= -100.0 -> 0.0
            pct < 0.0 -> ((pct + 100.0) / 100.0) * 45.0
            pct <= 25.0 -> 45.0 + (pct / 25.0) * 14.0
            pct <= 100.0 -> 59.0 + ((pct - 25.0) / 75.0) * 20.0
            pct <= 300.0 -> 79.0 + ((pct - 100.0) / 200.0) * 16.0
            else -> {
                val excess = pct - 300.0
                (95.0 + 5.0 * (1.0 - (1.0 / (1.0 + excess / 300.0)))).coerceAtMost(100.0)
            }
        }
    }

    private fun needsRemoteRefresh(
        norm: String,
        todayIst: Long,
        nowMillis: Long
    ): Boolean {
        val lastFail = lastFailedFetchMillis[norm]
        if (lastFail != null && (nowMillis - lastFail) in 0L until RETRY_BACKOFF_MS) {
            return false
        }
        val cached = dailyBarsCache[norm] ?: return true
        if (cached.istDay < todayIst) return true
        // If only a tiny partial snapshot exists from MarketRepository (not fetched from 1y), allow 1y fetch once
        return cached.bars.isEmpty()
    }

    private suspend fun fetchYearDailyVolumeFromYahoo(rawSymbol: String): List<DailyVolumeBar> {
        val upper = rawSymbol.trim().uppercase(Locale.US)
        val norm = normalizeSymbol(upper)
        if (norm.isEmpty()) return emptyList()

        val candidates = if (upper.endsWith(".BO")) {
            listOf("$norm.BO", "$norm.NS")
        } else {
            listOf("$norm.NS", "$norm.BO")
        }

        for (candidate in candidates) {
            val primaryBars = runCatching {
                val resp = NetworkModule.yahooFinanceApi.getChart(
                    symbol = candidate,
                    interval = "1d",
                    range = "1y",
                    includePrePost = false
                )
                extractBarsFromChartResponse(resp.chart?.result?.firstOrNull())
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                emptyList()
            }
            if (primaryBars.isNotEmpty()) return primaryBars

            val fallbackBars = runCatching {
                val resp = NetworkModule.yahooFinanceFallbackApi.getChart(
                    symbol = candidate,
                    interval = "1d",
                    range = "1y",
                    includePrePost = false
                )
                extractBarsFromChartResponse(resp.chart?.result?.firstOrNull())
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                emptyList()
            }
            if (fallbackBars.isNotEmpty()) return fallbackBars
        }
        return emptyList()
    }

    private fun extractBarsFromChartResponse(
        result: com.example.data.remote.ChartResult?
    ): List<DailyVolumeBar> {
        if (result == null) return emptyList()
        val timestamps = result.timestamp ?: return emptyList()
        val volumes = result.indicators?.quote?.firstOrNull()?.volume ?: return emptyList()
        val size = minOf(timestamps.size, volumes.size)
        if (size == 0) return emptyList()
        val out = ArrayList<DailyVolumeBar>(size)
        for (i in 0 until size) {
            val ts = timestamps[i]
            val vol = volumes[i] ?: continue
            if (ts > 0L && vol > 0L) {
                out.add(DailyVolumeBar(timestampSec = ts, volume = vol))
            }
        }
        return out
    }

    private fun hydrateFromDiskCache(prefs: SharedPreferences) {
        val allEntries = prefs.all
        if (allEntries.isEmpty()) return
        val nowMillis = System.currentTimeMillis()
        val updates = LinkedHashMap<String, VolumeGainerResult>(allEntries.size / 3 + 4)

        for ((key, value) in allEntries) {
            if (!key.startsWith(KEY_PREFIX_BARS)) continue
            val norm = key.removePrefix(KEY_PREFIX_BARS)
            if (norm.isEmpty()) continue
            val encoded = value as? String ?: continue
            val rawBars = decodeCompactBars(encoded)
            if (rawBars.isEmpty()) continue
            val todayIst = istDay(nowMillis / 1000L)
            // Heal any previously poisoned disk-cached bar where a synthetic today bar copied
            // yesterday's exact volume (from old MarketRepository max(volume, lastDaily.volume)).
            val bars = if (rawBars.size >= 2 &&
                istDay(rawBars.last().timestampSec) >= todayIst &&
                rawBars.last().volume == rawBars[rawBars.lastIndex - 1].volume
            ) {
                rawBars.dropLast(1)
            } else {
                rawBars
            }
            if (bars.isEmpty()) continue
            val day = prefs.getLong("$KEY_PREFIX_DAY$norm", 0L)
            val ts = prefs.getLong("$KEY_PREFIX_TS$norm", 0L)
            dailyBarsCache[norm] = CachedDailyVolumeSeries(
                istDay = day,
                fetchedAtMillis = ts,
                bars = bars
            )
            val refMillis = latestUpdatedMillis[norm]?.takeIf { it > 0L } ?: nowMillis
            val currentVol = latestLiveVolume[norm] ?: 0L
            val fallbackPrev = latestFallbackPrevVolume[norm] ?: 0L
            updates[norm] = computeFromDailyVolumeBars(
                symbol = norm,
                rawDailyBars = bars,
                currentVolume = currentVol,
                fallbackPrevVolume = fallbackPrev,
                referenceTimeMillis = refMillis
            )
        }
        if (updates.isNotEmpty()) {
            mergeUpdates(updates)
        }
    }

    private fun persistToDiskCache(norm: String, entry: CachedDailyVolumeSeries) {
        val prefs = cachePrefs ?: return
        val encoded = encodeCompactBars(entry.bars)
        if (encoded.isEmpty()) return
        prefs.edit()
            .putString("$KEY_PREFIX_BARS$norm", encoded)
            .putLong("$KEY_PREFIX_DAY$norm", entry.istDay)
            .putLong("$KEY_PREFIX_TS$norm", entry.fetchedAtMillis)
            .apply()
    }

    internal fun encodeCompactBars(bars: List<DailyVolumeBar>): String {
        if (bars.isEmpty()) return ""
        val sb = StringBuilder(bars.size * 20)
        bars.forEachIndexed { idx, bar ->
            if (bar.timestampSec <= 0L || bar.volume <= 0L) return@forEachIndexed
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(bar.timestampSec)
            sb.append(':')
            sb.append(bar.volume)
        }
        return sb.toString()
    }

    internal fun decodeCompactBars(encoded: String): List<DailyVolumeBar> {
        if (encoded.isBlank()) return emptyList()
        val parts = encoded.split(',')
        val out = ArrayList<DailyVolumeBar>(parts.size)
        for (part in parts) {
            val sep = part.indexOf(':')
            if (sep <= 0 || sep >= part.lastIndex) continue
            val ts = part.substring(0, sep).toLongOrNull() ?: continue
            val vol = part.substring(sep + 1).toLongOrNull() ?: continue
            if (ts > 0L && vol > 0L) {
                out.add(DailyVolumeBar(timestampSec = ts, volume = vol))
            }
        }
        return normalizeDailyVolumeBars(out)
    }

    private fun publishComputedResult(
        norm: String,
        bars: List<DailyVolumeBar>,
        referenceTimeMillis: Long
    ) {
        val result = computeFromDailyVolumeBars(
            symbol = norm,
            rawDailyBars = bars,
            currentVolume = latestLiveVolume[norm] ?: 0L,
            fallbackPrevVolume = latestFallbackPrevVolume[norm] ?: 0L,
            referenceTimeMillis = referenceTimeMillis
        )
        mergeUpdates(mapOf(norm to result))
    }

    /**
     * Immediately recomputes live [VolumeGainerResult] entries for a polled batch (intended for
     * `Dispatchers.Default`), merges them into [results], and returns them so [QuoteHub] emits
     * Price, TS, VG%, and live candle on the exact same frame.
     */
    fun recomputeBatchImmediate(
        stocks: List<IntradayStock>,
        forceRecompute: Boolean = true
    ): Map<String, VolumeGainerResult> {
        if (stocks.isEmpty()) return emptyMap()
        return processStockBatch(stocks, forceRecompute = forceRecompute)
    }

    private fun processStockBatch(
        stocks: List<IntradayStock>,
        forceRecompute: Boolean = false
    ): Map<String, VolumeGainerResult> {
        val updates = LinkedHashMap<String, VolumeGainerResult>(stocks.size)
        for (stock in stocks) {
            val norm = normalizeSymbol(stock.metadata.symbol)
            if (norm.isEmpty()) continue
            if (stock.volume > 0L) {
                latestLiveVolume[norm] = stock.volume
            }
            if (stock.oneDayAgoVolume > 0L) {
                latestFallbackPrevVolume[norm] = stock.oneDayAgoVolume
            }
            if (stock.lastUpdatedMillis > 0L) {
                latestUpdatedMillis[norm] = stock.lastUpdatedMillis
            }

            val stockDaily = extractDailyVolumeBars(stock)
            val cachedEntry = dailyBarsCache[norm]
            val cachedSize = cachedEntry?.bars?.size ?: 0
            val sig = buildStockSignature(stock, stockDaily.size, cachedSize)
            if (!forceRecompute && lastStockSignature[norm] == sig) continue
            lastStockSignature[norm] = sig

            val effectiveDaily = mergeDailyVolumeBars(cachedEntry?.bars.orEmpty(), stockDaily)
                .takeLast(MAX_STORED_DAILY_BARS)

            // Keep in-memory bars fresh without marking a partial 3mo batch as "today's full 1y fetch"
            if (effectiveDaily.size > cachedSize) {
                val keepDay = cachedEntry?.istDay ?: 0L
                dailyBarsCache[norm] = CachedDailyVolumeSeries(
                    istDay = keepDay,
                    fetchedAtMillis = cachedEntry?.fetchedAtMillis ?: stock.lastUpdatedMillis,
                    bars = effectiveDaily
                )
            }

            updates[norm] = computeFromDailyVolumeBars(
                symbol = norm,
                rawDailyBars = effectiveDaily,
                currentVolume = stock.volume,
                fallbackPrevVolume = stock.oneDayAgoVolume,
                referenceTimeMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        }
        if (updates.isNotEmpty()) {
            mergeUpdates(updates)
        }
        return updates
    }

    private fun mergeUpdates(updates: Map<String, VolumeGainerResult>) {
        if (updates.isEmpty()) return
        _results.update { current ->
            var changed = false
            val merged = LinkedHashMap<String, VolumeGainerResult>(current.size + updates.size)
            merged.putAll(current)
            for ((k, incoming) in updates) {
                val prev = current[k]
                if (prev == null || isMeaningfullyDifferent(prev, incoming)) {
                    merged[k] = incoming
                    changed = true
                }
            }
            if (changed) Collections.unmodifiableMap(merged) else current
        }
    }

    private fun isMeaningfullyDifferent(a: VolumeGainerResult, b: VolumeGainerResult): Boolean {
        return a.currentVolume != b.currentVolume ||
            a.vgScore != b.vgScore ||
            a.band != b.band ||
            a.availableMetricsCount != b.availableMetricsCount ||
            a.completedDaysCount != b.completedDaysCount ||
            differs(a.prevChangePct, b.prevChangePct) ||
            differs(a.sma5ChangePct, b.sma5ChangePct) ||
            differs(a.sma10ChangePct, b.sma10ChangePct) ||
            differs(a.sma20ChangePct, b.sma20ChangePct) ||
            differs(a.sma30ChangePct, b.sma30ChangePct) ||
            differs(a.sma50ChangePct, b.sma50ChangePct) ||
            differs(a.sma100ChangePct, b.sma100ChangePct) ||
            differs(a.sma200ChangePct, b.sma200ChangePct)
    }

    private fun differs(a: Double?, b: Double?): Boolean {
        if (a == null && b == null) return false
        if (a == null || b == null) return true
        return abs(a - b) >= 0.05
    }

    private fun extractDailyVolumeBars(stock: IntradayStock): List<DailyVolumeBar> {
        val full = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1]
        val chosen = if (!full.isNullOrEmpty()) full else stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
        if (chosen.isEmpty()) return emptyList()
        val refMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        val todayIst = istDay(refMillis / 1000L)
        val out = ArrayList<DailyVolumeBar>(chosen.size)
        for (candle in chosen) {
            if (candle.timestampSec <= 0L || candle.volume <= 0L) continue
            // Never absorb today's incomplete/synthetic live bar into the historical daily volume cache;
            // live currentVolume is always supplied separately to computeFromDailyVolumeBars.
            if (istDay(candle.timestampSec) >= todayIst) continue
            out.add(DailyVolumeBar(timestampSec = candle.timestampSec, volume = candle.volume))
        }
        return out
    }

    private fun buildStockSignature(
        stock: IntradayStock,
        dailySize: Int,
        richSize: Int
    ): String {
        return "${stock.volume}|${stock.oneDayAgoVolume}|$dailySize|$richSize|${stock.lastUpdatedMillis / 1000L}"
    }

    private fun istDay(timestampSec: Long): Long = (timestampSec + IST_OFFSET_SEC) / SECONDS_PER_DAY

    internal fun normalizeDailyVolumeBars(bars: List<DailyVolumeBar>): List<DailyVolumeBar> {
        if (bars.isEmpty()) return emptyList()
        val byDay = LinkedHashMap<Long, DailyVolumeBar>(bars.size)
        for (bar in bars) {
            if (bar.timestampSec <= 0L || bar.volume <= 0L) continue
            val day = istDay(bar.timestampSec)
            val existing = byDay[day]
            if (existing == null || bar.volume > existing.volume) {
                byDay[day] = bar
            }
        }
        return byDay.entries.sortedBy { it.key }.map { it.value }
    }

    private fun mergeDailyVolumeBars(
        older: List<DailyVolumeBar>,
        newer: List<DailyVolumeBar>
    ): List<DailyVolumeBar> {
        if (older.isEmpty()) return normalizeDailyVolumeBars(newer)
        if (newer.isEmpty()) return normalizeDailyVolumeBars(older)
        val byDay = LinkedHashMap<Long, DailyVolumeBar>(older.size + newer.size)
        for (bar in older) {
            if (bar.timestampSec <= 0L || bar.volume <= 0L) continue
            val day = istDay(bar.timestampSec)
            val prev = byDay[day]
            if (prev == null || bar.volume > prev.volume) {
                byDay[day] = bar
            }
        }
        for (bar in newer) {
            if (bar.timestampSec <= 0L || bar.volume <= 0L) continue
            val day = istDay(bar.timestampSec)
            val prev = byDay[day]
            if (prev == null || bar.volume > prev.volume) {
                byDay[day] = bar
            }
        }
        return byDay.entries.sortedBy { it.key }.map { it.value }
    }

    private fun smaOfLastCompleted(completedVolumes: List<Long>, n: Int): Double? {
        if (n <= 0 || completedVolumes.size < n) return null
        val start = completedVolumes.size - n
        var sum = 0.0
        for (i in start until completedVolumes.size) {
            val v = completedVolumes[i]
            if (v <= 0L) return null
            sum += v.toDouble()
        }
        val avg = sum / n.toDouble()
        return if (avg > 0.0 && avg.isFinite()) avg else null
    }

    private fun pctChange(currentVol: Long, baseline: Double?): Double? {
        if (currentVol <= 0L || baseline == null || baseline <= 0.0 || !baseline.isFinite()) return null
        val pct = ((currentVol.toDouble() - baseline) / baseline) * 100.0
        return if (pct.isFinite()) pct else null
    }

    /** Formats compact signed volume change % for grids and table cells with zero clipping. */
    fun formatCompactPercent(pct: Double?): String {
        if (pct == null || !pct.isFinite()) return "—"
        val a = abs(pct)
        return when {
            a >= 10_000.0 -> {
                val k = (pct / 1_000.0).roundToInt()
                if (k > 0) "+${k}k%" else "${k}k%"
            }
            a >= 1_000.0 -> {
                val k = pct / 1_000.0
                String.format(Locale.US, "%+.1fk%%", k)
            }
            a >= 100.0 -> {
                val r = pct.roundToInt()
                if (r > 0) "+$r%" else "$r%"
            }
            a < 0.05 -> "0.0%"
            else -> String.format(Locale.US, "%+.1f%%", pct)
        }
    }

    /** Clears internal caches (for unit tests). */
    internal fun resetForTest() {
        dailyBarsCache.clear()
        latestLiveVolume.clear()
        latestFallbackPrevVolume.clear()
        latestUpdatedMillis.clear()
        lastStockSignature.clear()
        inFlightFetches.clear()
        lastFailedFetchMillis.clear()
        dailyVolumeFetcher = ::fetchYearDailyVolumeFromYahoo
        _results.value = emptyMap()
    }
}

package com.example.data.repository

import com.example.data.local.FastLocalStateStore
import com.example.domain.indicator.MasterVolumeGainerEngine
import com.example.domain.indicator.MvgResult
import com.example.domain.indicator.MvgSymbolSnapshot
import com.example.domain.indicator.MvgTimeframe
import com.example.domain.indicator.MvgWeights
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.OhlcCandle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single centralized in-memory cache and publisher for **Master Volume Gainer (MVG)** results.
 *
 * Guarantees that for any `(symbol, timeframe)`, Table View, Card View, Portfolio, Watchlist,
 * Stock Details, Peer Comparison, Screener Conditions, and Formula Builder all read the EXACT
 * same cached [MvgResult] — with **0 extra network calls**.
 */
object MasterVolumeGainerHub {

    private const val IST_OFFSET_SEC = 19_800L
    private const val NSE_OPEN_SEC = 9 * 3600L + 15 * 60L

    private val cache = ConcurrentHashMap<String, MvgSymbolSnapshot>(256)
    private val _snapshots = MutableStateFlow<Map<String, MvgSymbolSnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<String, MvgSymbolSnapshot>> = _snapshots.asStateFlow()

    private val _globalTimeframe = MutableStateFlow(MvgTimeframe.M15)
    val globalTimeframe: StateFlow<MvgTimeframe> = _globalTimeframe.asStateFlow()

    private val globalTfHydrated = AtomicBoolean(false)

    @Volatile
    private var prefsStore: FastLocalStateStore? = null

    @Volatile
    private var activeWeights: MvgWeights = MvgWeights.DEFAULT

    fun attachPreferencesStore(store: FastLocalStateStore) {
        prefsStore = store
        if (globalTfHydrated.compareAndSet(false, true)) {
            val savedName = store.getGlobalVgTimeframe()
            val resolved = savedName?.let {
                runCatching { MvgTimeframe.valueOf(it) }.getOrNull()
                    ?: MvgTimeframe.fromLabel(it)
            }
            if (resolved != null) {
                _globalTimeframe.value = resolved
            }
        }
    }

    fun setGlobalTimeframe(timeframe: MvgTimeframe, store: FastLocalStateStore? = null) {
        if (store != null) prefsStore = store
        _globalTimeframe.value = timeframe
        (store ?: prefsStore)?.saveGlobalVgTimeframe(timeframe.name)
    }

    fun setWeights(weights: MvgWeights) {
        activeWeights = weights.normalized()
    }

    fun getWeights(): MvgWeights = activeWeights

    fun formatScore(score: Int?): String = score?.toString() ?: "N/A"

    fun normalizeSymbol(rawSymbol: String): String {
        var s = rawSymbol.trim().uppercase(Locale.US)
        if (s.startsWith("NSE:")) s = s.removePrefix("NSE:")
        else if (s.startsWith("BSE:")) s = s.removePrefix("BSE:")
        s = s.trim()
        if (s.endsWith(".NS")) s = s.removeSuffix(".NS")
        else if (s.endsWith(".BO")) s = s.removeSuffix(".BO")
        if (s.endsWith("-EQ")) s = s.removeSuffix("-EQ")
        return s.trim()
    }

    /**
     * Computes MVG from real OHLCV candles via [MasterVolumeGainerEngine], stores the result
     * in the shared cache under `(normalizedSymbol, timeframe)`, and emits an updated snapshot.
     * Call on `Dispatchers.Default` for large batches.
     */
    fun updateFromCandles(
        symbol: String,
        timeframe: MvgTimeframe,
        candles: List<OhlcCandle>,
        referenceTimeMillis: Long = System.currentTimeMillis(),
        cascadeDerived: Boolean = false
    ): MvgResult {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty()) {
            return MvgResult.unavailable(symbol, timeframe, computedAtMillis = referenceTimeMillis)
        }
        val result = MasterVolumeGainerEngine.compute(
            symbol = norm,
            timeframe = timeframe,
            candles = candles,
            weights = activeWeights,
            referenceTimeMillis = referenceTimeMillis
        )
        val batch = LinkedHashMap<String, MvgResult>(6)
        batch[timeframe.key] = result

        if (cascadeDerived && candles.size >= 2) {
            when (timeframe) {
                MvgTimeframe.M1 -> {
                    val bars5m = resampleIntraday(candles, 300L)
                    populateDerivedIntraday(norm, bars5m, referenceTimeMillis, batch)
                }
                MvgTimeframe.M5 -> {
                    populateDerivedIntraday(norm, candles, referenceTimeMillis, batch)
                }
                MvgTimeframe.D1 -> {
                    val weekly = resampleDailyToWeekly(candles)
                    if (weekly.size >= MasterVolumeGainerEngine.MIN_CANDLES_REQUIRED) {
                        batch[MvgTimeframe.W1.key] = MasterVolumeGainerEngine.compute(
                            symbol = norm,
                            timeframe = MvgTimeframe.W1,
                            candles = weekly,
                            weights = activeWeights,
                            referenceTimeMillis = referenceTimeMillis
                        )
                    }
                }
                else -> Unit
            }
        }
        publishResults(norm, batch)
        return result
    }

    fun updateFromChartCandles(
        symbol: String,
        chartTimeframe: ChartTimeframe,
        candles: List<OhlcCandle>,
        referenceTimeMillis: Long = System.currentTimeMillis(),
        cascadeDerived: Boolean = false
    ): MvgResult = updateFromCandles(
        symbol = symbol,
        timeframe = MvgTimeframe.fromChartTimeframe(chartTimeframe),
        candles = candles,
        referenceTimeMillis = referenceTimeMillis,
        cascadeDerived = cascadeDerived
    )

    /**
     * Populates all 8 canonical MVG timeframes (`1m`, `5m`, `10m`, `15m`, `30m`, `1h`, `1D`, `1W`)
     * from already-cached real OHLCV candle series with zero extra network calls.
     */
    fun updateFromMultiTimeframeCandles(
        symbol: String,
        bars1m: List<OhlcCandle> = emptyList(),
        bars5m: List<OhlcCandle> = emptyList(),
        dailyBars: List<OhlcCandle> = emptyList(),
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty()) return
        val batch = LinkedHashMap<String, MvgResult>(8)

        if (bars1m.isNotEmpty()) {
            batch[MvgTimeframe.M1.key] = MasterVolumeGainerEngine.compute(
                symbol = norm,
                timeframe = MvgTimeframe.M1,
                candles = bars1m,
                weights = activeWeights,
                referenceTimeMillis = referenceTimeMillis
            )
        }

        val base5m = when {
            bars5m.size >= 2 -> bars5m
            bars1m.size >= 2 -> resampleIntraday(bars1m, 300L)
            else -> emptyList()
        }
        if (base5m.isNotEmpty()) {
            batch[MvgTimeframe.M5.key] = MasterVolumeGainerEngine.compute(
                symbol = norm,
                timeframe = MvgTimeframe.M5,
                candles = base5m,
                weights = activeWeights,
                referenceTimeMillis = referenceTimeMillis
            )
            populateDerivedIntraday(norm, base5m, referenceTimeMillis, batch)
        }

        if (dailyBars.isNotEmpty()) {
            batch[MvgTimeframe.D1.key] = MasterVolumeGainerEngine.compute(
                symbol = norm,
                timeframe = MvgTimeframe.D1,
                candles = dailyBars,
                weights = activeWeights,
                referenceTimeMillis = referenceTimeMillis
            )
            val weekly = resampleDailyToWeekly(dailyBars)
            if (weekly.isNotEmpty()) {
                batch[MvgTimeframe.W1.key] = MasterVolumeGainerEngine.compute(
                    symbol = norm,
                    timeframe = MvgTimeframe.W1,
                    candles = weekly,
                    weights = activeWeights,
                    referenceTimeMillis = referenceTimeMillis
                )
            }
        }

        if (batch.isNotEmpty()) {
            publishResults(norm, batch)
        }
    }

    private fun populateDerivedIntraday(
        normSym: String,
        base5m: List<OhlcCandle>,
        referenceTimeMillis: Long,
        out: MutableMap<String, MvgResult>
    ) {
        if (base5m.size < 2) return
        val specs = listOf(
            MvgTimeframe.M10 to 600L,
            MvgTimeframe.M15 to 900L,
            MvgTimeframe.M30 to 1800L,
            MvgTimeframe.H1 to 3600L
        )
        for ((tf, bucketSec) in specs) {
            val resampled = resampleIntraday(base5m, bucketSec)
            if (resampled.size >= MasterVolumeGainerEngine.MIN_CANDLES_REQUIRED) {
                out[tf.key] = MasterVolumeGainerEngine.compute(
                    symbol = normSym,
                    timeframe = tf,
                    candles = resampled,
                    weights = activeWeights,
                    referenceTimeMillis = referenceTimeMillis
                )
            }
        }
    }

    private fun publishResults(normSym: String, results: Map<String, MvgResult>) {
        if (results.isEmpty()) return
        val prev = cache[normSym]
        val nextMap = LinkedHashMap<String, MvgResult>(prev?.byTimeframe.orEmpty())
        var changed = false
        var maxUpdatedAt = prev?.updatedAtMillis ?: 0L

        for ((tfKey, candidate) in results) {
            val existing = nextMap[tfKey]
            // Never replace a valid/richer evaluation with an unavailable/fewer-bar placeholder
            val shouldReplace = when {
                existing == null -> true
                candidate.hasData && !existing.hasData -> true
                !candidate.hasData && existing.hasData -> false
                candidate.candleCount < existing.candleCount &&
                    candidate.lastCandleTimestampSec <= existing.lastCandleTimestampSec -> false
                else -> existing.lastCandleTimestampSec != candidate.lastCandleTimestampSec ||
                    existing.score != candidate.score ||
                    existing.bullishScore != candidate.bullishScore ||
                    existing.bearishScore != candidate.bearishScore ||
                    existing.pressureStatus != candidate.pressureStatus ||
                    existing.confidence != candidate.confidence ||
                    existing.candleCount != candidate.candleCount ||
                    existing.isStale != candidate.isStale
            }
            if (shouldReplace) {
                nextMap[tfKey] = candidate
                if (candidate.computedAtMillis > maxUpdatedAt) {
                    maxUpdatedAt = candidate.computedAtMillis
                }
                changed = true
            }
        }

        if (!changed) return
        val nextSnap = MvgSymbolSnapshot(
            symbol = normSym,
            byTimeframe = nextMap,
            updatedAtMillis = maxUpdatedAt
        )
        cache[normSym] = nextSnap
        _snapshots.value = HashMap(cache)
    }

    fun resolve(
        map: Map<String, MvgSymbolSnapshot>,
        symbol: String
    ): MvgSymbolSnapshot? {
        if (map.isEmpty() || symbol.isBlank()) return null
        val norm = normalizeSymbol(symbol)
        return map[norm] ?: map[symbol.trim().uppercase(Locale.US)]
    }

    fun resolve(
        map: Map<String, MvgSymbolSnapshot>,
        symbol: String,
        timeframe: MvgTimeframe
    ): MvgResult? = resolve(map, symbol)?.forTimeframe(timeframe)

    fun resolve(
        symbol: String,
        timeframe: MvgTimeframe
    ): MvgResult? = resolve(_snapshots.value, symbol, timeframe)

    fun resolve(
        symbol: String,
        chartTimeframe: ChartTimeframe
    ): MvgResult? = resolve(_snapshots.value, symbol, MvgTimeframe.fromChartTimeframe(chartTimeframe))

    /**
     * Resolves an [MvgResult] consistently for Screener & Formula Builder:
     * - For `offset == 0`, returns the exact cached result from the hub (identical to Table/Card/Detail).
     * - If cache misses or `offset > 0`, computes strictly from real provided [candles] without mutating cache.
     */
    fun resolveAtOffset(
        symbol: String,
        timeframe: MvgTimeframe,
        offset: Int = 0,
        candles: List<OhlcCandle> = emptyList(),
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): MvgResult? {
        val safeOffset = offset.coerceAtLeast(0)
        if (safeOffset == 0) {
            val cached = resolve(symbol, timeframe)
            if (cached != null && cached.hasData) return cached
        }
        if (candles.size < MasterVolumeGainerEngine.MIN_CANDLES_REQUIRED + safeOffset) {
            return if (safeOffset == 0) resolve(symbol, timeframe) else null
        }
        return MasterVolumeGainerEngine.compute(
            symbol = normalizeSymbol(symbol),
            timeframe = timeframe,
            candles = candles,
            weights = activeWeights,
            referenceTimeMillis = referenceTimeMillis,
            candleOffset = safeOffset
        )
    }

    /**
     * Pure IST-session-aligned OHLCV resampler supporting `1m -> 5m` and `5m -> 10m/15m/30m/1h`.
     * Uses strictly real candle OHLCV values; never fabricates empty buckets.
     */
    internal fun resampleIntraday(
        candles: List<OhlcCandle>,
        bucketSeconds: Long
    ): List<OhlcCandle> {
        if (candles.isEmpty() || bucketSeconds <= 60L) return candles
        val sorted = candles.filter { it.timestampSec > 0L && it.close > 0.0 }
            .sortedBy { it.timestampSec }
        if (sorted.isEmpty()) return emptyList()

        val out = ArrayList<OhlcCandle>(sorted.size / 2 + 2)
        var currentKey = Long.MIN_VALUE
        var bTs = 0L
        var bOpen = 0.0
        var bHigh = 0.0
        var bLow = 0.0
        var bClose = 0.0
        var bVol = 0L

        for (c in sorted) {
            val istSec = c.timestampSec + IST_OFFSET_SEC
            val istDay = istSec / 86_400L
            val secIntoDay = istSec % 86_400L
            val bucket = ((secIntoDay - NSE_OPEN_SEC).coerceAtLeast(0L)) / bucketSeconds
            val key = istDay * 1000L + bucket
            if (key != currentKey) {
                if (currentKey != Long.MIN_VALUE) {
                    out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
                }
                currentKey = key
                bTs = c.timestampSec
                bOpen = c.open
                bHigh = c.high
                bLow = c.low
                bClose = c.close
                bVol = c.volume
            } else {
                if (c.high > bHigh) bHigh = c.high
                if (c.low < bLow) bLow = c.low
                bClose = c.close
                bVol += c.volume
                bTs = c.timestampSec
            }
        }
        if (currentKey != Long.MIN_VALUE) {
            out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        return out
    }

    /**
     * Pure IST calendar-week OHLCV aggregator (`1D -> 1W`).
     * Never fabricates missing weeks.
     */
    internal fun resampleDailyToWeekly(dailyCandles: List<OhlcCandle>): List<OhlcCandle> {
        if (dailyCandles.isEmpty()) return emptyList()
        val sorted = dailyCandles.filter { it.timestampSec > 0L && it.close > 0.0 }
            .sortedBy { it.timestampSec }
        if (sorted.isEmpty()) return emptyList()

        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
        }
        val out = ArrayList<OhlcCandle>(sorted.size / 5 + 2)
        var currentWeekKey = Long.MIN_VALUE
        var bTs = 0L
        var bOpen = 0.0
        var bHigh = 0.0
        var bLow = 0.0
        var bClose = 0.0
        var bVol = 0L

        for (c in sorted) {
            cal.timeInMillis = c.timestampSec * 1000L
            val weekYear = cal.get(Calendar.YEAR)
            val weekOfYear = cal.get(Calendar.WEEK_OF_YEAR)
            // Handle late-December belonging to week 1 of next year
            val month = cal.get(Calendar.MONTH)
            val adjYear = when {
                month == Calendar.DECEMBER && weekOfYear == 1 -> weekYear + 1
                month == Calendar.JANUARY && weekOfYear >= 52 -> weekYear - 1
                else -> weekYear
            }
            val key = adjYear * 100L + weekOfYear
            if (key != currentWeekKey) {
                if (currentWeekKey != Long.MIN_VALUE) {
                    out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
                }
                currentWeekKey = key
                bTs = c.timestampSec
                bOpen = c.open
                bHigh = c.high
                bLow = c.low
                bClose = c.close
                bVol = c.volume
            } else {
                if (c.high > bHigh) bHigh = c.high
                if (c.low < bLow) bLow = c.low
                bClose = c.close
                bVol += c.volume
                bTs = c.timestampSec
            }
        }
        if (currentWeekKey != Long.MIN_VALUE) {
            out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        return out
    }

    fun clearForTesting() {
        cache.clear()
        _snapshots.value = emptyMap()
        _globalTimeframe.value = MvgTimeframe.M15
        globalTfHydrated.set(false)
        activeWeights = MvgWeights.DEFAULT
    }
}

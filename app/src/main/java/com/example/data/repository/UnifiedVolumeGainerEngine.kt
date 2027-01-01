package com.example.data.repository

import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.local.UnifiedVolumeGainerDao
import com.example.data.local.UnifiedVolumeGainerEntity
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorTimeframe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The 8 canonical timeframes supported by the Centralized Unified Volume Gainer Engine (UVGE).
 */
@Immutable
enum class VgTimeframe(
    val key: String,
    val label: String,
    val shortLabel: String,
    val tableLabel: String,
    val isIntraday: Boolean,
    val dropdownLabel: String = shortLabel
) {
    M1("1m", "1m", "1m", "VG 1m", true, "1m"),
    M5("5m", "5m", "5m", "VG 5m", true, "5m"),
    M10("10m", "10m", "10m", "VG 10m", true, "10m"),
    M15("15m", "15m", "15m", "VG 15m", true, "15m"),
    M30("30m", "30m", "30m", "VG 30m", true, "30m"),
    H1("1H", "1H", "1H", "VG 1H", true, "1h"),
    D1("D", "Daily", "D", "VG D", false, "1D"),
    W1("W", "Weekly", "W", "VG W", false, "1W");

    fun toChartTimeframe(): ChartTimeframe = when (this) {
        M1 -> ChartTimeframe.M1
        M5 -> ChartTimeframe.M5
        M10 -> ChartTimeframe.M10
        M15 -> ChartTimeframe.M15
        M30 -> ChartTimeframe.M30
        H1 -> ChartTimeframe.H1
        D1 -> ChartTimeframe.D1
        W1 -> ChartTimeframe.W1
    }

    companion object {
        fun fromChartTimeframe(tf: ChartTimeframe): VgTimeframe = when (tf) {
            ChartTimeframe.M1 -> M1
            ChartTimeframe.M5 -> M5
            ChartTimeframe.M10 -> M10
            ChartTimeframe.M15 -> M15
            ChartTimeframe.M30 -> M30
            ChartTimeframe.H1 -> H1
            ChartTimeframe.D1 -> D1
            ChartTimeframe.W1 -> W1
        }

        fun fromLabel(raw: String): VgTimeframe? {
            val clean = raw.trim().uppercase(Locale.US)
            return when (clean) {
                "1M" -> M1
                "5M" -> M5
                "10M" -> M10
                "15M" -> M15
                "30M" -> M30
                "1H", "60M" -> H1
                "1D", "D", "DAILY" -> D1
                "1W", "W", "WEEKLY" -> W1
                else -> entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) }
            }
        }
    }
}

/**
 * Per-timeframe immutable snapshot computed exclusively by [UnifiedVolumeGainerEngine].
 * Missing or unavailable metrics remain `null` (never coerced to `0`).
 */
@Immutable
@Serializable
data class VgTimeframeSnapshot(
    val timeframeKey: String,
    val score: Int? = null,
    val band: String = "NORMAL",
    val currentVolume: Long = 0L,
    val prevVolume: Double? = null,
    val prevRatio: Double? = null,
    val prevChangePct: Double? = null,
    val sma5Volume: Double? = null,
    val sma5Ratio: Double? = null,
    val sma5ChangePct: Double? = null,
    val sma10Volume: Double? = null,
    val sma10Ratio: Double? = null,
    val sma10ChangePct: Double? = null,
    val sma20Volume: Double? = null,
    val sma20Ratio: Double? = null,
    val sma20ChangePct: Double? = null,
    val sma30Volume: Double? = null,
    val sma30Ratio: Double? = null,
    val sma30ChangePct: Double? = null,
    val sma50Volume: Double? = null,
    val sma50Ratio: Double? = null,
    val sma50ChangePct: Double? = null,
    val sma100Volume: Double? = null,
    val sma100Ratio: Double? = null,
    val sma100ChangePct: Double? = null,
    val sma200Volume: Double? = null,
    val sma200Ratio: Double? = null,
    val sma200ChangePct: Double? = null,
    val availableMetricsCount: Int = 0,
    val completedBarsCount: Int = 0,
    val isElapsedAligned: Boolean = false,
    val isDelayed: Boolean = false,
    val updatedAtMillis: Long = 0L,
    val rawScore: Int? = null,
    val priceChangePct: Double? = null,
    val priceDirection: String = "NEUTRAL"
) {
    val hasData: Boolean get() = score != null && availableMetricsCount > 0

    val volumeBand: VolumeGainerBand
        get() = runCatching { VolumeGainerBand.valueOf(band) }.getOrDefault(VolumeGainerBand.NORMAL)

    fun benchmarkFor(metric: VolumeGainerMetric): Double? = when (metric) {
        VolumeGainerMetric.PREV -> prevVolume
        VolumeGainerMetric.SMA_5 -> sma5Volume
        VolumeGainerMetric.SMA_10 -> sma10Volume
        VolumeGainerMetric.SMA_20 -> sma20Volume
        VolumeGainerMetric.SMA_30 -> sma30Volume
        VolumeGainerMetric.SMA_50 -> sma50Volume
        VolumeGainerMetric.SMA_100 -> sma100Volume
        VolumeGainerMetric.SMA_200 -> sma200Volume
    }

    fun ratioFor(metric: VolumeGainerMetric): Double? = when (metric) {
        VolumeGainerMetric.PREV -> prevRatio
        VolumeGainerMetric.SMA_5 -> sma5Ratio
        VolumeGainerMetric.SMA_10 -> sma10Ratio
        VolumeGainerMetric.SMA_20 -> sma20Ratio
        VolumeGainerMetric.SMA_30 -> sma30Ratio
        VolumeGainerMetric.SMA_50 -> sma50Ratio
        VolumeGainerMetric.SMA_100 -> sma100Ratio
        VolumeGainerMetric.SMA_200 -> sma200Ratio
    }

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

/**
 * Single immutable multi-timeframe snapshot per symbol shared across Portfolio Cards, Table Views,
 * Stock Detail, Peer Comparison, and Screener Condition Builders.
 */
@Immutable
@Serializable
data class UnifiedVolumeGainerSnapshot(
    val symbol: String,
    val byTimeframe: Map<String, VgTimeframeSnapshot> = emptyMap(),
    val updatedAtMillis: Long = 0L
) {
    val hasAnyData: Boolean get() = byTimeframe.values.any { it.hasData }

    fun forTimeframe(tf: VgTimeframe): VgTimeframeSnapshot? = byTimeframe[tf.key]

    fun scoreFor(tf: VgTimeframe): Int? = byTimeframe[tf.key]?.takeIf { it.hasData }?.score

    fun dailyScoreOrNull(): Int? = scoreFor(VgTimeframe.D1)
}

/**
 * Centralized **Unified Volume Gainer Engine (UVGE)**.
 *
 * Single source of truth computing, Room-caching, and publishing normalized `0..100` Volume Gainer
 * scores plus ratio & % breakdowns across all 8 timeframes (`1m`, `5m`, `10m`, `15m`, `30m`, `1H`,
 * `Daily`, `Weekly`) on [Dispatchers.Default] using already-cached candles and [VolumeGainerEngine]
 * bars — **0 extra network calls, 0 extra polling**.
 */
object UnifiedVolumeGainerEngine {

    private const val TAG = "UnifiedVgEngine"
    private const val IST_OFFSET_SEC = 19_800L
    private const val SECONDS_PER_DAY = 86_400L
    private const val MARKET_OPEN_MIN_IST = 9 * 60 + 15 // 09:15 IST
    private const val MARKET_CLOSE_MIN_IST = 15 * 60 + 30 // 15:30 IST
    private const val PERSIST_DEBOUNCE_MS = 350L
    private const val MAX_CACHE_AGE_MS = 14L * 86_400_000L

    // Exact shared UVGE weights (dynamically re-normalized when longer SMAs are missing)
    private const val WEIGHT_PREV = 0.15
    private const val WEIGHT_SMA_5 = 0.075
    private const val WEIGHT_SMA_10 = 0.075
    private const val WEIGHT_SMA_20 = 0.35 / 3.0
    private const val WEIGHT_SMA_30 = 0.35 / 3.0
    private const val WEIGHT_SMA_50 = 0.35 / 3.0
    private const val WEIGHT_SMA_100 = 0.175
    private const val WEIGHT_SMA_200 = 0.175

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val computeScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )

    private val _snapshots = MutableStateFlow<Map<String, UnifiedVolumeGainerSnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<String, UnifiedVolumeGainerSnapshot>> = _snapshots.asStateFlow()

    private val _globalTimeframe = MutableStateFlow(VgTimeframe.M15)
    val globalTimeframe: StateFlow<VgTimeframe> = _globalTimeframe.asStateFlow()

    @Volatile
    private var prefsStore: com.example.data.local.FastLocalStateStore? = null
    private val globalTfHydrated = AtomicBoolean(false)

    private val dirtyForRoom = ConcurrentHashMap<String, UnifiedVolumeGainerSnapshot>(128)
    private val lastPriceChangeBySymbol = ConcurrentHashMap<String, Double>(256)
    private val lastCandleGreenBySymbol = ConcurrentHashMap<String, Boolean>(256)
    private val lastCandleBodyPctBySymbol = ConcurrentHashMap<String, Double>(256)
    private val persistScheduled = AtomicBoolean(false)
    private val dailyBindingStarted = AtomicBoolean(false)
    private val roomHydrated = AtomicBoolean(false)

    @Volatile
    private var roomDao: UnifiedVolumeGainerDao? = null

    /**
     * Applies price-direction confirmation to a base `0..100` raw volume score:
     * - Bearish / Distribution (`priceChange <= -0.2%` or strong red candle `body <= -0.5%`):
     *   capped at `min(raw * 0.30, 35.0)`
     * - Strong Bullish (`priceChange >= +0.5%` and green candle `close >= open`): `1.00 * raw`
     * - Mild Bullish / Flat (`-0.2% < priceChange < +0.5%`):
     *   `0.75 * raw` if green candle, `0.55 * raw` if red candle
     */
    internal fun applyPriceConfirmation(
        rawVolScore: Double,
        priceChangePct: Double?,
        isGreenCandle: Boolean?,
        candleBodyPct: Double? = null
    ): Pair<Int, String> {
        val raw = rawVolScore.coerceIn(0.0, 100.0)
        val validPct = priceChangePct?.takeIf { it.isFinite() }
        val validBody = candleBodyPct?.takeIf { it.isFinite() }
        val isStrongRedBody = validBody != null && validBody <= -0.5
        if ((validPct != null && validPct <= -0.2) || isStrongRedBody) {
            return minOf(raw * 0.30, 35.0).roundToInt().coerceIn(0, 100) to "BEARISH"
        }
        if (validPct == null) {
            return when (isGreenCandle) {
                false -> (raw * 0.55).roundToInt().coerceIn(0, 100) to "NEUTRAL"
                true -> (raw * 0.75).roundToInt().coerceIn(0, 100) to "MILD_BULLISH"
                null -> raw.roundToInt().coerceIn(0, 100) to "NEUTRAL"
            }
        }
        if (validPct >= 0.5 && isGreenCandle != false) {
            return raw.roundToInt().coerceIn(0, 100) to "BULLISH"
        }
        return if (isGreenCandle == false) {
            (raw * 0.55).roundToInt().coerceIn(0, 100) to "NEUTRAL"
        } else {
            (raw * 0.75).roundToInt().coerceIn(0, 100) to "MILD_BULLISH"
        }
    }

    fun attachPreferencesStore(store: com.example.data.local.FastLocalStateStore) {
        prefsStore = store
        if (globalTfHydrated.compareAndSet(false, true)) {
            val savedName = store.getGlobalVgTimeframe()
            val resolved = savedName?.let {
                runCatching { VgTimeframe.valueOf(it) }.getOrNull()
                    ?: VgTimeframe.fromLabel(it)
            }
            if (resolved != null) {
                _globalTimeframe.value = resolved
            }
        }
    }

    fun setGlobalTimeframe(timeframe: VgTimeframe, store: com.example.data.local.FastLocalStateStore? = null) {
        if (store != null) prefsStore = store
        _globalTimeframe.value = timeframe
        (store ?: prefsStore)?.saveGlobalVgTimeframe(timeframe.name)
    }

    fun normalizeSymbol(rawSymbol: String): String = VolumeGainerEngine.normalizeSymbol(rawSymbol)

    fun resolve(
        map: Map<String, UnifiedVolumeGainerSnapshot>,
        symbol: String
    ): UnifiedVolumeGainerSnapshot? {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty()) return null
        return map[norm]
    }

    fun get(symbol: String): UnifiedVolumeGainerSnapshot? = resolve(_snapshots.value, symbol)

    fun getScore(symbol: String, timeframe: VgTimeframe): Int? = get(symbol)?.scoreFor(timeframe)

    fun getTimeframeSnapshot(symbol: String, timeframe: VgTimeframe = _globalTimeframe.value): VgTimeframeSnapshot? =
        get(symbol)?.forTimeframe(timeframe)

    /**
     * Returns the normalized `0..100` VG score for [timeframe] at historical candle [offset]
     * (`0` = current/live snapshot identical to Table/Portfolio/Detail; `1` = previous candle, etc.).
     *
     * Strictly zero extra network calls and zero look-ahead bias: historical offsets only examine
     * bars strictly prior to `targetIdx` and return `null` when insufficient cached history exists.
     */
    fun getScoreAtOffset(
        symbol: String,
        timeframe: VgTimeframe,
        offset: Int,
        candles: List<OhlcCandle> = emptyList(),
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): Int? {
        val safeOffset = offset.coerceAtLeast(0)
        if (safeOffset == 0) {
            return getScore(symbol, timeframe)
        }
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty()) return null

        val volumes: List<Long> = when {
            candles.size > safeOffset + 1 -> {
                val sorted = if (candles.size >= 2 && candles.first().timestampSec > candles.last().timestampSec) {
                    candles.sortedBy { it.timestampSec }
                } else candles
                sorted.map { it.volume }
            }
            timeframe == VgTimeframe.D1 -> {
                val dailyBars = VolumeGainerEngine.getCachedDailyBars(norm)
                if (dailyBars.size <= safeOffset + 1) return null
                dailyBars.map { it.volume }
            }
            timeframe == VgTimeframe.W1 -> {
                val dailyBars = VolumeGainerEngine.getCachedDailyBars(norm)
                if (dailyBars.size < 6) return null
                val byWeek = LinkedHashMap<Long, Long>()
                for (b in dailyBars) {
                    if (b.timestampSec <= 0L || b.volume <= 0L) continue
                    val wk = isoWeekKey(b.timestampSec)
                    byWeek[wk] = (byWeek[wk] ?: 0L) + b.volume
                }
                if (byWeek.size <= safeOffset + 1) return null
                byWeek.entries.sortedBy { it.key }.map { it.value }
            }
            else -> return null
        }

        val targetIdx = volumes.lastIndex - safeOffset
        if (targetIdx < 1) return null
        val targetVol = volumes[targetIdx]
        if (targetVol <= 0L) return null
        val priorBenchmarks = volumes.subList(0, targetIdx).filter { it > 0L }
        if (priorBenchmarks.isEmpty()) return null

        val rawTarget = if (candles.size > safeOffset + 1) {
            val sorted = if (candles.size >= 2 && candles.first().timestampSec > candles.last().timestampSec) {
                candles.sortedBy { it.timestampSec }
            } else candles
            sorted.getOrNull(sorted.lastIndex - safeOffset)
        } else null
        val rawPrev = if (candles.size > safeOffset + 2 && rawTarget != null) {
            val sorted = if (candles.size >= 2 && candles.first().timestampSec > candles.last().timestampSec) {
                candles.sortedBy { it.timestampSec }
            } else candles
            sorted.getOrNull(sorted.lastIndex - safeOffset - 1)
        } else null
        val barPricePct = if (rawTarget != null && rawPrev != null && rawPrev.close > 0.0) {
            ((rawTarget.close - rawPrev.close) / rawPrev.close) * 100.0
        } else null
        val barIsGreen = rawTarget?.let { it.close >= it.open }
        val barBodyPct = if (rawTarget != null && rawTarget.open > 0.0) {
            ((rawTarget.close - rawTarget.open) / rawTarget.open) * 100.0
        } else null

        return buildSnapshotFromBenchmarks(
            tf = timeframe,
            currentVolume = targetVol,
            completedBenchmarks = priorBenchmarks,
            isElapsedAligned = false,
            isDelayed = false,
            referenceTimeMillis = referenceTimeMillis,
            priceChangePct = barPricePct,
            isGreenCandle = barIsGreen,
            candleBodyPct = barBodyPct
        )?.score
    }

    /**
     * Attaches the Room DAO once during app init, hydrates cached UVGE snapshots immediately,
     * and binds incrementally to [VolumeGainerEngine.results] using `conflate()` /
     * `distinctUntilChanged()` on [Dispatchers.Default].
     */
    fun attachRoomDao(dao: UnifiedVolumeGainerDao) {
        roomDao = dao
        if (roomHydrated.compareAndSet(false, true)) {
            ioScope.launch {
                runCatching {
                    val rows = dao.getAllOnce()
                    if (rows.isNotEmpty()) {
                        val loaded = LinkedHashMap<String, UnifiedVolumeGainerSnapshot>(rows.size)
                        for (row in rows) {
                            val parsed = runCatching {
                                json.decodeFromString<UnifiedVolumeGainerSnapshot>(row.payloadJson)
                            }.getOrNull() ?: continue
                            if (parsed.symbol.isNotBlank() && parsed.hasAnyData) {
                                loaded[parsed.symbol] = parsed
                            }
                        }
                        if (loaded.isNotEmpty()) {
                            mergeSnapshots(loaded, persist = false)
                        }
                    }
                    dao.pruneOlderThan(System.currentTimeMillis() - MAX_CACHE_AGE_MS)
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "Failed to hydrate UVGE Room cache: ${err.message}")
                }
            }
        }
        bindToDailyEngineIfNeeded()
    }

    fun bindToDailyEngineIfNeeded() {
        if (!dailyBindingStarted.compareAndSet(false, true)) return
        computeScope.launch {
            VolumeGainerEngine.results
                .collect { dailyMap ->
                    if (dailyMap.isEmpty()) return@collect
                    syncFromDailyResults(dailyMap)
                }
        }
    }

    /**
     * Incrementally syncs Daily (`D`) and Weekly (`W`) snapshots from the existing
     * [VolumeGainerEngine] results and cached 1Y daily volume bars (0 extra network calls).
     */
    private fun syncFromDailyResults(dailyMap: Map<String, VolumeGainerResult>) {
        val currentMap = _snapshots.value
        val updates = LinkedHashMap<String, UnifiedVolumeGainerSnapshot>(dailyMap.size)
        for ((rawKey, vg) in dailyMap) {
            val norm = normalizeSymbol(rawKey)
            if (norm.isEmpty() || !vg.hasData) continue
            val existing = currentMap[norm]
            val existingDaily = existing?.byTimeframe?.get(VgTimeframe.D1.key)
            val dailyBars = VolumeGainerEngine.getCachedDailyBars(norm)
            val dailySnap = buildDailySnapshotFromResult(
                vg = vg,
                dailyBars = dailyBars,
                priceChangePct = lastPriceChangeBySymbol[norm],
                isGreenCandle = lastCandleGreenBySymbol[norm],
                candleBodyPct = lastCandleBodyPctBySymbol[norm]
            )
            val weeklySnap = if (dailyBars.size >= 6) {
                computeWeeklyFromDailyBars(
                    dailyBars = dailyBars,
                    liveVolume = vg.currentVolume,
                    referenceTimeMillis = vg.updatedAtMillis,
                    priceChangePct = lastPriceChangeBySymbol[norm],
                    isGreenCandle = lastCandleGreenBySymbol[norm],
                    candleBodyPct = lastCandleBodyPctBySymbol[norm]
                )
            } else {
                existing?.byTimeframe?.get(VgTimeframe.W1.key)
            }

            val existingWeekly = existing?.byTimeframe?.get(VgTimeframe.W1.key)
            if (existing != null &&
                !isTfDifferent(existingDaily, dailySnap) &&
                !isTfDifferent(existingWeekly, weeklySnap)
            ) {
                continue
            }

            val nextMap = LinkedHashMap<String, VgTimeframeSnapshot>(8)
            if (existing != null) nextMap.putAll(existing.byTimeframe)
            if (dailySnap != null) nextMap[VgTimeframe.D1.key] = dailySnap
            if (weeklySnap != null) nextMap[VgTimeframe.W1.key] = weeklySnap

            updates[norm] = UnifiedVolumeGainerSnapshot(
                symbol = norm,
                byTimeframe = Collections.unmodifiableMap(nextMap),
                updatedAtMillis = maxOf(existing?.updatedAtMillis ?: 0L, vg.updatedAtMillis)
            )
        }
        if (updates.isNotEmpty()) {
            mergeSnapshots(updates, persist = true)
        }
    }

    /**
     * Incrementally computes all available cached timeframes (`1m`–`1H`, `D`, `W`) from an
     * [IntradayStock] batch on [Dispatchers.Default]. Strictly zero network calls.
     */
    fun updateFromStocks(stocks: List<IntradayStock>) {
        if (stocks.isEmpty()) return
        bindToDailyEngineIfNeeded()
        computeScope.launch {
            val currentMap = _snapshots.value
            val updates = LinkedHashMap<String, UnifiedVolumeGainerSnapshot>(stocks.size)
            for (stock in stocks) {
                val norm = normalizeSymbol(stock.metadata.symbol)
                if (norm.isEmpty()) continue
                val refMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                val dayPct = when {
                    stock.previousClose > 0.0 && stock.lastPrice > 0.0 ->
                        ((stock.lastPrice - stock.previousClose) / stock.previousClose) * 100.0
                    stock.changePercent.isFinite() -> stock.changePercent
                    else -> null
                }
                if (dayPct != null && dayPct.isFinite()) {
                    lastPriceChangeBySymbol[norm] = dayPct
                }
                val dayIsGreen = if (stock.openPrice > 0.0 && stock.lastPrice > 0.0) {
                    stock.lastPrice >= stock.openPrice
                } else {
                    dayPct?.let { it >= 0.0 }
                }
                if (dayIsGreen != null) {
                    lastCandleGreenBySymbol[norm] = dayIsGreen
                }
                val dayBodyPct = if (stock.openPrice > 0.0 && stock.lastPrice > 0.0) {
                    ((stock.lastPrice - stock.openPrice) / stock.openPrice) * 100.0
                } else null
                if (dayBodyPct != null && dayBodyPct.isFinite()) {
                    lastCandleBodyPctBySymbol[norm] = dayBodyPct
                }
                val existing = currentMap[norm]
                val nextMap = LinkedHashMap<String, VgTimeframeSnapshot>(8)
                if (existing != null) nextMap.putAll(existing.byTimeframe)
                var changed = false

                val direct5m = stock.candlesByTimeframe[ChartTimeframe.M5].orEmpty()
                val direct1m = stock.candlesByTimeframe[ChartTimeframe.M1].orEmpty()
                val baseIntraday = when {
                    direct5m.size >= 2 -> direct5m
                    direct1m.size >= 2 -> resampleIntradayBars(direct1m, 300L)
                    else -> emptyList()
                }

                for ((chartTf, candles) in stock.candlesByTimeframe) {
                    if (candles.size < 2) continue
                    val vgTf = VgTimeframe.fromChartTimeframe(chartTf)
                    if (vgTf == VgTimeframe.D1) continue // D1 stays authoritative via VolumeGainerEngine
                    val computed = computeForTimeframe(
                        tf = vgTf,
                        candles = candles,
                        liveVolume = stock.volume,
                        referenceTimeMillis = refMillis
                    ) ?: continue
                    if (isTfDifferent(nextMap[vgTf.key], computed)) {
                        nextMap[vgTf.key] = computed
                        changed = true
                    }
                }

                // Cascade-derive missing/sparser intraday timeframes from 5m (or 1m) with 0 extra network calls
                if (baseIntraday.size >= 2) {
                    val derivedSpecs = listOf(
                        VgTimeframe.M5 to 300L,
                        VgTimeframe.M10 to 600L,
                        VgTimeframe.M15 to 900L,
                        VgTimeframe.M30 to 1800L,
                        VgTimeframe.H1 to 3600L
                    )
                    for ((vgTf, bucketSec) in derivedSpecs) {
                        val bars = if (bucketSec == 300L) baseIntraday else resampleIntradayBars(baseIntraday, bucketSec)
                        if (bars.size < 2) continue
                        val computed = computeForTimeframe(
                            tf = vgTf,
                            candles = bars,
                            liveVolume = stock.volume,
                            referenceTimeMillis = refMillis
                        ) ?: continue
                        val currentSnap = nextMap[vgTf.key]
                        val shouldReplace = currentSnap == null ||
                            !currentSnap.hasData ||
                            computed.completedBarsCount > currentSnap.completedBarsCount ||
                            (computed.completedBarsCount == currentSnap.completedBarsCount && isTfDifferent(currentSnap, computed))
                        if (shouldReplace) {
                            nextMap[vgTf.key] = computed
                            changed = true
                        }
                    }
                }

                // Also inspect D1/W1 from both candlesByPriceTimeframe and candlesByTimeframe
                val richDaily = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1]
                    ?.takeIf { it.size >= 2 }
                    ?: stock.candlesByTimeframe[ChartTimeframe.D1]?.takeIf { it.size >= 2 }
                if (!richDaily.isNullOrEmpty() && richDaily.size >= 2) {
                    val dailyBars = richDaily.map { DailyVolumeBar(it.timestampSec, it.volume) }
                    if (dailyBars.size >= 6) {
                        val wSnap = computeWeeklyFromDailyBars(dailyBars, stock.volume, refMillis)
                        val existingW = nextMap[VgTimeframe.W1.key]
                        if (wSnap != null && (existingW == null || wSnap.completedBarsCount >= existingW.completedBarsCount) && isTfDifferent(existingW, wSnap)) {
                            nextMap[VgTimeframe.W1.key] = wSnap
                            changed = true
                        }
                    }
                    if (nextMap[VgTimeframe.D1.key] == null) {
                        val dSnap = computeForTimeframe(VgTimeframe.D1, richDaily, stock.volume, refMillis)
                        if (dSnap != null && isTfDifferent(nextMap[VgTimeframe.D1.key], dSnap)) {
                            nextMap[VgTimeframe.D1.key] = dSnap
                            changed = true
                        }
                    }
                }

                val richWeekly = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.W1]
                if (!richWeekly.isNullOrEmpty() && richWeekly.size >= 2) {
                    val wSnap = computeForTimeframe(VgTimeframe.W1, richWeekly, stock.volume, refMillis)
                    if (wSnap != null && isTfDifferent(nextMap[VgTimeframe.W1.key], wSnap)) {
                        nextMap[VgTimeframe.W1.key] = wSnap
                        changed = true
                    }
                }

                if (changed) {
                    updates[norm] = UnifiedVolumeGainerSnapshot(
                        symbol = norm,
                        byTimeframe = Collections.unmodifiableMap(nextMap),
                        updatedAtMillis = refMillis
                    )
                }
            }
            if (updates.isNotEmpty()) {
                mergeSnapshots(updates, persist = true)
            }
        }
    }

    /**
     * Atomically computes and publishes all available timeframes (`1m`, `5m`, `10m`, `15m`,
     * `30m`, `1H`, `Daily`, `Weekly`) from cached `1m`/`5m`/`1D` candles in one pass on
     * [Dispatchers.Default] with zero extra network calls.
     */
    fun updateFromMultiTimeframeCandles(
        symbol: String,
        bars1m: List<OhlcCandle> = emptyList(),
        bars5m: List<OhlcCandle> = emptyList(),
        dailyBars: List<OhlcCandle> = emptyList(),
        liveVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty()) return
        if (bars1m.size < 2 && bars5m.size < 2 && dailyBars.size < 2) return
        bindToDailyEngineIfNeeded()
        computeScope.launch {
            val existing = _snapshots.value[norm]
            val nextMap = LinkedHashMap<String, VgTimeframeSnapshot>(8)
            if (existing != null) nextMap.putAll(existing.byTimeframe)
            var changed = false

            fun putIfBetter(tf: VgTimeframe, computed: VgTimeframeSnapshot?) {
                if (computed == null) return
                val prev = nextMap[tf.key]
                val betterOrChanged = prev == null ||
                    !prev.hasData ||
                    computed.completedBarsCount > prev.completedBarsCount ||
                    (computed.completedBarsCount == prev.completedBarsCount && isTfDifferent(prev, computed))
                if (betterOrChanged) {
                    nextMap[tf.key] = computed
                    changed = true
                }
            }

            if (bars1m.size >= 2) {
                putIfBetter(VgTimeframe.M1, computeForTimeframe(VgTimeframe.M1, bars1m, liveVolume, referenceTimeMillis))
            }

            val base5m = when {
                bars5m.size >= 2 -> bars5m
                bars1m.size >= 2 -> resampleIntradayBars(bars1m, 300L)
                else -> emptyList()
            }
            if (base5m.size >= 2) {
                putIfBetter(VgTimeframe.M5, computeForTimeframe(VgTimeframe.M5, base5m, liveVolume, referenceTimeMillis))
                val derivedSpecs = listOf(
                    VgTimeframe.M10 to 600L,
                    VgTimeframe.M15 to 900L,
                    VgTimeframe.M30 to 1800L,
                    VgTimeframe.H1 to 3600L
                )
                for ((tf, bucketSec) in derivedSpecs) {
                    val resampled = resampleIntradayBars(base5m, bucketSec)
                    if (resampled.size >= 2) {
                        putIfBetter(tf, computeForTimeframe(tf, resampled, liveVolume, referenceTimeMillis))
                    }
                }
            }

            if (dailyBars.size >= 2) {
                VolumeGainerEngine.updateForDailyCandles(
                    symbol = norm,
                    dailyCandles = dailyBars,
                    liveVolume = liveVolume,
                    referenceTimeMillis = referenceTimeMillis
                )
                putIfBetter(VgTimeframe.D1, computeForTimeframe(VgTimeframe.D1, dailyBars, liveVolume, referenceTimeMillis))
                val volBars = dailyBars.map { DailyVolumeBar(it.timestampSec, it.volume) }
                if (volBars.size >= 6) {
                    putIfBetter(VgTimeframe.W1, computeWeeklyFromDailyBars(volBars, liveVolume, referenceTimeMillis))
                }
            }

            if (changed) {
                mergeSnapshots(
                    mapOf(
                        norm to UnifiedVolumeGainerSnapshot(
                            symbol = norm,
                            byTimeframe = Collections.unmodifiableMap(nextMap),
                            updatedAtMillis = maxOf(existing?.updatedAtMillis ?: 0L, referenceTimeMillis)
                        )
                    ),
                    persist = true
                )
            }
        }
    }

    /**
     * Incrementally updates a `(symbol, timeframe)` slice from freshly decoded cached candles
     * and cascade-derives related timeframes (`1m` -> `5m`..`1H`, `5m` -> `10m`..`1H`, `1D` -> `W`).
     * Zero network calls.
     */
    fun updateForCandles(
        symbol: String,
        timeframe: VgTimeframe,
        candles: List<OhlcCandle>,
        liveVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty() || candles.size < 2) return
        when (timeframe) {
            VgTimeframe.M1 -> {
                updateFromMultiTimeframeCandles(
                    symbol = norm,
                    bars1m = candles,
                    liveVolume = liveVolume,
                    referenceTimeMillis = referenceTimeMillis
                )
                return
            }
            VgTimeframe.M5 -> {
                updateFromMultiTimeframeCandles(
                    symbol = norm,
                    bars5m = candles,
                    liveVolume = liveVolume,
                    referenceTimeMillis = referenceTimeMillis
                )
                return
            }
            VgTimeframe.D1 -> {
                updateFromMultiTimeframeCandles(
                    symbol = norm,
                    dailyBars = candles,
                    liveVolume = liveVolume,
                    referenceTimeMillis = referenceTimeMillis
                )
                return
            }
            else -> Unit
        }
        bindToDailyEngineIfNeeded()
        computeScope.launch {
            val computed = computeForTimeframe(
                tf = timeframe,
                candles = candles,
                liveVolume = liveVolume,
                referenceTimeMillis = referenceTimeMillis
            ) ?: return@launch
            val existing = _snapshots.value[norm]
            if (!isTfDifferent(existing?.byTimeframe?.get(timeframe.key), computed)) return@launch

            val nextMap = LinkedHashMap<String, VgTimeframeSnapshot>(8)
            if (existing != null) nextMap.putAll(existing.byTimeframe)
            nextMap[timeframe.key] = computed
            mergeSnapshots(
                mapOf(
                    norm to UnifiedVolumeGainerSnapshot(
                        symbol = norm,
                        byTimeframe = Collections.unmodifiableMap(nextMap),
                        updatedAtMillis = maxOf(existing?.updatedAtMillis ?: 0L, referenceTimeMillis)
                    )
                ),
                persist = true
            )
        }
    }

    /**
     * Pure deterministic computation for a single timeframe with accurate candle alignment:
     * - **Intraday (`1m`–`1H`):** Compares cumulative current-session volume up to the latest
     *   candle's IST minute-of-day against the **equivalent elapsed period** of previous trading
     *   sessions (never comparing partial-day volume against full-day volume!). When only a single
     *   session is cached, evaluates completed historical bars of that timeframe against the
     *   latest/forming bar.
     * - **Weekly (`W`):** Aggregates/excludes the current forming week from completed-week SMAs.
     */
    internal fun computeForTimeframe(
        tf: VgTimeframe,
        candles: List<OhlcCandle>,
        liveVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): VgTimeframeSnapshot? {
        val valid = candles
            .filter { it.timestampSec > 0L && it.volume > 0L }
            .sortedBy { it.timestampSec }
        if (valid.size < 2) return null

        return if (tf.isIntraday) {
            computeIntradayElapsedAligned(tf, valid, referenceTimeMillis)
        } else {
            val todayIst = istDay(referenceTimeMillis / 1000L)
            val lastDay = istDay(valid.last().timestampSec)
            val isWeekly = tf == VgTimeframe.W1
            val currentBarIsForming = if (isWeekly) {
                isoWeekKey(valid.last().timestampSec) >= isoWeekKey(referenceTimeMillis / 1000L)
            } else {
                lastDay >= todayIst
            }
            val currentVol = if (currentBarIsForming) {
                maxOf(valid.last().volume, liveVolume.takeIf { it > 0L } ?: 0L)
            } else {
                valid.last().volume
            }
            val completed = if (currentBarIsForming) {
                valid.subList(0, valid.lastIndex).map { it.volume }
            } else {
                valid.subList(0, valid.lastIndex).map { it.volume }
            }
            if (completed.isEmpty() || currentVol <= 0L) return null
            val lastCandle = valid.last()
            val prevCandle = valid[valid.lastIndex - 1]
            val pricePct = if (prevCandle.close > 0.0 && lastCandle.close > 0.0) {
                ((lastCandle.close - prevCandle.close) / prevCandle.close) * 100.0
            } else null
            val isGreen = if (lastCandle.open > 0.0 && lastCandle.close > 0.0) {
                lastCandle.close >= lastCandle.open
            } else pricePct?.let { it >= 0.0 }
            val bodyPct = if (lastCandle.open > 0.0 && lastCandle.close > 0.0) {
                ((lastCandle.close - lastCandle.open) / lastCandle.open) * 100.0
            } else null
            buildSnapshotFromBenchmarks(
                tf = tf,
                currentVolume = currentVol,
                completedBenchmarks = completed,
                isElapsedAligned = false,
                isDelayed = false,
                referenceTimeMillis = referenceTimeMillis,
                priceChangePct = pricePct,
                isGreenCandle = isGreen,
                candleBodyPct = bodyPct
            )
        }
    }

    private fun computeIntradayElapsedAligned(
        tf: VgTimeframe,
        valid: List<OhlcCandle>,
        referenceTimeMillis: Long
    ): VgTimeframeSnapshot? {
        // Compute bar-by-bar candle volume benchmarks from completed historical candles of this
        // exact timeframe so Previous Candle AND Volume SMAs (5/10/20/30/50/100/200) are populated
        // accurately instead of collapsing 5 days of intraday data into only 4 day buckets.
        if (valid.size < 2) return null
        val lastCandle = valid.last()
        val prevCandle = valid[valid.lastIndex - 1]
        val currentVol = lastCandle.volume
        val completedBars = valid.subList(0, valid.lastIndex).map { it.volume }
        if (currentVol <= 0L || completedBars.isEmpty()) return null
        val pricePct = if (prevCandle.close > 0.0 && lastCandle.close > 0.0) {
            ((lastCandle.close - prevCandle.close) / prevCandle.close) * 100.0
        } else null
        val isGreen = if (lastCandle.open > 0.0 && lastCandle.close > 0.0) {
            lastCandle.close >= lastCandle.open
        } else pricePct?.let { it >= 0.0 }
        val bodyPct = if (lastCandle.open > 0.0 && lastCandle.close > 0.0) {
            ((lastCandle.close - lastCandle.open) / lastCandle.open) * 100.0
        } else null
        return buildSnapshotFromBenchmarks(
            tf = tf,
            currentVolume = currentVol,
            completedBenchmarks = completedBars,
            isElapsedAligned = false,
            isDelayed = false,
            referenceTimeMillis = referenceTimeMillis,
            priceChangePct = pricePct,
            isGreenCandle = isGreen,
            candleBodyPct = bodyPct
        )
    }

    /**
     * Resamples intraday candles (`1m` or `5m`) into larger IST session-aligned buckets
     * (`300s=5m`, `600s=10m`, `900s=15m`, `1800s=30m`, `3600s=1H`), summing OHLCV volumes accurately.
     */
    internal fun resampleIntradayBars(
        candles: List<OhlcCandle>,
        bucketSeconds: Long
    ): List<OhlcCandle> {
        if (candles.size < 2 || bucketSeconds <= 60L) return candles
        val sorted = candles.filter { it.timestampSec > 0L && it.volume > 0L }.sortedBy { it.timestampSec }
        if (sorted.size < 2) return sorted
        val out = ArrayList<OhlcCandle>(sorted.size / 2 + 2)
        var currentKey = Long.MIN_VALUE
        var bTs = 0L
        var bOpen = 0.0
        var bHigh = 0.0
        var bLow = 0.0
        var bClose = 0.0
        var bVol = 0L
        for (c in sorted) {
            val day = istDay(c.timestampSec)
            val secOfDay = (((c.timestampSec + IST_OFFSET_SEC) % SECONDS_PER_DAY) + SECONDS_PER_DAY) % SECONDS_PER_DAY
            val bucket = ((secOfDay - MARKET_OPEN_MIN_IST * 60L).coerceAtLeast(0L)) / bucketSeconds
            val key = day * 1000L + bucket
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
            }
        }
        if (currentKey != Long.MIN_VALUE) {
            out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        return out
    }

    private fun computeWeeklyFromDailyBars(
        dailyBars: List<DailyVolumeBar>,
        liveVolume: Long,
        referenceTimeMillis: Long,
        priceChangePct: Double? = null,
        isGreenCandle: Boolean? = null,
        candleBodyPct: Double? = null
    ): VgTimeframeSnapshot? {
        if (dailyBars.isEmpty()) return null
        val byWeek = LinkedHashMap<Long, Long>()
        for (b in dailyBars) {
            if (b.timestampSec <= 0L || b.volume <= 0L) continue
            val wk = isoWeekKey(b.timestampSec)
            byWeek[wk] = (byWeek[wk] ?: 0L) + b.volume
        }
        if (byWeek.size < 2) return null
        val currentWeekKey = isoWeekKey(referenceTimeMillis / 1000L)
        val sortedWeeks = byWeek.entries.sortedBy { it.key }
        val lastWeek = sortedWeeks.last()
        val isCurrentForming = lastWeek.key >= currentWeekKey
        val completedWeeks = sortedWeeks.subList(0, sortedWeeks.lastIndex).map { it.value }.filter { it > 0L }
        if (completedWeeks.isEmpty()) return null
        val currentWeekVol = if (isCurrentForming && liveVolume > 0L) {
            maxOf(lastWeek.value, liveVolume)
        } else {
            lastWeek.value
        }
        if (currentWeekVol <= 0L) return null
        return buildSnapshotFromBenchmarks(
            tf = VgTimeframe.W1,
            currentVolume = currentWeekVol,
            completedBenchmarks = completedWeeks,
            isElapsedAligned = false,
            isDelayed = false,
            referenceTimeMillis = referenceTimeMillis,
            priceChangePct = priceChangePct,
            isGreenCandle = isGreenCandle,
            candleBodyPct = candleBodyPct
        )
    }

    private fun buildDailySnapshotFromResult(
        vg: VolumeGainerResult,
        dailyBars: List<DailyVolumeBar>,
        priceChangePct: Double? = null,
        isGreenCandle: Boolean? = null,
        candleBodyPct: Double? = null
    ): VgTimeframeSnapshot? {
        if (!vg.hasData) return null
        val cur = vg.currentVolume
        fun ratioFromPct(pct: Double?): Double? = pct?.takeIf { it.isFinite() }?.let { (1.0 + it / 100.0).coerceAtLeast(0.0) }
        fun benchFromPct(pct: Double?): Double? {
            if (cur <= 0L) return null
            val r = ratioFromPct(pct) ?: return null
            return if (r > 0.0) cur.toDouble() / r else null
        }
        val rawScore = vg.vgScore.coerceIn(0, 100)
        val (confirmedScore, direction) = applyPriceConfirmation(
            rawVolScore = rawScore.toDouble(),
            priceChangePct = priceChangePct,
            isGreenCandle = isGreenCandle,
            candleBodyPct = candleBodyPct
        )
        return VgTimeframeSnapshot(
            timeframeKey = VgTimeframe.D1.key,
            score = confirmedScore,
            band = VolumeGainerEngine.bandForScore(confirmedScore).name,
            currentVolume = cur,
            prevVolume = benchFromPct(vg.prevChangePct),
            prevRatio = ratioFromPct(vg.prevChangePct),
            prevChangePct = vg.prevChangePct,
            sma5Volume = benchFromPct(vg.sma5ChangePct),
            sma5Ratio = ratioFromPct(vg.sma5ChangePct),
            sma5ChangePct = vg.sma5ChangePct,
            sma10Volume = benchFromPct(vg.sma10ChangePct),
            sma10Ratio = ratioFromPct(vg.sma10ChangePct),
            sma10ChangePct = vg.sma10ChangePct,
            sma20Volume = benchFromPct(vg.sma20ChangePct),
            sma20Ratio = ratioFromPct(vg.sma20ChangePct),
            sma20ChangePct = vg.sma20ChangePct,
            sma30Volume = benchFromPct(vg.sma30ChangePct),
            sma30Ratio = ratioFromPct(vg.sma30ChangePct),
            sma30ChangePct = vg.sma30ChangePct,
            sma50Volume = benchFromPct(vg.sma50ChangePct),
            sma50Ratio = ratioFromPct(vg.sma50ChangePct),
            sma50ChangePct = vg.sma50ChangePct,
            sma100Volume = benchFromPct(vg.sma100ChangePct),
            sma100Ratio = ratioFromPct(vg.sma100ChangePct),
            sma100ChangePct = vg.sma100ChangePct,
            sma200Volume = benchFromPct(vg.sma200ChangePct),
            sma200Ratio = ratioFromPct(vg.sma200ChangePct),
            sma200ChangePct = vg.sma200ChangePct,
            availableMetricsCount = vg.availableMetricsCount,
            completedBarsCount = maxOf(vg.completedDaysCount, dailyBars.size),
            isElapsedAligned = false,
            isDelayed = false,
            updatedAtMillis = vg.updatedAtMillis,
            rawScore = rawScore,
            priceChangePct = priceChangePct,
            priceDirection = direction
        )
    }

    internal fun buildSnapshotFromBenchmarks(
        tf: VgTimeframe,
        currentVolume: Long,
        completedBenchmarks: List<Long>,
        isElapsedAligned: Boolean,
        isDelayed: Boolean,
        referenceTimeMillis: Long,
        priceChangePct: Double? = null,
        isGreenCandle: Boolean? = null,
        candleBodyPct: Double? = null
    ): VgTimeframeSnapshot? {
        if (currentVolume <= 0L || completedBenchmarks.isEmpty()) return null
        val prevVol = completedBenchmarks.lastOrNull()?.takeIf { it > 0L }?.toDouble()
        val sma5Vol = smaLast(completedBenchmarks, 5)
        val sma10Vol = smaLast(completedBenchmarks, 10)
        val sma20Vol = smaLast(completedBenchmarks, 20)
        val sma30Vol = smaLast(completedBenchmarks, 30)
        val sma50Vol = smaLast(completedBenchmarks, 50)
        val sma100Vol = smaLast(completedBenchmarks, 100)
        val sma200Vol = smaLast(completedBenchmarks, 200)

        fun ratio(bench: Double?): Double? =
            if (bench != null && bench.isFinite() && bench > 0.0) currentVolume.toDouble() / bench else null

        fun pct(bench: Double?): Double? =
            if (bench != null && bench.isFinite() && bench > 0.0) ((currentVolume.toDouble() - bench) / bench) * 100.0 else null

        val prevR = ratio(prevVol)
        val sma5R = ratio(sma5Vol)
        val sma10R = ratio(sma10Vol)
        val sma20R = ratio(sma20Vol)
        val sma30R = ratio(sma30Vol)
        val sma50R = ratio(sma50Vol)
        val sma100R = ratio(sma100Vol)
        val sma200R = ratio(sma200Vol)

        val terms = arrayOf(
            prevR to WEIGHT_PREV,
            sma5R to WEIGHT_SMA_5,
            sma10R to WEIGHT_SMA_10,
            sma20R to WEIGHT_SMA_20,
            sma30R to WEIGHT_SMA_30,
            sma50R to WEIGHT_SMA_50,
            sma100R to WEIGHT_SMA_100,
            sma200R to WEIGHT_SMA_200
        )

        var weightedSum = 0.0
        var totalWeight = 0.0
        var count = 0
        for ((r, w) in terms) {
            if (r != null && r.isFinite()) {
                weightedSum += VolumeGainerEngine.subScoreForVolumeRatio(r) * w
                totalWeight += w
                count++
            }
        }
        if (count == 0 || totalWeight <= 0.0) return null
        val rawScoreDouble = (weightedSum / totalWeight).coerceIn(0.0, 100.0)
        val rawScore = rawScoreDouble.roundToInt().coerceIn(0, 100)
        val (score, direction) = applyPriceConfirmation(
            rawVolScore = rawScoreDouble,
            priceChangePct = priceChangePct,
            isGreenCandle = isGreenCandle,
            candleBodyPct = candleBodyPct
        )

        return VgTimeframeSnapshot(
            timeframeKey = tf.key,
            score = score,
            band = VolumeGainerEngine.bandForScore(score).name,
            currentVolume = currentVolume,
            prevVolume = prevVol,
            prevRatio = prevR,
            prevChangePct = pct(prevVol),
            sma5Volume = sma5Vol,
            sma5Ratio = sma5R,
            sma5ChangePct = pct(sma5Vol),
            sma10Volume = sma10Vol,
            sma10Ratio = sma10R,
            sma10ChangePct = pct(sma10Vol),
            sma20Volume = sma20Vol,
            sma20Ratio = sma20R,
            sma20ChangePct = pct(sma20Vol),
            sma30Volume = sma30Vol,
            sma30Ratio = sma30R,
            sma30ChangePct = pct(sma30Vol),
            sma50Volume = sma50Vol,
            sma50Ratio = sma50R,
            sma50ChangePct = pct(sma50Vol),
            sma100Volume = sma100Vol,
            sma100Ratio = sma100R,
            sma100ChangePct = pct(sma100Vol),
            sma200Volume = sma200Vol,
            sma200Ratio = sma200R,
            sma200ChangePct = pct(sma200Vol),
            availableMetricsCount = count,
            completedBarsCount = completedBenchmarks.size,
            isElapsedAligned = isElapsedAligned,
            isDelayed = isDelayed,
            updatedAtMillis = referenceTimeMillis,
            rawScore = rawScore,
            priceChangePct = priceChangePct,
            priceDirection = direction
        )
    }

    private fun mergeSnapshots(
        updates: Map<String, UnifiedVolumeGainerSnapshot>,
        persist: Boolean
    ) {
        if (updates.isEmpty()) return
        _snapshots.update { current ->
            val merged = LinkedHashMap<String, UnifiedVolumeGainerSnapshot>(current.size + updates.size)
            merged.putAll(current)
            var changed = false
            for ((k, incoming) in updates) {
                if (current[k] != incoming) {
                    merged[k] = incoming
                    changed = true
                    if (persist) {
                        dirtyForRoom[k] = incoming
                    }
                }
            }
            if (changed) Collections.unmodifiableMap(merged) else current
        }
        if (persist && dirtyForRoom.isNotEmpty()) {
            scheduleRoomFlush()
        }
    }

    private fun scheduleRoomFlush() {
        val dao = roomDao ?: return
        if (!persistScheduled.compareAndSet(false, true)) return
        ioScope.launch {
            try {
                delay(PERSIST_DEBOUNCE_MS)
                val batch = ArrayList<UnifiedVolumeGainerEntity>(dirtyForRoom.size)
                val iterator = dirtyForRoom.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    iterator.remove()
                    val encoded = runCatching {
                        json.encodeToString(entry.value)
                    }.getOrNull() ?: continue
                    batch.add(
                        UnifiedVolumeGainerEntity(
                            symbol = entry.key,
                            payloadJson = encoded,
                            updatedAtMillis = entry.value.updatedAtMillis
                        )
                    )
                }
                if (batch.isNotEmpty()) {
                    dao.upsertAll(batch)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to persist UVGE snapshots: ${t.message}")
            } finally {
                persistScheduled.set(false)
                if (dirtyForRoom.isNotEmpty()) {
                    scheduleRoomFlush()
                }
            }
        }
    }

    private fun isTfDifferent(a: VgTimeframeSnapshot?, b: VgTimeframeSnapshot?): Boolean {
        if (a == null && b == null) return false
        if (a == null || b == null) return true
        return a.score != b.score ||
            a.rawScore != b.rawScore ||
            a.priceDirection != b.priceDirection ||
            a.currentVolume != b.currentVolume ||
            a.availableMetricsCount != b.availableMetricsCount ||
            a.completedBarsCount != b.completedBarsCount ||
            a.isElapsedAligned != b.isElapsedAligned ||
            differs(a.prevRatio, b.prevRatio) ||
            differs(a.sma5Ratio, b.sma5Ratio) ||
            differs(a.sma10Ratio, b.sma10Ratio) ||
            differs(a.sma20Ratio, b.sma20Ratio) ||
            differs(a.sma50Ratio, b.sma50Ratio) ||
            differs(a.sma200Ratio, b.sma200Ratio)
    }

    private fun differs(a: Double?, b: Double?): Boolean {
        if (a == null && b == null) return false
        if (a == null || b == null) return true
        return abs(a - b) >= 0.01
    }

    private fun smaLast(values: List<Long>, n: Int): Double? {
        if (n <= 0 || values.size < n) return null
        val start = values.size - n
        var sum = 0.0
        for (i in start until values.size) {
            val v = values[i]
            if (v <= 0L) return null
            sum += v.toDouble()
        }
        val avg = sum / n.toDouble()
        return if (avg > 0.0 && avg.isFinite()) avg else null
    }

    private fun istDay(timestampSec: Long): Long = (timestampSec + IST_OFFSET_SEC) / SECONDS_PER_DAY

    private fun minuteOfDayIst(timestampSec: Long): Int {
        val secOfDay = (((timestampSec + IST_OFFSET_SEC) % SECONDS_PER_DAY) + SECONDS_PER_DAY) % SECONDS_PER_DAY
        return (secOfDay / 60L).toInt()
    }

    /** Monday-aligned week index in IST (`1970-01-01` was Thursday = day offset `+3`). */
    private fun isoWeekKey(timestampSec: Long): Long = (istDay(timestampSec) + 3L) / 7L

    fun formatRatio(ratio: Double?): String {
        if (ratio == null || !ratio.isFinite() || ratio < 0.0) return "—"
        return when {
            ratio >= 100.0 -> String.format(Locale.US, "%.0fx", ratio)
            ratio >= 10.0 -> String.format(Locale.US, "%.1fx", ratio)
            else -> String.format(Locale.US, "%.2fx", ratio)
        }
    }

    fun formatScore(score: Int?): String = score?.toString() ?: "—"
}

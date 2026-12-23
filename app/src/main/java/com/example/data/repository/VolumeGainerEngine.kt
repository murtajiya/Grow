package com.example.data.repository

import androidx.compose.runtime.Immutable
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorTimeframe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

/**
 * Single source of truth for Volume Gainer (`VG`) metrics across Portfolio Cards, Table views
 * (Portfolio, Screener, Watchlist), and Watchlist Cards.
 *
 * Computes `Prev` (1D Vol Chg %) and `SMA 5/10/20/30/50/100/200` strictly from real daily OHLCV
 * history cached by [MarketDataHub] (plus optional longer daily candle payloads when charts load),
 * caching results per normalized symbol on [Dispatchers.Default] and updating reactively.
 */
object VolumeGainerEngine {

    private const val IST_OFFSET_SEC = 19_800L
    private const val SECONDS_PER_DAY = 86_400L

    private const val WEIGHT_PREV = 0.15
    private const val WEIGHT_SMA_5 = 0.18
    private const val WEIGHT_SMA_10 = 0.16
    private const val WEIGHT_SMA_20 = 0.16
    private const val WEIGHT_SMA_30 = 0.12
    private const val WEIGHT_SMA_50 = 0.10
    private const val WEIGHT_SMA_100 = 0.07
    private const val WEIGHT_SMA_200 = 0.06

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _results = MutableStateFlow<Map<String, VolumeGainerResult>>(emptyMap())
    val results: StateFlow<Map<String, VolumeGainerResult>> = _results.asStateFlow()

    /** Keeps the richest real daily OHLCV series seen per symbol (e.g. 1Y chart payload). */
    private val richDailyHistory = ConcurrentHashMap<String, List<OhlcCandle>>(256)
    private val lastStockSignature = ConcurrentHashMap<String, String>(512)
    private val batchRunning = AtomicBoolean(false)

    @Volatile
    private var pendingStockBatch: List<IntradayStock>? = null

    fun normalizeSymbol(rawSymbol: String): String {
        val trimmed = rawSymbol.trim().uppercase(Locale.US)
        if (trimmed.isEmpty()) return ""
        return trimmed.substringAfter(':').substringBefore('.').trim()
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
        scope.launch {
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
     * Absorbs a richer daily OHLCV candle series (e.g., 1Y chart load in Wide Charts or Stock Detail)
     * so `SMA 100` and `SMA 200` populate automatically without extra network calls.
     */
    fun updateForDailyCandles(
        symbol: String,
        dailyCandles: List<OhlcCandle>,
        liveVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeSymbol(symbol)
        if (norm.isEmpty() || dailyCandles.size < 2) return
        scope.launch {
            val prevHistory = richDailyHistory[norm]
            val dedupedIncoming = normalizeDailyBars(dailyCandles)
            val chosen = if (prevHistory == null || dedupedIncoming.size >= prevHistory.size) {
                richDailyHistory[norm] = dedupedIncoming
                dedupedIncoming
            } else {
                val merged = mergeDailyBars(prevHistory, dedupedIncoming)
                richDailyHistory[norm] = merged
                merged
            }
            val currentVol = liveVolume.takeIf { it > 0L }
                ?: _results.value[norm]?.currentVolume?.takeIf { it > 0L }
                ?: chosen.lastOrNull()?.volume
                ?: 0L
            val result = computeFromDailyBars(
                symbol = norm,
                rawDailyCandles = chosen,
                currentVolume = currentVol,
                fallbackPrevVolume = 0L,
                referenceTimeMillis = referenceTimeMillis
            )
            // Invalidate stock signature so next MarketDataHub tick blends with the richer history
            lastStockSignature.remove(norm)
            mergeUpdates(mapOf(norm to result))
        }
    }

    /**
     * Synchronous computation from an [IntradayStock] (used as instant fallback before the
     * background StateFlow emission lands on cold start).
     */
    fun computeImmediate(stock: IntradayStock): VolumeGainerResult {
        val norm = normalizeSymbol(stock.metadata.symbol)
        val stockDaily = extractDailyCandles(stock)
        val cachedDaily = richDailyHistory[norm]
        val effectiveDaily = when {
            cachedDaily != null && cachedDaily.size > stockDaily.size ->
                if (stockDaily.isEmpty()) cachedDaily else mergeDailyBars(cachedDaily, stockDaily)
            else -> stockDaily
        }
        return computeFromDailyBars(
            symbol = norm,
            rawDailyCandles = effectiveDaily,
            currentVolume = stock.volume,
            fallbackPrevVolume = stock.oneDayAgoVolume,
            referenceTimeMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    /**
     * Pure deterministic calculation exposed for unit testing.
     *
     * Computes:
     * - `Prev` = `((currentVol - prevVol) / prevVol) * 100`
     * - `SMA N` = `((currentVol - smaN) / smaN) * 100` for `N` in `5, 10, 20, 30, 50, 100, 200`,
     *   where `smaN` is the simple moving average of the last `N` completed trading days' volume.
     *
     * Returns `null` cleanly for any metric lacking sufficient completed trading days or with `smaN <= 0`.
     */
    fun computeFromDailyBars(
        symbol: String,
        rawDailyCandles: List<OhlcCandle>,
        currentVolume: Long,
        fallbackPrevVolume: Long = 0L,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): VolumeGainerResult {
        val norm = normalizeSymbol(symbol)
        val dailyBars = normalizeDailyBars(rawDailyCandles)

        val todayIstDay = (referenceTimeMillis / 1000L + IST_OFFSET_SEC) / SECONDS_PER_DAY
        val dow = (((todayIstDay + 4L) % 7L) + 7L).toInt() % 7 // 0=Sun..6=Sat (1970-01-01 was Thu)
        val isTradingWeekday = dow in 1..5

        var effectiveCurrentVol = currentVolume.coerceAtLeast(0L)
        val completedVolumes: List<Long> = if (dailyBars.isNotEmpty()) {
            val lastBar = dailyBars.last()
            val lastBarIstDay = istDay(lastBar.timestampSec)
            when {
                lastBarIstDay >= todayIstDay -> {
                    if (lastBar.volume > effectiveCurrentVol) {
                        effectiveCurrentVol = lastBar.volume
                    }
                    dailyBars.subList(0, dailyBars.lastIndex).map { it.volume.coerceAtLeast(0L) }
                }
                (!isTradingWeekday || effectiveCurrentVol <= 0L || effectiveCurrentVol == lastBar.volume) &&
                    dailyBars.size >= 2 -> {
                    // Weekend, holiday, or pre-open snapshot where last completed bar IS the latest session
                    if (lastBar.volume > effectiveCurrentVol) {
                        effectiveCurrentVol = lastBar.volume
                    }
                    dailyBars.subList(0, dailyBars.lastIndex).map { it.volume.coerceAtLeast(0L) }
                }
                else -> {
                    dailyBars.map { it.volume.coerceAtLeast(0L) }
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

    private fun processStockBatch(stocks: List<IntradayStock>) {
        val updates = LinkedHashMap<String, VolumeGainerResult>(stocks.size)
        for (stock in stocks) {
            val norm = normalizeSymbol(stock.metadata.symbol)
            if (norm.isEmpty()) continue
            val stockDaily = extractDailyCandles(stock)
            val cachedDaily = richDailyHistory[norm]
            val sig = buildStockSignature(stock, stockDaily.size, cachedDaily?.size ?: 0)
            if (lastStockSignature[norm] == sig) continue
            lastStockSignature[norm] = sig

            val effectiveDaily = when {
                cachedDaily != null && cachedDaily.size > stockDaily.size ->
                    if (stockDaily.isEmpty()) cachedDaily else mergeDailyBars(cachedDaily, stockDaily)
                stockDaily.size > (cachedDaily?.size ?: 0) -> {
                    val normalized = normalizeDailyBars(stockDaily)
                    richDailyHistory[norm] = normalized
                    normalized
                }
                else -> stockDaily
            }

            updates[norm] = computeFromDailyBars(
                symbol = norm,
                rawDailyCandles = effectiveDaily,
                currentVolume = stock.volume,
                fallbackPrevVolume = stock.oneDayAgoVolume,
                referenceTimeMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        }
        if (updates.isNotEmpty()) {
            mergeUpdates(updates)
        }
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
            if (changed) merged else current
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

    private fun extractDailyCandles(stock: IntradayStock): List<OhlcCandle> {
        val full = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1]
        if (!full.isNullOrEmpty()) return full
        return stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
    }

    private fun buildStockSignature(
        stock: IntradayStock,
        dailySize: Int,
        richSize: Int
    ): String {
        return "${stock.volume}|${stock.oneDayAgoVolume}|$dailySize|$richSize|${stock.lastUpdatedMillis / 1000L}"
    }

    private fun istDay(timestampSec: Long): Long = (timestampSec + IST_OFFSET_SEC) / SECONDS_PER_DAY

    private fun normalizeDailyBars(candles: List<OhlcCandle>): List<OhlcCandle> {
        if (candles.isEmpty()) return emptyList()
        val byDay = LinkedHashMap<Long, OhlcCandle>(candles.size)
        for (bar in candles) {
            if (bar.timestampSec <= 0L) continue
            val day = istDay(bar.timestampSec)
            val existing = byDay[day]
            if (existing == null || bar.volume >= existing.volume || bar.timestampSec >= existing.timestampSec) {
                byDay[day] = bar
            }
        }
        return byDay.entries.sortedBy { it.key }.map { it.value }
    }

    private fun mergeDailyBars(
        older: List<OhlcCandle>,
        newer: List<OhlcCandle>
    ): List<OhlcCandle> {
        if (older.isEmpty()) return normalizeDailyBars(newer)
        if (newer.isEmpty()) return normalizeDailyBars(older)
        val byDay = LinkedHashMap<Long, OhlcCandle>(older.size + newer.size)
        for (bar in older) {
            if (bar.timestampSec <= 0L) continue
            byDay[istDay(bar.timestampSec)] = bar
        }
        for (bar in newer) {
            if (bar.timestampSec <= 0L) continue
            val day = istDay(bar.timestampSec)
            val prev = byDay[day]
            if (prev == null || bar.volume >= prev.volume || bar.timestampSec >= prev.timestampSec) {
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
            sum += completedVolumes[i].toDouble()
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
        richDailyHistory.clear()
        lastStockSignature.clear()
        _results.value = emptyMap()
    }
}

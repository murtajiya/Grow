package com.example.data.repository

import com.example.domain.indicator.IndicatorSignal
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.indicator.TimeframeTechnicalSummary
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.ScoreRating
import com.example.domain.model.TechnicalSummary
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
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Canonical Technical Score (TS) state for a single `symbol + timeframe`,
 * computed exclusively from [MultiTimeframeTechnicalCalculator] on [Dispatchers.Default].
 */
data class TechnicalScoreResult(
    val score: Int,
    val rating: String,
    val labelShort: String,
    val rsi: Double,
    val macdSignal: String,
    val updatedAt: Long,
    val scoreRating: ScoreRating = TechnicalIndicators.ratingForScore(score),
    val summary: TimeframeTechnicalSummary? = null,
    val isMacdBullish: Boolean = macdSignal.equals("Bullish", ignoreCase = true) ||
        macdSignal.equals("MACD+", ignoreCase = true) ||
        macdSignal.equals("Buy", ignoreCase = true),
    val sourcePriority: Int = SOURCE_SNAPSHOT,
    val nonMaScore: Int = score
) {
    companion object {
        const val SOURCE_SNAPSHOT = 1
        const val SOURCE_CANDLE_COMPUTED = 2
    }
}

/**
 * Single shared reactive store for Technical Score (TS) across ALL app surfaces:
 * Portfolio `Cards` & `Charts`, Watchlist, Screener `Cards`/`Table`/`Charts`, and
 * the Full-Screen Stock Detail Chart & unified `Technical Score & Analysis` card.
 *
 * All calculations delegate exclusively to [MultiTimeframeTechnicalCalculator] on
 * [Dispatchers.Default] using candle series and live quotes fed by [MarketDataHub] ([QuoteHub]).
 */
object TechnicalScoreHub {

    val TIMEFRAME_ORDER: List<String> = MultiTimeframeTechnicalCalculator.TIMEFRAME_ORDER
    val EMA_QUICK_PERIODS: IntArray = intArrayOf(5, 10, 20, 30, 50, 100, 200)

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )
    private val _scores = MutableStateFlow<Map<String, TechnicalScoreResult>>(emptyMap())
    val scores: StateFlow<Map<String, TechnicalScoreResult>> = _scores.asStateFlow()
    val scoresFlow: StateFlow<Map<String, TechnicalScoreResult>> get() = scores

    /** Exact cached EMA values per `symbol|timeframe` keyed by period (5,10,20,30,50,100,200). */
    private val emaValuesCache = ConcurrentHashMap<String, Map<Int, Double>>(512)

    /** Fast lookup index of last stock signature per symbol to avoid redundant recomputes. */
    private val lastStockSignature = ConcurrentHashMap<String, String>(512)
    private val stockBatchRunning = AtomicBoolean(false)
    private val quotesBindingStarted = AtomicBoolean(false)

    @Volatile
    private var pendingStockBatch: List<IntradayStock>? = null

    /**
     * Subscribes directly to [MarketDataHub.quotesFlow] on [Dispatchers.Default] using
     * `conflate()` + a lightweight `350ms` throttle so live LTP/volume ticks recompute active TS
     * smoothly without blocking the UI thread.
     */
    fun bindToQuotesFlow(quotesFlow: StateFlow<Map<String, IntradayStock>>) {
        if (!quotesBindingStarted.compareAndSet(false, true)) return
        scope.launch {
            quotesFlow
                .collect { quotesMap ->
                    if (quotesMap.isEmpty()) return@collect
                    runCatching { processStockBatch(quotesMap.values.toList()) }
                        .onFailure { if (it is CancellationException) throw it }
                    delay(QUOTE_REACT_THROTTLE_MS)
                }
        }
    }

    private const val QUOTE_REACT_THROTTLE_MS = 350L

    fun normalizeSymbol(rawSymbol: String): String {
        val trimmed = rawSymbol.trim().uppercase(Locale.US)
        if (trimmed.isEmpty()) return ""
        return trimmed.substringAfter(':').substringBefore('.').trim()
    }

    fun normalizeTimeframe(rawLabel: String?): String {
        val clean = rawLabel?.trim()?.lowercase(Locale.US).orEmpty()
        return when (clean) {
            "1m", "m1", "1-min", "1 min", "1 minute" -> "1m"
            "5m", "m5", "5-min", "5 min", "5 minute" -> "5m"
            "10m", "m10", "10-min", "10 min", "10 minute" -> "10m"
            "15m", "m15", "15-min", "15 min", "15 minute" -> "15m"
            "30m", "m30", "30-min", "30 min", "30 minute" -> "30m"
            "1h", "h1", "60m", "1-hour", "1 hour", "hourly" -> "1h"
            "1d", "d1", "d", "daily", "day" -> "1D"
            "1w", "w1", "1wk", "w", "weekly", "week" -> "1W"
            else -> "15m"
        }
    }

    fun normalizeTimeframe(timeframe: ChartTimeframe): String = when (timeframe) {
        ChartTimeframe.M1 -> "1m"
        ChartTimeframe.M5 -> "5m"
        ChartTimeframe.M10 -> "10m"
        ChartTimeframe.M15 -> "15m"
        ChartTimeframe.M30 -> "30m"
        ChartTimeframe.H1 -> "1h"
        ChartTimeframe.D1 -> "1D"
        ChartTimeframe.W1 -> "1W"
    }

    fun key(symbol: String, timeframeLabel: String): String {
        return "${normalizeSymbol(symbol)}|${normalizeTimeframe(timeframeLabel)}"
    }

    fun key(symbol: String, timeframe: ChartTimeframe): String {
        return "${normalizeSymbol(symbol)}|${normalizeTimeframe(timeframe)}"
    }

    fun getScore(symbol: String, timeframeLabel: String): TechnicalScoreResult? {
        return resolve(_scores.value, symbol, timeframeLabel)
    }

    fun getScore(symbol: String, timeframe: ChartTimeframe): TechnicalScoreResult? {
        return resolve(_scores.value, symbol, normalizeTimeframe(timeframe))
    }

    fun resolve(
        snapshot: Map<String, TechnicalScoreResult>,
        symbol: String,
        timeframeLabel: String
    ): TechnicalScoreResult? {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty()) return null
        val normTf = normalizeTimeframe(timeframeLabel)
        return snapshot["$normSym|$normTf"]
    }

    fun resolve(
        snapshot: Map<String, TechnicalScoreResult>,
        symbol: String,
        timeframe: ChartTimeframe
    ): TechnicalScoreResult? = resolve(snapshot, symbol, normalizeTimeframe(timeframe))

    fun getSummary(symbol: String, timeframeLabel: String): TimeframeTechnicalSummary? {
        return getScore(symbol, timeframeLabel)?.summary
    }

    /**
     * Returns the exact EMA value computed by [TechnicalScoreHub] for [symbol], [timeframe],
     * and [period] (`5, 10, 20, 30, 50, 100, 200`), or `null` if unavailable.
     */
    fun getEmaValue(
        symbol: String,
        timeframe: ChartTimeframe,
        period: Int
    ): Double? = getEmaValue(symbol, normalizeTimeframe(timeframe), period)

    fun getEmaValue(
        symbol: String,
        timeframeLabel: String,
        period: Int
    ): Double? {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty() || period <= 0) return null
        val normTf = normalizeTimeframe(timeframeLabel)
        val cached = emaValuesCache["$normSym|$normTf"]?.get(period)
        if (cached != null && cached.isFinite() && cached > 0.0) return cached
        val readingVal = resolve(_scores.value, normSym, normTf)
            ?.summary
            ?.readings
            ?.firstOrNull { !it.isOscillator && it.name.equals("EMA ($period)", ignoreCase = true) }
            ?.formattedValue
            ?.replace(",", "")
            ?.replace("₹", "")
            ?.trim()
            ?.toDoubleOrNull()
        return readingVal?.takeIf { it.isFinite() && it > 0.0 }
    }

    fun getAllTimeframeResults(
        symbol: String,
        snapshot: Map<String, TechnicalScoreResult> = _scores.value
    ): Map<String, TechnicalScoreResult> {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, TechnicalScoreResult>(TIMEFRAME_ORDER.size)
        for (tf in TIMEFRAME_ORDER) {
            snapshot["$normSym|$tf"]?.let { result[tf] = it }
        }
        return result
    }

    fun getAllTimeframeSummaries(
        symbol: String,
        snapshot: Map<String, TechnicalScoreResult> = _scores.value
    ): Map<String, TimeframeTechnicalSummary> {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, TimeframeTechnicalSummary>(TIMEFRAME_ORDER.size)
        for (tf in TIMEFRAME_ORDER) {
            snapshot["$normSym|$tf"]?.summary?.let { result[tf] = it }
        }
        return result
    }

    /**
     * Convenience resolver for screens that have a stock snapshot and want the authoritative
     * TS score from [TechnicalScoreHub] first (falling back to the stock's precomputed summary).
     */
    fun resolveScoreOrFallback(
        snapshot: Map<String, TechnicalScoreResult>,
        symbol: String,
        timeframe: ChartTimeframe,
        fallbackScore: Int
    ): Int {
        return resolve(snapshot, symbol, timeframe)?.score ?: fallbackScore
    }

    /**
     * Publishes a batch of stocks from [MarketDataHub] ([QuoteHub]) strictly on [Dispatchers.Default].
     * Coalesces rapid bursts so only the latest stock universe is processed.
     */
    fun updateFromStocks(stocks: List<IntradayStock>) {
        if (stocks.isEmpty()) return
        pendingStockBatch = stocks
        if (!stockBatchRunning.compareAndSet(false, true)) return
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
                stockBatchRunning.set(false)
                if (pendingStockBatch != null) {
                    val next = pendingStockBatch
                    pendingStockBatch = null
                    if (!next.isNullOrEmpty()) updateFromStocks(next)
                }
            }
        }
    }

    /**
     * Computes TS for a single `symbol + timeframe` directly from OHLCV candles using the
     * shared [MultiTimeframeTechnicalCalculator] on [Dispatchers.Default] and emits the result.
     */
    fun updateForCandles(
        symbol: String,
        timeframeLabel: String,
        candles: List<OhlcCandle>,
        livePrice: Double? = null,
        includeVwap: Boolean = isIntradayLabel(timeframeLabel),
        beta: Double? = MultiTimeframeTechnicalCalculator.getCachedBeta(symbol),
        fallbackRsi: Double? = null,
        fallbackMacdBullish: Boolean? = null
    ) {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty() || candles.size < 2) return
        val normTf = normalizeTimeframe(timeframeLabel)
        scope.launch {
            val summary = runCatching {
                MultiTimeframeTechnicalCalculator.evaluate(
                    timeframeLabel = normTf,
                    rawCandles = candles,
                    includeVwap = includeVwap,
                    symbol = normSym,
                    livePriceOverride = livePrice,
                    beta = beta
                )
            }.getOrNull() ?: return@launch
            val effPrice = livePrice?.takeIf { it.isFinite() && it > 0.0 } ?: candles.last().close
            val emaMap = MultiTimeframeTechnicalCalculator.computeLatestEmaMap(
                rawCandles = candles,
                periods = EMA_QUICK_PERIODS,
                livePrice = effPrice
            )
            if (emaMap.isNotEmpty()) {
                emaValuesCache["$normSym|$normTf"] = emaMap
            } else {
                emaValuesCache.remove("$normSym|$normTf")
            }
            publishSummaries(
                symbol = normSym,
                summaries = mapOf(normTf to summary),
                fallbackRsi = fallbackRsi,
                fallbackMacdBullish = fallbackMacdBullish
            )
        }
    }

    /**
     * Directly stores evaluated [TimeframeTechnicalSummary] results from [MultiTimeframeTechnicalCalculator]
     * (for example, after `StockDetailViewModel` fetches all 8 timeframe candles).
     */
    fun publishSummaries(
        symbol: String,
        summaries: Map<String, TimeframeTechnicalSummary>,
        fallbackRsi: Double? = null,
        fallbackMacdBullish: Boolean? = null,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty() || summaries.isEmpty()) return
        val updates = LinkedHashMap<String, TechnicalScoreResult>(summaries.size)
        for ((rawTf, summary) in summaries) {
            val normTf = normalizeTimeframe(rawTf)
            updates["$normSym|$normTf"] = buildResultFromSummary(
                summary = summary,
                fallbackRsi = fallbackRsi,
                fallbackMacdBullish = fallbackMacdBullish,
                updatedAt = updatedAt
            )
        }
        mergeUpdates(updates)
    }

    /**
     * Publishes a single [TimeframeTechnicalSummary] computed externally by [MultiTimeframeTechnicalCalculator].
     */
    fun publishSummary(
        symbol: String,
        timeframeLabel: String,
        summary: TimeframeTechnicalSummary,
        fallbackRsi: Double? = null,
        fallbackMacdBullish: Boolean? = null,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        publishSummaries(
            symbol = symbol,
            summaries = mapOf(timeframeLabel to summary),
            fallbackRsi = fallbackRsi,
            fallbackMacdBullish = fallbackMacdBullish,
            updatedAt = updatedAt
        )
    }

    /**
     * Immediately computes updated [TechnicalScoreResult] entries for a live batch on the caller's
     * coroutine context (intended for `Dispatchers.Default`), merges them into [scores], and
     * returns the per-symbol updates so [QuoteHub] can emit Price, TS, VG%, and live candle on the
     * exact same frame.
     */
    fun recomputeBatchImmediate(
        stocks: List<IntradayStock>,
        forceRecompute: Boolean = true
    ): Map<String, TechnicalScoreResult> {
        if (stocks.isEmpty()) return emptyMap()
        return processStockBatch(stocks, forceRecompute = forceRecompute)
    }

    private fun processStockBatch(
        stocks: List<IntradayStock>,
        forceRecompute: Boolean = false
    ): Map<String, TechnicalScoreResult> {
        val now = System.currentTimeMillis()
        val updates = LinkedHashMap<String, TechnicalScoreResult>(stocks.size * 4)
        for (stock in stocks) {
            val normSym = normalizeSymbol(stock.metadata.symbol)
            if (normSym.isEmpty()) continue

            val sig = buildStockSignature(stock)
            if (!forceRecompute && lastStockSignature[normSym] == sig) continue
            lastStockSignature[normSym] = sig

            val baseTech = stock.technicals
            val livePrice = stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            val beta = baseTech.beta ?: MultiTimeframeTechnicalCalculator.getCachedBeta(normSym)

            // 1. Evaluate all available candle-backed timeframes via the single shared calculator.
            val evaluatedTfs = HashSet<String>(8)
            val candles5m = stock.candlesByTimeframe[ChartTimeframe.M5]
                ?: stock.candles.takeIf { it.size >= 2 }.orEmpty()
            val candlesDaily = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()

            for (tf in ChartTimeframe.entries) {
                val normTf = normalizeTimeframe(tf)
                val rawCandles = when {
                    !stock.candlesByTimeframe[tf].isNullOrEmpty() -> stock.candlesByTimeframe[tf].orEmpty()
                    tf == ChartTimeframe.M10 && candles5m.size >= 2 ->
                        TechnicalIndicators.resampleIntradayCandles(candles5m, 600L)
                    tf == ChartTimeframe.M15 && candles5m.size >= 4 ->
                        TechnicalIndicators.resampleIntradayCandles(candles5m, 900L)
                    tf == ChartTimeframe.M30 && candles5m.size >= 6 ->
                        TechnicalIndicators.resampleIntradayCandles(candles5m, 1800L)
                    tf == ChartTimeframe.H1 && candles5m.size >= 12 ->
                        TechnicalIndicators.resampleIntradayCandles(candles5m, 3600L)
                    tf == ChartTimeframe.W1 && candlesDaily.size >= 6 ->
                        TechnicalIndicators.resampleWeeklyCandles(candlesDaily)
                    tf == ChartTimeframe.M5 && candles5m.size >= 2 -> candles5m
                    else -> emptyList()
                }
                if (rawCandles.size >= 2) {
                    val summary = runCatching {
                        MultiTimeframeTechnicalCalculator.evaluate(
                            timeframeLabel = normTf,
                            rawCandles = rawCandles,
                            includeVwap = tf.isIntraday,
                            symbol = normSym,
                            livePriceOverride = livePrice,
                            beta = beta
                        )
                    }.getOrNull()
                    if (summary != null) {
                        val effPrice = livePrice ?: rawCandles.last().close
                        val emaMap = MultiTimeframeTechnicalCalculator.computeLatestEmaMap(
                            rawCandles = rawCandles,
                            periods = EMA_QUICK_PERIODS,
                            livePrice = effPrice
                        )
                        if (emaMap.isNotEmpty()) {
                            emaValuesCache["$normSym|$normTf"] = emaMap
                        } else {
                            emaValuesCache.remove("$normSym|$normTf")
                        }
                        updates["$normSym|$normTf"] = buildResultFromSummary(
                            summary = summary,
                            fallbackRsi = (stock.technicalsByTimeframe[tf] ?: baseTech).rsi14,
                            fallbackMacdBullish = (stock.technicalsByTimeframe[tf] ?: baseTech).isMacdBullish,
                            updatedAt = now
                        )
                        evaluatedTfs.add(normTf)
                    }
                }
            }

            // 2. Seed any remaining timeframes from the stock's precomputed scanner summary
            //    without clobbering fresher candle-evaluated entries already in TechnicalScoreHub.
            val currentMap = _scores.value
            for (tf in ChartTimeframe.entries) {
                val normTf = normalizeTimeframe(tf)
                if (normTf in evaluatedTfs) continue
                val mapKey = "$normSym|$normTf"
                val existing = currentMap[mapKey]
                if (existing != null && existing.sourcePriority >= TechnicalScoreResult.SOURCE_CANDLE_COMPUTED) {
                    continue
                }
                val tfSummary = stock.technicalsByTimeframe[tf] ?: baseTech
                updates[mapKey] = buildResultFromTechnicalSummary(
                    tech = tfSummary,
                    updatedAt = now,
                    existingSummary = existing?.summary
                )
            }
        }
        if (updates.isNotEmpty()) {
            mergeUpdates(updates)
        }
        return updates
    }

    private fun mergeUpdates(updates: Map<String, TechnicalScoreResult>) {
        if (updates.isEmpty()) return
        _scores.update { current ->
            var changed = false
            val merged = LinkedHashMap<String, TechnicalScoreResult>(current.size + updates.size)
            merged.putAll(current)
            for ((k, incoming) in updates) {
                val prev = current[k]
                // Never let a lower-priority snapshot fallback overwrite a candle-evaluated entry
                if (prev != null && prev.sourcePriority > incoming.sourcePriority) {
                    continue
                }
                val isMeaningfullyDifferent = prev == null ||
                    prev.score != incoming.score ||
                    prev.rating != incoming.rating ||
                    kotlin.math.abs(prev.rsi - incoming.rsi) >= 0.05 ||
                    prev.macdSignal != incoming.macdSignal ||
                    prev.sourcePriority != incoming.sourcePriority ||
                    (prev.summary == null && incoming.summary != null) ||
                    (incoming.summary != null && prev.summary?.candleCount != incoming.summary.candleCount)
                if (isMeaningfullyDifferent) {
                    merged[k] = incoming
                    changed = true
                }
            }
            if (changed) Collections.unmodifiableMap(merged) else current
        }
    }

    private fun buildResultFromSummary(
        summary: TimeframeTechnicalSummary,
        fallbackRsi: Double?,
        fallbackMacdBullish: Boolean?,
        updatedAt: Long
    ): TechnicalScoreResult {
        val rsiReading = summary.readings.firstOrNull { it.name.startsWith("RSI", ignoreCase = true) }
        val parsedRsi = rsiReading?.formattedValue?.replace(",", "")?.toDoubleOrNull()
        val resolvedRsi = parsedRsi?.takeIf { it.isFinite() }
            ?: fallbackRsi?.takeIf { it.isFinite() }
            ?: 50.0

        val macdReading = summary.readings.firstOrNull { it.name.startsWith("MACD", ignoreCase = true) }
        val macdBull = when (macdReading?.signal) {
            IndicatorSignal.BUY -> true
            IndicatorSignal.SELL -> false
            else -> fallbackMacdBullish ?: (summary.overallRec >= 0.0)
        }
        val macdLabel = when (macdReading?.signal) {
            IndicatorSignal.BUY -> "Bullish"
            IndicatorSignal.SELL -> "Bearish"
            IndicatorSignal.NEUTRAL -> "Neutral"
            null -> if (macdBull) "Bullish" else "Bearish"
        }

        return TechnicalScoreResult(
            score = summary.score.coerceIn(0, 100),
            rating = summary.rating.label,
            labelShort = summary.rating.shortCode,
            rsi = resolvedRsi,
            macdSignal = macdLabel,
            updatedAt = updatedAt,
            scoreRating = summary.rating,
            summary = summary,
            isMacdBullish = macdBull,
            sourcePriority = TechnicalScoreResult.SOURCE_CANDLE_COMPUTED,
            nonMaScore = summary.nonMaScore.coerceIn(0, 100)
        )
    }

    private fun buildResultFromTechnicalSummary(
        tech: TechnicalSummary,
        updatedAt: Long,
        existingSummary: TimeframeTechnicalSummary?
    ): TechnicalScoreResult {
        val rating = TechnicalIndicators.ratingForScore(tech.technicalScore)
        val macdLabel = if (tech.isMacdBullish) "Bullish" else "Bearish"
        return TechnicalScoreResult(
            score = tech.technicalScore.coerceIn(0, 100),
            rating = rating.label,
            labelShort = rating.shortCode,
            rsi = tech.rsi14.takeIf { it.isFinite() } ?: 50.0,
            macdSignal = macdLabel,
            updatedAt = updatedAt,
            scoreRating = rating,
            summary = existingSummary,
            isMacdBullish = tech.isMacdBullish,
            sourcePriority = TechnicalScoreResult.SOURCE_SNAPSHOT
        )
    }

    private fun buildStockSignature(stock: IntradayStock): String {
        val priceBucket = if (stock.lastPrice.isFinite()) Math.round(stock.lastPrice * 100.0) else 0L
        val vol = stock.volume
        val lastCandleTs = stock.candles.lastOrNull()?.timestampSec ?: 0L
        val mapSize = stock.candlesByTimeframe.size
        val tfCount = stock.technicalsByTimeframe.size
        val baseTs = stock.technicals.technicalScore
        return "$priceBucket|$vol|$lastCandleTs|$mapSize|$tfCount|$baseTs"
    }

    private fun isIntradayLabel(rawLabel: String): Boolean {
        val norm = normalizeTimeframe(rawLabel)
        return norm != "1D" && norm != "1W"
    }

    internal fun putEmaValuesForTest(symbol: String, timeframe: ChartTimeframe, values: Map<Int, Double>) {
        val normSym = normalizeSymbol(symbol)
        if (normSym.isEmpty()) return
        emaValuesCache["$normSym|${normalizeTimeframe(timeframe)}"] = values
    }

    internal fun clearEmaCacheForTest() {
        emaValuesCache.clear()
        lastStockSignature.clear()
    }
}

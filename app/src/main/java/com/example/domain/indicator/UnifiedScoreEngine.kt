package com.example.domain.indicator

import androidx.compose.runtime.Immutable
import com.example.data.repository.TechnicalScoreHub
import com.example.data.repository.TechnicalScoreResult
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarginScoreRating
import com.example.domain.model.MarginScoreSummary
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.ReturnScoreRating
import com.example.domain.model.ReturnScoreSummary
import com.example.domain.model.ScoreRating
import com.example.domain.model.ShareholdingScoreRating
import com.example.domain.model.ShareholdingScoreSummary
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Unified snapshot of all 6 stock scores produced strictly by [UnifiedScoreEngine]:
 * - `FS` (Fundamental Score, 0..100) via [FundamentalScoreEngine]
 * - `RS` (Return Score, 0..100) via [ReturnScoreCalculator]
 * - `SS` (Shareholding Score, 0..100) via [ShareholdingScoreCalculator]
 * - `MS` (Margin Score, 0..100) via [MarginScoreCalculator]
 * - `MAS` (Moving Average Score, 0..100) over available EMAs in (5, 10, 20, 30, 50, 100, 150, 200)
 * - `TS` (Technical Score, 0..100) via [TechnicalScoreHub]
 *
 * Every screen (Tab/Table view, Cards view, Screener, Master Quality Screener, Portfolio,
 * Watchlist, Stock Detail, Charts, AI & SWOT Analysis, and the 3-column homescreen widget)
 * reads its scores from this single model.
 */
@Immutable
data class StockScores(
    val symbol: String,
    val fsScore: Int,
    val fsRating: ScoreRating,
    val fsTierLabel: String,
    val fsQualityTier: FundamentalQualityTier?,
    val pegRatio: Double?,
    val fsResult: FundamentalScoreResult,
    val rsScore: Int?,
    val rsRating: ReturnScoreRating,
    val rsSummary: ReturnScoreSummary,
    val ssScore: Int?,
    val ssRating: ShareholdingScoreRating,
    val ssSummary: ShareholdingScoreSummary,
    val msScore: Int?,
    val msRating: MarginScoreRating,
    val msSummary: MarginScoreSummary,
    val masScore: Int?,
    val masAboveCount: Int,
    val masAvailableCount: Int,
    val tsScore: Int,
    val tsRating: ScoreRating,
    val tsTimeframe: ChartTimeframe,
    val payloadTimestampMillis: Long = 0L,
    val totalScore: Int? = null
) {
    val ssTier: String?
        get() = ssScore?.let { UnifiedScoreEngine.shareholdingTierLabel(it) }
}

/**
 * Single Source of Truth for ALL stock scores (`FS`, `RS`, `SS`, `MS`, `MAS`, `TS`).
 *
 * Memoizes expensive `FundamentalScoreEngine` computations per symbol keyed by the fundamental
 * payload fingerprint + timestamp so unchanged stocks hit RAM in O(1) without recomputing.
 * Batch computation runs chunked in parallel on [Dispatchers.Default].
 */
object UnifiedScoreEngine {

    val MAS_EMA_PERIODS: List<Int> = listOf(5, 10, 20, 30, 50, 100, 150, 200)
    const val SS_COMPONENT_WEIGHT: Double = 0.25
    const val SS_NEUTRAL_SCORE: Double = 50.0

    /**
     * Converts a single QoQ shareholding delta (%) into a 0..100 sub-score:
     * `+0.5% -> 75`, `+1.0% -> 100`, `0.0% -> 50`, `-0.5% -> 25`, `-1.0% -> 0`.
     */
    fun shareholdingSubScore(qoq: Double): Double =
        (SS_NEUTRAL_SCORE + (qoq * 50.0)).coerceIn(0.0, 100.0)

    /**
     * Single source of truth for Shareholding Score (`SS`, 0..100) evaluating `promoterQoq`,
     * `fiiQoq`, `diiQoq`, and `fPctQoq = promoterQoq + fiiQoq + diiQoq`.
     *
     * - Returns `null` when ALL inputs are `null` so new IPOs / missing-data stocks are never penalized.
     * - Counts `posCount` = number of non-null `[promoterQoq, fiiQoq, diiQoq]` that are `>= -0.05%`
     *   (rounding / ESOP tolerance).
     * - Exact score & tier mapping (no gaps):
     *   - All non-null `>= 0.0%` AND `fPctQoq >= 0.0%` -> **100** (`Very Strong`)
     *   - `posCount >= 2` AND `fPctQoq >= -0.50%` -> **80** (`Strong`)
     *   - `posCount == 1` AND `fPctQoq >= -0.50%` -> **60** (`Stable`)
     *   - `posCount == 0` AND `fPctQoq >= -0.50%` -> **55** (`Stable`)
     *   - `posCount >= 1` AND `fPctQoq in -0.80 until -0.50` -> **50** (`Average`)
     *   - `posCount >= 2` AND `fPctQoq < -0.80%` -> **50** (`Average`)
     *   - `posCount == 1` AND `fPctQoq < -0.80%` -> **35** (`Caution`)
     *   - `posCount == 0` AND `fPctQoq in -0.80 until -0.50` -> **35** (`Caution`)
     *   - `posCount == 0` AND `fPctQoq < -0.80%` -> **15** (`Weak`)
     */
    fun computeShareholdingScore(
        promoterQoq: Double?,
        fiiQoq: Double?,
        diiQoq: Double?,
        pdfQoq: Double? = null
    ): Int? {
        val p = promoterQoq?.takeIf { it.isFinite() }
        val f = fiiQoq?.takeIf { it.isFinite() }
        val d = diiQoq?.takeIf { it.isFinite() }
        val splits = listOfNotNull(p, f, d)
        val fPctQoq = when {
            splits.isNotEmpty() -> splits.sum()
            pdfQoq != null && pdfQoq.isFinite() -> pdfQoq
            else -> null
        }

        if (splits.isEmpty() && fPctQoq == null) return null

        val fPct = fPctQoq ?: splits.sum()
        if (splits.isEmpty()) {
            return when {
                fPct >= 0.0 -> 100
                fPct >= -0.50 -> 55
                fPct >= -0.80 -> 35
                else -> 15
            }
        }

        val posCount = splits.count { it >= -0.05 }
        val allNonNeg = splits.all { it >= 0.0 }
        return when {
            allNonNeg && fPct >= 0.0 -> 100
            posCount >= 2 && fPct >= -0.50 -> 80
            posCount == 1 && fPct >= -0.50 -> 60
            posCount == 0 && fPct >= -0.50 -> 55
            posCount >= 1 && fPct >= -0.80 -> 50
            posCount >= 2 -> 50
            posCount == 1 -> 35
            fPct >= -0.80 -> 35
            else -> 15
        }
    }

    fun shareholdingTierLabel(score: Int): String = when {
        score >= 100 -> "Very Strong"
        score >= 80 -> "Strong"
        score >= 55 -> "Stable"
        score >= 50 -> "Average"
        score >= 35 -> "Caution"
        else -> "Weak"
    }

    fun ratingForShareholdingScore(score: Int): ShareholdingScoreRating = when {
        score >= 80 -> ShareholdingScoreRating.STRONG
        score >= 55 -> ShareholdingScoreRating.GOOD
        score >= 35 -> ShareholdingScoreRating.CAUTION
        else -> ShareholdingScoreRating.WEAK
    }

    fun evaluateShareholdingSummary(
        promoterLatestPct: Double? = null,
        promoterQoqPct: Double? = null,
        fiiLatestPct: Double? = null,
        fiiQoqPct: Double? = null,
        diiLatestPct: Double? = null,
        diiQoqPct: Double? = null,
        pdfLatestPct: Double? = null,
        pdfQoqPct: Double? = null,
        latestQuarterLabel: String? = null,
        previousQuarterLabel: String? = null
    ): ShareholdingScoreSummary {
        val p = promoterQoqPct?.takeIf { it.isFinite() }
        val f = fiiQoqPct?.takeIf { it.isFinite() }
        val d = diiQoqPct?.takeIf { it.isFinite() }
        val splits = listOfNotNull(p, f, d)
        val combinedFPctQoq = when {
            splits.isNotEmpty() -> splits.sum()
            pdfQoqPct != null && pdfQoqPct.isFinite() -> pdfQoqPct
            else -> null
        }

        val finalScore = computeShareholdingScore(
            promoterQoq = p,
            fiiQoq = f,
            diiQoq = d,
            pdfQoq = pdfQoqPct
        ) ?: return ShareholdingScoreSummary(
            promoterLatestPct = promoterLatestPct?.takeIf { it.isFinite() },
            fiiLatestPct = fiiLatestPct?.takeIf { it.isFinite() },
            diiLatestPct = diiLatestPct?.takeIf { it.isFinite() },
            pdfLatestPct = pdfLatestPct?.takeIf { it.isFinite() },
            latestQuarterLabel = latestQuarterLabel,
            previousQuarterLabel = previousQuarterLabel,
            hasData = false,
            tierLabel = null
        )

        return ShareholdingScoreSummary(
            score = finalScore,
            rating = ratingForShareholdingScore(finalScore),
            promoterLatestPct = promoterLatestPct?.takeIf { it.isFinite() },
            promoterQoqPct = p,
            fiiLatestPct = fiiLatestPct?.takeIf { it.isFinite() },
            fiiQoqPct = f,
            diiLatestPct = diiLatestPct?.takeIf { it.isFinite() },
            diiQoqPct = d,
            pdfLatestPct = pdfLatestPct?.takeIf { it.isFinite() },
            pdfQoqPct = combinedFPctQoq,
            latestQuarterLabel = latestQuarterLabel,
            previousQuarterLabel = previousQuarterLabel,
            hasData = true,
            tierLabel = shareholdingTierLabel(finalScore)
        )
    }

    /**
     * Combined Total Score (0..100): simple average of all available (non-null) scores
     * among `FS`, `RS`, `SS`, `MS`, and `MAS`. Missing scores are skipped cleanly so they
     * never drag a stock down.
     */
    fun computeTotalScore(
        fsScore: Int?,
        rsScore: Int?,
        ssScore: Int?,
        msScore: Int?,
        masScore: Int?
    ): Int? {
        var sum = 0.0
        var count = 0
        if (fsScore != null) { sum += fsScore.coerceIn(0, 100); count++ }
        if (rsScore != null) { sum += rsScore.coerceIn(0, 100); count++ }
        if (ssScore != null) { sum += ssScore.coerceIn(0, 100); count++ }
        if (msScore != null) { sum += msScore.coerceIn(0, 100); count++ }
        if (masScore != null) { sum += masScore.coerceIn(0, 100); count++ }
        if (count == 0) return null
        return (sum / count.toDouble()).roundToInt().coerceIn(0, 100)
    }

    private data class FsMemoEntry(
        val fingerprint: Int,
        val timestampMillis: Long,
        val result: FundamentalScoreResult
    )

    private val fsMemo = ConcurrentHashMap<String, FsMemoEntry>()
    private val cache = ConcurrentHashMap<String, StockScores>()
    private val _scores = MutableStateFlow<Map<String, StockScores>>(emptyMap())
    val scores: StateFlow<Map<String, StockScores>> = _scores.asStateFlow()

    fun normalizeSymbol(symbol: String): String {
        var s = symbol.trim().uppercase(Locale.US)
        if (s.isEmpty()) return ""
        if (s.startsWith("NSE:")) s = s.removePrefix("NSE:")
        else if (s.startsWith("BSE:")) s = s.removePrefix("BSE:")
        s = s.trim()
        if (s.endsWith(".NS")) s = s.removeSuffix(".NS")
        else if (s.endsWith(".BO")) s = s.removeSuffix(".BO")
        if (s.endsWith("-EQ")) s = s.removeSuffix("-EQ")
        return s.trim()
    }

    fun resolve(
        map: Map<String, StockScores>,
        symbol: String
    ): StockScores? {
        if (symbol.isBlank()) return null
        val trimmed = symbol.trim().uppercase(Locale.US)
        map[trimmed]?.let { return it }
        val norm = normalizeSymbol(trimmed)
        if (norm.isEmpty()) return null
        return map[norm]
            ?: map["$norm.NS"]
            ?: map["$norm.BO"]
            ?: map[norm.substringBefore('.')]
    }

    fun getCached(symbol: String): StockScores? = resolve(cache, symbol)

    fun invalidate(symbol: String) {
        val norm = normalizeSymbol(symbol)
        fsMemo.remove(norm)
        cache.remove(norm)
        cache.remove("$norm.NS")
        cache.remove("$norm.BO")
    }

    fun clearCache() {
        fsMemo.clear()
        cache.clear()
        _scores.value = emptyMap()
    }

    /**
     * Computes (or reuses memoized FS when fundamental payload is unchanged) all 6 scores for a
     * single stock. Zero network calls; purely local computation.
     */
    fun compute(
        stock: IntradayStock,
        dailyCandles: List<OhlcCandle> = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty(),
        intradayCandles: List<OhlcCandle> = stock.candlesByTimeframe[ChartTimeframe.M15]
            ?: stock.candles,
        activeTimeframe: ChartTimeframe = ChartTimeframe.M15,
        hubScoresSnapshot: Map<String, TechnicalScoreResult>? = null,
        fundamentalTimestampMillis: Long = stock.fetchedAtMillis,
        publishToCache: Boolean = true
    ): StockScores {
        val sym = normalizeSymbol(stock.metadata.symbol)
        val metrics = stock.fundamentalSummary.metrics
        val fsRes = computeMemoizedFs(sym, metrics, fundamentalTimestampMillis)

        // RS — Return Score (0..100) from equal-weighted 1W..1Y returns (1D, 3Y, 5Y, All are display-only)
        val baseRs = ReturnScoreCalculator.evaluate(
            return1D = stock.returnSummary.return1D ?: stock.changePercent.takeIf { it.isFinite() },
            return1W = stock.returnSummary.return1W,
            return1M = stock.returnSummary.return1M,
            return3M = stock.returnSummary.return3M,
            return6M = stock.returnSummary.return6M,
            return1Y = stock.returnSummary.return1Y,
            return5Y = stock.returnSummary.return5Y,
            returnAll = stock.returnSummary.returnAll,
            return3Y = stock.returnSummary.return3Y
        )
        val rsSummary = if ((!baseRs.hasAnyMultiPeriodData || baseRs.return3Y == null) &&
            dailyCandles.size >= 2 && stock.lastPrice > 0.0
        ) {
            ReturnScoreCalculator.mergeWithDailyCandles(
                existing = baseRs,
                dailyCandles = dailyCandles,
                currentPrice = stock.lastPrice,
                dayChangePercent = stock.changePercent.takeIf { it.isFinite() }
            )
        } else {
            baseRs
        }

        // SS — Shareholding Score (0..100) from Promoter / FII / DII / F% QoQ
        val ssSummary = ShareholdingScoreCalculator.evaluate(stock.shareholdingPdf)

        // MS — Margin Score (0..100) from OPM%, NPM%, EBITDA%, Margin Δ%, preserving sector avg if present
        val msSummary = if (stock.marginSummary.sectorAvgOpmPct != null) {
            MarginScoreCalculator.evaluate(
                fundamentals = metrics,
                deepMetrics = null,
                pnlGrowthRows = emptyList(),
                sectorAvgOpmPct = stock.marginSummary.sectorAvgOpmPct
            )
        } else {
            MarginScoreCalculator.evaluate(fundamentals = metrics)
        }

        // MAS — Moving Average Score (0..100): (Close > EMA count / available EMAs among 5..200) * 100
        val effectiveDaily = when {
            dailyCandles.isNotEmpty() -> dailyCandles
            stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty().isNotEmpty() ->
                stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
            else -> emptyList()
        }
        val (masScore, masAbove, masAvailable) = computeMas(
            stock = stock,
            dailyCandles = effectiveDaily,
            intradayCandles = intradayCandles
        )

        // TS — Technical Score (0..100) delegated to TechnicalScoreHub
        val effectiveHub = hubScoresSnapshot ?: TechnicalScoreHub.scores.value
        val hubTs = TechnicalScoreHub.resolve(effectiveHub, sym, activeTimeframe)
            ?: TechnicalScoreHub.resolve(effectiveHub, sym, ChartTimeframe.M15)
            ?: TechnicalScoreHub.resolve(effectiveHub, sym, ChartTimeframe.D1)
        val tsScore = hubTs?.score
            ?: stock.technicalsByTimeframe[activeTimeframe]?.technicalScore
            ?: stock.technicals.technicalScore
        val tsRating = hubTs?.scoreRating
            ?: stock.technicalsByTimeframe[activeTimeframe]?.technicalRating
            ?: stock.technicals.technicalRating

        val rsVal = rsSummary.takeIf { it.hasAnyMultiPeriodData }?.returnScore
        val ssVal = ssSummary.takeIf { it.hasData }?.score
        val msVal = msSummary.takeIf { it.hasData }?.score
        val computed = StockScores(
            symbol = sym,
            fsScore = fsRes.score,
            fsRating = fsRes.rating,
            fsTierLabel = fsRes.tierLabel,
            fsQualityTier = fsRes.qualityTier,
            pegRatio = fsRes.pegRatio,
            fsResult = fsRes,
            rsScore = rsVal,
            rsRating = rsSummary.rating,
            rsSummary = rsSummary,
            ssScore = ssVal,
            ssRating = ssSummary.rating,
            ssSummary = ssSummary,
            msScore = msVal,
            msRating = msSummary.rating,
            msSummary = msSummary,
            masScore = masScore,
            masAboveCount = masAbove,
            masAvailableCount = masAvailable,
            tsScore = tsScore,
            tsRating = tsRating,
            tsTimeframe = activeTimeframe,
            payloadTimestampMillis = maxOf(fundamentalTimestampMillis, stock.lastUpdatedMillis),
            totalScore = computeTotalScore(fsRes.score, rsVal, ssVal, msVal, masScore)
        )

        if (publishToCache && sym.isNotEmpty()) {
            cache[sym] = computed
        }
        return computed
    }

    /**
     * Resolves cached [StockScores] for [stock] when available, or computes immediately without
     * blocking the main thread on disk/network I/O. Keeps `TS` aligned to [activeTimeframe].
     */
    fun resolveOrCompute(
        stock: IntradayStock,
        scoresMap: Map<String, StockScores> = _scores.value,
        hubScoresMap: Map<String, TechnicalScoreResult>? = null,
        activeTimeframe: ChartTimeframe = ChartTimeframe.M15
    ): StockScores {
        val sym = normalizeSymbol(stock.metadata.symbol)
        val existing = resolve(scoresMap, sym)
        val effectiveHub = hubScoresMap ?: TechnicalScoreHub.scores.value
        val hubTs = TechnicalScoreHub.resolve(effectiveHub, sym, activeTimeframe)
        if (existing != null) {
            val sameTs = if (hubTs != null) {
                existing.tsScore == hubTs.score && existing.tsTimeframe == activeTimeframe
            } else {
                existing.tsTimeframe == activeTimeframe
            }
            val pdf = stock.shareholdingPdf
            val hasPdfSignal = pdf != null && (
                pdf.promoterQoqPct != null ||
                    pdf.fiiQoqPct != null ||
                    pdf.diiQoqPct != null ||
                    pdf.latestPdfPct > 0.0 ||
                    pdf.previousPdfPct > 0.0 ||
                    kotlin.math.abs(pdf.qoqChangePct) > 1e-9
                )
            val hasAllSplits = pdf != null &&
                pdf.promoterQoqPct != null &&
                pdf.fiiQoqPct != null &&
                pdf.diiQoqPct != null
            val needsSsRefresh = pdf != null && hasPdfSignal && (
                existing.ssScore == null ||
                    !nullableDoubleClose(existing.ssSummary.promoterQoqPct, pdf.promoterQoqPct) ||
                    !nullableDoubleClose(existing.ssSummary.fiiQoqPct, pdf.fiiQoqPct) ||
                    !nullableDoubleClose(existing.ssSummary.diiQoqPct, pdf.diiQoqPct) ||
                    (
                        !hasAllSplits &&
                            (pdf.latestPdfPct > 0.0 || pdf.previousPdfPct > 0.0 || kotlin.math.abs(pdf.qoqChangePct) > 1e-9) &&
                            !nullableDoubleClose(existing.ssSummary.pdfQoqPct, pdf.qoqChangePct)
                        )
                )
            if (sameTs && !needsSsRefresh) return existing

            val nextSsSummary = if (needsSsRefresh) {
                ShareholdingScoreCalculator.evaluate(pdf)
            } else {
                existing.ssSummary
            }
            val nextSsScore = if (needsSsRefresh) {
                nextSsSummary.takeIf { it.hasData }?.score
            } else {
                existing.ssScore
            }
            val nextSsRating = if (needsSsRefresh) {
                nextSsSummary.rating
            } else {
                existing.ssRating
            }
            val nextTsScore = hubTs?.score
                ?: stock.technicalsByTimeframe[activeTimeframe]?.technicalScore
                ?: existing.tsScore
            val nextTsRating = hubTs?.scoreRating
                ?: stock.technicalsByTimeframe[activeTimeframe]?.technicalRating
                ?: existing.tsRating
            return existing.copy(
                ssScore = nextSsScore,
                ssRating = nextSsRating,
                ssSummary = nextSsSummary,
                tsScore = nextTsScore,
                tsRating = nextTsRating,
                tsTimeframe = activeTimeframe,
                totalScore = computeTotalScore(
                    fsScore = existing.fsScore,
                    rsScore = existing.rsScore,
                    ssScore = nextSsScore,
                    msScore = existing.msScore,
                    masScore = existing.masScore
                )
            )
        }
        return compute(
            stock = stock,
            activeTimeframe = activeTimeframe,
            hubScoresSnapshot = effectiveHub,
            publishToCache = false
        )
    }

    /**
     * Publishes freshly computed or cached [ShareholdingScoreSummary] entries into the shared
     * [scores] StateFlow (only mutating entries whose `ssScore` or `ssSummary` actually changed)
     * so Table View, Cards View, Portfolio, Watchlist, and Stock Detail stay identically synced.
     */
    fun publishShareholdingUpdates(updates: Map<String, ShareholdingScoreSummary>) {
        if (updates.isEmpty()) return
        var changed = false
        for ((rawSymbol, summary) in updates) {
            if (!summary.hasData) continue
            val norm = normalizeSymbol(rawSymbol)
            if (norm.isEmpty()) continue
            val existing = resolve(cache, rawSymbol) ?: continue
            val normalized = if (summary.tierLabel.isNullOrBlank()) {
                summary.copy(
                    rating = ratingForShareholdingScore(summary.score),
                    tierLabel = shareholdingTierLabel(summary.score)
                )
            } else {
                summary
            }
            if (existing.ssScore != normalized.score ||
                existing.ssRating != normalized.rating ||
                existing.ssSummary.tierLabel != normalized.tierLabel ||
                existing.ssSummary.pdfQoqPct != normalized.pdfQoqPct ||
                existing.ssSummary.promoterQoqPct != normalized.promoterQoqPct ||
                existing.ssSummary.fiiQoqPct != normalized.fiiQoqPct ||
                existing.ssSummary.diiQoqPct != normalized.diiQoqPct
            ) {
                cache[existing.symbol] = existing.copy(
                    ssScore = normalized.score,
                    ssRating = normalized.rating,
                    ssSummary = normalized,
                    totalScore = computeTotalScore(
                        fsScore = existing.fsScore,
                        rsScore = existing.rsScore,
                        ssScore = normalized.score,
                        msScore = existing.msScore,
                        masScore = existing.masScore
                    )
                )
                changed = true
            }
        }
        if (changed) {
            _scores.value = HashMap(cache)
        }
    }

    /**
     * Publishes freshly backfilled display-only `return3Y` values into the shared [scores]
     * StateFlow without altering `rsScore` or `totalScore` (keeping RS IPO-safe on 1W..1Y only).
     * Never overwrites an existing finite `return3Y` with a null/non-finite value.
     */
    fun publishReturn3YUpdates(updates: Map<String, Double>) {
        if (updates.isEmpty()) return
        var changed = false
        for ((rawSymbol, rawPerf3Y) in updates) {
            if (!rawPerf3Y.isFinite()) continue
            val norm = normalizeSymbol(rawSymbol)
            if (norm.isEmpty()) continue
            val existing = resolve(cache, rawSymbol) ?: continue
            if (existing.rsSummary.return3Y == null ||
                kotlin.math.abs((existing.rsSummary.return3Y ?: 0.0) - rawPerf3Y) > 1e-4
            ) {
                val updatedSummary = existing.rsSummary.copy(return3Y = rawPerf3Y)
                cache[existing.symbol] = existing.copy(rsSummary = updatedSummary)
                changed = true
            }
        }
        if (changed) {
            _scores.value = HashMap(cache)
        }
    }

    private fun nullableDoubleClose(a: Double?, b: Double?, eps: Double = 1e-6): Boolean {
        if (a == null && b == null) return true
        if (a == null || b == null) return false
        return kotlin.math.abs(a - b) <= eps
    }

    /**
     * Evaluates a batch of stocks in parallel chunks on [Dispatchers.Default], updating the
     * shared in-memory [scores] StateFlow atomically once completed.
     * Eliminates per-row DB calls and main-thread recomputation.
     */
    suspend fun computeBatch(
        stocks: List<IntradayStock>,
        activeTimeframe: ChartTimeframe = ChartTimeframe.M15,
        chunkSize: Int = 64
    ): Map<String, StockScores> = withContext(Dispatchers.Default) {
        if (stocks.isEmpty()) return@withContext emptyMap()
        val hubSnapshot = TechnicalScoreHub.scores.value
        val chunks = stocks.chunked(chunkSize.coerceAtLeast(16))
        val results = coroutineScope {
            chunks.map { chunk ->
                async(Dispatchers.Default) {
                    val local = HashMap<String, StockScores>(chunk.size)
                    for (stock in chunk) {
                        val s = compute(
                            stock = stock,
                            activeTimeframe = activeTimeframe,
                            hubScoresSnapshot = hubSnapshot,
                            publishToCache = false
                        )
                        if (s.symbol.isNotEmpty()) {
                            local[s.symbol] = s
                        }
                    }
                    local
                }
            }.awaitAll()
        }
        val merged = HashMap<String, StockScores>(stocks.size)
        for (part in results) {
            merged.putAll(part)
        }
        cache.putAll(merged)
        _scores.value = HashMap(cache)
        merged
    }

    /**
     * Computes `FundamentalScoreEngine.calculate(metrics)` with memoization keyed by symbol,
     * metrics structural hash, and fundamental payload timestamp.
     */
    fun computeMemoizedFs(
        symbol: String,
        metrics: FundamentalMetrics,
        timestampMillis: Long
    ): FundamentalScoreResult {
        val norm = normalizeSymbol(symbol)
        val fp = metrics.hashCode()
        val existing = if (norm.isNotEmpty()) fsMemo[norm] else null
        if (existing != null && existing.fingerprint == fp && existing.timestampMillis == timestampMillis) {
            return existing.result
        }
        val computed = FundamentalScoreEngine.calculate(metrics)
        if (norm.isNotEmpty()) {
            fsMemo[norm] = FsMemoEntry(
                fingerprint = fp,
                timestampMillis = timestampMillis,
                result = computed
            )
        }
        return computed
    }

    /**
     * Computes Moving Average Score (MAS, 0..100):
     * `(count of Close > EMA / total available EMAs among 5, 10, 20, 30, 50, 100, 150, 200) * 100`
     * Skips unavailable EMAs so newer listings are never penalized.
     */
    fun computeMas(
        stock: IntradayStock,
        dailyCandles: List<OhlcCandle> = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty(),
        intradayCandles: List<OhlcCandle> = emptyList()
    ): Triple<Int?, Int, Int> {
        val liveClose = stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: dailyCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: intradayCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return Triple(null, 0, 0)

        // 1) Highest accuracy: derive EMA(5, 10, 20, 30, 50, 100, 150, 200) directly from daily closes
        if (dailyCandles.size >= 5) {
            val closes = ArrayList<Double>(dailyCandles.size)
            for (c in dailyCandles) {
                if (c.close.isFinite() && c.close > 0.0) {
                    closes.add(c.close)
                }
            }
            if (closes.size >= 5) {
                val closeRef = liveClose
                var available = 0
                var above = 0
                for (period in MAS_EMA_PERIODS) {
                    if (closes.size < period) continue
                    val ema = computeLastEma(closes, period) ?: continue
                    if (!ema.isFinite() || ema <= 0.0) continue
                    available++
                    if (closeRef > ema) above++
                }
                if (available > 0) {
                    val pct = ((above.toDouble() / available.toDouble()) * 100.0)
                        .roundToInt()
                        .coerceIn(0, 100)
                    return Triple(pct, above, available)
                }
            }
        }

        // 2) Fast cached fallback when daily candles are not hydrated: use D1 MovingAverageBitmask
        val d1Mask = stock.maSignalsByTimeframe[ChartTimeframe.D1] ?: 0L
        if (MovingAverageBitmask.hasData(d1Mask)) {
            var above = 0
            val available = MovingAveragePeriod.entries.size
            for (p in MovingAveragePeriod.entries) {
                if (MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, p)) {
                    above++
                }
            }
            val pct = ((above.toDouble() / available.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
            return Triple(pct, above, available)
        }

        // 3) Minimal fallback using cached EMA20 / EMA50 when neither candles nor bitmask exist
        val emaChecks = listOfNotNull(
            stock.technicals.ema20Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 },
            stock.technicals.ema50Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        )
        if (emaChecks.isNotEmpty()) {
            val above = emaChecks.count { liveClose > it }
            val pct = ((above.toDouble() / emaChecks.size.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
            return Triple(pct, above, emaChecks.size)
        }

        return Triple(null, 0, 0)
    }

    private fun computeLastEma(values: List<Double>, period: Int): Double? {
        if (period <= 0 || values.size < period) return null
        var sum = 0.0
        for (i in 0 until period) {
            sum += values[i]
        }
        var ema = sum / period.toDouble()
        val k = 2.0 / (period + 1).toDouble()
        for (i in period until values.size) {
            ema = (values[i] - ema) * k + ema
        }
        return ema.takeIf { it.isFinite() && it > 0.0 }
    }
}

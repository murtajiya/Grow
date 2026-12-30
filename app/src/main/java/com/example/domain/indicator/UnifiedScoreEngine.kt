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
data class MasEmaAlignment(
    val aboveEma20: Boolean? = null,
    val aboveEma50: Boolean? = null,
    val aboveEma200: Boolean? = null,
    val ema20Above50: Boolean? = null,
    val ema50Above200: Boolean? = null
) {
    val isBullishStack: Boolean
        get() = aboveEma20 == true && aboveEma50 == true && aboveEma200 == true &&
            ema20Above50 == true && ema50Above200 == true

    val label: String
        get() = when {
            aboveEma20 == null && aboveEma50 == null && aboveEma200 == null -> "N/A"
            isBullishStack -> "Bullish Stack"
            aboveEma20 == false && aboveEma50 == false && aboveEma200 == false -> "Bearish Stack"
            aboveEma20 == true && aboveEma50 == true -> "Above 20/50"
            aboveEma50 == true && aboveEma200 == true -> "Above 50/200"
            aboveEma200 == true -> "Above 200"
            aboveEma20 == true -> "Above 20"
            else -> "Mixed"
        }
}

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
    val masAlignment: MasEmaAlignment = MasEmaAlignment(),
    val tsScore: Int,
    val tsRating: ScoreRating,
    val tsTimeframe: ChartTimeframe,
    val payloadTimestampMillis: Long = 0L,
    val totalScore: Int? = null,
    val ossScore: Int? = totalScore,
    val valuationSubscore: Int? = fsResult.valuationSubscore,
    val legacyTotScore: Int? = null,
    val isPartialOss: Boolean = false,
    val tsDedupedScore: Int = tsScore,
    val masBreakdown: MasBreakdown? = null,
    val ossBreakdown: OssBreakdown? = null,
    val coveragePct: Int = ossBreakdown?.confidencePct ?: 100,
    val isLimitedHistory: Boolean = ossBreakdown?.isLimitedHistory ?: false,
    val meetsRankingCoverage: Boolean = ossBreakdown?.meetsRankingCoverage ?: true,
    val meetsStrongRatingCoverage: Boolean = ossBreakdown?.meetsStrongRatingCoverage ?: true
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

    @Volatile
    private var activeOssWeights: OssWeights = OssWeights.DEFAULT

    @Volatile
    private var activeCoveragePolicy: OssCoveragePolicy = OssCoveragePolicy.DEFAULT

    fun getOssWeights(): OssWeights = activeOssWeights

    fun getCoveragePolicy(): OssCoveragePolicy = activeCoveragePolicy

    /**
     * Updates the active [OssWeights] for backtesting / customization and invalidates cached
     * scores so callers re-evaluate deterministically under the new weight profile.
     */
    fun updateOssWeights(weights: OssWeights) {
        activeOssWeights = weights.normalized()
        cache.clear()
        _scores.value = emptyMap()
    }

    fun resetOssWeights() {
        updateOssWeights(OssWeights.DEFAULT)
    }

    /**
     * Updates configurable minimum coverage thresholds for IPO / limited-history stocks
     * (ranking eligibility & strong-rating classification) without excluding sparse stocks
     * from discovery.
     */
    fun updateCoveragePolicy(policy: OssCoveragePolicy) {
        activeCoveragePolicy = policy.copy(
            minCoverageForRankingPct = policy.minCoverageForRankingPct.coerceIn(0, 100),
            minCoverageForStrongRatingPct = policy.minCoverageForStrongRatingPct.coerceIn(0, 100),
            limitedHistoryDailyCandles = policy.limitedHistoryDailyCandles.coerceAtLeast(1)
        )
        cache.clear()
        _scores.value = emptyMap()
    }

    fun resetCoveragePolicy() {
        updateCoveragePolicy(OssCoveragePolicy.DEFAULT)
    }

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
        publicLatestPct: Double? = null,
        publicQoqPct: Double? = null,
        pdfLatestPct: Double? = null,
        pdfQoqPct: Double? = null,
        latestQuarterLabel: String? = null,
        previousQuarterLabel: String? = null
    ): ShareholdingScoreSummary {
        val p = promoterQoqPct?.takeIf { it.isFinite() }
        val f = fiiQoqPct?.takeIf { it.isFinite() }
        val d = diiQoqPct?.takeIf { it.isFinite() }
        val pLat = promoterLatestPct?.takeIf { it.isFinite() }
        val fLat = fiiLatestPct?.takeIf { it.isFinite() }
        val dLat = diiLatestPct?.takeIf { it.isFinite() }
        val derivedPublicLatest = publicLatestPct?.takeIf { it.isFinite() }
            ?: if (pLat != null && fLat != null && dLat != null) {
                (100.0 - (pLat + fLat + dLat)).takeIf { it in -0.5..100.5 }?.coerceIn(0.0, 100.0)
            } else null
        val splits = listOfNotNull(p, f, d)
        val combinedFPctQoq = when {
            splits.isNotEmpty() -> splits.sum()
            pdfQoqPct != null && pdfQoqPct.isFinite() -> pdfQoqPct
            else -> null
        }
        val derivedPublicQoq = publicQoqPct?.takeIf { it.isFinite() }
            ?: combinedFPctQoq?.let { -it }

        val finalScore = computeShareholdingScore(
            promoterQoq = p,
            fiiQoq = f,
            diiQoq = d,
            pdfQoq = pdfQoqPct
        ) ?: return ShareholdingScoreSummary(
            promoterLatestPct = pLat,
            fiiLatestPct = fLat,
            diiLatestPct = dLat,
            publicLatestPct = derivedPublicLatest,
            publicQoqPct = derivedPublicQoq,
            pdfLatestPct = pdfLatestPct?.takeIf { it.isFinite() },
            latestQuarterLabel = latestQuarterLabel,
            previousQuarterLabel = previousQuarterLabel,
            hasData = false,
            tierLabel = null
        )

        return ShareholdingScoreSummary(
            score = finalScore,
            rating = ratingForShareholdingScore(finalScore),
            promoterLatestPct = pLat,
            promoterQoqPct = p,
            fiiLatestPct = fLat,
            fiiQoqPct = f,
            diiLatestPct = dLat,
            diiQoqPct = d,
            publicLatestPct = derivedPublicLatest,
            publicQoqPct = derivedPublicQoq,
            pdfLatestPct = pdfLatestPct?.takeIf { it.isFinite() },
            pdfQoqPct = combinedFPctQoq,
            latestQuarterLabel = latestQuarterLabel,
            previousQuarterLabel = previousQuarterLabel,
            hasData = true,
            tierLabel = shareholdingTierLabel(finalScore)
        )
    }

    /**
     * Overall Stock Score (`OSS`, 0–100) using configurable weights (defaults):
     * - `FS` (Fundamentals, incl. Valuation discipline): **25%**
     * - `MS` (Margins): **10%**
     * - `RS` (Relative Strength): **20%**
     * - `SS` (Shareholding): **10%**
     * - `TS` (Technicals — Non-MA deduplicated): **15%**
     * - `MAS` (Moving Averages — alignment, crossover, slope, distance, MTF): **20%**
     *
     * Normalizes all components to 0–100 and re-normalizes weights if any component is `null`.
     */
    fun computeOssScore(
        fsScore: Int?,
        msScore: Int?,
        rsScore: Int?,
        ssScore: Int?,
        tsScore: Int?,
        masScore: Int?,
        weights: OssWeights = activeOssWeights
    ): Int? {
        val w = weights.normalized()
        var weightedSum = 0.0
        var totalWeight = 0.0
        if (fsScore != null) { weightedSum += fsScore.coerceIn(0, 100) * w.fs; totalWeight += w.fs }
        if (msScore != null) { weightedSum += msScore.coerceIn(0, 100) * w.ms; totalWeight += w.ms }
        if (rsScore != null) { weightedSum += rsScore.coerceIn(0, 100) * w.rs; totalWeight += w.rs }
        if (ssScore != null) { weightedSum += ssScore.coerceIn(0, 100) * w.ss; totalWeight += w.ss }
        if (tsScore != null) { weightedSum += tsScore.coerceIn(0, 100) * w.ts; totalWeight += w.ts }
        if (masScore != null) { weightedSum += masScore.coerceIn(0, 100) * w.mas; totalWeight += w.mas }
        if (totalWeight <= 0.0) return null
        return (weightedSum / totalWeight).roundToInt().coerceIn(0, 100)
    }

    /**
     * Legacy 5-pillar `TOT` formula retained strictly for side-by-side audit comparison
     * (`FS=25%, TS=25%, RS=20%, MS=15%, SS=15%`).
     */
    fun computeLegacyTotalScore(
        fsScore: Int?,
        rsScore: Int?,
        ssScore: Int?,
        msScore: Int?,
        tsScore: Int?
    ): Int? {
        var weightedSum = 0.0
        var totalWeight = 0.0
        if (fsScore != null) { weightedSum += fsScore.coerceIn(0, 100) * 0.25; totalWeight += 0.25 }
        if (tsScore != null) { weightedSum += tsScore.coerceIn(0, 100) * 0.25; totalWeight += 0.25 }
        if (rsScore != null) { weightedSum += rsScore.coerceIn(0, 100) * 0.20; totalWeight += 0.20 }
        if (msScore != null) { weightedSum += msScore.coerceIn(0, 100) * 0.15; totalWeight += 0.15 }
        if (ssScore != null) { weightedSum += ssScore.coerceIn(0, 100) * 0.15; totalWeight += 0.15 }
        if (totalWeight <= 0.0) return null
        return (weightedSum / totalWeight).roundToInt().coerceIn(0, 100)
    }

    /**
     * Backward-compatible alias that now computes the canonical **OSS** score
     * (`FS×20% + MS×15% + RS×15% + SS×15% + TS×20% + MAS×15%`).
     */
    fun computeTotalScore(
        fsScore: Int?,
        rsScore: Int?,
        ssScore: Int?,
        msScore: Int?,
        masScore: Int? = null,
        tsScore: Int? = null,
        growthPct: Double? = null,
        roePct: Double? = null,
        rocePct: Double? = null,
        fPercent: Double? = null,
        peRatio: Double? = null,
        peerMedianPe: Double? = null,
        pbRatio: Double? = null,
        peerMedianPb: Double? = null,
        weights: OssWeights = activeOssWeights
    ): Int? = computeOssScore(
        fsScore = fsScore,
        msScore = msScore,
        rsScore = rsScore,
        ssScore = ssScore,
        tsScore = tsScore,
        masScore = masScore,
        weights = weights
    )

    data class BenchmarkReturns(
        val return1M: Double? = null,
        val return3M: Double? = null,
        val return6M: Double? = null,
        val return1Y: Double? = null,
        val return1W: Double? = null
    )

    private val benchmarkReturnsByKey = ConcurrentHashMap<String, BenchmarkReturns>()

    fun publishBenchmarkReturns(key: String, returns: BenchmarkReturns) {
        val norm = key.trim().uppercase(Locale.US)
        if (norm.isNotEmpty()) {
            benchmarkReturnsByKey[norm] = returns
        }
    }

    fun resolveBenchmarkReturns(sector: String?): BenchmarkReturns? {
        if (!sector.isNullOrBlank()) {
            val s = sector.trim().uppercase(Locale.US)
            benchmarkReturnsByKey[s]?.let { return it }
            val matched = benchmarkReturnsByKey.entries.firstOrNull { (k, _) ->
                k != "NIFTY 50" && k != "NIFTY 500" && (s.contains(k) || k.contains(s))
            }
            if (matched != null) return matched.value
        }
        return benchmarkReturnsByKey["NIFTY 500"] ?: benchmarkReturnsByKey["NIFTY 50"]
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

        // RS — Relative Strength Score (0..100): 50% absolute + 50% Sector/Nifty excess return
        val bench = resolveBenchmarkReturns(stock.metadata.sector)
        val baseRs = ReturnScoreCalculator.evaluate(
            return1D = stock.returnSummary.return1D ?: stock.changePercent.takeIf { it.isFinite() },
            return1W = stock.returnSummary.return1W,
            return1M = stock.returnSummary.return1M,
            return3M = stock.returnSummary.return3M,
            return6M = stock.returnSummary.return6M,
            return1Y = stock.returnSummary.return1Y,
            return5Y = stock.returnSummary.return5Y,
            returnAll = stock.returnSummary.returnAll,
            return3Y = stock.returnSummary.return3Y,
            benchmark1M = bench?.return1M,
            benchmark3M = bench?.return3M,
            benchmark6M = bench?.return6M,
            benchmark1Y = bench?.return1Y,
            benchmark1W = bench?.return1W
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

        // MAS — Enhanced Moving Average Score (0..100): alignment, crossover, slope, distance, MTF
        val effectiveDaily = when {
            dailyCandles.isNotEmpty() -> dailyCandles
            stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty().isNotEmpty() ->
                stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
            else -> emptyList()
        }
        val masBd = OssBreakdownBuilder.computeMasBreakdown(
            stock = stock,
            dailyCandles = effectiveDaily,
            intradayCandles = intradayCandles
        )
        val masScore = masBd.score
        val masAbove = masBd.aboveCount
        val masAvailable = masBd.availableCount
        val masAlignment = masBd.alignment

        // TS — Technical Score (0..100): strictly non-MA deduplicated consensus for OSS
        val effectiveHub = hubScoresSnapshot ?: TechnicalScoreHub.scores.value
        val hubTs = TechnicalScoreHub.resolve(effectiveHub, sym, activeTimeframe)
            ?: TechnicalScoreHub.resolve(effectiveHub, sym, ChartTimeframe.M15)
            ?: TechnicalScoreHub.resolve(effectiveHub, sym, ChartTimeframe.D1)
        val tsScore = hubTs?.nonMaScore
            ?: stock.technicalsByTimeframe[activeTimeframe]?.technicalScore
            ?: stock.technicals.technicalScore
        val tsRating = TechnicalIndicators.ratingForScore(tsScore)

        val rsVal = rsSummary.takeIf { it.hasAnyMultiPeriodData }?.returnScore
        val ssVal = ssSummary.takeIf { it.hasData }?.score
        val msVal = msSummary.takeIf { it.hasData }?.score
        val ossVal = computeOssScore(
            fsScore = fsRes.score,
            msScore = msVal,
            rsScore = rsVal,
            ssScore = ssVal,
            tsScore = tsScore,
            masScore = masScore
        )
        val legacyTot = computeLegacyTotalScore(
            fsScore = fsRes.score,
            rsScore = rsVal,
            ssScore = ssVal,
            msScore = msVal,
            tsScore = hubTs?.score ?: stock.technicals.technicalScore
        )
        val baseScores = StockScores(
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
            masAlignment = masAlignment,
            tsScore = tsScore,
            tsRating = tsRating,
            tsTimeframe = activeTimeframe,
            payloadTimestampMillis = maxOf(fundamentalTimestampMillis, stock.lastUpdatedMillis),
            totalScore = ossVal,
            ossScore = ossVal,
            valuationSubscore = fsRes.valuationSubscore,
            legacyTotScore = legacyTot,
            isPartialOss = ossVal == null || listOfNotNull(rsVal, ssVal, msVal, masScore).size < 2,
            tsDedupedScore = tsScore,
            masBreakdown = masBd
        )
        val ossBd = OssBreakdownBuilder.buildOssBreakdown(
            stock = stock,
            scores = baseScores,
            masBreakdown = masBd,
            hubTs = hubTs,
            weights = activeOssWeights,
            fundamentalTimestampMillis = fundamentalTimestampMillis,
            coveragePolicy = activeCoveragePolicy
        )
        val computed = baseScores.copy(
            totalScore = ossBd.ossScore,
            ossScore = ossBd.ossScore,
            isPartialOss = ossBd.isPartial,
            ossBreakdown = ossBd,
            coveragePct = ossBd.confidencePct,
            isLimitedHistory = ossBd.isLimitedHistory,
            meetsRankingCoverage = ossBd.meetsRankingCoverage,
            meetsStrongRatingCoverage = ossBd.meetsStrongRatingCoverage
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
                existing.tsScore == hubTs.nonMaScore && existing.tsTimeframe == activeTimeframe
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
            val fm = stock.fundamentalSummary.metrics
            val growthVal = fm.profitTtmGrowthPct ?: fm.salesTtmGrowthPct ?: fm.yoyGrowthPct.takeIf { it != 0.0 }
            val roeVal = fm.roePct.takeIf { it.isFinite() && it != 0.0 && it != 14.0 }
            val roceVal = fm.roicPct?.takeIf { it.isFinite() }
            val expectedTotal = computeTotalScore(
                fsScore = existing.fsScore,
                rsScore = existing.rsScore,
                ssScore = existing.ssScore,
                msScore = existing.msScore,
                masScore = existing.masScore,
                tsScore = existing.tsScore,
                growthPct = growthVal,
                roePct = roeVal,
                rocePct = roceVal,
                fPercent = existing.ssSummary.pdfQoqPct
            )
            if (sameTs && !needsSsRefresh && existing.totalScore == expectedTotal) return existing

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
            val nextTsScore = hubTs?.nonMaScore
                ?: stock.technicalsByTimeframe[activeTimeframe]?.technicalScore
                ?: existing.tsScore
            val nextTsRating = TechnicalIndicators.ratingForScore(nextTsScore)
            val nextOss = computeOssScore(
                fsScore = existing.fsScore,
                msScore = existing.msScore,
                rsScore = existing.rsScore,
                ssScore = nextSsScore,
                tsScore = nextTsScore,
                masScore = existing.masScore
            )
            return existing.copy(
                ssScore = nextSsScore,
                ssRating = nextSsRating,
                ssSummary = nextSsSummary,
                tsScore = nextTsScore,
                tsRating = nextTsRating,
                tsDedupedScore = nextTsScore,
                tsTimeframe = activeTimeframe,
                totalScore = nextOss,
                ossScore = nextOss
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
                val nextOss = computeOssScore(
                    fsScore = existing.fsScore,
                    msScore = existing.msScore,
                    rsScore = existing.rsScore,
                    ssScore = normalized.score,
                    tsScore = existing.tsScore,
                    masScore = existing.masScore
                )
                cache[existing.symbol] = existing.copy(
                    ssScore = normalized.score,
                    ssRating = normalized.rating,
                    ssSummary = normalized,
                    totalScore = nextOss,
                    ossScore = nextOss,
                    isPartialOss = nextOss == null || listOfNotNull(existing.rsScore, normalized.score, existing.msScore, existing.masScore).size < 2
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

    private data class MasComputation(
        val score: Int?,
        val aboveCount: Int,
        val availableCount: Int,
        val alignment: MasEmaAlignment
    )

    private fun computeMasWithAlignment(
        stock: IntradayStock,
        dailyCandles: List<OhlcCandle> = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty(),
        intradayCandles: List<OhlcCandle> = emptyList()
    ): MasComputation {
        val liveClose = stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: dailyCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: intradayCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return MasComputation(null, 0, 0, MasEmaAlignment())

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
                var ema20: Double? = null
                var ema50: Double? = null
                var ema200: Double? = null
                for (period in MAS_EMA_PERIODS) {
                    if (closes.size < period) continue
                    val ema = computeLastEma(closes, period) ?: continue
                    if (!ema.isFinite() || ema <= 0.0) continue
                    available++
                    if (closeRef > ema) above++
                    when (period) {
                        20 -> ema20 = ema
                        50 -> ema50 = ema
                        200 -> ema200 = ema
                    }
                }
                if (available > 0) {
                    val pct = ((above.toDouble() / available.toDouble()) * 100.0)
                        .roundToInt()
                        .coerceIn(0, 100)
                    val alignment = MasEmaAlignment(
                        aboveEma20 = ema20?.let { closeRef > it },
                        aboveEma50 = ema50?.let { closeRef > it },
                        aboveEma200 = ema200?.let { closeRef > it },
                        ema20Above50 = if (ema20 != null && ema50 != null) ema20 > ema50 else null,
                        ema50Above200 = if (ema50 != null && ema200 != null) ema50 > ema200 else null
                    )
                    return MasComputation(pct, above, available, alignment)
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
            val alignment = MasEmaAlignment(
                aboveEma20 = MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, MovingAveragePeriod.P20),
                aboveEma50 = MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, MovingAveragePeriod.P50),
                aboveEma200 = MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, MovingAveragePeriod.P200)
            )
            return MasComputation(pct, above, available, alignment)
        }

        // 3) Minimal fallback using cached EMA20 / EMA50 when neither candles nor bitmask exist
        val ema20Last = stock.technicals.ema20Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        val ema50Last = stock.technicals.ema50Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        val emaChecks = listOfNotNull(ema20Last, ema50Last)
        if (emaChecks.isNotEmpty()) {
            val above = emaChecks.count { liveClose > it }
            val pct = ((above.toDouble() / emaChecks.size.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
            val alignment = MasEmaAlignment(
                aboveEma20 = ema20Last?.let { liveClose > it },
                aboveEma50 = ema50Last?.let { liveClose > it },
                ema20Above50 = if (ema20Last != null && ema50Last != null) ema20Last > ema50Last else null
            )
            return MasComputation(pct, above, emaChecks.size, alignment)
        }

        return MasComputation(null, 0, 0, MasEmaAlignment())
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
        val computed = computeMasWithAlignment(stock, dailyCandles, intradayCandles)
        return Triple(computed.score, computed.aboveCount, computed.availableCount)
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

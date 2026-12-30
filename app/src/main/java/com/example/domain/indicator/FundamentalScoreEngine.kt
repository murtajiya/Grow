package com.example.domain.indicator

import androidx.compose.runtime.Immutable
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradayStock
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.ScoreRating
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Unified result produced exclusively by [FundamentalScoreEngine.calculate].
 * Every screen (Screener, Master Quality Screener, Portfolio, Watchlist, Stock Detail,
 * Charts, AI & SWOT Analysis, and the 3-column homescreen widget) reads its FS score,
 * rating, Quality Tier, PEG ratio, and period checks from this single object.
 */
@Immutable
data class FundamentalScoreResult(
    val score: Int,
    val rating: ScoreRating,
    val tierLabel: String,
    val qualityTier: FundamentalQualityTier?,
    val pegRatio: Double?,
    val qoqPct: Double?,
    val qoyPct: Double?,
    val ttmPct: Double?,
    val yoyPct: Double?,
    val availableMetricCount: Int,
    val metrics: FundamentalMetrics,
    val valuationSubscore: Int? = null,
    val growthSubscore: Double = 50.0,
    val efficiencyAdjustment: Double = 0.0,
    val leverageAdjustment: Double = 0.0,
    val valuationAdjustment: Double = 0.0,
    val legacyMarginAdjustment: Double = 0.0
) {
    val summary: FundamentalSummary
        get() = FundamentalSummary(
            metrics = metrics,
            fundamentalScore = score,
            fundamentalRating = rating
        )
}

/**
 * Single Source of Truth for Fundamental Score (FS: 0..100), Quality Tier mapping,
 * rating thresholds, PEG ratio, and N/A-safe `QoQ / QOY / TTM / YOY` evaluation.
 *
 * Missing (`null` / `—` / `N/A` / non-finite) metrics are ALWAYS excluded from the weighted
 * denominator so they never penalize a stock or count as `0`.
 */
object FundamentalScoreEngine {

    private const val WEIGHT_QOQ = 0.25
    private const val WEIGHT_QOY = 0.30
    private const val WEIGHT_TTM = 0.20
    private const val WEIGHT_YOY = 0.25

    private val pegCache = ConcurrentHashMap<String, Double>()

    fun putCachedPegRatio(symbol: String, peg: Double) {
        if (!peg.isFinite() || peg <= 0.0) return
        val norm = symbol.trim().uppercase()
        if (norm.isNotEmpty()) {
            pegCache[norm] = peg
            val base = norm.substringBefore('.')
            if (base.isNotEmpty()) pegCache.putIfAbsent(base, peg)
        }
    }

    fun getCachedPegRatio(symbol: String): Double? {
        val norm = symbol.trim().uppercase()
        return pegCache[norm] ?: pegCache[norm.substringBefore('.')]
    }

    fun calculate(data: FundamentalMetrics): FundamentalScoreResult {
        val hasPerMetricData = listOf(
            data.salesQoqGrowthPct, data.salesQoqYoyGrowthPct, data.salesTtmGrowthPct, data.salesYoyGrowthPct,
            data.profitQoqGrowthPct, data.profitQoqYoyGrowthPct, data.profitTtmGrowthPct, data.profitYoyGrowthPct,
            data.epsQoqGrowthPct, data.epsQoqYoyGrowthPct, data.epsTtmGrowthPct, data.epsYoyGrowthPct,
            data.ebitdaQoqGrowthPct, data.ebitdaQoqYoyGrowthPct, data.ebitdaTtmGrowthPct, data.ebitdaYoyGrowthPct
        ).any { it != null && it.isFinite() }

        val pillarScores = if (hasPerMetricData) {
            listOfNotNull(
                weightedHorizonScore(
                    qoq = data.salesQoqGrowthPct,
                    qoy = data.salesQoqYoyGrowthPct,
                    ttm = data.salesTtmGrowthPct,
                    yoy = data.salesYoyGrowthPct
                ),
                weightedHorizonScore(
                    qoq = data.profitQoqGrowthPct,
                    qoy = data.profitQoqYoyGrowthPct,
                    ttm = data.profitTtmGrowthPct,
                    yoy = data.profitYoyGrowthPct
                ),
                weightedHorizonScore(
                    qoq = data.epsQoqGrowthPct,
                    qoy = data.epsQoqYoyGrowthPct,
                    ttm = data.epsTtmGrowthPct,
                    yoy = data.epsYoyGrowthPct
                ),
                weightedHorizonScore(
                    qoq = data.ebitdaQoqGrowthPct,
                    qoy = data.ebitdaQoqYoyGrowthPct,
                    ttm = data.ebitdaTtmGrowthPct,
                    yoy = data.ebitdaYoyGrowthPct
                )
            )
        } else {
            val agg = weightedHorizonScore(
                qoq = data.qoqGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                qoy = data.qoqYoyGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                ttm = data.ttmGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                yoy = data.yoyGrowthPct.takeIf { it.isFinite() && it != 0.0 }
            )
            listOfNotNull(agg)
        }

        // Count only available (non-null, finite) growth cells
        val availableCount = if (hasPerMetricData) {
            listOf(
                data.salesQoqGrowthPct, data.salesQoqYoyGrowthPct, data.salesTtmGrowthPct, data.salesYoyGrowthPct,
                data.profitQoqGrowthPct, data.profitQoqYoyGrowthPct, data.profitTtmGrowthPct, data.profitYoyGrowthPct,
                data.epsQoqGrowthPct, data.epsQoqYoyGrowthPct, data.epsTtmGrowthPct, data.epsYoyGrowthPct,
                data.ebitdaQoqGrowthPct, data.ebitdaQoqYoyGrowthPct, data.ebitdaTtmGrowthPct, data.ebitdaYoyGrowthPct
            ).count { it != null && it.isFinite() }
        } else {
            listOf(data.qoqGrowthPct, data.qoqYoyGrowthPct, data.ttmGrowthPct, data.yoyGrowthPct)
                .count { it.isFinite() && it != 0.0 }
        }

        // Growth matrix normalized in [-1.0 .. +1.0] mapped to [-38 .. +38] around neutral midpoint 50
        val growthNormalized = if (pillarScores.isNotEmpty()) pillarScores.average() else 0.0
        val growthSubscore = (50.0 + (growthNormalized * 38.0)).coerceIn(0.0, 100.0)
        var score = growthSubscore

        // Capital Efficiency: ROE % & ROIC % (-5 to +6) — skip missing/non-finite inputs
        val validRoe = data.roePct.takeIf { it.isFinite() }
        val validRoic = data.roicPct?.takeIf { it.isFinite() }
        val efficiencyPct = when {
            validRoe != null && validRoic != null -> validRoe * 0.55 + validRoic * 0.45
            validRoe != null -> validRoe
            validRoic != null -> validRoic
            else -> null
        }
        val efficiencyAdj = if (efficiencyPct != null) {
            when {
                efficiencyPct >= 22.0 -> 6.0
                efficiencyPct >= 15.0 -> 3.5
                efficiencyPct >= 10.0 -> 1.0
                efficiencyPct < 6.0 -> -5.0
                else -> -1.5
            }
        } else 0.0
        score += efficiencyAdj

        // Note: OPM/NPM margin adjustment removed from FS to prevent double-counting with MS (10% in OSS).
        // Legacy margin adjustment tracked transparently for audit comparison only.
        val opm = data.operatingMarginPct?.takeIf { it.isFinite() }
        val npm = data.netMarginPct?.takeIf { it.isFinite() }
        val legacyMarginAdj = if (opm != null || npm != null) {
            val marginComposite = when {
                opm != null && npm != null -> opm * 0.55 + npm * 0.45
                opm != null -> opm
                else -> npm!! * 1.4
            }
            when {
                marginComposite >= 20.0 -> 3.0
                marginComposite >= 12.0 -> 1.5
                marginComposite < 3.0 -> -3.0
                else -> 0.0
            }
        } else 0.0

        // Balance Sheet Leverage: Debt-to-Equity (-4 to +2)
        val leverageAdj = data.debtToEquity?.takeIf { it.isFinite() }?.let { de ->
            when {
                de <= 0.3 -> 2.0
                de <= 0.8 -> 1.0
                de > 2.0 -> -4.0
                de > 1.2 -> -2.0
                else -> 0.0
            }
        } ?: 0.0
        score += leverageAdj

        // Valuation discipline subscore (0..100) folded cleanly inside FS (-4 to +4) without duplicate OSS weight
        val peg = computePegRatio(data)
        val valSub = computeValuationSubscore(
            peRatio = data.peRatio.takeIf { it.isFinite() && it > 0.0 },
            pegRatio = peg
        )
        val valuationAdj = if (valSub != null) {
            ((valSub - 50.0) / 50.0 * 4.0).coerceIn(-4.0, 4.0)
        } else 0.0
        score += valuationAdj

        // Integrity guard: do not overstate Buy/Strong Buy when majority of available recent
        // quarterly profit & EPS metrics are negative.
        val recentProfitEps = listOfNotNull(
            data.profitQoqGrowthPct?.takeIf { it.isFinite() },
            data.profitQoqYoyGrowthPct?.takeIf { it.isFinite() },
            data.epsQoqGrowthPct?.takeIf { it.isFinite() },
            data.epsQoqYoyGrowthPct?.takeIf { it.isFinite() }
        )
        val negativeRecentCount = recentProfitEps.count { it < 0.0 }
        val cappedScore = if (recentProfitEps.size >= 2 && negativeRecentCount * 2 > recentProfitEps.size) {
            score.coerceAtMost(58.0)
        } else {
            score
        }

        val finalScore = cappedScore.roundToInt().coerceIn(8, 98)
        val qoqPct = evaluatePeriodGrowth(data, FundamentalGrowthMetric.QOQ)
        val qoyPct = evaluatePeriodGrowth(data, FundamentalGrowthMetric.QOQ_YOY)
        val ttmPct = evaluatePeriodGrowth(data, FundamentalGrowthMetric.TTM)
        val yoyPct = evaluatePeriodGrowth(data, FundamentalGrowthMetric.YOY)

        return FundamentalScoreResult(
            score = finalScore,
            rating = ratingForScore(finalScore),
            tierLabel = tierLabelForScore(finalScore),
            qualityTier = qualityTierForScore(finalScore),
            pegRatio = peg,
            qoqPct = qoqPct,
            qoyPct = qoyPct,
            ttmPct = ttmPct,
            yoyPct = yoyPct,
            availableMetricCount = availableCount,
            metrics = data,
            valuationSubscore = valSub,
            growthSubscore = growthSubscore,
            efficiencyAdjustment = efficiencyAdj,
            leverageAdjustment = leverageAdj,
            valuationAdjustment = valuationAdj,
            legacyMarginAdjustment = legacyMarginAdj
        )
    }

    /**
     * Separately visible Valuation Subscore (0..100) using only genuinely available multiples:
     * P/E, PEG, Industry-relative P/E, P/B, and EV/EBITDA. Missing multiples are skipped neutrally.
     */
    fun computeValuationSubscore(
        peRatio: Double?,
        pegRatio: Double? = null,
        pbRatio: Double? = null,
        evToEbitda: Double? = null,
        industryPe: Double? = null
    ): Int? {
        var weighted = 0.0
        var totalW = 0.0

        peRatio?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }?.let { pe ->
            val s = when {
                pe <= 12.0 -> 90.0
                pe <= 20.0 -> 82.0
                pe <= 28.0 -> 70.0
                pe <= 40.0 -> 54.0
                pe <= 60.0 -> 38.0
                pe <= 80.0 -> 24.0
                else -> 12.0
            }
            weighted += s * 0.30
            totalW += 0.30
        }

        pegRatio?.takeIf { it.isFinite() && it > 0.0 && it < 20.0 }?.let { peg ->
            val s = when {
                peg <= 0.8 -> 94.0
                peg <= 1.2 -> 80.0
                peg <= 1.8 -> 64.0
                peg <= 2.5 -> 44.0
                peg <= 4.0 -> 26.0
                else -> 12.0
            }
            weighted += s * 0.25
            totalW += 0.25
        }

        val indPe = industryPe?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
        val validPe = peRatio?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
        if (validPe != null && indPe != null) {
            val ratio = validPe / indPe
            val s = when {
                ratio <= 0.75 -> 92.0
                ratio <= 0.95 -> 76.0
                ratio <= 1.15 -> 58.0
                ratio <= 1.40 -> 36.0
                else -> 18.0
            }
            weighted += s * 0.20
            totalW += 0.20
        }

        pbRatio?.takeIf { it.isFinite() && it > 0.0 && it < 150.0 }?.let { pb ->
            val s = when {
                pb <= 1.5 -> 90.0
                pb <= 3.0 -> 76.0
                pb <= 5.0 -> 58.0
                pb <= 8.0 -> 40.0
                pb <= 12.0 -> 26.0
                else -> 14.0
            }
            weighted += s * 0.15
            totalW += 0.15
        }

        evToEbitda?.takeIf { it.isFinite() && it > 0.0 && it < 150.0 }?.let { ev ->
            val s = when {
                ev <= 8.0 -> 92.0
                ev <= 14.0 -> 76.0
                ev <= 20.0 -> 58.0
                ev <= 30.0 -> 38.0
                else -> 18.0
            }
            weighted += s * 0.10
            totalW += 0.10
        }

        if (totalW <= 0.0) return null
        return (weighted / totalW).roundToInt().coerceIn(0, 100)
    }

    /**
     * Evaluates a single reporting horizon or metric strictly over available (non-null, finite)
     * sub-metrics. Missing `Op. Profit` / `EBITDA` / `PAT` cells are skipped—never treated as `0`.
     */
    fun evaluatePeriodGrowth(
        metrics: FundamentalMetrics,
        growthMetric: FundamentalGrowthMetric
    ): Double? {
        return when (growthMetric) {
            FundamentalGrowthMetric.QOQ -> {
                val values = listOfNotNull(
                    metrics.salesQoqGrowthPct,
                    metrics.profitQoqGrowthPct,
                    metrics.epsQoqGrowthPct,
                    metrics.ebitdaQoqGrowthPct
                ).filter { it.isFinite() }
                if (values.isNotEmpty()) values.average()
                else metrics.qoqGrowthPct.takeIf { it.isFinite() && it != 0.0 }
            }
            FundamentalGrowthMetric.QOQ_YOY -> {
                val values = listOfNotNull(
                    metrics.salesQoqYoyGrowthPct,
                    metrics.profitQoqYoyGrowthPct,
                    metrics.epsQoqYoyGrowthPct,
                    metrics.ebitdaQoqYoyGrowthPct
                ).filter { it.isFinite() }
                if (values.isNotEmpty()) values.average()
                else metrics.qoqYoyGrowthPct.takeIf { it.isFinite() && it != 0.0 }
            }
            FundamentalGrowthMetric.TTM -> {
                val values = listOfNotNull(
                    metrics.salesTtmGrowthPct,
                    metrics.profitTtmGrowthPct,
                    metrics.epsTtmGrowthPct,
                    metrics.ebitdaTtmGrowthPct
                ).filter { it.isFinite() }
                if (values.isNotEmpty()) values.average()
                else metrics.ttmGrowthPct.takeIf { it.isFinite() && it != 0.0 }
            }
            FundamentalGrowthMetric.YOY -> {
                val values = listOfNotNull(
                    metrics.salesYoyGrowthPct,
                    metrics.profitYoyGrowthPct,
                    metrics.epsYoyGrowthPct,
                    metrics.ebitdaYoyGrowthPct
                ).filter { it.isFinite() }
                if (values.isNotEmpty()) values.average()
                else metrics.yoyGrowthPct.takeIf { it.isFinite() && it != 0.0 }
            }
            FundamentalGrowthMetric.REVENUE_QOQ -> metrics.salesQoqGrowthPct?.takeIf { it.isFinite() }
            FundamentalGrowthMetric.REVENUE_YOY -> metrics.salesYoyGrowthPct?.takeIf { it.isFinite() }
            FundamentalGrowthMetric.PAT_QOQ -> metrics.profitQoqGrowthPct?.takeIf { it.isFinite() }
            FundamentalGrowthMetric.PAT_YOY -> metrics.profitYoyGrowthPct?.takeIf { it.isFinite() }
            FundamentalGrowthMetric.EPS_TTM -> metrics.epsTtmGrowthPct?.takeIf { it.isFinite() }
            FundamentalGrowthMetric.EPS_YOY -> metrics.epsYoyGrowthPct?.takeIf { it.isFinite() }
            FundamentalGrowthMetric.PEG_RATIO -> computePegRatio(metrics)
            FundamentalGrowthMetric.FS_SCORE -> null
        }
    }

    /**
     * Evaluates a single Screener FS / PEG / Growth rule using [FundamentalScoreEngine] results.
     * When data is `null` (N/A), returns [rule.ignoreNa].
     */
    fun evaluateGrowthRule(
        stock: IntradayStock,
        rule: FundamentalGrowthConditionRule
    ): Boolean {
        val result = calculate(stock.fundamentalSummary.metrics)
        return evaluateGrowthRule(result, rule)
    }

    fun evaluateGrowthRule(
        result: FundamentalScoreResult,
        rule: FundamentalGrowthConditionRule
    ): Boolean {
        val threshold = rule.minGrowthPercent
        if (!threshold.isFinite()) return false
        val actual = when (rule.metric) {
            FundamentalGrowthMetric.FS_SCORE -> result.score.toDouble()
            FundamentalGrowthMetric.PEG_RATIO -> result.pegRatio
            FundamentalGrowthMetric.QOQ -> result.qoqPct
            FundamentalGrowthMetric.QOQ_YOY -> result.qoyPct
            FundamentalGrowthMetric.TTM -> result.ttmPct
            FundamentalGrowthMetric.YOY -> result.yoyPct
            else -> evaluatePeriodGrowth(result.metrics, rule.metric)
        } ?: return rule.ignoreNa
        return compareNumeric(actual, rule.operator, rule.inclusive, threshold, rule.maxGrowthPercent)
    }

    private fun compareNumeric(
        actual: Double,
        operator: RuleComparisonOperator,
        inclusive: Boolean,
        x: Double,
        y: Double = x
    ): Boolean {
        if (!actual.isFinite() || !x.isFinite()) return false
        return when (operator) {
            RuleComparisonOperator.GREATER_THAN -> if (inclusive) actual >= x else actual > x
            RuleComparisonOperator.LESS_THAN -> if (inclusive) actual <= x else actual < x
            RuleComparisonOperator.BETWEEN -> {
                val safeY = if (y.isFinite()) y else x
                val lo = min(x, safeY)
                val hi = max(x, safeY)
                actual in lo..hi
            }
        }
    }

    /**
     * Resolves PEG ratio from TradingView's `price_earnings_growth_ttm` column when available,
     * falling back to `P/E / EPS Growth %` using positive finite earnings growth.
     * Returns `null` when unavailable (N/A) or denominator is non-positive.
     */
    fun computePegRatio(metrics: FundamentalMetrics): Double? {
        metrics.pegRatio?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        val pe = metrics.peRatio.takeIf { it.isFinite() && it > 0.0 && it < 1000.0 } ?: return null
        val growthPct = listOfNotNull(
            metrics.epsTtmGrowthPct?.takeIf { it.isFinite() && it > 0.0 },
            metrics.epsYoyGrowthPct?.takeIf { it.isFinite() && it > 0.0 },
            metrics.epsQoqYoyGrowthPct?.takeIf { it.isFinite() && it > 0.0 },
            metrics.profitTtmGrowthPct?.takeIf { it.isFinite() && it > 0.0 },
            metrics.profitYoyGrowthPct?.takeIf { it.isFinite() && it > 0.0 },
            metrics.ttmGrowthPct.takeIf { it.isFinite() && it > 0.0 },
            metrics.yoyGrowthPct.takeIf { it.isFinite() && it > 0.0 }
        ).firstOrNull() ?: return null
        return (pe / growthPct).takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Unified Quality Tier label for every FS score (0..100).
     */
    fun tierLabelForScore(score: Int): String = when {
        score >= 85 -> "Excellent"
        score >= 75 -> "Very Good"
        score >= 60 -> "Good"
        score >= 45 -> "Average"
        else -> "Weak"
    }

    fun qualityTierForScore(score: Int): FundamentalQualityTier? = when {
        score >= 85 -> FundamentalQualityTier.EXCELLENT
        score >= 75 -> FundamentalQualityTier.VERY_GOOD
        score >= 60 -> FundamentalQualityTier.GOOD
        score >= 45 -> FundamentalQualityTier.ABOVE_AVERAGE
        else -> null
    }

    fun matchesQualityTier(score: Int, tier: FundamentalQualityTier): Boolean =
        score in tier.minScore..tier.maxScore

    fun ratingForScore(score: Int): ScoreRating = when {
        score >= 75 -> ScoreRating.STRONG_BUY
        score >= 60 -> ScoreRating.BUY
        score >= 41 -> ScoreRating.NEUTRAL
        score >= 26 -> ScoreRating.SELL
        else -> ScoreRating.STRONG_SELL
    }

    /**
     * Maps a 0–100 percentage from the 16-point verified P&L table to the exact same 5 tiers.
     */
    fun tierLabelForPercent(percentage: Double, isAllNa: Boolean, isVerified: Boolean): String {
        if (!isVerified || isAllNa || !percentage.isFinite()) return "N/A"
        return tierLabelForScore(percentage.roundToInt().coerceIn(0, 100)).uppercase()
    }

    /**
     * Weighted horizon average over QOQ (25%), QOY (30%), TTM (20%), and YOY (25%).
     * Missing horizons are omitted neutrally (excluded from denominator). Returns `null` if all 4 are missing.
     */
    private fun weightedHorizonScore(
        qoq: Double?,
        qoy: Double?,
        ttm: Double?,
        yoy: Double?
    ): Double? {
        var weightedSum = 0.0
        var weightTotal = 0.0

        qoq?.takeIf { it.isFinite() }?.let {
            weightedSum += scoreQoq(it) * WEIGHT_QOQ
            weightTotal += WEIGHT_QOQ
        }
        qoy?.takeIf { it.isFinite() }?.let {
            weightedSum += scoreQoy(it) * WEIGHT_QOY
            weightTotal += WEIGHT_QOY
        }
        ttm?.takeIf { it.isFinite() }?.let {
            weightedSum += scoreTtm(it) * WEIGHT_TTM
            weightTotal += WEIGHT_TTM
        }
        yoy?.takeIf { it.isFinite() }?.let {
            weightedSum += scoreYoy(it) * WEIGHT_YOY
            weightTotal += WEIGHT_YOY
        }

        if (weightTotal <= 0.0) return null
        return (weightedSum / weightTotal).coerceIn(-1.0, 1.0)
    }

    private fun scoreQoq(v: Double): Double = when {
        v >= 10.0 -> 1.0
        v >= 4.0 -> 0.65
        v >= 0.0 -> 0.25
        v >= -5.0 -> -0.5
        else -> -1.0
    }

    private fun scoreQoy(v: Double): Double = when {
        v >= 20.0 -> 1.0
        v >= 10.0 -> 0.65
        v >= 2.0 -> 0.30
        v >= -5.0 -> -0.55
        else -> -1.0
    }

    private fun scoreTtm(v: Double): Double = when {
        v >= 20.0 -> 1.0
        v >= 10.0 -> 0.65
        v >= 3.0 -> 0.30
        v >= -3.0 -> -0.30
        else -> -1.0
    }

    private fun scoreYoy(v: Double): Double = when {
        v >= 18.0 -> 1.0
        v >= 8.0 -> 0.60
        v >= 0.0 -> 0.25
        v >= -5.0 -> -0.45
        else -> -1.0
    }
}

package com.example.domain.indicator

import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.ScoreRating
import kotlin.math.roundToInt

/**
 * Computes Fundamental Score (FS: 0..100) and rating (SB, B, N, S, SS) from:
 * 1. Sales (Revenue) growth across QoQ, Q(YoY), TTM, and Y(YoY)
 * 2. Net Profit (PAT) growth across QoQ, Q(YoY), TTM, and Y(YoY)
 * 3. Diluted EPS growth across QoQ, Q(YoY), TTM, and Y(YoY)
 * 4. EBITDA growth across QoQ, Q(YoY), TTM, and Y(YoY)
 * 5. Quality, Profitability & Valuation parameters: ROE %, ROIC %, Operating/Net Margins, Debt/Equity, and P/E.
 */
object FundamentalScorer {

    private const val WEIGHT_QOQ = 0.25
    private const val WEIGHT_QOY = 0.30
    private const val WEIGHT_TTM = 0.20
    private const val WEIGHT_YOY = 0.25

    fun evaluate(metrics: FundamentalMetrics): FundamentalSummary {
        val hasPerMetricData = listOf(
            metrics.salesQoqGrowthPct, metrics.salesQoqYoyGrowthPct, metrics.salesTtmGrowthPct, metrics.salesYoyGrowthPct,
            metrics.profitQoqGrowthPct, metrics.profitQoqYoyGrowthPct, metrics.profitTtmGrowthPct, metrics.profitYoyGrowthPct,
            metrics.epsQoqGrowthPct, metrics.epsQoqYoyGrowthPct, metrics.epsTtmGrowthPct, metrics.epsYoyGrowthPct,
            metrics.ebitdaQoqGrowthPct, metrics.ebitdaQoqYoyGrowthPct, metrics.ebitdaTtmGrowthPct, metrics.ebitdaYoyGrowthPct
        ).any { it != null && it.isFinite() }

        // Never substitute one column (e.g., TTM) for another (e.g., YOY) when individual series exist.
        val pillarScores = if (hasPerMetricData) {
            listOfNotNull(
                weightedHorizonScore(
                    qoq = metrics.salesQoqGrowthPct,
                    qoy = metrics.salesQoqYoyGrowthPct,
                    ttm = metrics.salesTtmGrowthPct,
                    yoy = metrics.salesYoyGrowthPct
                ),
                weightedHorizonScore(
                    qoq = metrics.profitQoqGrowthPct,
                    qoy = metrics.profitQoqYoyGrowthPct,
                    ttm = metrics.profitTtmGrowthPct,
                    yoy = metrics.profitYoyGrowthPct
                ),
                weightedHorizonScore(
                    qoq = metrics.epsQoqGrowthPct,
                    qoy = metrics.epsQoqYoyGrowthPct,
                    ttm = metrics.epsTtmGrowthPct,
                    yoy = metrics.epsYoyGrowthPct
                ),
                weightedHorizonScore(
                    qoq = metrics.ebitdaQoqGrowthPct,
                    qoy = metrics.ebitdaQoqYoyGrowthPct,
                    ttm = metrics.ebitdaTtmGrowthPct,
                    yoy = metrics.ebitdaYoyGrowthPct
                )
            )
        } else {
            val agg = weightedHorizonScore(
                qoq = metrics.qoqGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                qoy = metrics.qoqYoyGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                ttm = metrics.ttmGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                yoy = metrics.yoyGrowthPct.takeIf { it.isFinite() && it != 0.0 }
            )
            listOfNotNull(agg)
        }

        // Growth matrix normalized in [-1.0 .. +1.0] mapped to [-38 .. +38] around neutral midpoint 50
        val growthNormalized = if (pillarScores.isNotEmpty()) pillarScores.average() else 0.0
        var score = 50.0 + (growthNormalized * 38.0)

        // Capital Efficiency: ROE % & ROIC % (-5 to +6)
        val roic = metrics.roicPct
        val efficiencyPct = if (roic != null) (metrics.roePct * 0.55 + roic * 0.45) else metrics.roePct
        score += when {
            efficiencyPct >= 22.0 -> 6.0
            efficiencyPct >= 15.0 -> 3.5
            efficiencyPct >= 10.0 -> 1.0
            efficiencyPct < 6.0 -> -5.0
            else -> -1.5
        }

        // Operating & Net Profit Margins (-3 to +3)
        val opm = metrics.operatingMarginPct
        val npm = metrics.netMarginPct
        if (opm != null || npm != null) {
            val marginComposite = when {
                opm != null && npm != null -> opm * 0.55 + npm * 0.45
                opm != null -> opm
                else -> npm!! * 1.4
            }
            score += when {
                marginComposite >= 20.0 -> 3.0
                marginComposite >= 12.0 -> 1.5
                marginComposite < 3.0 -> -3.0
                else -> 0.0
            }
        }

        // Balance Sheet Leverage: Debt-to-Equity (-4 to +2)
        metrics.debtToEquity?.let { de ->
            score += when {
                de <= 0.3 -> 2.0
                de <= 0.8 -> 1.0
                de > 2.0 -> -4.0
                de > 1.2 -> -2.0
                else -> 0.0
            }
        }

        // Valuation discipline: P/E ratio (-3 to +2)
        score += when {
            metrics.peRatio in 8.0..28.0 -> 2.0
            metrics.peRatio in 28.0..45.0 -> 0.5
            metrics.peRatio > 75.0 -> -3.0
            else -> 0.0
        }

        // Integrity guard: do not overstate a stock as Buy/Strong Buy solely on old TTM/ROE
        // when recent quarterly profit & EPS growth (QOQ / QOY) are mostly negative.
        val recentProfitEps = listOfNotNull(
            metrics.profitQoqGrowthPct?.takeIf { it.isFinite() },
            metrics.profitQoqYoyGrowthPct?.takeIf { it.isFinite() },
            metrics.epsQoqGrowthPct?.takeIf { it.isFinite() },
            metrics.epsQoqYoyGrowthPct?.takeIf { it.isFinite() }
        )
        val negativeRecentCount = recentProfitEps.count { it < 0.0 }
        val cappedScore = if (recentProfitEps.size >= 2 && negativeRecentCount * 2 > recentProfitEps.size) {
            score.coerceAtMost(58.0)
        } else {
            score
        }

        val clamped = cappedScore.roundToInt().coerceIn(8, 98)
        return FundamentalSummary(
            metrics = metrics,
            fundamentalScore = clamped,
            fundamentalRating = ratingForScore(clamped)
        )
    }

    /**
     * Evaluates a single metric across QOQ (25%), QOY (30%), TTM (20%), and YOY (25%).
     * Missing horizons are omitted neutrally (excluded from denominator). Returns null if all 4 are missing.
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

    fun ratingForScore(score: Int): ScoreRating = when {
        score >= 75 -> ScoreRating.STRONG_BUY
        score >= 60 -> ScoreRating.BUY
        score >= 41 -> ScoreRating.NEUTRAL
        score >= 26 -> ScoreRating.SELL
        else -> ScoreRating.STRONG_SELL
    }

    fun tierForScore(score: Int): com.example.domain.model.FundamentalQualityTier? = when {
        score >= 85 -> com.example.domain.model.FundamentalQualityTier.EXCELLENT
        score >= 75 -> com.example.domain.model.FundamentalQualityTier.VERY_GOOD
        score >= 60 -> com.example.domain.model.FundamentalQualityTier.GOOD
        score >= 45 -> com.example.domain.model.FundamentalQualityTier.ABOVE_AVERAGE
        else -> null
    }
}

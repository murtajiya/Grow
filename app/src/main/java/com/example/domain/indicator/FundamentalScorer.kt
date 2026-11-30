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

    fun evaluate(metrics: FundamentalMetrics): FundamentalSummary {
        // Compute composite QoQ, Q(YoY), TTM, and Y(YoY) blending Sales, Profit, EPS, EBITDA
        val effSales = horizonScore(
            qoq = metrics.salesQoqGrowthPct ?: metrics.qoqGrowthPct,
            qoy = metrics.salesQoqYoyGrowthPct ?: metrics.qoqYoyGrowthPct,
            ttm = metrics.salesTtmGrowthPct ?: metrics.ttmGrowthPct,
            yoy = metrics.salesYoyGrowthPct ?: metrics.yoyGrowthPct
        )
        val effProfit = horizonScore(
            qoq = metrics.profitQoqGrowthPct ?: metrics.qoqGrowthPct,
            qoy = metrics.profitQoqYoyGrowthPct ?: metrics.qoqYoyGrowthPct,
            ttm = metrics.profitTtmGrowthPct ?: metrics.ttmGrowthPct,
            yoy = metrics.profitYoyGrowthPct ?: metrics.yoyGrowthPct
        )
        val effEps = horizonScore(
            qoq = metrics.epsQoqGrowthPct ?: metrics.qoqGrowthPct,
            qoy = metrics.epsQoqYoyGrowthPct ?: metrics.qoqYoyGrowthPct,
            ttm = metrics.epsTtmGrowthPct ?: metrics.ttmGrowthPct,
            yoy = metrics.epsYoyGrowthPct ?: metrics.yoyGrowthPct
        )
        val effEbitda = horizonScore(
            qoq = metrics.ebitdaQoqGrowthPct ?: metrics.qoqGrowthPct,
            qoy = metrics.ebitdaQoqYoyGrowthPct ?: metrics.qoqYoyGrowthPct,
            ttm = metrics.ebitdaTtmGrowthPct ?: metrics.ttmGrowthPct,
            yoy = metrics.ebitdaYoyGrowthPct ?: metrics.yoyGrowthPct
        )

        // Base neutral midpoint + equal-weighted 4-pillar growth matrix (-42 to +50)
        var score = 45.0 + (effSales * 0.25 + effProfit * 0.25 + effEps * 0.25 + effEbitda * 0.25)

        // Capital Efficiency: ROE % & ROIC %
        val roic = metrics.roicPct
        val efficiencyPct = if (roic != null) (metrics.roePct * 0.55 + roic * 0.45) else metrics.roePct
        score += when {
            efficiencyPct >= 22.0 -> 8.0
            efficiencyPct >= 15.0 -> 5.0
            efficiencyPct >= 10.0 -> 1.0
            efficiencyPct < 6.0 -> -6.0
            else -> -2.0
        }

        // Operating & Net Profit Margins (when available from live scanner)
        val opm = metrics.operatingMarginPct
        val npm = metrics.netMarginPct
        if (opm != null || npm != null) {
            val marginComposite = when {
                opm != null && npm != null -> opm * 0.55 + npm * 0.45
                opm != null -> opm
                else -> npm!! * 1.4
            }
            score += when {
                marginComposite >= 20.0 -> 4.0
                marginComposite >= 12.0 -> 2.0
                marginComposite < 3.0 -> -4.0
                else -> 0.0
            }
        }

        // Balance Sheet Leverage: Debt-to-Equity
        metrics.debtToEquity?.let { de ->
            score += when {
                de <= 0.3 -> 4.0
                de <= 0.8 -> 1.5
                de > 2.0 -> -6.0
                de > 1.2 -> -3.0
                else -> 0.0
            }
        }

        // Valuation discipline: P/E ratio
        score += when {
            metrics.peRatio in 8.0..28.0 -> 4.0
            metrics.peRatio in 28.0..45.0 -> 1.0
            metrics.peRatio > 75.0 -> -5.0
            else -> 0.0
        }

        val clamped = score.roundToInt().coerceIn(8, 98)
        return FundamentalSummary(
            metrics = metrics,
            fundamentalScore = clamped,
            fundamentalRating = ratingForScore(clamped)
        )
    }

    /**
     * Scores a fundamental metric across all four required reporting horizons:
     * QoQ (-10..+12), Q(YoY) (-12..+14), TTM (-10..+12), and Y(YoY) (-10..+12).
     * Combined range: [-42.0 .. +50.0].
     */
    private fun horizonScore(
        qoq: Double,
        qoy: Double,
        ttm: Double,
        yoy: Double
    ): Double {
        val qoqPts = when {
            qoq >= 10.0 -> 12.0
            qoq >= 4.0 -> 8.0
            qoq >= 0.0 -> 3.0
            qoq >= -5.0 -> -5.0
            else -> -10.0
        }
        val qoyPts = when {
            qoy >= 20.0 -> 14.0
            qoy >= 10.0 -> 9.0
            qoy >= 2.0 -> 4.0
            qoy >= -5.0 -> -6.0
            else -> -12.0
        }
        val ttmPts = when {
            ttm >= 20.0 -> 12.0
            ttm >= 10.0 -> 8.0
            ttm >= 3.0 -> 4.0
            ttm >= -3.0 -> -3.0
            else -> -10.0
        }
        val yoyPts = when {
            yoy >= 18.0 -> 12.0
            yoy >= 8.0 -> 7.0
            yoy >= 0.0 -> 3.0
            yoy >= -5.0 -> -4.0
            else -> -10.0
        }
        return qoqPts + qoyPts + ttmPts + yoyPts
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

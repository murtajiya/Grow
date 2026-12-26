package com.example.domain.indicator

import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.ScoreRating

/**
 * Compatibility facade delegating 100% of FS scoring, rating, Quality Tier mapping,
 * and PEG ratio logic to the single source of truth: [FundamentalScoreEngine].
 */
object FundamentalScorer {

    fun putCachedPegRatio(symbol: String, peg: Double) =
        FundamentalScoreEngine.putCachedPegRatio(symbol, peg)

    fun getCachedPegRatio(symbol: String): Double? =
        FundamentalScoreEngine.getCachedPegRatio(symbol)

    fun evaluate(metrics: FundamentalMetrics): FundamentalSummary =
        FundamentalScoreEngine.calculate(metrics).summary

    fun ratingForScore(score: Int): ScoreRating =
        FundamentalScoreEngine.ratingForScore(score)

    fun computePegRatio(metrics: FundamentalMetrics): Double? =
        FundamentalScoreEngine.computePegRatio(metrics)

    fun tierForScore(score: Int): FundamentalQualityTier? =
        FundamentalScoreEngine.qualityTierForScore(score)
}

package com.example.domain.indicator

import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingScoreRating
import com.example.domain.model.ShareholdingScoreSummary
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Computes the Shareholding Score (SS, 0–100) from genuine NSE/SEBI Quarter-over-Quarter (QoQ)
 * shareholding changes across Promoter, FII, DII, and Combined Institutional + Promoter (F%).
 *
 * Scoring philosophy:
 * - Rewards net accumulation and zero dilution (>= 0% QoQ change) with Good / Strong ratings.
 * - Penalizes QoQ selling / dilution (< 0% QoQ change), especially promoter or combined PDF outflow,
 *   with Caution / Weak ratings.
 * - Normalizes strictly over genuine available fields without fabricating missing data.
 */
object ShareholdingScoreCalculator {

    private const val WEIGHT_PROMOTER = 0.30
    private const val WEIGHT_FII = 0.25
    private const val WEIGHT_DII = 0.25
    private const val WEIGHT_PDF = 0.20

    fun evaluate(metric: ShareholdingPdfMetric?): ShareholdingScoreSummary {
        if (metric == null) return ShareholdingScoreSummary()
        val promoterQoq = metric.promoterQoqPct?.takeIf { it.isFinite() }
            ?: diffOrNull(metric.promoterLatestPct, metric.promoterPreviousPct)
        val fiiQoq = metric.fiiQoqPct?.takeIf { it.isFinite() }
            ?: diffOrNull(metric.fiiLatestPct, metric.fiiPreviousPct)
        val diiQoq = metric.diiQoqPct?.takeIf { it.isFinite() }
            ?: diffOrNull(metric.diiLatestPct, metric.diiPreviousPct)
        val pdfQoq = metric.qoqChangePct.takeIf { it.isFinite() }
        val pdfLatest = metric.latestPdfPct.takeIf { it.isFinite() }

        return evaluateCore(
            promoterLatest = metric.promoterLatestPct?.takeIf { it.isFinite() },
            promoterQoq = promoterQoq,
            fiiLatest = metric.fiiLatestPct?.takeIf { it.isFinite() },
            fiiQoq = fiiQoq,
            diiLatest = metric.diiLatestPct?.takeIf { it.isFinite() },
            diiQoq = diiQoq,
            pdfLatest = pdfLatest,
            pdfQoq = pdfQoq,
            latestQuarterLabel = metric.latestQuarterLabel,
            previousQuarterLabel = metric.previousQuarterLabel
        )
    }

    fun evaluate(data: ShareholdingPatternData?): ShareholdingScoreSummary {
        if (data == null || data.rows.isEmpty()) return ShareholdingScoreSummary()
        val promoterRow = data.rows.firstOrNull { it.holderGroup.equals("Promoter", ignoreCase = true) }
        val fiiRow = data.rows.firstOrNull { it.holderGroup.equals("FII", ignoreCase = true) }
        val diiRow = data.rows.firstOrNull { it.holderGroup.equals("DII", ignoreCase = true) }

        val promoterLatest = promoterRow?.latestPct?.takeIf { it.isFinite() }
        val promoterPrev = promoterRow?.previousPct?.takeIf { it.isFinite() }
        val promoterQoq = promoterRow?.qoqChangePp?.takeIf { it.isFinite() }
            ?: diffOrNull(promoterLatest, promoterPrev)

        val fiiLatest = fiiRow?.latestPct?.takeIf { it.isFinite() }
        val fiiPrev = fiiRow?.previousPct?.takeIf { it.isFinite() }
        val fiiQoq = fiiRow?.qoqChangePp?.takeIf { it.isFinite() }
            ?: diffOrNull(fiiLatest, fiiPrev)

        val diiLatest = diiRow?.latestPct?.takeIf { it.isFinite() }
        val diiPrev = diiRow?.previousPct?.takeIf { it.isFinite() }
        val diiQoq = diiRow?.qoqChangePp?.takeIf { it.isFinite() }
            ?: diffOrNull(diiLatest, diiPrev)

        val hasLatestPdf = promoterLatest != null && (fiiLatest != null || diiLatest != null)
        val hasPrevPdf = promoterPrev != null && (fiiPrev != null || diiPrev != null)
        val pdfLatest = if (hasLatestPdf) {
            (promoterLatest ?: 0.0) + (fiiLatest ?: 0.0) + (diiLatest ?: 0.0)
        } else null
        val pdfPrev = if (hasPrevPdf) {
            (promoterPrev ?: 0.0) + (fiiPrev ?: 0.0) + (diiPrev ?: 0.0)
        } else null
        val pdfQoq = diffOrNull(pdfLatest, pdfPrev)

        return evaluateCore(
            promoterLatest = promoterLatest,
            promoterQoq = promoterQoq,
            fiiLatest = fiiLatest,
            fiiQoq = fiiQoq,
            diiLatest = diiLatest,
            diiQoq = diiQoq,
            pdfLatest = pdfLatest,
            pdfQoq = pdfQoq,
            latestQuarterLabel = data.latestQuarterLabel,
            previousQuarterLabel = data.previousQuarterLabel
        )
    }

    private fun evaluateCore(
        promoterLatest: Double?,
        promoterQoq: Double?,
        fiiLatest: Double?,
        fiiQoq: Double?,
        diiLatest: Double?,
        diiQoq: Double?,
        pdfLatest: Double?,
        pdfQoq: Double?,
        latestQuarterLabel: String?,
        previousQuarterLabel: String?
    ): ShareholdingScoreSummary {
        var weightedSum = 0.0
        var totalWeight = 0.0
        val availableDeltas = ArrayList<Double>(4)

        if (promoterQoq != null) {
            weightedSum += scorePromoterDelta(promoterQoq) * WEIGHT_PROMOTER
            totalWeight += WEIGHT_PROMOTER
            availableDeltas.add(promoterQoq)
        }
        if (fiiQoq != null) {
            weightedSum += scoreInstitutionalDelta(fiiQoq) * WEIGHT_FII
            totalWeight += WEIGHT_FII
            availableDeltas.add(fiiQoq)
        }
        if (diiQoq != null) {
            weightedSum += scoreInstitutionalDelta(diiQoq) * WEIGHT_DII
            totalWeight += WEIGHT_DII
            availableDeltas.add(diiQoq)
        }
        if (pdfQoq != null) {
            weightedSum += scoreCombinedPdfDelta(pdfQoq) * WEIGHT_PDF
            totalWeight += WEIGHT_PDF
            availableDeltas.add(pdfQoq)
        }

        if (totalWeight <= 0.0) {
            return ShareholdingScoreSummary(
                promoterLatestPct = promoterLatest,
                fiiLatestPct = fiiLatest,
                diiLatestPct = diiLatest,
                pdfLatestPct = pdfLatest,
                latestQuarterLabel = latestQuarterLabel,
                previousQuarterLabel = previousQuarterLabel,
                hasData = false
            )
        }

        var rawScore = weightedSum / totalWeight

        // Net accumulation / zero dilution across all available groups -> ensure Good/Strong territory
        val allNonNegative = availableDeltas.all { it >= -0.005 }
        val anyPositive = availableDeltas.any { it > 0.02 }
        if (allNonNegative) {
            val floorScore = if (anyPositive) 76.0 else 72.0
            rawScore = maxOf(rawScore, floorScore)
        }

        // Broad net selling across all available groups -> keep below Good threshold
        val allNegative = availableDeltas.size >= 2 && availableDeltas.all { it < -0.005 }
        if (allNegative) {
            rawScore = minOf(rawScore, 44.0)
        }

        val finalScore = rawScore.roundToInt().coerceIn(0, 100)
        val rating = when {
            finalScore >= 80 -> ShareholdingScoreRating.STRONG
            finalScore >= 65 -> ShareholdingScoreRating.GOOD
            finalScore >= 45 -> ShareholdingScoreRating.CAUTION
            else -> ShareholdingScoreRating.WEAK
        }

        return ShareholdingScoreSummary(
            score = finalScore,
            rating = rating,
            promoterLatestPct = promoterLatest,
            promoterQoqPct = promoterQoq,
            fiiLatestPct = fiiLatest,
            fiiQoqPct = fiiQoq,
            diiLatestPct = diiLatest,
            diiQoqPct = diiQoq,
            pdfLatestPct = pdfLatest,
            pdfQoqPct = pdfQoq,
            latestQuarterLabel = latestQuarterLabel,
            previousQuarterLabel = previousQuarterLabel,
            hasData = true
        )
    }

    private fun scorePromoterDelta(deltaPct: Double): Double = when {
        abs(deltaPct) < 0.005 -> 76.0
        deltaPct > 0.0 -> when {
            deltaPct >= 2.5 -> 100.0
            deltaPct >= 1.0 -> 90.0 + ((deltaPct - 1.0) / 1.5) * 10.0
            deltaPct >= 0.25 -> 82.0 + ((deltaPct - 0.25) / 0.75) * 8.0
            else -> 76.0 + (deltaPct / 0.25) * 6.0
        }
        else -> interpolateNegative(
            deltaPct = deltaPct,
            atZero = 58.0,
            atNeg05 = 42.0,
            atNeg20 = 20.0,
            atNeg50 = 5.0
        )
    }

    private fun scoreInstitutionalDelta(deltaPct: Double): Double = when {
        abs(deltaPct) < 0.005 -> 70.0
        deltaPct > 0.0 -> when {
            deltaPct >= 3.0 -> 100.0
            deltaPct >= 1.0 -> 88.0 + ((deltaPct - 1.0) / 2.0) * 12.0
            deltaPct >= 0.25 -> 78.0 + ((deltaPct - 0.25) / 0.75) * 10.0
            else -> 70.0 + (deltaPct / 0.25) * 8.0
        }
        else -> interpolateNegative(
            deltaPct = deltaPct,
            atZero = 56.0,
            atNeg05 = 42.0,
            atNeg20 = 22.0,
            atNeg50 = 8.0
        )
    }

    private fun scoreCombinedPdfDelta(deltaPct: Double): Double = when {
        abs(deltaPct) < 0.005 -> 74.0
        deltaPct > 0.0 -> when {
            deltaPct >= 3.0 -> 100.0
            deltaPct >= 1.0 -> 90.0 + ((deltaPct - 1.0) / 2.0) * 10.0
            deltaPct >= 0.25 -> 80.0 + ((deltaPct - 0.25) / 0.75) * 10.0
            else -> 74.0 + (deltaPct / 0.25) * 6.0
        }
        else -> interpolateNegative(
            deltaPct = deltaPct,
            atZero = 54.0,
            atNeg05 = 38.0,
            atNeg20 = 18.0,
            atNeg50 = 5.0
        )
    }

    private fun interpolateNegative(
        deltaPct: Double,
        atZero: Double,
        atNeg05: Double,
        atNeg20: Double,
        atNeg50: Double
    ): Double {
        val drop = (-deltaPct).coerceAtLeast(0.0)
        return when {
            drop >= 5.0 -> atNeg50
            drop >= 2.0 -> atNeg20 - ((drop - 2.0) / 3.0) * (atNeg20 - atNeg50)
            drop >= 0.5 -> atNeg05 - ((drop - 0.5) / 1.5) * (atNeg05 - atNeg20)
            else -> atZero - (drop / 0.5) * (atZero - atNeg05)
        }
    }

    private fun diffOrNull(latest: Double?, previous: Double?): Double? {
        if (latest == null || previous == null) return null
        if (!latest.isFinite() || !previous.isFinite()) return null
        return latest - previous
    }
}

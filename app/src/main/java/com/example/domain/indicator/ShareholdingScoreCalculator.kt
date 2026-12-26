package com.example.domain.indicator

import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingScoreRating
import com.example.domain.model.ShareholdingScoreSummary

/**
 * Computes the Shareholding Score (SS, 0–100) by delegating strictly to
 * [UnifiedScoreEngine.computeShareholdingScore] (equal 25% weight pure-QoQ formula across
 * Promoter, FII, DII, and Combined F%).
 */
object ShareholdingScoreCalculator {

    fun evaluate(metric: ShareholdingPdfMetric?): ShareholdingScoreSummary {
        if (metric == null) return ShareholdingScoreSummary()
        val promoterQoq = metric.promoterQoqPct?.takeIf { it.isFinite() }
            ?: diffOrNull(metric.promoterLatestPct, metric.promoterPreviousPct)
        val fiiQoq = metric.fiiQoqPct?.takeIf { it.isFinite() }
            ?: diffOrNull(metric.fiiLatestPct, metric.fiiPreviousPct)
        val diiQoq = metric.diiQoqPct?.takeIf { it.isFinite() }
            ?: diffOrNull(metric.diiLatestPct, metric.diiPreviousPct)
        val isPlaceholderPdf = metric.latestPdfPct == 0.0 &&
            metric.previousPdfPct == 0.0 &&
            metric.qoqChangePct == 0.0
        val pdfQoq = if (isPlaceholderPdf) null else metric.qoqChangePct.takeIf { it.isFinite() }
        val pdfLatest = if (isPlaceholderPdf) null else metric.latestPdfPct.takeIf { it.isFinite() }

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
        val p = promoterQoq?.takeIf { it.isFinite() }
        val f = fiiQoq?.takeIf { it.isFinite() }
        val d = diiQoq?.takeIf { it.isFinite() }
        val combinedFPctQoq = when {
            p != null && f != null && d != null -> p + f + d
            else -> pdfQoq?.takeIf { it.isFinite() }
        }

        val finalScore = UnifiedScoreEngine.computeShareholdingScore(
            promoterQoq = p,
            fiiQoq = f,
            diiQoq = d,
            pdfQoq = pdfQoq
        )

        if (finalScore == null) {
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

        return ShareholdingScoreSummary(
            score = finalScore,
            rating = UnifiedScoreEngine.ratingForShareholdingScore(finalScore),
            promoterLatestPct = promoterLatest,
            promoterQoqPct = p,
            fiiLatestPct = fiiLatest,
            fiiQoqPct = f,
            diiLatestPct = diiLatest,
            diiQoqPct = d,
            pdfLatestPct = pdfLatest,
            pdfQoqPct = combinedFPctQoq,
            latestQuarterLabel = latestQuarterLabel,
            previousQuarterLabel = previousQuarterLabel,
            hasData = true
        )
    }

    private fun diffOrNull(latest: Double?, previous: Double?): Double? {
        if (latest == null || previous == null) return null
        if (!latest.isFinite() || !previous.isFinite()) return null
        return latest - previous
    }
}

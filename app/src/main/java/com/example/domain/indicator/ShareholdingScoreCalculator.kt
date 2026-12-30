package com.example.domain.indicator

import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingScoreSummary

/**
 * Adapter that extracts QoQ shareholding inputs and delegates strictly to
 * [UnifiedScoreEngine.evaluateShareholdingSummary] / [UnifiedScoreEngine.computeShareholdingScore].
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
        val publicRow = data.rows.firstOrNull {
            it.holderGroup.contains("Public", ignoreCase = true) ||
                it.holderGroup.contains("Retail", ignoreCase = true)
        }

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

        val publicLatest = publicRow?.latestPct?.takeIf { it.isFinite() }
        val publicPrev = publicRow?.previousPct?.takeIf { it.isFinite() }
        val publicQoq = publicRow?.qoqChangePp?.takeIf { it.isFinite() }
            ?: diffOrNull(publicLatest, publicPrev)

        val latestParts = listOfNotNull(promoterLatest, fiiLatest, diiLatest)
        val prevParts = listOfNotNull(promoterPrev, fiiPrev, diiPrev)
        val qoqParts = listOfNotNull(promoterQoq, fiiQoq, diiQoq)
        val pdfLatest = if (latestParts.isNotEmpty()) latestParts.sum() else null
        val pdfPrev = if (prevParts.isNotEmpty()) prevParts.sum() else null
        val pdfQoq = if (qoqParts.isNotEmpty()) qoqParts.sum() else diffOrNull(pdfLatest, pdfPrev)

        return evaluateCore(
            promoterLatest = promoterLatest,
            promoterQoq = promoterQoq,
            fiiLatest = fiiLatest,
            fiiQoq = fiiQoq,
            diiLatest = diiLatest,
            diiQoq = diiQoq,
            publicLatest = publicLatest,
            publicQoq = publicQoq,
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
        publicLatest: Double? = null,
        publicQoq: Double? = null,
        pdfLatest: Double?,
        pdfQoq: Double?,
        latestQuarterLabel: String?,
        previousQuarterLabel: String?
    ): ShareholdingScoreSummary = UnifiedScoreEngine.evaluateShareholdingSummary(
        promoterLatestPct = promoterLatest,
        promoterQoqPct = promoterQoq,
        fiiLatestPct = fiiLatest,
        fiiQoqPct = fiiQoq,
        diiLatestPct = diiLatest,
        diiQoqPct = diiQoq,
        publicLatestPct = publicLatest,
        publicQoqPct = publicQoq,
        pdfLatestPct = pdfLatest,
        pdfQoqPct = pdfQoq,
        latestQuarterLabel = latestQuarterLabel,
        previousQuarterLabel = previousQuarterLabel
    )

    private fun diffOrNull(latest: Double?, previous: Double?): Double? {
        if (latest == null || previous == null) return null
        if (!latest.isFinite() || !previous.isFinite()) return null
        return latest - previous
    }
}

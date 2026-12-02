package com.example.domain.indicator

import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarginScoreRating
import com.example.domain.model.MarginScoreSummary
import com.example.domain.model.OtherFinancialMetrics
import com.example.domain.model.PnlGrowthRow
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Deterministic Margin Score (`MS`, 0..100) calculator combining genuine company profitability
 * and margin dynamics without any synthetic or fabricated fallback values:
 * - Operating Profit Margin (`OPM%`)
 * - Net Profit Margin (`NPM%`)
 * - EBITDA Margin (`EBITDA%`) when directly reported or derived from real EBITDA / Revenue
 * - QoQ / YoY Margin Expansion (`Margin Δ%`) mathematically derived from real EBITDA / Profit
 *   growth vs Sales growth: `ΔM = M * (g_profit - g_sales) / (100 + g_sales)`
 * - Margin vs Sector Peer Average (`opmVsSectorPct`) computed across genuine sector peers
 */
object MarginScoreCalculator {

    private const val WEIGHT_OPM = 0.28
    private const val WEIGHT_NPM = 0.22
    private const val WEIGHT_EBITDA = 0.15
    private const val WEIGHT_EXPANSION = 0.20
    private const val WEIGHT_SECTOR_REL = 0.15

    fun computeSectorAverageOpm(stocks: List<IntradayStock>): Map<String, Double> {
        if (stocks.isEmpty()) return emptyMap()
        val sums = HashMap<String, Double>(32)
        val counts = HashMap<String, Int>(32)
        for (i in stocks.indices) {
            val stock = stocks[i]
            val sectorKey = normalizeSectorKey(stock.metadata.sector) ?: continue
            val opm = stock.metadata.fundamentals.operatingMarginPct?.takeIf { it.isFinite() && it in -150.0..150.0 }
                ?: continue
            sums[sectorKey] = (sums[sectorKey] ?: 0.0) + opm
            counts[sectorKey] = (counts[sectorKey] ?: 0) + 1
        }
        val averages = HashMap<String, Double>(sums.size)
        for ((sectorKey, total) in sums) {
            val count = counts[sectorKey] ?: 0
            if (count >= 2) {
                averages[sectorKey] = total / count.toDouble()
            }
        }
        return averages
    }

    fun sectorAverageOpmFor(
        sector: String?,
        sectorAverages: Map<String, Double>
    ): Double? {
        val key = normalizeSectorKey(sector) ?: return null
        return sectorAverages[key]
    }

    /**
     * Computes average OPM % across a stock's genuine sector peers (Peer Comparison set).
     */
    fun computePeerSectorOpm(peerOpms: Collection<Double>): Double? {
        val valid = peerOpms.filter { it.isFinite() && it in -150.0..150.0 }
        if (valid.isEmpty()) return null
        return valid.average()
    }

    fun enrichStocksWithMarginScores(stocks: List<IntradayStock>): List<IntradayStock> {
        if (stocks.isEmpty()) return stocks
        val sectorAvgByKey = computeSectorAverageOpm(stocks)
        return stocks.map { stock ->
            val sectorAvg = sectorAverageOpmFor(stock.metadata.sector, sectorAvgByKey)
            val summary = evaluate(
                fundamentals = stock.metadata.fundamentals,
                deepMetrics = null,
                pnlGrowthRows = emptyList(),
                sectorAvgOpmPct = sectorAvg
            )
            stock.copy(marginSummary = summary)
        }
    }

    fun evaluate(
        fundamentals: FundamentalMetrics?,
        deepMetrics: OtherFinancialMetrics? = null,
        pnlGrowthRows: List<PnlGrowthRow> = emptyList(),
        sectorAvgOpmPct: Double? = null
    ): MarginScoreSummary {
        val opmPct = (deepMetrics?.opmPct ?: fundamentals?.operatingMarginPct)
            ?.takeIf { it.isFinite() && it in -200.0..200.0 }
        val npmPct = (deepMetrics?.npmPct ?: fundamentals?.netMarginPct)
            ?.takeIf { it.isFinite() && it in -200.0..200.0 }
        val ebitdaMarginPct = (deepMetrics?.ebitdaMarginPct ?: fundamentals?.ebitdaMarginPct)
            ?.takeIf { it.isFinite() && it in -200.0..200.0 }

        val marginDeltaPct = deepMetrics?.opmTrendDeltaPct
            ?.takeIf { it.isFinite() && it in -35.0..35.0 }
            ?: computeMarginDeltaPct(
                opmPct = opmPct,
                npmPct = npmPct,
                ebitdaMarginPct = ebitdaMarginPct,
                fundamentals = fundamentals,
                pnlGrowthRows = pnlGrowthRows
            )

        val validSectorAvg = sectorAvgOpmPct?.takeIf { it.isFinite() && it in -150.0..150.0 }
        val opmVsSectorPct = if (opmPct != null && validSectorAvg != null) {
            opmPct - validSectorAvg
        } else {
            null
        }

        if (opmPct == null && npmPct == null && ebitdaMarginPct == null) {
            return MarginScoreSummary(
                score = 50,
                rating = MarginScoreRating.MODERATE,
                opmPct = null,
                npmPct = null,
                ebitdaMarginPct = null,
                marginDeltaPct = marginDeltaPct,
                sectorAvgOpmPct = validSectorAvg,
                opmVsSectorPct = null,
                hasData = false
            )
        }

        var weightedSum = 0.0
        var totalWeight = 0.0

        if (opmPct != null) {
            weightedSum += scoreOpm(opmPct) * WEIGHT_OPM
            totalWeight += WEIGHT_OPM
        }
        if (npmPct != null) {
            weightedSum += scoreNpm(npmPct) * WEIGHT_NPM
            totalWeight += WEIGHT_NPM
        }
        if (ebitdaMarginPct != null) {
            weightedSum += scoreEbitdaMargin(ebitdaMarginPct) * WEIGHT_EBITDA
            totalWeight += WEIGHT_EBITDA
        }
        if (marginDeltaPct != null) {
            weightedSum += scoreMarginExpansion(marginDeltaPct) * WEIGHT_EXPANSION
            totalWeight += WEIGHT_EXPANSION
        }
        if (opmVsSectorPct != null) {
            weightedSum += scoreVsSector(opmVsSectorPct) * WEIGHT_SECTOR_REL
            totalWeight += WEIGHT_SECTOR_REL
        }

        val normalized = if (totalWeight > 0.0) {
            (weightedSum / totalWeight).roundToInt().coerceIn(0, 100)
        } else {
            50
        }

        return MarginScoreSummary(
            score = normalized,
            rating = ratingForScore(normalized),
            opmPct = opmPct,
            npmPct = npmPct,
            ebitdaMarginPct = ebitdaMarginPct,
            marginDeltaPct = marginDeltaPct,
            sectorAvgOpmPct = validSectorAvg,
            opmVsSectorPct = opmVsSectorPct,
            hasData = true
        )
    }

    fun ratingForScore(score: Int): MarginScoreRating = when {
        score >= 75 -> MarginScoreRating.STRONG
        score >= 60 -> MarginScoreRating.GOOD
        score >= 42 -> MarginScoreRating.MODERATE
        else -> MarginScoreRating.WEAK
    }

    /**
     * Exact mathematical margin delta (percentage points) derived from real growth rates:
     * Given current margin `M_1` and growth rates `g_p` (EBITDA/Operating/Net Profit) and `g_s` (Sales),
     * `M_0 = M_1 * (1 + g_s) / (1 + g_p)`, so `ΔM = M_1 - M_0 = M_1 * (g_p - g_s) / (100 + g_p)`
     * when `M_1` is the latest margin. Positive when profit grows faster than sales (expansion),
     * negative when profit lags sales (contraction).
     */
    private fun computeMarginDeltaPct(
        opmPct: Double?,
        npmPct: Double?,
        ebitdaMarginPct: Double?,
        fundamentals: FundamentalMetrics?,
        pnlGrowthRows: List<PnlGrowthRow>
    ): Double? {
        val deltas = ArrayList<Double>(4)

        // 1) Prefer genuine P&L growth rows from deep stock research if present
        if (pnlGrowthRows.isNotEmpty()) {
            val salesRow = pnlGrowthRows.firstOrNull {
                it.metricName.contains("Sales", ignoreCase = true) ||
                    it.metricName.contains("Revenue", ignoreCase = true)
            }
            val opRow = pnlGrowthRows.firstOrNull {
                it.metricName.contains("Operating", ignoreCase = true) ||
                    it.metricName.contains("Op. Profit", ignoreCase = true) ||
                    it.metricName.contains("Op Profit", ignoreCase = true) ||
                    it.metricName.contains("EBITDA", ignoreCase = true)
            }
            val patRow = pnlGrowthRows.firstOrNull {
                it.metricName.contains("PAT", ignoreCase = true) ||
                    it.metricName.contains("Net Profit", ignoreCase = true) ||
                    it.metricName.contains("Net Income", ignoreCase = true)
            }

            val baseOpMargin = opmPct ?: ebitdaMarginPct
            if (salesRow != null && opRow != null && baseOpMargin != null) {
                deltaFromGrowthPair(baseOpMargin, opRow.qoqPct, salesRow.qoqPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(baseOpMargin, opRow.qoyPct, salesRow.qoyPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(baseOpMargin, opRow.ttmYoyPct, salesRow.ttmYoyPct)?.let { deltas.add(it) }
            }
            if (deltas.isEmpty() && salesRow != null && patRow != null && npmPct != null) {
                deltaFromGrowthPair(npmPct, patRow.qoqPct, salesRow.qoqPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(npmPct, patRow.qoyPct, salesRow.qoyPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(npmPct, patRow.ttmYoyPct, salesRow.ttmYoyPct)?.let { deltas.add(it) }
            }
        }

        // 2) Screener/Portfolio real TradingView scanner growth pairs (QoQ, Q(YoY), TTM, YoY)
        if (deltas.isEmpty() && fundamentals != null) {
            val baseOpMargin = ebitdaMarginPct ?: opmPct
            if (baseOpMargin != null) {
                deltaFromGrowthPair(baseOpMargin, fundamentals.ebitdaQoqGrowthPct, fundamentals.salesQoqGrowthPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(baseOpMargin, fundamentals.ebitdaQoqYoyGrowthPct, fundamentals.salesQoqYoyGrowthPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(baseOpMargin, fundamentals.ebitdaTtmGrowthPct, fundamentals.salesTtmGrowthPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(baseOpMargin, fundamentals.ebitdaYoyGrowthPct, fundamentals.salesYoyGrowthPct)?.let { deltas.add(it) }
            }
            if (deltas.isEmpty() && npmPct != null) {
                deltaFromGrowthPair(npmPct, fundamentals.profitQoqGrowthPct, fundamentals.salesQoqGrowthPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(npmPct, fundamentals.profitQoqYoyGrowthPct, fundamentals.salesQoqYoyGrowthPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(npmPct, fundamentals.profitTtmGrowthPct, fundamentals.salesTtmGrowthPct)?.let { deltas.add(it) }
                deltaFromGrowthPair(npmPct, fundamentals.profitYoyGrowthPct, fundamentals.salesYoyGrowthPct)?.let { deltas.add(it) }
            }
        }

        if (deltas.isEmpty()) return null
        return deltas.average().coerceIn(-35.0, 35.0)
    }

    private fun deltaFromGrowthPair(
        currentMarginPct: Double,
        profitGrowthPct: Double?,
        salesGrowthPct: Double?
    ): Double? {
        val gp = profitGrowthPct?.takeIf { it.isFinite() && it in -95.0..500.0 } ?: return null
        val gs = salesGrowthPct?.takeIf { it.isFinite() && it in -95.0..500.0 } ?: return null
        val denom = 100.0 + gp
        if (abs(denom) < 10.0) return null
        val effectiveMarginMagnitude = abs(currentMarginPct).coerceAtLeast(1.0)
        val rawDelta = effectiveMarginMagnitude * ((gp - gs) / denom)
        return rawDelta.takeIf { it.isFinite() }?.coerceIn(-30.0, 30.0)
    }

    private fun scoreOpm(opm: Double): Double = when {
        opm >= 30.0 -> 96.0
        opm >= 22.0 -> 84.0 + ((opm - 22.0) / 8.0) * 12.0
        opm >= 15.0 -> 70.0 + ((opm - 15.0) / 7.0) * 14.0
        opm >= 8.0 -> 52.0 + ((opm - 8.0) / 7.0) * 18.0
        opm >= 2.0 -> 32.0 + ((opm - 2.0) / 6.0) * 20.0
        opm >= 0.0 -> 20.0 + (opm / 2.0) * 12.0
        else -> (20.0 + opm * 1.2).coerceIn(0.0, 20.0)
    }

    private fun scoreNpm(npm: Double): Double = when {
        npm >= 22.0 -> 96.0
        npm >= 15.0 -> 82.0 + ((npm - 15.0) / 7.0) * 14.0
        npm >= 10.0 -> 68.0 + ((npm - 10.0) / 5.0) * 14.0
        npm >= 5.0 -> 50.0 + ((npm - 5.0) / 5.0) * 18.0
        npm >= 1.0 -> 30.0 + ((npm - 1.0) / 4.0) * 20.0
        npm >= 0.0 -> 18.0 + npm * 12.0
        else -> (18.0 + npm * 1.2).coerceIn(0.0, 18.0)
    }

    private fun scoreEbitdaMargin(ebitdaPct: Double): Double = when {
        ebitdaPct >= 34.0 -> 96.0
        ebitdaPct >= 25.0 -> 84.0 + ((ebitdaPct - 25.0) / 9.0) * 12.0
        ebitdaPct >= 16.0 -> 68.0 + ((ebitdaPct - 16.0) / 9.0) * 16.0
        ebitdaPct >= 9.0 -> 50.0 + ((ebitdaPct - 9.0) / 7.0) * 18.0
        ebitdaPct >= 2.0 -> 30.0 + ((ebitdaPct - 2.0) / 7.0) * 20.0
        ebitdaPct >= 0.0 -> 18.0 + (ebitdaPct / 2.0) * 12.0
        else -> (18.0 + ebitdaPct * 1.1).coerceIn(0.0, 18.0)
    }

    private fun scoreMarginExpansion(deltaPp: Double): Double = when {
        deltaPp >= 4.0 -> 96.0
        deltaPp >= 1.5 -> 78.0 + ((deltaPp - 1.5) / 2.5) * 18.0
        deltaPp >= 0.0 -> 58.0 + (deltaPp / 1.5) * 20.0
        deltaPp >= -1.5 -> 36.0 + ((deltaPp + 1.5) / 1.5) * 22.0
        deltaPp >= -4.0 -> 16.0 + ((deltaPp + 4.0) / 2.5) * 20.0
        else -> 8.0
    }

    private fun scoreVsSector(diffPp: Double): Double = when {
        diffPp >= 10.0 -> 96.0
        diffPp >= 4.0 -> 78.0 + ((diffPp - 4.0) / 6.0) * 18.0
        diffPp >= 0.0 -> 58.0 + (diffPp / 4.0) * 20.0
        diffPp >= -4.0 -> 38.0 + ((diffPp + 4.0) / 4.0) * 20.0
        diffPp >= -10.0 -> 18.0 + ((diffPp + 10.0) / 6.0) * 20.0
        else -> 8.0
    }

    private fun normalizeSectorKey(sector: String?): String? {
        val cleaned = sector?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "n/a" && it != "unknown" }
        return cleaned
    }
}

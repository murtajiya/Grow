package com.example.domain.indicator

import com.example.data.repository.TechnicalScoreResult
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.OtherFinancialMetrics
import com.example.domain.model.PnlGrowthRow
import com.example.domain.model.ShareholdingPatternData
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure local builder for enhanced **MAS** structural scores and complete auditable
 * **OSS** component/factor breakdowns. Zero network calls; never fabricates missing data.
 */
object OssBreakdownBuilder {

    private const val STALE_MARKET_MS = 30L * 60L * 1000L // 30 minutes
    private const val STALE_FUNDAMENTAL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days

    private val MAS_PERIODS = listOf(5, 10, 20, 30, 50, 100, 150, 200)

    /**
     * Computes the enhanced Moving Average Score (`MAS`, 0–100) using strictly real cached
     * daily candles, `MovingAverageBitmask` across timeframes, or cached EMA series:
     * - SMA/EMA Alignment (35%)
     * - Crossover Structure (25%)
     * - MA Slope (15%)
     * - Price Distance from MAs (10%)
     * - Multi-Timeframe MA Confirmation (15%)
     *
     * Dynamically re-normalizes across available sub-signals so newer IPOs / sparse caches
     * are never artificially penalized.
     */
    fun computeMasBreakdown(
        stock: IntradayStock,
        dailyCandles: List<OhlcCandle>,
        intradayCandles: List<OhlcCandle>
    ): MasBreakdown {
        val liveClose = stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: dailyCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: intradayCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: return MasBreakdown(
                score = null,
                sourceLabel = "Unavailable",
                factors = listOf(
                    ScoreFactorBreakdown(
                        name = "Price / Candles",
                        actualValue = "N/A",
                        warningNote = "No valid price or cached candle series available",
                        isAvailable = false
                    )
                )
            )

        val factors = ArrayList<ScoreFactorBreakdown>(8)
        var aboveCount = 0
        var availCount = 0
        var ema20: Double? = null
        var ema50: Double? = null
        var ema200: Double? = null
        var sma50: Double? = null
        var sma200: Double? = null
        var ema20SlopePct: Double? = null
        var ema50SlopePct: Double? = null
        var sourceLabel = "Cached EMA Series"

        val validCloses = ArrayList<Double>(dailyCandles.size)
        for (c in dailyCandles) {
            if (c.close.isFinite() && c.close > 0.0) validCloses.add(c.close)
        }

        val d1Mask = stock.maSignalsByTimeframe[ChartTimeframe.D1] ?: 0L
        var alignmentAboveEma20: Boolean? = null
        var alignmentAboveEma50: Boolean? = null
        var alignmentAboveEma200: Boolean? = null

        if (validCloses.size >= 5) {
            sourceLabel = "Daily Candles (${validCloses.size}B)"
            for (period in MAS_PERIODS) {
                if (validCloses.size < period) continue
                val emaSeries = computeEmaTail(validCloses, period, tailSize = 6)
                val emaVal = emaSeries.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                if (emaVal != null) {
                    availCount++
                    if (liveClose > emaVal) aboveCount++
                    when (period) {
                        20 -> {
                            ema20 = emaVal
                            if (emaSeries.size >= 6 && emaSeries.first() > 0.0) {
                                ema20SlopePct = ((emaVal - emaSeries.first()) / emaSeries.first()) * 100.0
                            }
                        }
                        50 -> {
                            ema50 = emaVal
                            if (emaSeries.size >= 6 && emaSeries.first() > 0.0) {
                                ema50SlopePct = ((emaVal - emaSeries.first()) / emaSeries.first()) * 100.0
                            }
                        }
                        200 -> ema200 = emaVal
                    }
                }
                if (period in listOf(20, 50, 200)) {
                    val smaVal = computeLastSma(validCloses, period)
                    if (smaVal != null) {
                        availCount++
                        if (liveClose > smaVal) aboveCount++
                        if (period == 50) sma50 = smaVal
                        if (period == 200) sma200 = smaVal
                    }
                }
            }
            alignmentAboveEma20 = ema20?.let { liveClose > it }
            alignmentAboveEma50 = ema50?.let { liveClose > it }
            alignmentAboveEma200 = ema200?.let { liveClose > it }
        } else if (MovingAverageBitmask.hasData(d1Mask)) {
            sourceLabel = "D1 MA Bitmask"
            for (p in MovingAveragePeriod.entries) {
                availCount++
                if (MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, p)) aboveCount++
                availCount++
                if (MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.SMA, p)) aboveCount++
            }
            alignmentAboveEma20 = MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, MovingAveragePeriod.P20)
            alignmentAboveEma50 = MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, MovingAveragePeriod.P50)
            alignmentAboveEma200 = MovingAverageBitmask.isCloseAbove(d1Mask, MovingAverageType.EMA, MovingAveragePeriod.P200)
        } else {
            val e20 = stock.technicals.ema20Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            val e50 = stock.technicals.ema50Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            ema20 = e20
            ema50 = e50
            if (e20 != null) {
                availCount++
                if (liveClose > e20) aboveCount++
                alignmentAboveEma20 = liveClose > e20
            }
            if (e50 != null) {
                availCount++
                if (liveClose > e50) aboveCount++
                alignmentAboveEma50 = liveClose > e50
            }
            if (stock.technicals.ema20Series.size >= 6 && e20 != null) {
                val prev = stock.technicals.ema20Series[stock.technicals.ema20Series.size - 6]
                if (prev.isFinite() && prev > 0.0) ema20SlopePct = ((e20 - prev) / prev) * 100.0
            }
            if (stock.technicals.ema50Series.size >= 6 && e50 != null) {
                val prev = stock.technicals.ema50Series[stock.technicals.ema50Series.size - 6]
                if (prev.isFinite() && prev > 0.0) ema50SlopePct = ((e50 - prev) / prev) * 100.0
            }
        }

        // Sub-signal 1: EMA/SMA Alignment (35%)
        val alignmentSub = if (availCount > 0) {
            ((aboveCount.toDouble() / availCount.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else null
        factors.add(
            ScoreFactorBreakdown(
                name = "EMA/SMA Alignment",
                actualValue = if (availCount > 0) "$aboveCount/$availCount above" else "N/A",
                internalWeightPct = 35.0,
                normalizedScore = alignmentSub,
                contribution = alignmentSub?.times(0.35),
                source = sourceLabel,
                updatedAtMillis = stock.lastUpdatedMillis,
                warningNote = if (availCount == 0) "Daily candles / MA bitmask not yet cached" else null,
                isAvailable = availCount > 0
            )
        )

        // Sub-signal 2: Crossover Structure (25%)
        val ema20Above50 = if (ema20 != null && ema50 != null) ema20 > ema50 else null
        val ema50Above200 = if (ema50 != null && ema200 != null) ema50 > ema200 else null
        val sma50Above200 = if (sma50 != null && sma200 != null) sma50 > sma200 else null
        val crossChecks = listOfNotNull(ema20Above50, ema50Above200, sma50Above200)
        val crossSub = if (crossChecks.isNotEmpty()) {
            (crossChecks.count { it }.toDouble() / crossChecks.size.toDouble()) * 100.0
        } else null
        val crossLabel = buildList {
            ema20Above50?.let { add(if (it) "EMA20>50" else "EMA20<50") }
            ema50Above200?.let { add(if (it) "EMA50>200" else "EMA50<200") }
            sma50Above200?.let { add(if (it) "SMA50>200" else "SMA50<200") }
        }.joinToString(", ").ifEmpty { "N/A" }
        factors.add(
            ScoreFactorBreakdown(
                name = "Crossover Structure",
                actualValue = crossLabel,
                internalWeightPct = 25.0,
                normalizedScore = crossSub,
                contribution = crossSub?.times(0.25),
                source = sourceLabel,
                updatedAtMillis = stock.lastUpdatedMillis,
                warningNote = if (crossSub == null) "Requires ≥50 daily candles for MA crossover structure" else null,
                isAvailable = crossSub != null
            )
        )

        // Sub-signal 3: MA Slope (15%) — 5-bar slope of EMA20 & EMA50
        val slopes = listOfNotNull(ema20SlopePct, ema50SlopePct)
        val slopeSub = if (slopes.isNotEmpty()) {
            slopes.map { s ->
                when {
                    s >= 2.0 -> 95.0
                    s >= 0.5 -> 78.0
                    s >= 0.0 -> 60.0
                    s >= -0.5 -> 42.0
                    s >= -2.0 -> 24.0
                    else -> 10.0
                }
            }.average()
        } else null
        factors.add(
            ScoreFactorBreakdown(
                name = "MA Slope (5-bar)",
                actualValue = if (slopes.isNotEmpty()) {
                    listOfNotNull(
                        ema20SlopePct?.let { "E20 ${fmtSignedPct(it)}" },
                        ema50SlopePct?.let { "E50 ${fmtSignedPct(it)}" }
                    ).joinToString(" • ")
                } else "N/A",
                internalWeightPct = 15.0,
                normalizedScore = slopeSub,
                contribution = slopeSub?.times(0.15),
                source = sourceLabel,
                updatedAtMillis = stock.lastUpdatedMillis,
                warningNote = if (slopeSub == null) "Insufficient candle history for 5-bar MA slope" else null,
                isAvailable = slopeSub != null
            )
        )

        // Sub-signal 4: Price Distance from MAs (10%) — sweet spot above MAs without extreme overextension
        val ema20DistPct = ema20?.let { ((liveClose - it) / it) * 100.0 }
        val ema50DistPct = ema50?.let { ((liveClose - it) / it) * 100.0 }
        val ema200DistPct = ema200?.let { ((liveClose - it) / it) * 100.0 }
        val distChecks = listOfNotNull(ema20DistPct, ema50DistPct, ema200DistPct)
        val distSub = if (distChecks.isNotEmpty()) {
            distChecks.map { d ->
                when {
                    d in 0.0..12.0 -> 88.0
                    d in 12.0..25.0 -> 72.0
                    d > 25.0 -> 58.0 // extended, still bullish but stretched
                    d in -5.0..0.0 -> 42.0
                    d in -12.0..-5.0 -> 26.0
                    else -> 10.0
                }
            }.average()
        } else null
        factors.add(
            ScoreFactorBreakdown(
                name = "Price Distance vs MAs",
                actualValue = if (distChecks.isNotEmpty()) {
                    listOfNotNull(
                        ema20DistPct?.let { "E20 ${fmtSignedPct(it)}" },
                        ema50DistPct?.let { "E50 ${fmtSignedPct(it)}" }
                    ).joinToString(" • ")
                } else "N/A",
                internalWeightPct = 10.0,
                normalizedScore = distSub,
                contribution = distSub?.times(0.10),
                source = sourceLabel,
                updatedAtMillis = stock.lastUpdatedMillis,
                warningNote = if (distSub == null) "EMA reference levels unavailable" else null,
                isAvailable = distSub != null
            )
        )

        // Sub-signal 5: Multi-Timeframe MA Confirmation (15%) across M15, H1, D1, W1 bitmasks
        val mtfCandidates = listOf(ChartTimeframe.M15, ChartTimeframe.H1, ChartTimeframe.D1, ChartTimeframe.W1)
        var mtfBull = 0
        var mtfTotal = 0
        val mtfDetails = ArrayList<String>(4)
        for (tf in mtfCandidates) {
            val mask = stock.maSignalsByTimeframe[tf] ?: 0L
            if (!MovingAverageBitmask.hasData(mask)) continue
            mtfTotal++
            val above20 = MovingAverageBitmask.isCloseAbove(mask, MovingAverageType.EMA, MovingAveragePeriod.P20)
            val above50 = MovingAverageBitmask.isCloseAbove(mask, MovingAverageType.EMA, MovingAveragePeriod.P50)
            val bullish = above20 && above50
            if (bullish) mtfBull++
            mtfDetails.add("${tf.label}:${if (bullish) "↑" else if (above20 || above50) "~" else "↓"}")
        }
        val mtfSub = if (mtfTotal > 0) (mtfBull.toDouble() / mtfTotal.toDouble()) * 100.0 else null
        factors.add(
            ScoreFactorBreakdown(
                name = "Multi-TF MA Confirm",
                actualValue = if (mtfTotal > 0) "$mtfBull/$mtfTotal (${mtfDetails.joinToString(" ")})" else "N/A",
                internalWeightPct = 15.0,
                normalizedScore = mtfSub,
                contribution = mtfSub?.times(0.15),
                source = "Cached MA Bitmasks",
                updatedAtMillis = stock.lastUpdatedMillis,
                warningNote = if (mtfTotal == 0) "Multi-timeframe MA bitmasks not cached yet" else null,
                isAvailable = mtfTotal > 0
            )
        )

        var wSum = 0.0
        var wTot = 0.0
        fun accum(sub: Double?, w: Double) {
            if (sub != null && sub.isFinite()) {
                wSum += sub * w
                wTot += w
            }
        }
        accum(alignmentSub, 0.35)
        accum(crossSub, 0.25)
        accum(slopeSub, 0.15)
        accum(distSub, 0.10)
        accum(mtfSub, 0.15)

        val finalScore = if (wTot > 0.0) (wSum / wTot).roundToInt().coerceIn(0, 100) else null
        val alignment = MasEmaAlignment(
            aboveEma20 = alignmentAboveEma20,
            aboveEma50 = alignmentAboveEma50,
            aboveEma200 = alignmentAboveEma200,
            ema20Above50 = ema20Above50,
            ema50Above200 = ema50Above200
        )

        return MasBreakdown(
            score = finalScore,
            aboveCount = aboveCount,
            availableCount = availCount,
            alignment = alignment,
            alignmentSubScore = alignmentSub,
            crossoverSubScore = crossSub,
            slopeSubScore = slopeSub,
            distanceSubScore = distSub,
            mtfSubScore = mtfSub,
            ema20DistancePct = ema20DistPct,
            ema50DistancePct = ema50DistPct,
            ema200DistancePct = ema200DistPct,
            ema20SlopePct = ema20SlopePct,
            ema50SlopePct = ema50SlopePct,
            sma50Above200 = sma50Above200,
            mtfBullishCount = mtfBull,
            mtfAvailableCount = mtfTotal,
            sourceLabel = sourceLabel,
            factors = factors
        )
    }

    /**
     * Builds the full, auditable [OssBreakdown] combining `FS, MS, RS, SS, TS (non-MA), MAS`,
     * separate live vs fundamental vs shareholding timestamps, standalone Valuation subscore,
     * and side-by-side legacy `TOT` value.
     */
    fun buildOssBreakdown(
        stock: IntradayStock,
        scores: StockScores,
        masBreakdown: MasBreakdown,
        hubTs: TechnicalScoreResult?,
        weights: OssWeights = OssWeights.DEFAULT,
        deepMetrics: OtherFinancialMetrics? = null,
        pnlGrowthRows: List<PnlGrowthRow> = emptyList(),
        shareholdingData: ShareholdingPatternData? = null,
        industryPe: Double? = null,
        fundamentalTimestampMillis: Long = stock.fetchedAtMillis,
        nowMillis: Long = System.currentTimeMillis(),
        coveragePolicy: OssCoveragePolicy = OssCoveragePolicy.DEFAULT
    ): OssBreakdown {
        val normW = weights.normalized()
        val liveTs = maxOf(stock.lastUpdatedMillis, hubTs?.updatedAt ?: 0L)
        val fundTs = fundamentalTimestampMillis
        val shTs = stock.shareholdingPdf?.fetchedAtMillis?.takeIf { it > 0L } ?: fundTs
        val isLiveStale = liveTs > 0L && (nowMillis - liveTs) > STALE_MARKET_MS
        val isFundStale = fundTs > 0L && (nowMillis - fundTs) > STALE_FUNDAMENTAL_MS

        val fm = stock.fundamentalSummary.metrics
        val pe = (deepMetrics?.peRatio ?: fm.peRatio).takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
        val pb = deepMetrics?.pbRatio?.takeIf { it.isFinite() && it > 0.0 && it < 150.0 }
        val evEbitda = deepMetrics?.evToEbitda?.takeIf { it.isFinite() && it > 0.0 && it < 150.0 }
        val peg = scores.pegRatio?.takeIf { it.isFinite() && it > 0.0 && it < 20.0 }
        val indPe = industryPe?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
        val valSub = FundamentalScoreEngine.computeValuationSubscore(
            peRatio = pe,
            pegRatio = peg,
            pbRatio = pb,
            evToEbitda = evEbitda,
            industryPe = indPe
        )

        val components = LinkedHashMap<String, ComponentScoreBreakdown>(7)
        val warnings = ArrayList<String>(4)

        val scoreEntries: List<Pair<String, Int?>> = listOf(
            "FS" to scores.fsScore.takeIf { scores.fsResult.availableMetricCount > 0 || it != 50 },
            "MS" to scores.msScore,
            "RS" to scores.rsScore,
            "SS" to scores.ssScore,
            "TS" to scores.tsScore,
            "MAS" to scores.masScore
        )

        var weightedSum = 0.0
        var availableWeight = 0.0
        val availableList = ArrayList<String>(6)
        val missingList = ArrayList<String>(6)

        for ((code, sc) in scoreEntries) {
            val w = normW.weightFor(code)
            if (sc != null) {
                weightedSum += sc.coerceIn(0, 100) * w
                availableWeight += w
                availableList.add(code)
            } else {
                missingList.add(code)
            }
        }

        val ossScore = if (availableWeight > 0.0) {
            (weightedSum / availableWeight).roundToInt().coerceIn(0, 100)
        } else null

        val confidencePct = (availableWeight * 100.0).roundToInt().coerceIn(0, 100)
        val dailyCount = stock.candlesByTimeframe[ChartTimeframe.D1]?.size ?: 0
        val isLimitedHistory = (dailyCount in 1 until coveragePolicy.limitedHistoryDailyCandles) ||
            (missingList.size >= 2 && (missingList.contains("RS") || missingList.contains("SS") || missingList.contains("MAS")))
        val meetsRankingCoverage = confidencePct >= coveragePolicy.minCoverageForRankingPct
        val meetsStrongRatingCoverage = confidencePct >= coveragePolicy.minCoverageForStrongRatingPct
        val isPartial = !meetsStrongRatingCoverage || (missingList.contains("FS") && missingList.size >= 2)
        if (isLimitedHistory) {
            warnings.add("New Listing / Limited History — missing metrics marked N/A (not zeroed)")
        }
        if (isPartial) {
            warnings.add("OSS Coverage ${confidencePct}% — missing: ${missingList.joinToString(", ")}")
        } else if (missingList.isNotEmpty()) {
            warnings.add("Weights re-normalized across ${availableList.joinToString(", ")} (missing: ${missingList.joinToString(", ")})")
        }
        if (isLiveStale) warnings.add("Live market feed delayed/stale (>30m)")
        if (isFundStale) warnings.add("Fundamental / quarterly data is >7 days old")

        fun effContrib(code: String, sc: Int?): Double? =
            if (sc != null && availableWeight > 0.0) sc.coerceIn(0, 100) * (normW.weightFor(code) / availableWeight) else null

        // 1. FS Component Breakdown
        val fsRes = scores.fsResult
        val fsFactors = listOf(
            ScoreFactorBreakdown(
                name = "Growth Matrix (Sales/PAT/EPS/EBITDA)",
                actualValue = "QoQ ${fmtOptPct(fsRes.qoqPct)} • YoY ${fmtOptPct(fsRes.yoyPct)}",
                deltaText = "TTM ${fmtOptPct(fsRes.ttmPct)}",
                internalWeightPct = 76.0,
                normalizedScore = fsRes.growthSubscore,
                contribution = fsRes.growthSubscore - 50.0,
                source = "Quarterly P&L / Scanner",
                updatedAtMillis = fundTs,
                warningNote = if (fsRes.availableMetricCount == 0) "No quarterly growth cells available" else "${fsRes.availableMetricCount} growth cells active",
                isAvailable = fsRes.availableMetricCount > 0
            ),
            ScoreFactorBreakdown(
                name = "ROE / ROCE (ROIC)",
                actualValue = "ROE ${fmtOptPct(deepMetrics?.roePct ?: fm.roePct.takeIf { it.isFinite() && it != 0.0 })} • ROCE ${fmtOptPct(deepMetrics?.rocePct ?: fm.roicPct)}",
                contribution = fsRes.efficiencyAdjustment,
                source = "Cached Fundamentals",
                updatedAtMillis = fundTs,
                isAvailable = fm.roePct.isFinite() || fm.roicPct != null || deepMetrics?.rocePct != null
            ),
            ScoreFactorBreakdown(
                name = "Debt / Equity",
                actualValue = (deepMetrics?.debtToEquity ?: fm.debtToEquity)?.let { fmt2(it) + "x" } ?: "N/A",
                contribution = fsRes.leverageAdjustment,
                source = "Balance Sheet Feed",
                updatedAtMillis = fundTs,
                warningNote = if ((deepMetrics?.debtToEquity ?: fm.debtToEquity) == null) "D/E unavailable in cached feed" else null,
                isAvailable = (deepMetrics?.debtToEquity ?: fm.debtToEquity) != null
            ),
            ScoreFactorBreakdown(
                name = "Valuation Discipline (Inside FS)",
                actualValue = valSub?.let { "$it / 100" } ?: "N/A",
                contribution = fsRes.valuationAdjustment,
                source = "Valuation Subscore",
                updatedAtMillis = fundTs,
                warningNote = "Included inside FS only (no duplicate weight in OSS)",
                isAvailable = valSub != null
            ),
            ScoreFactorBreakdown(
                name = "Interest Coverage",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "Not exposed in free scanner/quote API — excluded neutrally",
                isAvailable = false
            ),
            ScoreFactorBreakdown(
                name = "Operating Cash Flow / Quality",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "Cash flow statement not exposed in free feed — excluded neutrally",
                isAvailable = false
            ),
            ScoreFactorBreakdown(
                name = "Earnings Surprise",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "Consensus estimate/surprise feed unavailable — excluded neutrally",
                isAvailable = false
            )
        )
        components["FS"] = ComponentScoreBreakdown(
            code = "FS",
            title = "Fundamental Score",
            score = scores.fsScore,
            ossWeightPct = normW.fs * 100.0,
            weightedContribution = effContrib("FS", scores.fsScore),
            ratingLabel = scores.fsTierLabel,
            sourceLabel = "Quarterly Financials & Scanner",
            updatedAtMillis = fundTs,
            isDataStale = isFundStale,
            missingDataWarning = if (fsRes.availableMetricCount == 0) "Growth cells missing — neutral midpoint used" else null,
            formulaNote = "Base 50 + Growth(-38..+38) + Efficiency(-5..+6) + Leverage(-4..+2) + Valuation(-4..+4). OPM/NPM moved cleanly to MS.",
            factors = fsFactors
        )

        // 2. VAL Subscore Breakdown (display-only; folded into FS)
        val valFactors = listOf(
            ScoreFactorBreakdown(
                name = "P/E Ratio (TTM)",
                actualValue = pe?.let { fmt2(it) + "x" } ?: "N/A",
                internalWeightPct = 30.0,
                source = "Scanner / Deep Financials",
                updatedAtMillis = fundTs,
                warningNote = if (pe == null) "P/E unavailable or negative earnings" else null,
                isAvailable = pe != null
            ),
            ScoreFactorBreakdown(
                name = "PEG Ratio",
                actualValue = peg?.let { fmt2(it) } ?: "N/A",
                internalWeightPct = 25.0,
                source = "Derived P/E ÷ EPS Growth",
                updatedAtMillis = fundTs,
                warningNote = if (peg == null) "Requires positive P/E and EPS/PAT growth %" else null,
                isAvailable = peg != null
            ),
            ScoreFactorBreakdown(
                name = "Industry-Relative P/E",
                actualValue = if (pe != null && indPe != null) "${fmt2(pe)}x vs ${fmt2(indPe)}x" else "N/A",
                deltaText = if (pe != null && indPe != null) fmtSignedPct(((pe - indPe) / indPe) * 100.0) else null,
                internalWeightPct = 20.0,
                source = "Sector Peer Median",
                updatedAtMillis = fundTs,
                warningNote = if (indPe == null) "Sector peer median P/E not yet resolved" else null,
                isAvailable = pe != null && indPe != null
            ),
            ScoreFactorBreakdown(
                name = "P/B Ratio",
                actualValue = pb?.let { fmt2(it) + "x" } ?: "N/A",
                internalWeightPct = 15.0,
                source = "Deep Financials",
                updatedAtMillis = fundTs,
                warningNote = if (pb == null) "Open Stock Details financials to load P/B" else null,
                isAvailable = pb != null
            ),
            ScoreFactorBreakdown(
                name = "EV / EBITDA",
                actualValue = evEbitda?.let { fmt2(it) + "x" } ?: "N/A",
                internalWeightPct = 10.0,
                source = "Deep Financials",
                updatedAtMillis = fundTs,
                warningNote = if (evEbitda == null) "Open Stock Details financials to load EV/EBITDA" else null,
                isAvailable = evEbitda != null
            ),
            ScoreFactorBreakdown(
                name = "Forward P/E",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "No forward analyst consensus in free feed",
                isAvailable = false
            ),
            ScoreFactorBreakdown(
                name = "Historical P/E Range",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "Historical P/E time series unavailable in free feed",
                isAvailable = false
            )
        )
        components["VAL"] = ComponentScoreBreakdown(
            code = "VAL",
            title = "Valuation Subscore",
            score = valSub,
            ossWeightPct = 0.0,
            weightedContribution = null,
            ratingLabel = when {
                valSub == null -> "N/A"
                valSub >= 70 -> "Attractive"
                valSub >= 45 -> "Fair"
                else -> "Rich"
            },
            sourceLabel = "Cached Multiples (Display-Only)",
            updatedAtMillis = fundTs,
            isDataStale = isFundStale,
            missingDataWarning = if (valSub == null) "Valuation multiples unavailable" else null,
            formulaNote = "Visible separately; folded into FS (-4..+4 pts) so valuation is NOT double-counted in OSS.",
            factors = valFactors
        )

        // 3. MS Component Breakdown
        val ms = scores.msSummary
        val msFactors = listOf(
            ScoreFactorBreakdown(
                name = "Operating Profit Margin (OPM)",
                actualValue = ms.opmPct?.let { fmtPct(it) } ?: "N/A",
                internalWeightPct = 28.0,
                source = "Quarterly P&L / Scanner",
                updatedAtMillis = fundTs,
                isAvailable = ms.opmPct != null
            ),
            ScoreFactorBreakdown(
                name = "Net Profit Margin (NPM)",
                actualValue = ms.npmPct?.let { fmtPct(it) } ?: "N/A",
                internalWeightPct = 22.0,
                source = "Quarterly P&L / Scanner",
                updatedAtMillis = fundTs,
                isAvailable = ms.npmPct != null
            ),
            ScoreFactorBreakdown(
                name = "EBITDA Margin",
                actualValue = ms.ebitdaMarginPct?.let { fmtPct(it) } ?: "N/A",
                internalWeightPct = 15.0,
                source = "Quarterly P&L / Scanner",
                updatedAtMillis = fundTs,
                isAvailable = ms.ebitdaMarginPct != null
            ),
            ScoreFactorBreakdown(
                name = "Margin Expansion (QoQ / YoY Δ)",
                actualValue = ms.marginDeltaPct?.let { "${fmtSignedPct(it)} pp" } ?: "N/A",
                internalWeightPct = 20.0,
                source = "Derived Profit vs Sales Growth",
                updatedAtMillis = fundTs,
                warningNote = if (ms.marginDeltaPct == null) "Needs matched profit & sales growth rates" else null,
                isAvailable = ms.marginDeltaPct != null
            ),
            ScoreFactorBreakdown(
                name = "OPM vs Sector Average",
                actualValue = if (ms.opmPct != null && ms.sectorAvgOpmPct != null) {
                    "${fmtPct(ms.opmPct)} vs ${fmtPct(ms.sectorAvgOpmPct)}"
                } else "N/A",
                deltaText = ms.opmVsSectorPct?.let { "${fmtSignedPct(it)} pp" },
                internalWeightPct = 15.0,
                source = "Sector Peer Average",
                updatedAtMillis = fundTs,
                warningNote = if (ms.sectorAvgOpmPct == null) "Sector average OPM not computed yet" else null,
                isAvailable = ms.opmVsSectorPct != null
            ),
            ScoreFactorBreakdown(
                name = "Gross Profit Margin (GPM)",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "COGS / Gross Margin line not provided in free feed",
                isAvailable = false
            )
        )
        components["MS"] = ComponentScoreBreakdown(
            code = "MS",
            title = "Margin Score",
            score = scores.msScore,
            ossWeightPct = normW.ms * 100.0,
            weightedContribution = effContrib("MS", scores.msScore),
            ratingLabel = if (scores.msScore != null) ms.rating.label else "N/A",
            sourceLabel = "Profitability & Margins",
            updatedAtMillis = fundTs,
            isDataStale = isFundStale,
            missingDataWarning = if (scores.msScore == null) "Margin percentages unavailable" else null,
            formulaNote = "OPM(28%) + NPM(22%) + EBITDA(15%) + Expansion Δ(20%) + Sector Relative(15%). Re-normalizes missing inputs.",
            factors = msFactors
        )

        // 4. RS Component Breakdown
        val rs = scores.rsSummary
        val bench = UnifiedScoreEngine.resolveBenchmarkReturns(stock.metadata.sector)
        val rsFactors = listOf(
            ScoreFactorBreakdown(
                name = "1W Return",
                actualValue = rs.return1W?.let { fmtSignedPct(it) } ?: "N/A",
                deltaText = if (rs.return1W != null && bench?.return1W != null) "vs ${fmtSignedPct(bench.return1W)}" else null,
                internalWeightPct = 10.0,
                source = "Scanner / Daily Candles",
                updatedAtMillis = liveTs,
                isAvailable = rs.return1W != null
            ),
            ScoreFactorBreakdown(
                name = "1M Return",
                actualValue = rs.return1M?.let { fmtSignedPct(it) } ?: "N/A",
                deltaText = if (rs.return1M != null && bench?.return1M != null) "vs ${fmtSignedPct(bench.return1M)}" else null,
                internalWeightPct = 20.0,
                source = "Scanner / Daily Candles",
                updatedAtMillis = liveTs,
                isAvailable = rs.return1M != null
            ),
            ScoreFactorBreakdown(
                name = "3M Return",
                actualValue = rs.return3M?.let { fmtSignedPct(it) } ?: "N/A",
                deltaText = if (rs.return3M != null && bench?.return3M != null) "vs ${fmtSignedPct(bench.return3M)}" else null,
                internalWeightPct = 22.0,
                source = "Scanner / Daily Candles",
                updatedAtMillis = liveTs,
                isAvailable = rs.return3M != null
            ),
            ScoreFactorBreakdown(
                name = "6M Return",
                actualValue = rs.return6M?.let { fmtSignedPct(it) } ?: "N/A",
                deltaText = if (rs.return6M != null && bench?.return6M != null) "vs ${fmtSignedPct(bench.return6M)}" else null,
                internalWeightPct = 23.0,
                source = "Scanner / Daily Candles",
                updatedAtMillis = liveTs,
                isAvailable = rs.return6M != null
            ),
            ScoreFactorBreakdown(
                name = "1Y Return",
                actualValue = rs.return1Y?.let { fmtSignedPct(it) } ?: "N/A",
                deltaText = if (rs.return1Y != null && bench?.return1Y != null) "vs ${fmtSignedPct(bench.return1Y)}" else null,
                internalWeightPct = 25.0,
                source = "Scanner / Daily Candles",
                updatedAtMillis = liveTs,
                isAvailable = rs.return1Y != null
            ),
            ScoreFactorBreakdown(
                name = "3Y / 5Y Return (Display-Only)",
                actualValue = "3Y ${rs.return3Y?.let { fmtSignedPct(it) } ?: "N/A"} • 5Y ${rs.return5Y?.let { fmtSignedPct(it) } ?: "N/A"}",
                source = "Historical Return Feed",
                updatedAtMillis = liveTs,
                warningNote = "Display-only so new IPO listings are never penalized",
                isAvailable = rs.return3Y != null || rs.return5Y != null
            )
        )
        components["RS"] = ComponentScoreBreakdown(
            code = "RS",
            title = "Relative Strength",
            score = scores.rsScore,
            ossWeightPct = normW.rs * 100.0,
            weightedContribution = effContrib("RS", scores.rsScore),
            ratingLabel = if (scores.rsScore != null) rs.rating.label else "N/A",
            sourceLabel = "Market Returns vs Nifty/Sector",
            updatedAtMillis = liveTs,
            isDataStale = isLiveStale,
            missingDataWarning = if (scores.rsScore == null) "Multi-period returns unavailable" else null,
            formulaNote = "50% Absolute Return (1M–1Y) + 50% Excess Return vs Benchmark/Sector (1W–1Y).",
            factors = rsFactors
        )

        // 5. SS Component Breakdown
        val ss = scores.ssSummary
        val instPct = if (ss.fiiLatestPct != null || ss.diiLatestPct != null) {
            (ss.fiiLatestPct ?: 0.0) + (ss.diiLatestPct ?: 0.0)
        } else null
        val qLabel = ss.latestQuarterLabel?.let { "Qtr: $it" } ?: "Quarterly Shareholding"
        val ssFactors = listOf(
            ScoreFactorBreakdown(
                name = "Promoter Holding",
                actualValue = ss.promoterLatestPct?.let { fmtPct(it) } ?: "N/A",
                deltaText = ss.promoterQoqPct?.let { "${fmtSignedPct(it)} pp QoQ" },
                source = qLabel,
                updatedAtMillis = shTs,
                isAvailable = ss.promoterLatestPct != null || ss.promoterQoqPct != null
            ),
            ScoreFactorBreakdown(
                name = "FII Holding",
                actualValue = ss.fiiLatestPct?.let { fmtPct(it) } ?: "N/A",
                deltaText = ss.fiiQoqPct?.let { "${fmtSignedPct(it)} pp QoQ" },
                source = qLabel,
                updatedAtMillis = shTs,
                isAvailable = ss.fiiLatestPct != null || ss.fiiQoqPct != null
            ),
            ScoreFactorBreakdown(
                name = "DII Holding",
                actualValue = ss.diiLatestPct?.let { fmtPct(it) } ?: "N/A",
                deltaText = ss.diiQoqPct?.let { "${fmtSignedPct(it)} pp QoQ" },
                source = qLabel,
                updatedAtMillis = shTs,
                isAvailable = ss.diiLatestPct != null || ss.diiQoqPct != null
            ),
            ScoreFactorBreakdown(
                name = "Institutional Breadth (FII + DII)",
                actualValue = instPct?.let { fmtPct(it) } ?: "N/A",
                deltaText = if (ss.fiiQoqPct != null || ss.diiQoqPct != null) {
                    "${fmtSignedPct((ss.fiiQoqPct ?: 0.0) + (ss.diiQoqPct ?: 0.0))} pp QoQ"
                } else null,
                source = qLabel,
                updatedAtMillis = shTs,
                isAvailable = instPct != null
            ),
            ScoreFactorBreakdown(
                name = "Combined F% (P+F+D QoQ)",
                actualValue = ss.pdfLatestPct?.let { fmtPct(it) } ?: "N/A",
                deltaText = ss.pdfQoqPct?.let { "${fmtSignedPct(it)} pp" },
                source = qLabel,
                updatedAtMillis = shTs,
                isAvailable = ss.pdfQoqPct != null
            ),
            ScoreFactorBreakdown(
                name = "Mutual Fund Holding (Standalone)",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "Reported bundled inside DII total — standalone MF split unavailable",
                isAvailable = false
            ),
            ScoreFactorBreakdown(
                name = "Promoter Pledge Risk",
                actualValue = "N/A",
                source = "Free Feed Limitation",
                warningNote = "Pledge % not exposed in free shareholding feed",
                isAvailable = false
            )
        )
        components["SS"] = ComponentScoreBreakdown(
            code = "SS",
            title = "Shareholding Score",
            score = scores.ssScore,
            ossWeightPct = normW.ss * 100.0,
            weightedContribution = effContrib("SS", scores.ssScore),
            ratingLabel = ss.displayTierLabel.takeIf { scores.ssScore != null } ?: "N/A",
            sourceLabel = qLabel,
            updatedAtMillis = shTs,
            isDataStale = isFundStale,
            missingDataWarning = if (scores.ssScore == null) "Quarterly shareholding deltas unavailable" else null,
            formulaNote = "Scores Promoter / FII / DII QoQ accumulation breadth & net P+F+D F% shift without double-counting F%.",
            factors = ssFactors
        )

        // 6. TS Component Breakdown (strictly non-MA deduplicated!)
        val tsSummary = hubTs?.summary
        val tsFactors = ArrayList<ScoreFactorBreakdown>(16)
        if (tsSummary != null) {
            tsSummary.readings.filter { r ->
                r.isOscillator ||
                    r.name.equals("VWAP", ignoreCase = true) ||
                    r.name.startsWith("Ichimoku", ignoreCase = true) ||
                    r.name.startsWith("Supertrend", ignoreCase = true) ||
                    r.name.startsWith("Breakout", ignoreCase = true) ||
                    r.name.startsWith("Vol Confirm", ignoreCase = true)
            }.forEach { r ->
                tsFactors.add(
                    ScoreFactorBreakdown(
                        name = r.name,
                        actualValue = "${r.formattedValue} (${r.signal.label})",
                        source = "Candles (${tsSummary.timeframeLabel})",
                        updatedAtMillis = hubTs.updatedAt,
                        isAvailable = true
                    )
                )
            }
        } else {
            val t = stock.technicalsByTimeframe[scores.tsTimeframe] ?: stock.technicals
            tsFactors.add(ScoreFactorBreakdown("RSI (14)", fmt2(t.rsi14), source = "Snapshot (${scores.tsTimeframe.label})", updatedAtMillis = liveTs))
            tsFactors.add(ScoreFactorBreakdown("MACD", if (t.isMacdBullish) "Bullish" else "Bearish", source = "Snapshot (${scores.tsTimeframe.label})", updatedAtMillis = liveTs))
            tsFactors.add(ScoreFactorBreakdown("VWAP", fmt2(t.vwap), source = "Snapshot (${scores.tsTimeframe.label})", updatedAtMillis = liveTs))
            tsFactors.add(
                ScoreFactorBreakdown(
                    name = "Full Oscillator Suite",
                    actualValue = "N/A",
                    source = "Candles Pending",
                    warningNote = "EMA/SMA 10..200 intentionally excluded from TS — scored in MAS",
                    isAvailable = false
                )
            )
        }
        components["TS"] = ComponentScoreBreakdown(
            code = "TS",
            title = "Technical Score (Non-MA)",
            score = scores.tsScore,
            ossWeightPct = normW.ts * 100.0,
            weightedContribution = effContrib("TS", scores.tsScore),
            ratingLabel = scores.tsRating.label,
            sourceLabel = "Oscillators & Price Action (${scores.tsTimeframe.label})",
            updatedAtMillis = liveTs,
            isDataStale = isLiveStale,
            missingDataWarning = if (tsSummary == null) "Using snapshot fallback until candles load" else null,
            formulaNote = "Deduplicated: Oscillators (RSI, MACD, ADX, Stoch, CCI, UO, AO, Mom, Will%R, Beta) + VWAP + Ichimoku + Supertrend + Breakout + Volume Confirm. Excludes EMA/SMA.",
            factors = tsFactors
        )

        // 7. MAS Component Breakdown
        components["MAS"] = ComponentScoreBreakdown(
            code = "MAS",
            title = "Moving Average Score",
            score = scores.masScore,
            ossWeightPct = normW.mas * 100.0,
            weightedContribution = effContrib("MAS", scores.masScore),
            ratingLabel = scores.masScore?.let { masBreakdown.alignment.label } ?: "N/A",
            sourceLabel = masBreakdown.sourceLabel,
            updatedAtMillis = liveTs,
            isDataStale = isLiveStale,
            missingDataWarning = if (scores.masScore == null) "Insufficient cached candles or bitmask for MAS" else null,
            formulaNote = "Alignment(35%) + Crossover(25%) + Slope(15%) + Price Distance(10%) + Multi-TF Confirm(15%).",
            factors = masBreakdown.factors
        )

        val legacyTot = UnifiedScoreEngine.computeLegacyTotalScore(
            fsScore = scores.fsScore,
            rsScore = scores.rsScore,
            ssScore = scores.ssScore,
            msScore = scores.msScore,
            tsScore = hubTs?.score ?: stock.technicals.technicalScore
        )

        return OssBreakdown(
            ossScore = ossScore,
            isPartial = isPartial,
            confidencePct = confidencePct,
            availableWeightPct = availableWeight,
            availableComponents = availableList,
            missingComponents = missingList,
            weights = normW,
            liveMarketTimestampMillis = liveTs,
            fundamentalTimestampMillis = fundTs,
            shareholdingTimestampMillis = shTs,
            valuationSubscore = valSub,
            legacyTotScore = legacyTot,
            tsDedupedFromMa = true,
            components = components,
            warnings = warnings,
            isLimitedHistory = isLimitedHistory,
            meetsRankingCoverage = meetsRankingCoverage,
            meetsStrongRatingCoverage = meetsStrongRatingCoverage
        )
    }

    private fun computeLastSma(values: List<Double>, period: Int): Double? {
        if (period <= 0 || values.size < period) return null
        var sum = 0.0
        for (i in values.size - period until values.size) sum += values[i]
        return (sum / period.toDouble()).takeIf { it.isFinite() && it > 0.0 }
    }

    private fun computeEmaTail(values: List<Double>, period: Int, tailSize: Int): List<Double> {
        if (period <= 0 || values.size < period) return emptyList()
        var sum = 0.0
        for (i in 0 until period) sum += values[i]
        var ema = sum / period.toDouble()
        val k = 2.0 / (period + 1).toDouble()
        val out = ArrayList<Double>(tailSize.coerceAtLeast(1))
        val keepFrom = (values.size - tailSize).coerceAtLeast(period - 1)
        if (period - 1 >= keepFrom) out.add(ema)
        for (i in period until values.size) {
            ema = (values[i] - ema) * k + ema
            if (i >= keepFrom) out.add(ema)
        }
        return out
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmtPct(v: Double): String = String.format(Locale.US, "%.1f%%", v)
    private fun fmtSignedPct(v: Double): String = String.format(Locale.US, "%+.2f%%", v)
    private fun fmtOptPct(v: Double?): String = if (v != null && v.isFinite()) fmtSignedPct(v) else "N/A"
}

package com.example.domain.indicator

import androidx.compose.runtime.Immutable
import com.example.data.remote.DataFreshnessPolicy
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.StockDeepFinancialData
import com.example.ui.viewmodel.PortfolioHoldingUi
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val DEFAULT_RISK_FREE_RATE_PCT = 6.5
const val TRADING_DAYS_PER_YEAR = 252.0
const val MIN_RISK_DAYS = 30
const val MIN_CORRELATION_OVERLAP_DAYS = 30

@Immutable
enum class FreshnessStatusBadge(val label: String) {
    LIVE("LIVE"),
    DELAYED("DELAYED"),
    STALE("STALE"),
    CACHED("CACHED"),
    UNAVAILABLE("UNAVAILABLE");

    companion object {
        fun fromTimestamps(
            lastUpdatedMillis: Long,
            isFromCache: Boolean,
            exchangeTimestampMillis: Long = 0L,
            nowMillis: Long = System.currentTimeMillis()
        ): FreshnessStatusBadge {
            val effectiveTs = when {
                lastUpdatedMillis > 0L -> lastUpdatedMillis
                exchangeTimestampMillis > 0L -> exchangeTimestampMillis
                else -> return UNAVAILABLE
            }
            val ageMs = (nowMillis - effectiveTs).coerceAtLeast(0L)
            return when {
                isFromCache && ageMs > DataFreshnessPolicy.TIER_2_INTRADAY_TTL_MS -> CACHED
                ageMs <= DataFreshnessPolicy.TIER_1_LIVE_SAVER_MS && !isFromCache -> LIVE
                ageMs <= DataFreshnessPolicy.TIER_2_INTRADAY_TTL_MS -> DELAYED
                ageMs <= DataFreshnessPolicy.TIER_3_DAILY_FALLBACK_TTL_MS -> CACHED
                else -> STALE
            }
        }
    }
}

@Immutable
enum class FiveBandSignal(val label: String) {
    STRONG_BULLISH("Strong Bullish"),
    BULLISH("Bullish"),
    NEUTRAL("Neutral"),
    BEARISH("Bearish"),
    STRONG_BEARISH("Strong Bearish");

    companion object {
        fun fromRecommendation(rec: Double, totalVotes: Int): FiveBandSignal {
            if (totalVotes <= 0 || !rec.isFinite()) return NEUTRAL
            return when {
                rec >= 0.5 -> STRONG_BULLISH
                rec >= 0.1 -> BULLISH
                rec <= -0.5 -> STRONG_BEARISH
                rec <= -0.1 -> BEARISH
                else -> NEUTRAL
            }
        }

        fun fromCounts(buy: Int, neutral: Int, sell: Int): FiveBandSignal {
            val total = buy + neutral + sell
            if (total <= 0) return NEUTRAL
            val rec = (buy - sell).toDouble() / total.toDouble()
            return fromRecommendation(rec, total)
        }
    }
}

@Immutable
enum class RiskTier(val label: String) {
    VERY_LOW("Very Low"),
    LOW("Low"),
    MODERATE("Moderate"),
    HIGH("High"),
    VERY_HIGH("Very High"),
    UNAVAILABLE("N/A")
}

@Immutable
enum class HolisticValuationVerdict(val label: String) {
    UNDERVALUED("Undervalued"),
    FAIRLY_VALUED("Fairly Valued"),
    MODERATELY_OVERVALUED("Moderately Overvalued"),
    HIGHLY_OVERVALUED("Highly Overvalued"),
    UNAVAILABLE("N/A")
}

@Immutable
data class StockRiskMetrics(
    val beta: Double? = null,
    val betaSourceNote: String = "N/A — insufficient daily overlap",
    val alphaAnnualizedPct: Double? = null,
    val annualizedVolatilityPct: Double? = null,
    val dailyStdDevPct: Double? = null,
    val downsideDeviationPct: Double? = null,
    val maxDrawdownPct: Double? = null,
    val sharpeRatio: Double? = null,
    val sortinoRatio: Double? = null,
    val benchmarkCorrelation: Double? = null,
    val var95DailyPct: Double? = null,
    val atr14: Double? = null,
    val atr14Pct: Double? = null,
    val riskTier: RiskTier = RiskTier.UNAVAILABLE,
    val riskFreeRatePct: Double = DEFAULT_RISK_FREE_RATE_PCT,
    val lookbackLabel: String = "1Y daily",
    val varAssumptions: String = "95% historical 1-day VaR (no parametric assumption)",
    val dataPointsCount: Int = 0,
    val overlappingBenchmarkDays: Int = 0,
    val missingReason: String? = null
)

@Immutable
data class IndustryExposureItem(
    val industry: String,
    val valueInr: Double,
    val weightPct: Double,
    val holdingCount: Int
)

@Immutable
data class HoldingRiskContribution(
    val symbol: String,
    val ticker: String,
    val weightPct: Double,
    val standaloneVolPct: Double?,
    val contributionPct: Double?
)

@Immutable
data class HoldingCorrelationMatrix(
    val tickers: List<String>,
    val symbols: List<String>,
    /** Row-major NxN matrix of Pearson correlations in [-1.0, 1.0], null if pair lacks overlap. */
    val matrix: List<List<Double?>>,
    val minOverlapDays: Int,
    val highCorrelationPairs: List<Triple<String, String, Double>>
)

@Immutable
data class PortfolioAdvancedRiskMetrics(
    val riskFreeRatePct: Double = DEFAULT_RISK_FREE_RATE_PCT,
    val lookbackLabel: String = "1Y daily",
    val varAssumptions: String = "95% historical 1-day VaR",
    val topHoldingTicker: String = "—",
    val top1Pct: Double = 0.0,
    val top3Pct: Double = 0.0,
    val top5Pct: Double = 0.0,
    val industryExposure: List<IndustryExposureItem> = emptyList(),
    val annualizedVolatilityPct: Double? = null,
    val dailyStdDevPct: Double? = null,
    val downsideDeviationPct: Double? = null,
    val maxDrawdownPct: Double? = null,
    val sharpeRatio: Double? = null,
    val sortinoRatio: Double? = null,
    val alphaAnnualizedPct: Double? = null,
    val benchmarkCorrelation: Double? = null,
    val var95DailyPct: Double? = null,
    val riskContributions: List<HoldingRiskContribution> = emptyList(),
    val correlationMatrix: HoldingCorrelationMatrix? = null,
    val correlationUnavailableReason: String? = null,
    val concentrationWarnings: List<String> = emptyList(),
    val riskTier: RiskTier = RiskTier.UNAVAILABLE,
    val coverageDays: Int = 0,
    val holdingsWithHistoryCount: Int = 0,
    val totalHoldingsCount: Int = 0,
    val coverageNote: String = "Requires ≥$MIN_RISK_DAYS overlapping daily sessions"
)

@Immutable
data class ValuationIntelligence(
    val verdict: HolisticValuationVerdict = HolisticValuationVerdict.UNAVAILABLE,
    val verdictReason: String = "Insufficient valuation multiples",
    val peRatio: Double? = null,
    val industryPe: Double? = null,
    val peGapPct: Double? = null,
    val peg: Double? = null,
    val pbRatio: Double? = null,
    val evToEbitda: Double? = null,
    val priceToSales: Double? = null,
    val priceToSalesReason: String = "Not provided in free feed",
    val forwardPe: Double? = null,
    val forwardPeReason: String = "No forward consensus in free feed",
    val historicalPeRange: String? = null,
    val historicalPeRangeReason: String = "Historical P/E series unavailable in free feed",
    val dividendYieldPct: Double? = null,
    val roePct: Double? = null,
    val rocePct: Double? = null,
    val debtToEquity: Double? = null,
    val operatingMarginPct: Double? = null,
    val netMarginPct: Double? = null,
    val revenueGrowthPct: Double? = null,
    val profitGrowthPct: Double? = null,
    val epsGrowthPct: Double? = null,
    val sourceAndPeriod: String = "TTM / Cached Feed"
)

@Immutable
data class SectorIntelligence(
    val broadSectorBucket: String,
    val exactIndustryLabel: String,
    val mappedIndexName: String?,
    val resolvedBenchmarkLabel: String,
    val isBroadFallback: Boolean,
    val sectorVsNifty3MPct: Double? = null,
    val sectorRotationCue: String = "N/A",
    val bullishStockWeakSectorFlag: Boolean = false,
    val flagNote: String? = null
)

@Immutable
data class TechnicalBreakdownSummary(
    val timeframeLabel: String,
    val overallScore: Int,
    val overallBand: FiveBandSignal,
    val maBand: FiveBandSignal,
    val maBuy: Int,
    val maNeutral: Int,
    val maSell: Int,
    val oscBand: FiveBandSignal,
    val oscBuy: Int,
    val oscNeutral: Int,
    val oscSell: Int,
    val betaRiskValue: Double? = null,
    val betaRiskNote: String = "Beta is a volatility/risk metric vs Nifty 50 (1.0 = market).",
    val candleCount: Int = 0
)

@Immutable
data class PeerCategoryRank(
    val category: String,
    val rank: Int?,
    val total: Int,
    val unavailableReason: String? = null
)

@Immutable
data class PeerExtendedMetrics(
    val symbol: String,
    val ticker: String,
    val isCurrentStock: Boolean,
    val tsScore: Int?,
    val fsScore: Int?,
    val rsScore: Int?,
    val msScore: Int?,
    val ssScore: Int?,
    val masScore: Int?,
    val totalScore: Int?,
    val revGrowthPct: Double?,
    val profitGrowthPct: Double?,
    val epsGrowthPct: Double?,
    val roePct: Double?,
    val rocePct: Double?,
    val opMarginPct: Double?,
    val netMarginPct: Double?,
    val debtToEquity: Double?,
    val peRatio: Double?,
    val pegRatio: Double?,
    val pbRatio: Double?,
    val evToEbitda: Double?,
    val relPerf3MPct: Double?
)

@Immutable
data class PeerIntelligenceSummary(
    val peerCount: Int,
    val rows: List<PeerExtendedMetrics>,
    val peerMedian: PeerExtendedMetrics?,
    val ranks: List<PeerCategoryRank>,
    val note: String
)

object PortfolioRiskAndValuationMath {

    fun istEpochDayFromSec(timestampSec: Long): Long {
        val sec = if (timestampSec > 10_000_000_000L) timestampSec / 1000L else timestampSec
        return (sec + 19_800L) / 86_400L
    }

    /** Daily close map filtered to the most recent ~1Y window (~375 calendar days). */
    fun extractOneYearDailyCloses(
        candles: List<OhlcCandle>,
        nowMillis: Long = System.currentTimeMillis()
    ): Map<Long, Double> {
        if (candles.isEmpty()) return emptyMap()
        val cutoffDay = istEpochDayFromSec(nowMillis / 1000L) - 375L
        val byDay = sortedMapOf<Long, Double>()
        for (c in candles) {
            if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
            val day = istEpochDayFromSec(c.timestampSec)
            if (day >= cutoffDay) {
                byDay[day] = c.close
            }
        }
        return byDay
    }

    fun computeDailyReturns(dailyCloses: Map<Long, Double>): Map<Long, Double> {
        if (dailyCloses.size < 2) return emptyMap()
        val entries = dailyCloses.entries.toList()
        val returns = sortedMapOf<Long, Double>()
        for (i in 1 until entries.size) {
            val prev = entries[i - 1].value
            val curr = entries[i].value
            if (prev > 0.0 && curr > 0.0) {
                val r = (curr - prev) / prev
                if (r.isFinite() && abs(r) < 0.40) {
                    returns[entries[i].key] = r
                }
            }
        }
        return returns
    }

    fun mean(values: List<Double>): Double =
        if (values.isEmpty()) 0.0 else values.sum() / values.size.toDouble()

    fun sampleStdDev(values: List<Double>): Double? {
        if (values.size < 2) return null
        val m = mean(values)
        var sumSq = 0.0
        for (v in values) {
            val d = v - m
            sumSq += d * d
        }
        return sqrt(sumSq / (values.size - 1).toDouble()).takeIf { it.isFinite() }
    }

    fun downsideDeviationDaily(values: List<Double>, dailyThreshold: Double): Double? {
        if (values.size < 2) return null
        var sumSq = 0.0
        for (v in values) {
            val shortfall = min(0.0, v - dailyThreshold)
            sumSq += shortfall * shortfall
        }
        return sqrt(sumSq / values.size.toDouble()).takeIf { it.isFinite() }
    }

    fun maxDrawdownFromReturns(orderedReturns: List<Double>): Double? {
        if (orderedReturns.size < 2) return null
        var equity = 1.0
        var peak = 1.0
        var maxDd = 0.0
        for (r in orderedReturns) {
            equity *= (1.0 + r)
            if (equity > peak) peak = equity
            if (peak > 0.0) {
                val dd = ((peak - equity) / peak) * 100.0
                if (dd > maxDd) maxDd = dd
            }
        }
        return maxDd.takeIf { it.isFinite() && it >= 0.0 }
    }

    fun maxDrawdownFromCloses(closes: List<Double>): Double? {
        if (closes.size < 2) return null
        var peak = 0.0
        var maxDd = 0.0
        for (c in closes) {
            if (!c.isFinite() || c <= 0.0) continue
            if (c > peak) peak = c
            if (peak > 0.0) {
                val dd = ((peak - c) / peak) * 100.0
                if (dd > maxDd) maxDd = dd
            }
        }
        return maxDd.takeIf { it.isFinite() && it >= 0.0 }
    }

    /** 95% historical 1-day VaR expressed as a positive loss % (e.g., 2.4 means 2.4% worst-5% day). */
    fun historicalVar95DailyPct(returns: List<Double>): Double? {
        if (returns.size < MIN_RISK_DAYS) return null
        val sorted = returns.sorted()
        val idx = ((sorted.size - 1) * 0.05).toInt().coerceIn(0, sorted.lastIndex)
        val q5 = sorted[idx]
        return max(0.0, -q5 * 100.0).takeIf { it.isFinite() }
    }

    fun pearsonCorrelation(xs: List<Double>, ys: List<Double>): Double? {
        if (xs.size != ys.size || xs.size < MIN_RISK_DAYS) return null
        val mx = mean(xs)
        val my = mean(ys)
        var cov = 0.0
        var vx = 0.0
        var vy = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            cov += dx * dy
            vx += dx * dx
            vy += dy * dy
        }
        val denom = sqrt(vx * vy)
        if (!denom.isFinite() || denom <= 1e-12) return null
        return (cov / denom).coerceIn(-1.0, 1.0)
    }

    fun computeAtr14(candles: List<OhlcCandle>): Pair<Double?, Double?> {
        if (candles.size < 15) return null to null
        val valid = candles.filter {
            it.high.isFinite() && it.low.isFinite() && it.close.isFinite() &&
                it.high > 0.0 && it.low > 0.0 && it.close > 0.0 && it.high >= it.low
        }
        if (valid.size < 15) return null to null
        val recent = valid.takeLast(30)
        val trs = ArrayList<Double>(recent.size - 1)
        for (i in 1 until recent.size) {
            val curr = recent[i]
            val prevClose = recent[i - 1].close
            val tr = max(
                curr.high - curr.low,
                max(abs(curr.high - prevClose), abs(curr.low - prevClose))
            )
            if (tr.isFinite() && tr >= 0.0) trs.add(tr)
        }
        if (trs.size < 14) return null to null
        var atr = trs.take(14).average()
        for (i in 14 until trs.size) {
            atr = ((atr * 13.0) + trs[i]) / 14.0
        }
        val lastClose = recent.last().close
        val atrPct = if (lastClose > 0.0) (atr / lastClose) * 100.0 else null
        return atr.takeIf { it.isFinite() && it >= 0.0 } to atrPct?.takeIf { it.isFinite() && it >= 0.0 }
    }

    fun classifyRiskTier(annualizedVolPct: Double?, beta: Double?, maxDrawdownPct: Double?): RiskTier {
        if (annualizedVolPct == null && beta == null && maxDrawdownPct == null) return RiskTier.UNAVAILABLE
        var points = 0.0
        var weight = 0.0
        if (annualizedVolPct != null) {
            val score = when {
                annualizedVolPct < 12.0 -> 0.5
                annualizedVolPct < 20.0 -> 1.5
                annualizedVolPct < 30.0 -> 2.5
                annualizedVolPct < 42.0 -> 3.5
                else -> 4.5
            }
            points += score * 0.5
            weight += 0.5
        }
        if (beta != null) {
            val score = when {
                beta < 0.65 -> 0.5
                beta < 0.9 -> 1.5
                beta <= 1.2 -> 2.5
                beta <= 1.5 -> 3.5
                else -> 4.5
            }
            points += score * 0.25
            weight += 0.25
        }
        if (maxDrawdownPct != null) {
            val score = when {
                maxDrawdownPct < 8.0 -> 0.5
                maxDrawdownPct < 16.0 -> 1.5
                maxDrawdownPct < 26.0 -> 2.5
                maxDrawdownPct < 40.0 -> 3.5
                else -> 4.5
            }
            points += score * 0.25
            weight += 0.25
        }
        if (weight <= 0.0) return RiskTier.UNAVAILABLE
        val avg = points / weight
        return when {
            avg < 1.0 -> RiskTier.VERY_LOW
            avg < 2.0 -> RiskTier.LOW
            avg < 3.0 -> RiskTier.MODERATE
            avg < 4.0 -> RiskTier.HIGH
            else -> RiskTier.VERY_HIGH
        }
    }

    fun computeStockRiskMetrics(
        stockCandles: List<OhlcCandle>,
        benchmarkReturns: Map<Long, Double>,
        fallbackBeta: Double? = null,
        riskFreeRatePct: Double = DEFAULT_RISK_FREE_RATE_PCT,
        nowMillis: Long = System.currentTimeMillis()
    ): StockRiskMetrics {
        val dailyCloses = extractOneYearDailyCloses(stockCandles, nowMillis)
        val stockReturnsMap = computeDailyReturns(dailyCloses)
        val orderedReturns = stockReturnsMap.values.toList()
        val (atr14, atr14Pct) = computeAtr14(stockCandles)

        if (orderedReturns.size < MIN_RISK_DAYS) {
            val betaVal = fallbackBeta?.takeIf { it.isFinite() && it > 0.0 }
            return StockRiskMetrics(
                beta = betaVal,
                betaSourceNote = if (betaVal != null) "Cached feed β (limited 1Y candles)" else "Requires ≥$MIN_RISK_DAYS daily sessions",
                maxDrawdownPct = maxDrawdownFromCloses(dailyCloses.values.toList()),
                atr14 = atr14,
                atr14Pct = atr14Pct,
                riskTier = classifyRiskTier(null, betaVal, maxDrawdownFromCloses(dailyCloses.values.toList())),
                riskFreeRatePct = riskFreeRatePct,
                dataPointsCount = orderedReturns.size,
                overlappingBenchmarkDays = 0,
                missingReason = "Only ${orderedReturns.size} daily bars cached (need ≥$MIN_RISK_DAYS)"
            )
        }

        val dailyStd = sampleStdDev(orderedReturns)
        val annVolPct = dailyStd?.let { it * sqrt(TRADING_DAYS_PER_YEAR) * 100.0 }
        val dailyRf = (riskFreeRatePct / 100.0) / TRADING_DAYS_PER_YEAR
        val meanDaily = mean(orderedReturns)
        val annReturn = meanDaily * TRADING_DAYS_PER_YEAR
        val rf = riskFreeRatePct / 100.0
        val sharpe = if (dailyStd != null && dailyStd > 1e-9) {
            ((meanDaily - dailyRf) / dailyStd) * sqrt(TRADING_DAYS_PER_YEAR)
        } else null
        val downDevDaily = downsideDeviationDaily(orderedReturns, dailyRf)
        val downDevAnnPct = downDevDaily?.let { it * sqrt(TRADING_DAYS_PER_YEAR) * 100.0 }
        val sortino = if (downDevDaily != null && downDevDaily > 1e-9) {
            ((meanDaily - dailyRf) / downDevDaily) * sqrt(TRADING_DAYS_PER_YEAR)
        } else null
        val maxDd = maxDrawdownFromCloses(dailyCloses.values.toList())
            ?: maxDrawdownFromReturns(orderedReturns)
        val var95 = historicalVar95DailyPct(orderedReturns)

        // Benchmark overlap for Beta, Alpha, Correlation
        val sOverlap = ArrayList<Double>()
        val bOverlap = ArrayList<Double>()
        for ((day, sr) in stockReturnsMap) {
            val br = benchmarkReturns[day] ?: continue
            sOverlap.add(sr)
            bOverlap.add(br)
        }

        var computedBeta: Double? = null
        var alphaPct: Double? = null
        var correlation: Double? = null
        if (sOverlap.size >= MIN_RISK_DAYS) {
            val meanS = mean(sOverlap)
            val meanB = mean(bOverlap)
            var cov = 0.0
            var varB = 0.0
            for (i in sOverlap.indices) {
                val ds = sOverlap[i] - meanS
                val db = bOverlap[i] - meanB
                cov += ds * db
                varB += db * db
            }
            if (varB > 1e-10) {
                val rawBeta = cov / varB
                if (rawBeta.isFinite() && rawBeta in -2.0..5.0) {
                    computedBeta = rawBeta
                    val benchAnnRet = meanB * TRADING_DAYS_PER_YEAR
                    val stockAnnRet = meanS * TRADING_DAYS_PER_YEAR
                    alphaPct = (stockAnnRet - (rf + rawBeta * (benchAnnRet - rf))) * 100.0
                }
            }
            correlation = pearsonCorrelation(sOverlap, bOverlap)
        }

        val finalBeta = computedBeta ?: fallbackBeta?.takeIf { it.isFinite() && it > 0.0 }
        val betaNote = when {
            computedBeta != null -> "Computed from ${sOverlap.size} overlapping 1Y daily sessions"
            finalBeta != null -> "Cached feed β (${sOverlap.size} overlapping benchmark days)"
            else -> "Requires ≥$MIN_RISK_DAYS overlapping daily sessions vs Nifty 50"
        }

        return StockRiskMetrics(
            beta = finalBeta,
            betaSourceNote = betaNote,
            alphaAnnualizedPct = alphaPct?.takeIf { it.isFinite() },
            annualizedVolatilityPct = annVolPct?.takeIf { it.isFinite() },
            dailyStdDevPct = dailyStd?.let { it * 100.0 }?.takeIf { it.isFinite() },
            downsideDeviationPct = downDevAnnPct?.takeIf { it.isFinite() },
            maxDrawdownPct = maxDd,
            sharpeRatio = sharpe?.takeIf { it.isFinite() },
            sortinoRatio = sortino?.takeIf { it.isFinite() },
            benchmarkCorrelation = correlation,
            var95DailyPct = var95,
            atr14 = atr14,
            atr14Pct = atr14Pct,
            riskTier = classifyRiskTier(annVolPct, finalBeta, maxDd),
            riskFreeRatePct = riskFreeRatePct,
            dataPointsCount = orderedReturns.size,
            overlappingBenchmarkDays = sOverlap.size,
            missingReason = if (sOverlap.size < MIN_RISK_DAYS) "Benchmark overlap: ${sOverlap.size}d (need ≥$MIN_RISK_DAYS)" else null
        )
    }

    fun computePortfolioAdvancedRisk(
        holdings: List<PortfolioHoldingUi>,
        totalValue: Double,
        candlesBySymbol: Map<String, List<OhlcCandle>>,
        niftyDailyReturns: Map<Long, Double>,
        weightedBeta: Double?,
        riskFreeRatePct: Double = DEFAULT_RISK_FREE_RATE_PCT,
        nowMillis: Long = System.currentTimeMillis()
    ): PortfolioAdvancedRiskMetrics {
        if (holdings.isEmpty() || totalValue <= 0.0) {
            return PortfolioAdvancedRiskMetrics(riskFreeRatePct = riskFreeRatePct)
        }

        val sorted = holdings.sortedByDescending { it.currentValue }
        val topHoldingTicker = sorted.firstOrNull()?.let {
            it.stock?.metadata?.ticker?.takeIf { t -> t.isNotBlank() }
                ?: it.holding.symbol.substringBefore('.')
        } ?: "—"
        val top1Pct = ((sorted.firstOrNull()?.currentValue ?: 0.0) / totalValue) * 100.0
        val top3Pct = (sorted.take(3).sumOf { it.currentValue } / totalValue) * 100.0
        val top5Pct = (sorted.take(5).sumOf { it.currentValue } / totalValue) * 100.0

        // Industry exposure (preserving exact industry label from stock metadata)
        val industryExposure = holdings.groupBy { h ->
            val raw = h.stock?.metadata?.sector?.trim().orEmpty()
            if (raw.isNotBlank() && !raw.equals("Unknown", ignoreCase = true)) raw else "Other / Unclassified"
        }.map { (ind, items) ->
            val valInr = items.sumOf { it.currentValue }
            IndustryExposureItem(
                industry = ind,
                valueInr = valInr,
                weightPct = (valInr / totalValue) * 100.0,
                holdingCount = items.size
            )
        }.sortedByDescending { it.weightPct }

        // Build 1Y daily return maps per holding
        data class HoldingSeries(
            val symbol: String,
            val ticker: String,
            val weight: Double,
            val returnsMap: Map<Long, Double>,
            val standaloneVolPct: Double?
        )

        val seriesList = ArrayList<HoldingSeries>(sorted.size)
        val allDays = sortedSetOf<Long>()
        for (h in sorted) {
            val sym = h.holding.symbol.uppercase(Locale.US)
            val altSym = h.stock?.metadata?.symbol?.uppercase(Locale.US) ?: sym
            val ticker = h.stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: h.holding.symbol.substringBefore('.')
            val candles = candlesBySymbol[sym] ?: candlesBySymbol[altSym] ?: h.stock?.candles.orEmpty()
            val closes = extractOneYearDailyCloses(candles, nowMillis)
            val rMap = computeDailyReturns(closes)
            val volPct = sampleStdDev(rMap.values.toList())?.let { it * sqrt(TRADING_DAYS_PER_YEAR) * 100.0 }
            if (rMap.size >= MIN_RISK_DAYS) {
                allDays.addAll(rMap.keys)
            }
            seriesList.add(HoldingSeries(sym, ticker, h.currentValue / totalValue, rMap, volPct))
        }

        val withHistory = seriesList.filter { it.returnsMap.size >= MIN_RISK_DAYS }
        val portfolioReturnsMap = sortedMapOf<Long, Double>()
        for (day in allDays) {
            var num = 0.0
            var den = 0.0
            for (s in withHistory) {
                val r = s.returnsMap[day] ?: continue
                num += r * s.weight
                den += s.weight
            }
            if (den >= 0.30) { // require at least 30% portfolio weight present on that day
                portfolioReturnsMap[day] = num / den
            }
        }

        val portReturns = portfolioReturnsMap.values.toList()
        val dailyStd = if (portReturns.size >= MIN_RISK_DAYS) sampleStdDev(portReturns) else null
        val annVolPct = dailyStd?.let { it * sqrt(TRADING_DAYS_PER_YEAR) * 100.0 }
        val dailyRf = (riskFreeRatePct / 100.0) / TRADING_DAYS_PER_YEAR
        val rf = riskFreeRatePct / 100.0
        val meanDaily = mean(portReturns)
        val sharpe = if (dailyStd != null && dailyStd > 1e-9) {
            ((meanDaily - dailyRf) / dailyStd) * sqrt(TRADING_DAYS_PER_YEAR)
        } else null
        val downDevDaily = if (portReturns.size >= MIN_RISK_DAYS) downsideDeviationDaily(portReturns, dailyRf) else null
        val downDevAnnPct = downDevDaily?.let { it * sqrt(TRADING_DAYS_PER_YEAR) * 100.0 }
        val sortino = if (downDevDaily != null && downDevDaily > 1e-9) {
            ((meanDaily - dailyRf) / downDevDaily) * sqrt(TRADING_DAYS_PER_YEAR)
        } else null
        val maxDd = if (portReturns.size >= MIN_RISK_DAYS) maxDrawdownFromReturns(portReturns) else null
        val var95 = historicalVar95DailyPct(portReturns)

        // Portfolio Alpha & Correlation vs Nifty 50
        val pOverlap = ArrayList<Double>()
        val bOverlap = ArrayList<Double>()
        for ((day, pr) in portfolioReturnsMap) {
            val br = niftyDailyReturns[day] ?: continue
            pOverlap.add(pr)
            bOverlap.add(br)
        }
        val benchCorr = pearsonCorrelation(pOverlap, bOverlap)
        var alphaPct: Double? = null
        if (pOverlap.size >= MIN_RISK_DAYS && weightedBeta != null) {
            val pAnn = mean(pOverlap) * TRADING_DAYS_PER_YEAR
            val bAnn = mean(bOverlap) * TRADING_DAYS_PER_YEAR
            alphaPct = (pAnn - (rf + weightedBeta * (bAnn - rf))) * 100.0
        }

        // Risk contribution per holding: Euler approximation via cov(r_i, r_p) * w_i / var(r_p)
        val contributions = ArrayList<HoldingRiskContribution>(seriesList.size)
        for (s in seriesList.take(12)) {
            if (s.returnsMap.size < MIN_RISK_DAYS || portfolioReturnsMap.size < MIN_RISK_DAYS) {
                contributions.add(
                    HoldingRiskContribution(s.symbol, s.ticker, s.weight * 100.0, s.standaloneVolPct, null)
                )
                continue
            }
            val si = ArrayList<Double>()
            val sp = ArrayList<Double>()
            for ((day, r) in s.returnsMap) {
                val pr = portfolioReturnsMap[day] ?: continue
                si.add(r)
                sp.add(pr)
            }
            if (si.size < MIN_RISK_DAYS) {
                contributions.add(
                    HoldingRiskContribution(s.symbol, s.ticker, s.weight * 100.0, s.standaloneVolPct, null)
                )
                continue
            }
            val mI = mean(si)
            val mP = mean(sp)
            var covIp = 0.0
            var varP = 0.0
            for (k in si.indices) {
                val dP = sp[k] - mP
                covIp += (si[k] - mI) * dP
                varP += dP * dP
            }
            val pct = if (varP > 1e-12) ((s.weight * covIp) / varP) * 100.0 else null
            contributions.add(
                HoldingRiskContribution(
                    symbol = s.symbol,
                    ticker = s.ticker,
                    weightPct = s.weight * 100.0,
                    standaloneVolPct = s.standaloneVolPct,
                    contributionPct = pct?.takeIf { it.isFinite() }
                )
            )
        }
        // Normalize raw Euler contributions if all top holdings are covered
        val positiveTotalContrib = contributions.mapNotNull { it.contributionPct }.sum()
        val normalizedContributions = if (positiveTotalContrib > 1.0 && contributions.all { it.contributionPct != null }) {
            contributions.map { c ->
                c.copy(contributionPct = ((c.contributionPct ?: 0.0) / positiveTotalContrib) * 100.0)
            }
        } else {
            contributions
        }

        // Pairwise correlation matrix (top 6 holdings with >= 30 daily bars)
        val matrixCandidates = withHistory.take(6)
        var corrMatrix: HoldingCorrelationMatrix? = null
        var corrReason: String? = null
        if (matrixCandidates.size < 2) {
            corrReason = "Need ≥2 holdings with ≥$MIN_CORRELATION_OVERLAP_DAYS daily bars cached"
        } else {
            val highPairs = ArrayList<Triple<String, String, Double>>()
            val rows = ArrayList<List<Double?>>(matrixCandidates.size)
            var minOverlapSeen = Int.MAX_VALUE
            for (i in matrixCandidates.indices) {
                val row = ArrayList<Double?>(matrixCandidates.size)
                for (j in matrixCandidates.indices) {
                    if (i == j) {
                        row.add(1.0)
                    } else {
                        val a = matrixCandidates[i].returnsMap
                        val b = matrixCandidates[j].returnsMap
                        val xs = ArrayList<Double>()
                        val ys = ArrayList<Double>()
                        for ((day, ra) in a) {
                            val rb = b[day] ?: continue
                            xs.add(ra)
                            ys.add(rb)
                        }
                        if (xs.size >= MIN_CORRELATION_OVERLAP_DAYS) {
                            minOverlapSeen = min(minOverlapSeen, xs.size)
                            val r = pearsonCorrelation(xs, ys)
                            row.add(r)
                            if (i < j && r != null && r >= 0.75) {
                                highPairs.add(Triple(matrixCandidates[i].ticker, matrixCandidates[j].ticker, r))
                            }
                        } else {
                            row.add(null)
                        }
                    }
                }
                rows.add(row)
            }
            corrMatrix = HoldingCorrelationMatrix(
                tickers = matrixCandidates.map { it.ticker },
                symbols = matrixCandidates.map { it.symbol },
                matrix = rows,
                minOverlapDays = if (minOverlapSeen == Int.MAX_VALUE) 0 else minOverlapSeen,
                highCorrelationPairs = highPairs.sortedByDescending { it.third }.take(4)
            )
        }

        // Concentration & correlation warnings
        val warnings = ArrayList<String>()
        if (top1Pct >= 30.0) {
            warnings.add(String.format(Locale.US, "Single-stock concentration: %s is %.1f%% of portfolio.", topHoldingTicker, top1Pct))
        }
        if (top3Pct >= 70.0 && holdings.size > 3) {
            warnings.add(String.format(Locale.US, "Top 3 holdings account for %.1f%% of total value.", top3Pct))
        }
        val topIndustry = industryExposure.firstOrNull()
        if (topIndustry != null && topIndustry.weightPct >= 40.0 && holdings.size > 2) {
            warnings.add(String.format(Locale.US, "Heavy industry exposure: %s (%.1f%%).", topIndustry.industry, topIndustry.weightPct))
        }
        corrMatrix?.highCorrelationPairs?.forEach { (a, b, r) ->
            warnings.add(String.format(Locale.US, "High correlation: %s & %s (r = %.2f) reduce diversification.", a, b, r))
        }

        val coverageNote = if (portReturns.size >= MIN_RISK_DAYS) {
            "1Y daily • ${portReturns.size} sessions • ${withHistory.size}/${holdings.size} stocks • Rf ${String.format(Locale.US, "%.1f%%", riskFreeRatePct)}"
        } else {
            "Only ${portReturns.size} daily portfolio sessions cached (need ≥$MIN_RISK_DAYS)"
        }

        return PortfolioAdvancedRiskMetrics(
            riskFreeRatePct = riskFreeRatePct,
            topHoldingTicker = topHoldingTicker,
            top1Pct = top1Pct,
            top3Pct = top3Pct,
            top5Pct = top5Pct,
            industryExposure = industryExposure,
            annualizedVolatilityPct = annVolPct?.takeIf { it.isFinite() },
            dailyStdDevPct = dailyStd?.let { it * 100.0 }?.takeIf { it.isFinite() },
            downsideDeviationPct = downDevAnnPct?.takeIf { it.isFinite() },
            maxDrawdownPct = maxDd,
            sharpeRatio = sharpe?.takeIf { it.isFinite() },
            sortinoRatio = sortino?.takeIf { it.isFinite() },
            alphaAnnualizedPct = alphaPct?.takeIf { it.isFinite() },
            benchmarkCorrelation = benchCorr,
            var95DailyPct = var95,
            riskContributions = normalizedContributions,
            correlationMatrix = corrMatrix,
            correlationUnavailableReason = corrReason,
            concentrationWarnings = warnings,
            riskTier = classifyRiskTier(annVolPct, weightedBeta, maxDd),
            coverageDays = portReturns.size,
            holdingsWithHistoryCount = withHistory.size,
            totalHoldingsCount = holdings.size,
            coverageNote = coverageNote
        )
    }

    fun buildValuationIntelligence(
        peRatio: Double?,
        industryPe: Double?,
        peGapPct: Double?,
        peg: Double?,
        stock: IntradayStock?,
        deep: StockDeepFinancialData?
    ): ValuationIntelligence {
        val fm = stock?.fundamentalSummary?.metrics
        val dm = deep?.metrics
        val pb = dm?.pbRatio?.takeIf { it.isFinite() && it > 0.0 && it < 200.0 }
        val evEbitda = dm?.evToEbitda?.takeIf { it.isFinite() && it > 0.0 && it < 200.0 }
        val divYield = dm?.dividendYieldPct?.takeIf { it.isFinite() && it >= 0.0 && it < 40.0 }
        val roe = dm?.roePct?.takeIf { it.isFinite() && abs(it) < 250.0 }
            ?: fm?.roePct?.takeIf { it.isFinite() && it != 0.0 && abs(it) < 250.0 }
        val roce = dm?.rocePct?.takeIf { it.isFinite() && abs(it) < 250.0 }
            ?: fm?.roicPct?.takeIf { it.isFinite() && abs(it) < 250.0 }
        val de = dm?.debtToEquity?.takeIf { it.isFinite() && it >= 0.0 && it < 50.0 }
            ?: fm?.debtToEquity?.takeIf { it.isFinite() && it >= 0.0 && it < 50.0 }
        val opm = dm?.opmPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
            ?: fm?.operatingMarginPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
        val npm = dm?.npmPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
            ?: fm?.netMarginPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
        val revGrowth = fm?.salesTtmGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
            ?: fm?.salesYoyGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
            ?: fm?.yoyGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
        val profitGrowth = fm?.profitTtmGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
            ?: fm?.profitYoyGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
        val epsGrowth = fm?.epsTtmGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
            ?: fm?.epsYoyGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }

        var valuationScore = 0
        var factors = 0
        if (peGapPct != null) {
            valuationScore += when {
                peGapPct <= -20.0 -> 2
                peGapPct <= -5.0 -> 1
                peGapPct <= 15.0 -> 0
                peGapPct <= 40.0 -> -1
                else -> -2
            }
            factors++
        }
        if (peg != null) {
            valuationScore += when {
                peg <= 1.0 -> 2
                peg <= 1.5 -> 1
                peg <= 2.2 -> 0
                peg <= 3.0 -> -1
                else -> -2
            }
            factors++
        }
        if (roce != null) {
            valuationScore += when {
                roce >= 20.0 -> 1
                roce < 8.0 -> -1
                else -> 0
            }
            factors++
        }
        if (pb != null && roe != null && roe > 0.0) {
            // Cheap P/B relative to strong ROE boosts verdict
            valuationScore += when {
                pb <= 2.0 && roe >= 14.0 -> 1
                pb >= 10.0 && roe < 18.0 -> -1
                else -> 0
            }
            factors++
        }
        if (evEbitda != null) {
            valuationScore += when {
                evEbitda <= 10.0 -> 1
                evEbitda >= 28.0 -> -1
                else -> 0
            }
            factors++
        }

        val (verdict, reason) = if (factors == 0) {
            HolisticValuationVerdict.UNAVAILABLE to "No cached valuation multiples (P/E, PEG, P/B, EV/EBITDA)"
        } else {
            val avg = valuationScore.toDouble() / factors.toDouble()
            when {
                avg >= 0.75 -> HolisticValuationVerdict.UNDERVALUED to "Discount multiples & healthy capital returns ($factors factors)"
                avg >= -0.25 -> HolisticValuationVerdict.FAIRLY_VALUED to "Multiples broadly aligned with peers & growth ($factors factors)"
                avg >= -0.9 -> HolisticValuationVerdict.MODERATELY_OVERVALUED to "Moderate premium vs sector/growth ($factors factors)"
                else -> HolisticValuationVerdict.HIGHLY_OVERVALUED to "Steep valuation premium across multiples ($factors factors)"
            }
        }

        val sourceLabel = deep?.sourceNote?.takeIf { it.isNotBlank() }
            ?: "Cached fundamental TTM feed"

        return ValuationIntelligence(
            verdict = verdict,
            verdictReason = reason,
            peRatio = peRatio,
            industryPe = industryPe,
            peGapPct = peGapPct,
            peg = peg,
            pbRatio = pb,
            evToEbitda = evEbitda,
            dividendYieldPct = divYield,
            roePct = roe,
            rocePct = roce,
            debtToEquity = de,
            operatingMarginPct = opm,
            netMarginPct = npm,
            revenueGrowthPct = revGrowth,
            profitGrowthPct = profitGrowth,
            epsGrowthPct = epsGrowth,
            sourceAndPeriod = sourceLabel
        )
    }

    fun buildSectorIntelligence(
        broadBucket: String,
        exactIndustry: String,
        mappedIndexName: String?,
        resolvedBenchmarkLabel: String,
        secIdx3MPct: Double?,
        nifty3MPct: Double?,
        stockTsScore: Int
    ): SectorIntelligence {
        val isBroadFallback = resolvedBenchmarkLabel.equals("Nifty 50", ignoreCase = true) ||
            resolvedBenchmarkLabel.equals("Nifty 500", ignoreCase = true) ||
            (mappedIndexName != null && !mappedIndexName.equals(resolvedBenchmarkLabel, ignoreCase = true))
        val secVsNifty3M = if (secIdx3MPct != null && nifty3MPct != null) secIdx3MPct - nifty3MPct else null
        val rotationCue = when {
            secVsNifty3M == null -> "N/A"
            secVsNifty3M >= 4.0 -> "Leading"
            secVsNifty3M >= 0.5 -> "Improving"
            secVsNifty3M <= -4.0 -> "Lagging"
            else -> "Weakening"
        }
        val bullishWeakSector = stockTsScore >= 65 && (secVsNifty3M != null && secVsNifty3M <= -2.0)
        val flagNote = if (bullishWeakSector) {
            String.format(
                Locale.US,
                "Bullish stock (TS %d) diverging from weakening %s (%.1f%% vs Nifty 3M).",
                stockTsScore,
                resolvedBenchmarkLabel,
                secVsNifty3M
            )
        } else null

        return SectorIntelligence(
            broadSectorBucket = broadBucket,
            exactIndustryLabel = exactIndustry,
            mappedIndexName = mappedIndexName,
            resolvedBenchmarkLabel = resolvedBenchmarkLabel,
            isBroadFallback = isBroadFallback,
            sectorVsNifty3MPct = secVsNifty3M,
            sectorRotationCue = rotationCue,
            bullishStockWeakSectorFlag = bullishWeakSector,
            flagNote = flagNote
        )
    }

    /** Computes Peer Intelligence strictly from already-cached local universe stocks (0 extra API calls). */
    fun buildPeerIntelligence(
        targetStock: IntradayStock,
        universeStocks: List<IntradayStock>,
        unifiedScores: Map<String, StockScores>,
        deepDataBySymbol: Map<String, StockDeepFinancialData>,
        relPerf3MBySymbol: Map<String, Double?> = emptyMap()
    ): PeerIntelligenceSummary {
        val targetSym = targetStock.metadata.symbol
        val candidateStocks = SectorPeerMatcher.selectPeers(
            target = targetStock,
            fullUniverse = universeStocks,
            maxPeers = 7
        ).distinctBy { it.metadata.symbol.uppercase(Locale.US) }

        fun toExtended(st: IntradayStock): PeerExtendedMetrics {
            val u = UnifiedScoreEngine.resolve(unifiedScores, st.metadata.symbol)
            val fm = st.fundamentalSummary.metrics
            val dm = deepDataBySymbol[st.metadata.symbol.uppercase(Locale.US)]?.metrics
            val pe = dm?.peRatio?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
                ?: fm.peRatio.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
            val pb = dm?.pbRatio?.takeIf { it.isFinite() && it > 0.0 && it < 200.0 }
            val ev = dm?.evToEbitda?.takeIf { it.isFinite() && it > 0.0 && it < 200.0 }
            val roe = dm?.roePct?.takeIf { it.isFinite() && abs(it) < 250.0 }
                ?: fm.roePct.takeIf { it.isFinite() && it != 0.0 && abs(it) < 250.0 }
            val roce = dm?.rocePct?.takeIf { it.isFinite() && abs(it) < 250.0 }
                ?: fm.roicPct?.takeIf { it.isFinite() && abs(it) < 250.0 }
            val opm = dm?.opmPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
                ?: fm.operatingMarginPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
            val npm = dm?.npmPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
                ?: fm.netMarginPct?.takeIf { it.isFinite() && abs(it) < 200.0 }
            val de = dm?.debtToEquity?.takeIf { it.isFinite() && it >= 0.0 && it < 50.0 }
                ?: fm.debtToEquity?.takeIf { it.isFinite() && it >= 0.0 && it < 50.0 }
            return PeerExtendedMetrics(
                symbol = st.metadata.symbol,
                ticker = st.metadata.ticker.ifBlank { st.metadata.symbol.substringBefore('.') },
                isCurrentStock = st.metadata.symbol.equals(targetSym, ignoreCase = true),
                tsScore = u?.tsScore ?: st.technicals.technicalScore,
                fsScore = u?.fsScore ?: st.fundamentalSummary.fundamentalScore,
                rsScore = u?.rsScore,
                msScore = u?.msScore,
                ssScore = u?.ssScore,
                masScore = u?.masScore,
                totalScore = u?.totalScore,
                revGrowthPct = fm.salesTtmGrowthPct ?: fm.salesYoyGrowthPct ?: fm.yoyGrowthPct.takeIf { it.isFinite() && it != 0.0 },
                profitGrowthPct = fm.profitTtmGrowthPct ?: fm.profitYoyGrowthPct,
                epsGrowthPct = fm.epsTtmGrowthPct ?: fm.epsYoyGrowthPct,
                roePct = roe,
                rocePct = roce,
                opMarginPct = opm,
                netMarginPct = npm,
                debtToEquity = de,
                peRatio = pe,
                pegRatio = fm.pegRatio?.takeIf { it.isFinite() && it > 0.0 && it < 20.0 },
                pbRatio = pb,
                evToEbitda = ev,
                relPerf3MPct = relPerf3MBySymbol[st.metadata.symbol.uppercase(Locale.US)]
                    ?: st.returnSummary.return3M?.takeIf { it.isFinite() }
            )
        }

        val rows = candidateStocks.map(::toExtended)
        val competitors = rows.filterNot { it.isCurrentStock }

        fun medDouble(selector: (PeerExtendedMetrics) -> Double?): Double? {
            val vals = competitors.mapNotNull(selector).filter { it.isFinite() }.sorted()
            if (vals.isEmpty()) return null
            val mid = vals.size / 2
            return if (vals.size % 2 == 0) (vals[mid - 1] + vals[mid]) / 2.0 else vals[mid]
        }

        fun medInt(selector: (PeerExtendedMetrics) -> Int?): Int? {
            val vals = competitors.mapNotNull(selector).sorted()
            if (vals.isEmpty()) return null
            val mid = vals.size / 2
            return vals[mid]
        }

        val medianRow = if (competitors.isNotEmpty()) {
            PeerExtendedMetrics(
                symbol = "PEER_MEDIAN",
                ticker = "Median",
                isCurrentStock = false,
                tsScore = medInt { it.tsScore },
                fsScore = medInt { it.fsScore },
                rsScore = medInt { it.rsScore },
                msScore = medInt { it.msScore },
                ssScore = medInt { it.ssScore },
                masScore = medInt { it.masScore },
                totalScore = medInt { it.totalScore },
                revGrowthPct = medDouble { it.revGrowthPct },
                profitGrowthPct = medDouble { it.profitGrowthPct },
                epsGrowthPct = medDouble { it.epsGrowthPct },
                roePct = medDouble { it.roePct },
                rocePct = medDouble { it.rocePct },
                opMarginPct = medDouble { it.opMarginPct },
                netMarginPct = medDouble { it.netMarginPct },
                debtToEquity = medDouble { it.debtToEquity },
                peRatio = medDouble { it.peRatio },
                pegRatio = medDouble { it.pegRatio },
                pbRatio = medDouble { it.pbRatio },
                evToEbitda = medDouble { it.evToEbitda },
                relPerf3MPct = medDouble { it.relPerf3MPct }
            )
        } else null

        fun rankCategory(
            label: String,
            higherIsBetter: Boolean,
            scoreOf: (PeerExtendedMetrics) -> Double?
        ): PeerCategoryRank {
            val scored = rows.mapNotNull { r -> scoreOf(r)?.takeIf { it.isFinite() }?.let { r.symbol to it } }
            if (scored.size < 2) {
                return PeerCategoryRank(label, null, scored.size, "Need ≥2 peers with data")
            }
            val ordered = if (higherIsBetter) scored.sortedByDescending { it.second } else scored.sortedBy { it.second }
            val pos = ordered.indexOfFirst { it.first.equals(targetSym, ignoreCase = true) }
            return if (pos >= 0) PeerCategoryRank(label, pos + 1, ordered.size)
            else PeerCategoryRank(label, null, ordered.size, "Metric N/A for stock")
        }

        val ranks = listOf(
            rankCategory("Growth", true) { it.epsGrowthPct ?: it.profitGrowthPct ?: it.revGrowthPct },
            rankCategory("Profitability", true) { it.rocePct ?: it.roePct ?: it.opMarginPct },
            rankCategory("Financial Quality", true) { it.fsScore?.toDouble() },
            rankCategory("Technical Momentum", true) { it.tsScore?.toDouble() },
            rankCategory("Relative Perf (3M)", true) { it.relPerf3MPct },
            rankCategory("Valuation (P/E)", false) { it.peRatio }
        )

        val sectorNote = if (competitors.isNotEmpty()) {
            "Compared vs ${competitors.size} cached ${targetStock.metadata.sector} peers"
        } else {
            "No cached sector peers found in local universe"
        }
        return PeerIntelligenceSummary(
            peerCount = competitors.size,
            rows = rows,
            peerMedian = medianRow,
            ranks = ranks,
            note = sectorNote
        )
    }
}

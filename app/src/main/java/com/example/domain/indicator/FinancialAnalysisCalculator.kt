package com.example.domain.indicator

import com.example.domain.model.DataFreshnessInfo
import com.example.domain.model.DataFreshnessLevel
import com.example.domain.model.FinancialPeriodPoint
import com.example.domain.model.IntradayStock
import com.example.domain.model.PnlGrowthRow
import com.example.domain.model.PriceAlertType
import com.example.domain.model.ShareholdingRow
import com.example.domain.model.StockPriceAlert
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

object FinancialAnalysisCalculator {

    private const val SECONDS_PER_DAY = 86_400.0
    private const val DAYS_PER_YEAR = 365.25

    fun computeGrowthPct(current: Double?, prior: Double?): Double? {
        if (current == null || prior == null) return null
        if (!current.isFinite() || !prior.isFinite()) return null
        if (prior == 0.0) return null
        val pct = ((current - prior) / abs(prior)) * 100.0
        return pct.takeIf { it.isFinite() }
    }

    fun computeCagrPct(latestValue: Double?, baseValue: Double?, years: Double): Double? {
        if (latestValue == null || baseValue == null) return null
        if (!latestValue.isFinite() || !baseValue.isFinite()) return null
        if (years <= 0.0 || latestValue <= 0.0 || baseValue <= 0.0) return null
        val ratio = latestValue / baseValue
        if (!ratio.isFinite() || ratio <= 0.0) return null
        val cagr = (ratio.pow(1.0 / years) - 1.0) * 100.0
        return cagr.takeIf { it.isFinite() }
    }

    /**
     * Resolves EBITDA from direct EBITDA when available, or derives it from
     * Operating Profit + Depreciation & Amortization when direct EBITDA is missing.
     */
    fun computeEbitda(
        directEbitda: Double?,
        operatingProfit: Double?,
        depreciationAndAmortization: Double?
    ): Double? {
        directEbitda?.takeIf { it.isFinite() }?.let { return it }
        val op = operatingProfit?.takeIf { it.isFinite() } ?: return null
        val da = depreciationAndAmortization?.takeIf { it.isFinite() } ?: return null
        return (op + abs(da)).takeIf { it.isFinite() }
    }

    /**
     * Computes EBITDA Margin % = (EBITDA / Revenue) * 100 when valid revenue (> 0) and EBITDA exist,
     * falling back to a verified provider-reported EBITDA margin percentage if either operand is missing.
     */
    fun computeEbitdaMarginPct(
        ebitda: Double?,
        revenue: Double?,
        directEbitdaMarginPct: Double? = null
    ): Double? {
        if (ebitda != null && revenue != null && ebitda.isFinite() && revenue.isFinite() && revenue > 0.0) {
            val pct = (ebitda / revenue) * 100.0
            if (pct.isFinite()) return pct
        }
        return directEbitdaMarginPct?.takeIf { it.isFinite() }
    }

    fun buildPnlGrowthRow(
        metricName: String,
        annualSeries: List<FinancialPeriodPoint>,
        quarterlySeries: List<FinancialPeriodPoint>,
        fallbackQoqPct: Double? = null,
        fallbackQoyPct: Double? = null,
        fallbackTtmYoyPct: Double? = null,
        fallbackYoyPct: Double? = null
    ): PnlGrowthRow {
        val sortedQ = quarterlySeries
            .filter { it.value.isFinite() }
            .distinctBy { it.epochSeconds }
            .sortedByDescending { it.epochSeconds }

        val sortedA = annualSeries
            .filter { it.value.isFinite() }
            .distinctBy { it.epochSeconds }
            .sortedByDescending { it.epochSeconds }

        // 1. QOQ: ((Current Quarter - Previous Quarter) / |Previous Quarter|) * 100 (~60..135 days gap)
        val computedQoq = if (sortedQ.size >= 2) {
            val latest = sortedQ[0]
            val prev = sortedQ[1]
            val dayGap = (latest.epochSeconds - prev.epochSeconds) / SECONDS_PER_DAY
            if (dayGap in 60.0..135.0) computeGrowthPct(latest.value, prev.value) else null
        } else null

        // 2. QOY (Quarterly YoY): ((Current Quarter - Same Quarter Previous Year) / |Same Quarter Previous Year|) * 100
        val computedQoy = if (sortedQ.size >= 2) {
            val latest = sortedQ[0]
            val yearAgoQ = findNearestByDayGap(sortedQ, latest.epochSeconds, targetDays = DAYS_PER_YEAR, toleranceDays = 50.0)
            computeGrowthPct(latest.value, yearAgoQ?.value)
        } else null

        // 3. TTM: ((Sum of Last 4 Quarters - Sum of Prior 4 Quarters) / |Sum of Prior 4 Quarters|) * 100 (8 consecutive quarters required)
        val computedTtmYoy = if (sortedQ.size >= 8) {
            val all8 = sortedQ.subList(0, 8)
            if (areQuarterlySpansContiguous(all8)) {
                val ttmCur = all8.subList(0, 4).sumOf { it.value }
                val ttmPrev = all8.subList(4, 8).sumOf { it.value }
                computeGrowthPct(ttmCur, ttmPrev)
            } else null
        } else null

        // 4. YOY (Annual Fiscal Year): ((Current FY - Previous FY) / |Previous FY|) * 100 (strictly FY, never TTM)
        val computedYoy = if (sortedA.size >= 2) {
            val latestA = sortedA[0]
            val prevA = findNearestByDayGap(
                points = sortedA,
                latestEpochSec = latestA.epochSeconds,
                targetDays = DAYS_PER_YEAR,
                toleranceDays = 55.0
            )
            computeGrowthPct(latestA.value, prevA?.value)
        } else null

        // 5. 3Y CAGR from verified annual FY statements
        val computed3YCagr = if (sortedA.size >= 2) {
            val latestA = sortedA[0]
            val base3Y = findNearestByDayGap(
                points = sortedA,
                latestEpochSec = latestA.epochSeconds,
                targetDays = 3.0 * DAYS_PER_YEAR,
                toleranceDays = 110.0
            )
            if (base3Y != null) {
                val exactYears = ((latestA.epochSeconds - base3Y.epochSeconds) / (SECONDS_PER_DAY * DAYS_PER_YEAR))
                    .roundToLong()
                    .coerceAtLeast(3L)
                    .toDouble()
                computeCagrPct(latestA.value, base3Y.value, exactYears)
            } else null
        } else null

        // 6. 5Y CAGR from verified annual FY statements
        val computed5YCagr = if (sortedA.size >= 2) {
            val latestA = sortedA[0]
            val base5Y = findNearestByDayGap(
                points = sortedA,
                latestEpochSec = latestA.epochSeconds,
                targetDays = 5.0 * DAYS_PER_YEAR,
                toleranceDays = 120.0
            )
            if (base5Y != null) {
                val exactYears = ((latestA.epochSeconds - base5Y.epochSeconds) / (SECONDS_PER_DAY * DAYS_PER_YEAR))
                    .roundToLong()
                    .coerceAtLeast(5L)
                    .toDouble()
                computeCagrPct(latestA.value, base5Y.value, exactYears)
            } else null
        } else null

        return PnlGrowthRow(
            metricName = metricName,
            qoqPct = computedQoq ?: fallbackQoqPct?.takeIf { it.isFinite() },
            qoyPct = computedQoy ?: fallbackQoyPct?.takeIf { it.isFinite() },
            ttmYoyPct = computedTtmYoy ?: fallbackTtmYoyPct?.takeIf { it.isFinite() },
            cagr3YPct = computed3YCagr,
            cagr5YPct = computed5YCagr,
            yoyPct = computedYoy ?: fallbackYoyPct?.takeIf { it.isFinite() }
        )
    }

    private fun findNearestByDayGap(
        points: List<FinancialPeriodPoint>,
        latestEpochSec: Long,
        targetDays: Double,
        toleranceDays: Double
    ): FinancialPeriodPoint? {
        var best: FinancialPeriodPoint? = null
        var bestDiff = Double.MAX_VALUE
        for (i in 1 until points.size) {
            val pt = points[i]
            val days = (latestEpochSec - pt.epochSeconds) / SECONDS_PER_DAY
            val diff = abs(days - targetDays)
            if (diff <= toleranceDays && diff < bestDiff) {
                best = pt
                bestDiff = diff
            }
        }
        return best
    }

    private fun areQuarterlySpansContiguous(quartersDesc: List<FinancialPeriodPoint>): Boolean {
        if (quartersDesc.size < 4) return false
        for (i in 0 until quartersDesc.lastIndex) {
            val gapDays = (quartersDesc[i].epochSeconds - quartersDesc[i + 1].epochSeconds) / SECONDS_PER_DAY
            if (gapDays !in 60.0..135.0) return false
        }
        return true
    }

    fun buildShareholdingRow(
        holderGroup: String,
        latestPct: Double?,
        previousPct: Double?
    ): ShareholdingRow {
        val cleanLatest = latestPct?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val cleanPrev = previousPct?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val qoqPp = if (cleanLatest != null && cleanPrev != null) {
            cleanLatest - cleanPrev
        } else null
        return ShareholdingRow(
            holderGroup = holderGroup,
            latestPct = cleanLatest,
            previousPct = cleanPrev,
            qoqChangePp = qoqPp
        )
    }

    fun classifyFreshness(
        lastUpdatedMillis: Long,
        isFromCache: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): DataFreshnessInfo {
        if (lastUpdatedMillis <= 0L) {
            return DataFreshnessInfo(
                level = DataFreshnessLevel.STALE,
                label = DataFreshnessLevel.STALE.label,
                detail = "No live timestamp"
            )
        }
        val ageMillis = (nowMillis - lastUpdatedMillis).coerceAtLeast(0L)
        val ageText = formatAge(ageMillis)

        if (isFromCache || ageMillis > STALE_THRESHOLD_MS) {
            return DataFreshnessInfo(
                level = DataFreshnessLevel.STALE,
                label = DataFreshnessLevel.STALE.label,
                detail = if (isFromCache) "Offline cache • $ageText" else "Updated $ageText ago"
            )
        }

        if (ageMillis <= REALTIME_THRESHOLD_MS) {
            val marketOpen = isNseMarketOpen(nowMillis)
            return DataFreshnessInfo(
                level = DataFreshnessLevel.REAL_TIME,
                label = DataFreshnessLevel.REAL_TIME.label,
                detail = if (marketOpen) "Live • $ageText" else "Synced • $ageText"
            )
        }

        return DataFreshnessInfo(
            level = DataFreshnessLevel.DELAYED,
            label = DataFreshnessLevel.DELAYED.label,
            detail = "Delayed • $ageText ago"
        )
    }

    private fun isNseMarketOpen(nowMillis: Long): Boolean {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"), Locale.US).apply {
            timeInMillis = nowMillis
        }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return false
        val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minutesOfDay in (9 * 60 + 15)..(15 * 60 + 30)
    }

    private fun formatAge(ageMillis: Long): String {
        val secs = ageMillis / 1000L
        return when {
            secs < 60L -> "${secs}s"
            secs < 3_600L -> "${secs / 60L}m"
            secs < 86_400L -> "${secs / 3_600L}h"
            else -> "${secs / 86_400L}d"
        }
    }

    fun shouldTriggerAlert(alert: StockPriceAlert, livePrice: Double): Boolean {
        if (!alert.isEnabled || alert.isTriggered) return false
        if (!livePrice.isFinite() || livePrice <= 0.0) return false
        if (!alert.targetPrice.isFinite() || alert.targetPrice <= 0.0) return false
        return when (alert.alertType) {
            PriceAlertType.BUY -> livePrice <= alert.targetPrice
            PriceAlertType.SELL -> livePrice >= alert.targetPrice
        }
    }

    fun evaluateTriggeredAlerts(
        alerts: List<StockPriceAlert>,
        stocksBySymbol: Map<String, IntradayStock>
    ): List<Pair<StockPriceAlert, Double>> {
        if (alerts.isEmpty() || stocksBySymbol.isEmpty()) return emptyList()
        val triggered = mutableListOf<Pair<StockPriceAlert, Double>>()
        for (alert in alerts) {
            val stock = stocksBySymbol[alert.symbol] ?: continue
            if (stock.isFromCache) continue
            if (shouldTriggerAlert(alert, stock.lastPrice)) {
                triggered.add(alert to stock.lastPrice)
            }
        }
        return triggered
    }

    fun isQuoteStale(
        lastUpdatedMillis: Long,
        isFromCache: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (lastUpdatedMillis <= 0L || isFromCache) return true
        return (nowMillis - lastUpdatedMillis).coerceAtLeast(0L) > REALTIME_THRESHOLD_MS
    }

    const val REALTIME_THRESHOLD_MS = 60_000L
    private const val STALE_THRESHOLD_MS = 15L * 60L * 1000L
}

package com.example.widget

import android.content.Context
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.model.IntradayStock
import com.example.domain.model.PortfolioHolding
import com.example.ui.viewmodel.PortfolioUiState
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

import kotlin.math.abs

@Serializable
data class PortfolioWidgetHoldingRow(
    val symbol: String,
    val ticker: String,
    val ltp: Double,
    val dayChangeInr: Double = 0.0,
    val dayChangePct: Double,
    val holdingPnlPct: Double,
    val currentValue: Double,
    val holdingPnlInr: Double = 0.0,
    val fsScore: Int? = null,
    val fsTier: String? = null,
    val ssScore: Int? = null
)

@Serializable
data class PortfolioWidgetSnapshot(
    val totalValue: Double = 0.0,
    val totalInvested: Double = 0.0,
    val overallPnlPct: Double = 0.0,
    val dayChangePct: Double = 0.0,
    val updatedAtMillis: Long = 0L,
    val holdings: List<PortfolioWidgetHoldingRow> = emptyList(),
    val dayChangeInr: Double = 0.0,
    val sparklinePoints: List<Double> = emptyList()
)

object PortfolioWidgetDataStore {
    private const val PREFS_NAME = "grow_portfolio_widget_prefs"
    private const val KEY_SNAPSHOT_JSON = "portfolio_widget_snapshot_v1"
    private const val KEY_LAST_WIDGET_SYNC_MILLIS = "last_widget_sync_millis"
    private const val KEY_LAST_PRICE_SIGNATURE = "last_widget_price_sig_v1"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Formats an INR value compactly for the homescreen widget (`₹1.2Cr`, `₹2.4L`, `₹32.7k`, `₹159`, `₹0.93`).
     * Returns `"—"` for `null`, `NaN`, or infinite inputs.
     * When [showSign] is true, places `+` or Unicode minus `−` before the `₹` symbol.
     */
    fun formatCompactInr(amount: Double?, showSign: Boolean = false): String {
        if (amount == null || amount.isNaN() || amount.isInfinite()) return "—"
        val safe = if (abs(amount) > 1e-9) amount else 0.0
        val a = abs(safe)
        val body = when {
            a >= 1_00_00_000.0 -> {
                val formatted = String.format(Locale.US, "%.2f", a / 1_00_00_000.0)
                    .let { if (it.endsWith("0")) it.dropLast(1) else it }
                "₹${formatted}Cr"
            }
            a >= 1_00_000.0 -> String.format(Locale.US, "₹%.1fL", a / 1_00_000.0)
            a >= 1_000.0 -> String.format(Locale.US, "₹%.1fk", a / 1_000.0)
            a >= 10.0 -> String.format(Locale.US, "₹%.0f", a)
            else -> String.format(Locale.US, "₹%.2f", a)
        }
        return if (showSign) {
            val sign = if (safe >= 0.0) "+" else "−"
            "$sign$body"
        } else {
            if (safe < 0.0) "−$body" else body
        }
    }

    /**
     * Formats signed compact INR paired with bracketed signed percentage, e.g. `−₹159 (−0.5%)` or `+₹1.2k (+3.4%)`.
     * Uses a valid Java format pattern (never `%.*f`) and returns `"—"` for null or non-finite values.
     */
    fun formatSignedCompactInrWithPct(
        amountInr: Double?,
        pct: Double?,
        pctDecimals: Int = 2
    ): String {
        val inrText = formatCompactInr(amountInr, showSign = true)
        if (inrText == "—") return "—"
        if (pct == null || pct.isNaN() || pct.isInfinite()) return inrText
        val safePct = if (abs(pct) > 1e-9) pct else 0.0
        val pctSign = if (safePct >= 0.0) "+" else "−"
        val safeDecimals = pctDecimals.coerceIn(0, 4)
        val pctFormatted = String.format(Locale.US, "%.${safeDecimals}f", abs(safePct))
        return "$inrText ($pctSign$pctFormatted%)"
    }

    fun getLastWidgetSyncMillis(context: Context): Long {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_WIDGET_SYNC_MILLIS, 0L)
    }

    fun saveSnapshot(context: Context, snapshot: PortfolioWidgetSnapshot) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val syncTs = if (snapshot.updatedAtMillis > 0L) snapshot.updatedAtMillis else System.currentTimeMillis()
        val sig = buildPriceSignature(snapshot)
        val previousSig = prefs.getString(KEY_LAST_PRICE_SIGNATURE, null)
        val existingRaw = prefs.getString(KEY_SNAPSHOT_JSON, null)

        // Skip redundant full JSON re-serialization/write when prices & holdings are unchanged
        // (still update heartbeat + timestamp when needed).
        if (existingRaw != null && sig == previousSig) {
            val prevSync = prefs.getLong(KEY_LAST_WIDGET_SYNC_MILLIS, 0L)
            if ((syncTs - prevSync) < 30_000L) {
                prefs.edit().putLong(KEY_LAST_WIDGET_SYNC_MILLIS, syncTs).apply()
                return
            }
        }

        val encoded = runCatching { json.encodeToString(snapshot) }.getOrNull() ?: return
        prefs.edit()
            .putString(KEY_SNAPSHOT_JSON, encoded)
            .putString(KEY_LAST_PRICE_SIGNATURE, sig)
            .putLong(KEY_LAST_WIDGET_SYNC_MILLIS, syncTs)
            .apply()
    }

    private fun buildPriceSignature(snapshot: PortfolioWidgetSnapshot): String = buildString(snapshot.holdings.size * 20) {
        append(Math.round(snapshot.totalValue * 100.0))
        append('|')
        append(Math.round(snapshot.totalInvested * 100.0))
        append('|')
        for (row in snapshot.holdings) {
            append(row.symbol)
            append(':')
            append(Math.round(row.ltp * 100.0))
            append(':')
            append(Math.round(row.dayChangePct * 100.0))
            append(';')
        }
    }

    fun loadSnapshot(context: Context): PortfolioWidgetSnapshot {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SNAPSHOT_JSON, null)
            ?: return PortfolioWidgetSnapshot()
        return runCatching { json.decodeFromString<PortfolioWidgetSnapshot>(raw) }
            .getOrElse { PortfolioWidgetSnapshot() }
    }

    fun saveFromPortfolioState(context: Context, state: PortfolioUiState) {
        if (state.holdings.isEmpty() && state.isMarketLoading) return
        val rows = ArrayList<PortfolioWidgetHoldingRow>(state.holdings.size)
        var dayDelta = 0.0
        var dayBase = 0.0

        for (item in state.holdings) {
            val stock = item.stock
            val sym = stock?.metadata?.symbol ?: item.holding.symbol
            val ticker = stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: sym.substringBefore('.').uppercase(Locale.US)
            val ltp = stock?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: item.holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: 0.0
            val dayPct = stock?.changePercent?.takeIf { it.isFinite() } ?: 0.0
            val pnlPct = item.pnlPercent.takeIf { it.isFinite() } ?: 0.0
            var perShareDayInr = stock?.change?.takeIf { it.isFinite() } ?: 0.0

            if (stock != null && stock.lastPrice.isFinite() && stock.lastPrice > 0.0) {
                val prevClose = stock.previousClose.takeIf { it.isFinite() && it > 0.0 }
                    ?: (stock.lastPrice - stock.change).takeIf { it.isFinite() && it > 0.0 }
                if (prevClose != null) {
                    val deltaPerShare = (stock.lastPrice - prevClose).takeIf { it.isFinite() } ?: 0.0
                    perShareDayInr = deltaPerShare
                    dayDelta += deltaPerShare * item.holding.quantity
                    dayBase += prevClose * item.holding.quantity
                }
            }

            val currentVal = item.currentValue.takeIf { it.isFinite() } ?: 0.0
            val investedVal = (item.holding.avgBuyPrice * item.holding.quantity)
                .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val holdingPnlInr = if (investedVal > 0.0) (currentVal - investedVal) else 0.0

            val uScores = stock?.let {
                com.example.domain.indicator.UnifiedScoreEngine.resolveOrCompute(it)
            }
            rows.add(
                PortfolioWidgetHoldingRow(
                    symbol = sym,
                    ticker = ticker,
                    ltp = ltp,
                    dayChangeInr = perShareDayInr,
                    dayChangePct = dayPct,
                    holdingPnlPct = pnlPct,
                    currentValue = currentVal,
                    holdingPnlInr = holdingPnlInr.takeIf { it.isFinite() } ?: 0.0,
                    fsScore = uScores?.fsScore,
                    fsTier = uScores?.fsTierLabel,
                    ssScore = uScores?.ssScore
                )
            )
        }

        val dayChangePct = if (dayBase > 0.0) (dayDelta / dayBase) * 100.0 else 0.0
        val existing = loadSnapshot(context)
        val totalVal = state.totalCurrentValue.takeIf { it.isFinite() } ?: 0.0
        val sparkline = buildSparklineFromCandlesOrHistory(
            pairs = state.holdings.map { it.holding to it.stock },
            currentTotalValue = totalVal,
            fallbackHistory = existing.sparklinePoints
        )
        val snapshot = PortfolioWidgetSnapshot(
            totalValue = totalVal,
            totalInvested = state.totalInvested.takeIf { it.isFinite() } ?: 0.0,
            overallPnlPct = state.totalPnlPercent.takeIf { it.isFinite() } ?: 0.0,
            dayChangePct = dayChangePct.takeIf { it.isFinite() } ?: 0.0,
            updatedAtMillis = System.currentTimeMillis(),
            holdings = rows,
            dayChangeInr = dayDelta.takeIf { it.isFinite() } ?: 0.0,
            sparklinePoints = sparkline
        )
        saveSnapshot(context, snapshot)
        PortfolioHoldingsWidgetProvider.updateAllWidgets(context)
    }

    fun buildSnapshotFromLiveQuotes(
        holdings: List<PortfolioHolding>,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): PortfolioWidgetSnapshot {
        if (holdings.isEmpty()) {
            return PortfolioWidgetSnapshot(updatedAtMillis = nowMillis)
        }
        val bySymbol = HashMap<String, IntradayStock>(stocks.size * 2)
        val byTicker = HashMap<String, IntradayStock>(stocks.size * 2)
        for (stock in stocks) {
            bySymbol[stock.metadata.symbol.uppercase(Locale.US)] = stock
            val norm = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
            if (norm.isNotEmpty() && norm !in byTicker) {
                byTicker[norm] = stock
            }
        }

        val rows = ArrayList<PortfolioWidgetHoldingRow>(holdings.size)
        var totalInvested = 0.0
        var totalCurrent = 0.0
        var dayDelta = 0.0
        var dayBase = 0.0

        for (holding in holdings) {
            val upper = holding.symbol.uppercase(Locale.US)
            val normTicker = ExchangeDeduplicator.normalizeTicker(upper, upper)
            val stock = bySymbol[upper] ?: byTicker[normTicker]
            val resolvedSym = stock?.metadata?.symbol ?: holding.symbol
            val ticker = stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: resolvedSym.substringBefore('.').uppercase(Locale.US)
            val ltp = stock?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: 0.0
            val buyPrice = if (holding.avgBuyPrice > 0.0) holding.avgBuyPrice else ltp
            val invested = buyPrice * holding.quantity
            val current = ltp * holding.quantity
            val pnlPct = if (invested > 0.0) ((current - invested) / invested) * 100.0 else 0.0
            val dayPct = stock?.changePercent?.takeIf { it.isFinite() } ?: 0.0
            var perShareDayInr = stock?.change?.takeIf { it.isFinite() } ?: 0.0

            totalInvested += invested
            totalCurrent += current

            if (stock != null && stock.lastPrice.isFinite() && stock.lastPrice > 0.0) {
                val prevClose = stock.previousClose.takeIf { it.isFinite() && it > 0.0 }
                    ?: (stock.lastPrice - stock.change).takeIf { it.isFinite() && it > 0.0 }
                if (prevClose != null) {
                    val deltaPerShare = (stock.lastPrice - prevClose).takeIf { it.isFinite() } ?: 0.0
                    perShareDayInr = deltaPerShare
                    dayDelta += deltaPerShare * holding.quantity
                    dayBase += prevClose * holding.quantity
                }
            }

            val holdingPnlInr = (current - invested).takeIf { it.isFinite() } ?: 0.0
            val uScores = stock?.let {
                com.example.domain.indicator.UnifiedScoreEngine.resolveOrCompute(it)
            }
            rows.add(
                PortfolioWidgetHoldingRow(
                    symbol = resolvedSym,
                    ticker = ticker,
                    ltp = ltp,
                    dayChangeInr = perShareDayInr,
                    dayChangePct = dayPct,
                    holdingPnlPct = pnlPct.takeIf { it.isFinite() } ?: 0.0,
                    currentValue = current.takeIf { it.isFinite() } ?: 0.0,
                    holdingPnlInr = holdingPnlInr,
                    fsScore = uScores?.fsScore,
                    fsTier = uScores?.fsTierLabel,
                    ssScore = uScores?.ssScore
                )
            )
        }

        val overallPnlPct = if (totalInvested > 0.0) {
            ((totalCurrent - totalInvested) / totalInvested) * 100.0
        } else {
            0.0
        }
        val dayChangePct = if (dayBase > 0.0) (dayDelta / dayBase) * 100.0 else 0.0

        val holdingPairs = holdings.map { holding ->
            val upper = holding.symbol.uppercase(Locale.US)
            val normTicker = ExchangeDeduplicator.normalizeTicker(upper, upper)
            holding to (bySymbol[upper] ?: byTicker[normTicker])
        }
        val sparkline = buildSparklineFromCandlesOrHistory(
            pairs = holdingPairs,
            currentTotalValue = totalCurrent.takeIf { it.isFinite() } ?: 0.0,
            fallbackHistory = emptyList()
        )

        return PortfolioWidgetSnapshot(
            totalValue = totalCurrent.takeIf { it.isFinite() } ?: 0.0,
            totalInvested = totalInvested.takeIf { it.isFinite() } ?: 0.0,
            overallPnlPct = overallPnlPct.takeIf { it.isFinite() } ?: 0.0,
            dayChangePct = dayChangePct.takeIf { it.isFinite() } ?: 0.0,
            updatedAtMillis = nowMillis,
            holdings = rows,
            dayChangeInr = dayDelta.takeIf { it.isFinite() } ?: 0.0,
            sparklinePoints = sparkline
        )
    }

    private fun buildSparklineFromCandlesOrHistory(
        pairs: List<Pair<PortfolioHolding, IntradayStock?>>,
        currentTotalValue: Double,
        fallbackHistory: List<Double>,
        maxPoints: Int = 24
    ): List<Double> {
        // Prefer aligned candle closes across holdings so the sparkline reflects intraday movement
        val maxCandles = pairs.maxOfOrNull { it.second?.candles?.size ?: 0 } ?: 0
        if (maxCandles >= 2) {
            val sampleCount = minOf(maxCandles, maxPoints)
            val series = DoubleArray(sampleCount)
            for ((holding, stock) in pairs) {
                val qty = holding.quantity
                if (!qty.isFinite() || qty <= 0.0) continue
                val candles = stock?.candles.orEmpty()
                val fallbackPrice = stock?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                    ?: holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: 0.0
                if (candles.size >= 2) {
                    val lastIdx = candles.lastIndex
                    for (i in 0 until sampleCount) {
                        val mappedIdx = if (sampleCount == 1) lastIdx else {
                            ((i.toDouble() / (sampleCount - 1)) * lastIdx).toInt().coerceIn(0, lastIdx)
                        }
                        val close = candles[mappedIdx].close.takeIf { it.isFinite() && it > 0.0 } ?: fallbackPrice
                        series[i] += close * qty
                    }
                } else if (fallbackPrice > 0.0) {
                    val contrib = fallbackPrice * qty
                    for (i in 0 until sampleCount) {
                        series[i] += contrib
                    }
                }
            }
            val cleaned = series.filter { it.isFinite() && it > 0.0 }
            if (cleaned.size >= 2) return cleaned
        }

        // Fall back to appending current value onto rolling persisted sparkline history
        val history = fallbackHistory.filter { it.isFinite() && it > 0.0 }.toMutableList()
        if (currentTotalValue.isFinite() && currentTotalValue > 0.0) {
            if (history.isEmpty() || abs(history.last() - currentTotalValue) > 0.01) {
                history.add(currentTotalValue)
            }
        }
        return if (history.size > maxPoints) history.takeLast(maxPoints) else history
    }
}

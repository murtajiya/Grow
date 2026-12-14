package com.example.notifications

import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.model.IntradayStock
import com.example.util.MarketHoursUtil
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Serializable
data class ScreenerSeenBaseline(
    val tradingDayKey: String,
    val seenSymbols: Set<String> = emptySet(),
    val criteriaHash: Int = 0
)

@Serializable
data class NewDetectedStockEntry(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val exchange: String = "NSE",
    val detectedAtMillis: Long,
    val screenerId: String,
    val screenerName: String,
    val detectedPrice: Double = 0.0,
    val detectedChangePercent: Double = 0.0
)

@Serializable
data class NewStockAlertNotificationItem(
    val id: String,
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val exchange: String = "NSE",
    val screenerId: String,
    val screenerName: String,
    val detectedAtMillis: Long,
    val detectedPrice: Double = 0.0,
    val detectedChangePercent: Double = 0.0,
    val isRead: Boolean = false
)

data class NewStockDiffResult(
    val newMatches: List<IntradayStock>,
    val updatedBaseline: ScreenerSeenBaseline,
    val wasSeededOnly: Boolean
)

/**
 * Pure, deterministic deduplication tracker and history/watchlist builders for new screener stock alerts.
 * - First observation when alerts are armed (or when active screener criteria change) seeds existing
 *   stocks as the baseline (0 alerts, no false spam).
 * - Subsequent checks return ONLY stocks whose symbol has never been seen in the current IST trading day.
 * - On a new IST trading day for an already-armed screener, resets seen symbols so fresh next-day entries alert once.
 */
object ScreenerNewStockAlertTracker {

    const val ACTIVE_SCREENER_ALERT_ID = "__active_screener__"
    const val BUILTIN_ALERT_PREFIX = "builtin_"
    private val indianLocale = Locale("en", "IN")
    private val stableHashJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * Computes a deterministic, cross-process hash for [ScreenerCriteria].
     * Kotlin/JVM `Enum.hashCode()` uses identity hash codes that change on every process restart,
     * which previously caused every app launch or background WorkManager run to falsely treat
     * unchanged criteria as "changed" and silently suppress new-stock notifications.
     */
    fun stableCriteriaHash(criteria: ScreenerCriteria): Int {
        val canonical = runCatching {
            val snapshot = criteria.copy(query = "").toSavedScreener(
                id = "__stable__",
                name = "__stable__",
                createdAtMillis = 0L
            )
            stableHashJson.encodeToString(snapshot)
        }.getOrElse {
            "${criteria.screenerTab.name}|${criteria.timeframe.name}|${criteria.marketCapMin.name}|${criteria.conditionConfig.isCustomized}"
        }
        val h = canonical.hashCode()
        return if (h == 0) 1 else h
    }

    fun builtInAlertId(tab: com.example.domain.model.GrowwScreenerTab): String =
        "$BUILTIN_ALERT_PREFIX${tab.name.lowercase(Locale.US)}"

    fun builtInTabFromAlertId(alertId: String): com.example.domain.model.GrowwScreenerTab? {
        if (!alertId.startsWith(BUILTIN_ALERT_PREFIX)) return null
        val suffix = alertId.removePrefix(BUILTIN_ALERT_PREFIX)
        return com.example.domain.model.GrowwScreenerTab.entries.firstOrNull {
            it.name.equals(suffix, ignoreCase = true)
        }
    }

    fun istTradingDayKey(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun formatDetectionTimeIst(millis: Long): String {
        if (millis <= 0L) return "—"
        val sdf = SimpleDateFormat("hh:mm:ss a", indianLocale).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return "${sdf.format(Date(millis))} IST"
    }

    fun formatDetectionDateTimeIst(millis: Long): String {
        if (millis <= 0L) return "—"
        val sdf = SimpleDateFormat("dd MMM yyyy • hh:mm:ss a", indianLocale).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return "${sdf.format(Date(millis))} IST"
    }

    fun diffNewStocks(
        currentMatches: List<IntradayStock>,
        previousBaseline: ScreenerSeenBaseline?,
        nowMillis: Long = System.currentTimeMillis(),
        criteriaHash: Int = 0
    ): NewStockDiffResult {
        val todayKey = istTradingDayKey(nowMillis)
        val currentSymbols = currentMatches.mapTo(LinkedHashSet(currentMatches.size)) {
            it.metadata.symbol.uppercase(Locale.US)
        }

        // First time arming this screener, or active screener criteria changed:
        // seed current stocks as baseline without firing false alerts.
        val criteriaChanged = previousBaseline != null &&
            criteriaHash != 0 &&
            previousBaseline.criteriaHash != 0 &&
            previousBaseline.criteriaHash != criteriaHash

        if (previousBaseline == null || criteriaChanged) {
            return NewStockDiffResult(
                newMatches = emptyList(),
                updatedBaseline = ScreenerSeenBaseline(
                    tradingDayKey = todayKey,
                    seenSymbols = currentSymbols,
                    criteriaHash = criteriaHash
                ),
                wasSeededOnly = true
            )
        }

        // Already armed on a previous trading day: reset seen set for the new IST market day.
        val effectiveSeen = if (previousBaseline.tradingDayKey == todayKey) {
            previousBaseline.seenSymbols
        } else {
            emptySet()
        }

        val newMatches = currentMatches.filter { stock ->
            stock.metadata.symbol.uppercase(Locale.US) !in effectiveSeen
        }
        val mergedSeen = HashSet<String>(effectiveSeen.size + currentSymbols.size).apply {
            addAll(effectiveSeen)
            addAll(currentSymbols)
        }

        return NewStockDiffResult(
            newMatches = newMatches,
            updatedBaseline = ScreenerSeenBaseline(
                tradingDayKey = todayKey,
                seenSymbols = mergedSeen,
                criteriaHash = criteriaHash
            ),
            wasSeededOnly = false
        )
    }

    fun toDetectedWatchlistEntries(
        screenerId: String,
        screenerName: String,
        newStocks: List<IntradayStock>,
        detectedAtMillis: Long
    ): List<NewDetectedStockEntry> {
        return newStocks.map { stock ->
            val symbol = stock.metadata.symbol
            val ticker = stock.metadata.ticker.ifBlank { symbol.substringBefore('.') }
            val companyName = stock.metadata.companyName.ifBlank { ticker }
            NewDetectedStockEntry(
                symbol = symbol,
                ticker = ticker,
                companyName = companyName,
                exchange = stock.metadata.exchange.ifBlank { "NSE" },
                detectedAtMillis = detectedAtMillis,
                screenerId = screenerId,
                screenerName = screenerName,
                detectedPrice = stock.lastPrice,
                detectedChangePercent = stock.changePercent
            )
        }
    }

    fun toNotificationHistoryItems(
        screenerId: String,
        screenerName: String,
        newStocks: List<IntradayStock>,
        detectedAtMillis: Long
    ): List<NewStockAlertNotificationItem> {
        val dayKey = istTradingDayKey(detectedAtMillis)
        return newStocks.map { stock ->
            val symbol = stock.metadata.symbol
            val ticker = stock.metadata.ticker.ifBlank { symbol.substringBefore('.') }
            val companyName = stock.metadata.companyName.ifBlank { ticker }
            val normalizedSym = symbol.uppercase(Locale.US)
            NewStockAlertNotificationItem(
                id = "$dayKey|$screenerId|$normalizedSym",
                symbol = symbol,
                ticker = ticker,
                companyName = companyName,
                exchange = stock.metadata.exchange.ifBlank { "NSE" },
                screenerId = screenerId,
                screenerName = screenerName,
                detectedAtMillis = detectedAtMillis,
                detectedPrice = stock.lastPrice,
                detectedChangePercent = stock.changePercent,
                isRead = false
            )
        }
    }

    fun mergeNewDetectedWatchlist(
        existing: List<NewDetectedStockEntry>,
        additions: List<NewDetectedStockEntry>,
        maxItems: Int = 200
    ): List<NewDetectedStockEntry> {
        if (additions.isEmpty()) return existing
        val bySymbol = LinkedHashMap<String, NewDetectedStockEntry>(existing.size + additions.size)
        for (item in existing) {
            bySymbol[item.symbol.uppercase(Locale.US)] = item
        }
        for (item in additions) {
            val key = item.symbol.uppercase(Locale.US)
            val prev = bySymbol[key]
            if (prev == null || item.detectedAtMillis >= prev.detectedAtMillis) {
                bySymbol[key] = item
            }
        }
        return bySymbol.values
            .sortedByDescending { it.detectedAtMillis }
            .take(maxItems)
    }

    fun appendNotificationHistory(
        existing: List<NewStockAlertNotificationItem>,
        additions: List<NewStockAlertNotificationItem>,
        maxItems: Int = 200
    ): List<NewStockAlertNotificationItem> {
        if (additions.isEmpty()) return existing
        val existingIds = existing.mapTo(HashSet(existing.size)) { it.id }
        val uniqueNew = additions.filter { item -> existingIds.add(item.id) }
        if (uniqueNew.isEmpty()) return existing
        return (uniqueNew + existing)
            .sortedByDescending { it.detectedAtMillis }
            .take(maxItems)
    }
}

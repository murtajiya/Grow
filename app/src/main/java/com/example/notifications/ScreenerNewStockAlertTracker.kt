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
    val isRead: Boolean = false,
    val hitCount: Int = 1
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
    const val MAX_ALERT_HISTORY_ITEMS = 150
    private val indianLocale = Locale("en", "IN")
    private val stableHashJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * Deterministic Firestore-safe key for deduplicating alert history by screenerId + symbol.
     * Re-hits on the same stock + screener update the existing record in place instead of duplicating.
     */
    fun alertHistoryKey(screenerId: String, symbol: String): String {
        val cleanScreener = screenerId.trim().ifBlank { "screener" }
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(64)
        val cleanSymbol = symbol.trim().uppercase(Locale.US)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(40)
            .ifBlank { "STOCK" }
        return "${cleanScreener}__${cleanSymbol}"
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
        return newStocks.map { stock ->
            val symbol = stock.metadata.symbol
            val ticker = stock.metadata.ticker.ifBlank { symbol.substringBefore('.') }
            val companyName = stock.metadata.companyName.ifBlank { ticker }
            NewStockAlertNotificationItem(
                id = alertHistoryKey(screenerId, symbol),
                symbol = symbol,
                ticker = ticker,
                companyName = companyName,
                exchange = stock.metadata.exchange.ifBlank { "NSE" },
                screenerId = screenerId,
                screenerName = screenerName,
                detectedAtMillis = detectedAtMillis,
                detectedPrice = stock.lastPrice,
                detectedChangePercent = stock.changePercent,
                isRead = false,
                hitCount = 1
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

    /**
     * Deduplicates existing + incoming alert history by stable `screenerId__SYMBOL` key.
     * When a stock re-hits an alert condition later:
     * - Updates `detectedAtMillis` (lastHitTimestamp), latest `detectedPrice` & `detectedChangePercent`
     * - Increments `hitCount`
     * - Resets `isRead = false` so it surfaces as a fresh unread hit
     * - Re-sorts descending by `detectedAtMillis` and caps to [maxItems]
     */
    fun normalizeAndDeduplicateHistory(
        items: List<NewStockAlertNotificationItem>,
        maxItems: Int = MAX_ALERT_HISTORY_ITEMS
    ): List<NewStockAlertNotificationItem> {
        if (items.isEmpty()) return emptyList()
        val byKey = LinkedHashMap<String, NewStockAlertNotificationItem>(items.size)
        for (raw in items) {
            val key = alertHistoryKey(raw.screenerId, raw.symbol)
            val safeHit = raw.hitCount.coerceAtLeast(1)
            val normalized = raw.copy(id = key, hitCount = safeHit)
            val prev = byKey[key]
            if (prev == null) {
                byKey[key] = normalized
            } else {
                val newer = if (normalized.detectedAtMillis >= prev.detectedAtMillis) normalized else prev
                val older = if (normalized.detectedAtMillis >= prev.detectedAtMillis) prev else normalized
                byKey[key] = newer.copy(
                    id = key,
                    detectedPrice = if (newer.detectedPrice > 0.0) newer.detectedPrice else older.detectedPrice,
                    detectedChangePercent = if (newer.detectedPrice > 0.0) newer.detectedChangePercent else older.detectedChangePercent,
                    hitCount = (prev.hitCount + safeHit).coerceAtLeast(1)
                )
            }
        }
        return byKey.values
            .sortedByDescending { it.detectedAtMillis }
            .take(maxItems)
    }

    fun appendNotificationHistory(
        existing: List<NewStockAlertNotificationItem>,
        additions: List<NewStockAlertNotificationItem>,
        maxItems: Int = MAX_ALERT_HISTORY_ITEMS
    ): List<NewStockAlertNotificationItem> {
        val base = normalizeAndDeduplicateHistory(existing, maxItems = maxItems * 2)
        if (additions.isEmpty()) return base.take(maxItems)
        val byKey = LinkedHashMap<String, NewStockAlertNotificationItem>(base.size + additions.size)
        for (item in base) {
            byKey[item.id] = item
        }
        for (raw in additions) {
            val key = alertHistoryKey(raw.screenerId, raw.symbol)
            val incomingHits = raw.hitCount.coerceAtLeast(1)
            val prev = byKey[key]
            if (prev == null) {
                byKey[key] = raw.copy(
                    id = key,
                    hitCount = incomingHits,
                    isRead = false
                )
            } else if (raw.detectedAtMillis >= prev.detectedAtMillis) {
                byKey[key] = prev.copy(
                    id = key,
                    symbol = raw.symbol.ifBlank { prev.symbol },
                    ticker = raw.ticker.ifBlank { prev.ticker },
                    companyName = raw.companyName.ifBlank { prev.companyName },
                    exchange = raw.exchange.ifBlank { prev.exchange },
                    screenerId = raw.screenerId.ifBlank { prev.screenerId },
                    screenerName = raw.screenerName.ifBlank { prev.screenerName },
                    detectedAtMillis = raw.detectedAtMillis,
                    detectedPrice = if (raw.detectedPrice > 0.0) raw.detectedPrice else prev.detectedPrice,
                    detectedChangePercent = raw.detectedChangePercent,
                    isRead = false,
                    hitCount = (prev.hitCount + incomingHits).coerceAtLeast(1)
                )
            } else {
                byKey[key] = prev.copy(
                    hitCount = (prev.hitCount + incomingHits).coerceAtLeast(1)
                )
            }
        }
        return byKey.values
            .sortedByDescending { it.detectedAtMillis }
            .take(maxItems)
    }

    /**
     * Merges a Firestore snapshot with local alert history.
     * - Cloud newer `lastHitTimestamp` wins (fresh hit from another device).
     * - Equal `lastHitTimestamp`: takes cloud `isRead` so read / mark-all-read syncs immediately across devices,
     *   and keeps the highest `hitCount`.
     * - Local strictly newer `lastHitTimestamp` is preserved until local push catches up.
     */
    fun mergeCloudAndLocalAlertHistory(
        local: List<NewStockAlertNotificationItem>,
        cloud: List<NewStockAlertNotificationItem>,
        maxItems: Int = MAX_ALERT_HISTORY_ITEMS
    ): List<NewStockAlertNotificationItem> {
        val localNorm = normalizeAndDeduplicateHistory(local, maxItems = maxItems * 2)
        val cloudNorm = normalizeAndDeduplicateHistory(cloud, maxItems = maxItems * 2)
        val byKey = LinkedHashMap<String, NewStockAlertNotificationItem>(localNorm.size + cloudNorm.size)
        for (item in localNorm) {
            byKey[item.id] = item
        }
        for (remote in cloudNorm) {
            val prev = byKey[remote.id]
            if (prev == null) {
                byKey[remote.id] = remote
            } else if (remote.detectedAtMillis > prev.detectedAtMillis) {
                byKey[remote.id] = remote.copy(
                    detectedPrice = if (remote.detectedPrice > 0.0) remote.detectedPrice else prev.detectedPrice,
                    hitCount = maxOf(remote.hitCount, prev.hitCount)
                )
            } else if (remote.detectedAtMillis == prev.detectedAtMillis) {
                byKey[remote.id] = remote.copy(
                    detectedPrice = if (remote.detectedPrice > 0.0) remote.detectedPrice else prev.detectedPrice,
                    hitCount = maxOf(remote.hitCount, prev.hitCount),
                    isRead = remote.isRead
                )
            }
        }
        return byKey.values
            .sortedByDescending { it.detectedAtMillis }
            .take(maxItems)
    }
}

package com.example.data.repository

import com.example.data.local.RecentSearchEntity
import com.example.data.local.SearchHistoryDao
import com.example.data.local.SearchHistoryEntryType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import java.util.Locale

/**
 * Local Room-backed repository storing up to the last 10 search queries for stocks and screeners
 * so users can jump straight back to previous analysis.
 */
class SearchHistoryRepository(
    private val dao: SearchHistoryDao
) {
    val recentSearches: Flow<List<RecentSearchEntity>> = dao.observeRecentSearches()
        .catch { emit(emptyList()) }

    suspend fun recordQuery(rawQuery: String) {
        val clean = rawQuery.trim()
        if (clean.length < 2) return
        val key = "QUERY:${clean.lowercase(Locale.ROOT)}"
        dao.recordAndTrim(
            RecentSearchEntity(
                normalizedKey = key,
                queryText = clean,
                entryType = SearchHistoryEntryType.QUERY.name,
                targetId = null,
                subtitle = "Search",
                timestampMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordStockSelection(
        symbol: String,
        ticker: String,
        companyName: String
    ) {
        val cleanSymbol = symbol.trim().uppercase(Locale.ROOT)
        val cleanTicker = ticker.trim().uppercase(Locale.ROOT).ifEmpty {
            cleanSymbol.substringBefore('.')
        }
        if (cleanTicker.isEmpty()) return
        dao.recordAndTrim(
            RecentSearchEntity(
                normalizedKey = "STOCK:$cleanSymbol",
                queryText = cleanTicker,
                entryType = SearchHistoryEntryType.STOCK.name,
                targetId = cleanSymbol,
                subtitle = companyName.trim().takeIf { it.isNotEmpty() } ?: "Stock",
                timestampMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordScreenerSelection(
        screenerId: String,
        screenerName: String,
        isCustom: Boolean
    ) {
        val cleanId = screenerId.trim()
        val cleanName = screenerName.trim()
        if (cleanId.isEmpty() || cleanName.isEmpty()) return
        val prefix = if (isCustom) "CUSTOM_SCREENER" else "TAB_SCREENER"
        dao.recordAndTrim(
            RecentSearchEntity(
                normalizedKey = "$prefix:$cleanId",
                queryText = cleanName,
                entryType = SearchHistoryEntryType.SCREENER.name,
                targetId = if (isCustom) "custom:$cleanId" else "tab:$cleanId",
                subtitle = if (isCustom) "Saved Screener" else "Screener",
                timestampMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteEntry(normalizedKey: String) {
        dao.deleteByKey(normalizedKey)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}

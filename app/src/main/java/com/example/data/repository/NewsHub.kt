package com.example.data.repository

import com.example.data.remote.HeldStockQueryItem
import com.example.data.remote.PortfolioNewsRepository
import com.example.data.remote.PortfolioPulseArticle
import com.example.data.remote.StockCorporateEvent
import com.example.data.remote.StockEventsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

data class NewsHubState(
    val articles: List<PortfolioPulseArticle> = emptyList(),
    val queryKey: String = "",
    val isLoading: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val errorMessage: String? = null,
    val events: List<StockCorporateEvent> = emptyList(),
    val eventsQueryKey: String = "",
    val isLoadingEvents: Boolean = false,
    val eventsLastUpdatedMillis: Long = 0L,
    val eventsErrorMessage: String? = null
)

/**
 * Single shared news & corporate-events repository/cache across Portfolio, Watchlist, Screener,
 * and any other tab showing Market Pulse. Guarantees identical articles, corporate events,
 * timestamps, and refresh state with zero duplicate in-flight network requests.
 */
object NewsHub {

    private const val NEWS_CACHE_TTL_MS = com.example.data.remote.DataFreshnessPolicy.TIER_5_NEWS_TTL_MS
    private const val EVENTS_CACHE_TTL_MS = com.example.data.remote.DataFreshnessPolicy.TIER_5_ANNOUNCEMENTS_TTL_MS

    private val newsMutex = Mutex()
    private val eventsMutex = Mutex()
    private val _state = MutableStateFlow(NewsHubState())
    val state: StateFlow<NewsHubState> = _state.asStateFlow()

    suspend fun refreshIfNeeded(
        heldStocks: List<HeldStockQueryItem>,
        forceRefresh: Boolean = false
    ) {
        val cleaned = heldStocks
            .distinctBy { it.ticker.uppercase(Locale.US) }
        val newKey = cleaned
            .map { it.ticker.uppercase(Locale.US) }
            .sorted()
            .joinToString(",")

        if (cleaned.isEmpty()) {
            _state.update {
                it.copy(
                    articles = emptyList(),
                    queryKey = "",
                    isLoading = false,
                    lastUpdatedMillis = 0L,
                    errorMessage = null
                )
            }
            return
        }

        val current = _state.value
        val now = System.currentTimeMillis()
        val cacheFresh = !forceRefresh &&
            current.queryKey == newKey &&
            current.lastUpdatedMillis > 0L &&
            (now - current.lastUpdatedMillis) < NEWS_CACHE_TTL_MS &&
            current.articles.isNotEmpty()
        if (cacheFresh) return

        newsMutex.withLock {
            val latest = _state.value
            val checkTime = System.currentTimeMillis()
            val alreadyFresh = !forceRefresh &&
                latest.queryKey == newKey &&
                latest.lastUpdatedMillis > 0L &&
                (checkTime - latest.lastUpdatedMillis) < NEWS_CACHE_TTL_MS &&
                latest.articles.isNotEmpty()
            if (alreadyFresh) return@withLock

            _state.update {
                it.copy(
                    queryKey = newKey,
                    isLoading = true,
                    errorMessage = null
                )
            }

            val result = PortfolioNewsRepository.fetchHeldStocksNews(
                heldStocks = cleaned,
                forceRefresh = forceRefresh
            )
            val finishedAt = System.currentTimeMillis()
            result
                .onSuccess { fetched ->
                    _state.update { prev ->
                        prev.copy(
                            articles = fetched,
                            queryKey = newKey,
                            isLoading = false,
                            lastUpdatedMillis = finishedAt,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { prev ->
                        prev.copy(
                            queryKey = newKey,
                            isLoading = false,
                            errorMessage = if (prev.articles.isEmpty()) {
                                err.message ?: "Unable to load live headlines"
                            } else {
                                null
                            }
                        )
                    }
                }
        }
    }

    suspend fun refreshEventsIfNeeded(
        symbols: List<String>,
        forceRefresh: Boolean = false
    ) {
        val normalizedSymbols = symbols
            .mapNotNull { it.trim().uppercase(Locale.US).takeIf(String::isNotBlank) }
            .distinctBy { it.substringBefore('.') }
        val newKey = normalizedSymbols
            .map { it.substringBefore('.') }
            .sorted()
            .joinToString(",")

        if (normalizedSymbols.isEmpty()) {
            _state.update {
                it.copy(
                    events = emptyList(),
                    eventsQueryKey = "",
                    isLoadingEvents = false,
                    eventsLastUpdatedMillis = 0L,
                    eventsErrorMessage = null
                )
            }
            return
        }

        val current = _state.value
        val now = System.currentTimeMillis()
        val cacheFresh = !forceRefresh &&
            current.eventsQueryKey == newKey &&
            current.eventsLastUpdatedMillis > 0L &&
            (now - current.eventsLastUpdatedMillis) < EVENTS_CACHE_TTL_MS
        if (cacheFresh) return

        eventsMutex.withLock {
            val latest = _state.value
            val checkTime = System.currentTimeMillis()
            val alreadyFresh = !forceRefresh &&
                latest.eventsQueryKey == newKey &&
                latest.eventsLastUpdatedMillis > 0L &&
                (checkTime - latest.eventsLastUpdatedMillis) < EVENTS_CACHE_TTL_MS
            if (alreadyFresh) return@withLock

            _state.update {
                it.copy(
                    eventsQueryKey = newKey,
                    isLoadingEvents = true,
                    eventsErrorMessage = null
                )
            }

            // Show Room-cached filings instantly while checking TTL / fetching fresh data
            if (_state.value.events.isEmpty()) {
                val cached = StockEventsRepository.loadCachedEvents(normalizedSymbols)
                if (cached.isNotEmpty()) {
                    _state.update { prev ->
                        if (prev.events.isEmpty()) prev.copy(events = cached) else prev
                    }
                }
            }

            val result = StockEventsRepository.fetchCorporateEvents(
                symbols = normalizedSymbols,
                forceRefresh = forceRefresh
            )
            val finishedAt = System.currentTimeMillis()
            result
                .onSuccess { fetched ->
                    _state.update { prev ->
                        prev.copy(
                            events = fetched,
                            eventsQueryKey = newKey,
                            isLoadingEvents = false,
                            eventsLastUpdatedMillis = finishedAt,
                            eventsErrorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { prev ->
                        prev.copy(
                            eventsQueryKey = newKey,
                            isLoadingEvents = false,
                            eventsErrorMessage = if (prev.events.isEmpty()) {
                                err.message ?: "Unable to load corporate events"
                            } else {
                                null
                            }
                        )
                    }
                }
        }
    }

    fun formatUpdatedLabel(lastUpdatedMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (lastUpdatedMillis <= 0L) return ""
        val diffSec = ((nowMillis - lastUpdatedMillis) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 45L -> "Updated just now"
            diffSec < 3600L -> "Updated ${diffSec / 60L}m ago"
            diffSec < 86_400L -> "Updated ${diffSec / 3600L}h ago"
            else -> "Updated ${diffSec / 86_400L}d ago"
        }
    }
}

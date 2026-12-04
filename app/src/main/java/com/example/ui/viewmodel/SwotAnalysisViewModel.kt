package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.SwotCacheStore
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.StockSwotAiService
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class SwotAnalysisViewModelState(
    val activeCanonicalKey: String? = null,
    val statesByKey: Map<String, SwotUiState> = emptyMap(),
    val cachedCount: Int = 0
) {
    val activeState: SwotUiState
        get() = activeCanonicalKey?.let { statesByKey[it] } ?: SwotUiState.Idle

    fun stateFor(symbol: String, companyName: String? = null): SwotUiState {
        val key = SwotAnalysisRepository.canonicalKeyForSymbol(symbol, companyName)
        return statesByKey[key] ?: SwotUiState.Idle
    }
}

/**
 * Dedicated MVVM ViewModel for stock-specific AI SWOT analysis.
 *
 * Integrates with the Firebase AI Logic SDK (`Firebase.ai` via [StockSwotAiService] /
 * [SwotAnalysisRepository]) to transform verified financial statements, ratios,
 * shareholding patterns, corporate announcements, and news into structured SWOT JSON,
 * backed by a canonical NSE/BSE deduplicated local cache ([SwotCacheStore]).
 */
class SwotAnalysisViewModel(
    private val swotRepository: SwotAnalysisRepository = SwotAnalysisRepository()
) : ViewModel() {

    constructor(
        enrichmentRepository: StockEnrichmentRepository,
        swotAiService: StockSwotAiService = PortfolioAiRepository(),
        cacheStore: SwotCacheStore = SwotCacheStore.inMemory()
    ) : this(
        swotRepository = SwotAnalysisRepository(
            enrichmentRepository = enrichmentRepository,
            swotAiService = swotAiService,
            cacheStore = cacheStore
        )
    )

    private val activeKeyFlow = MutableStateFlow<String?>(null)
    private val liveStatesFlow = MutableStateFlow<Map<String, SwotUiState>>(emptyMap())
    private val activeJobs = ConcurrentHashMap<String, Job>()

    val uiState: StateFlow<SwotAnalysisViewModelState> = combine(
        activeKeyFlow,
        liveStatesFlow,
        swotRepository.observeCachedSwotMap()
    ) { activeKey, liveStates, cachedMap ->
        val merged = LinkedHashMap<String, SwotUiState>(cachedMap.size + liveStates.size)
        cachedMap.forEach { (key, analysis) ->
            merged[key] = SwotUiState.Success(analysis = analysis, isFromCache = true)
        }
        liveStates.forEach { (key, state) ->
            merged[key] = state
        }
        SwotAnalysisViewModelState(
            activeCanonicalKey = activeKey,
            statesByKey = merged,
            cachedCount = cachedMap.size
        )
    }.flowOn(Dispatchers.Default).catch { e ->
        Log.w(TAG, "SWOT uiState error: ${e.message}")
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SwotAnalysisViewModelState()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { swotRepository.preloadCache() }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    /**
     * Marks a symbol as active and hydrates any previously cached SWOT analysis from disk
     * without triggering a new AI request.
     */
    fun selectStock(symbol: String, companyName: String? = null) {
        val canonicalKey = SwotAnalysisRepository.canonicalKeyForSymbol(symbol, companyName)
        activeKeyFlow.value = canonicalKey
        viewModelScope.launch {
            val cached = swotRepository.getCachedSwot(symbol, companyName)
            if (cached != null) {
                liveStatesFlow.update { current ->
                    val existing = current[canonicalKey]
                    if (existing == null || existing is SwotUiState.Idle) {
                        current + (canonicalKey to SwotUiState.Success(analysis = cached, isFromCache = true))
                    } else {
                        current
                    }
                }
            }
        }
    }

    /**
     * Processes stock financial data with Firebase AI Logic to generate structured SWOT results,
     * serving the canonical NSE/BSE cache when financial data has not changed unless [forceRefresh] is true.
     */
    fun analyzeStock(
        stock: IntradayStock,
        existingDeepData: StockDeepFinancialData? = null,
        existingNews: NewsSentimentSummary? = null,
        forceRefresh: Boolean = false
    ) {
        val canonicalKey = SwotAnalysisRepository.canonicalKeyForStock(stock)
        activeKeyFlow.value = canonicalKey

        val currentState = liveStatesFlow.value[canonicalKey]
        if (!forceRefresh && currentState is SwotUiState.Loading) {
            return
        }

        if (forceRefresh) {
            activeJobs[canonicalKey]?.cancel()
        }

        val existingCached = resolveCachedAnalysis(canonicalKey, currentState, stock)

        liveStatesFlow.update {
            it + (
                canonicalKey to SwotUiState.Loading(
                    cachedAnalysis = existingCached,
                    statusMessage = if (forceRefresh) {
                        "Refreshing financials, announcements & AI SWOT for ${stock.metadata.ticker}..."
                    } else {
                        "Analyzing ${stock.metadata.ticker} financials, shareholding & news via Firebase AI..."
                    }
                )
            )
        }

        val job = viewModelScope.launch {
            try {
                val result = swotRepository.getOrGenerateSwot(
                    stock = stock,
                    existingDeepData = existingDeepData,
                    existingNews = existingNews,
                    forceRefresh = forceRefresh
                )
                result.fold(
                    onSuccess = { outcome ->
                        liveStatesFlow.update {
                            it + (
                                canonicalKey to SwotUiState.Success(
                                    analysis = outcome.analysis,
                                    isFromCache = outcome.isFromCache
                                )
                            )
                        }
                    },
                    onFailure = { error ->
                        Log.w(TAG, "SWOT generation unavailable for ${stock.metadata.symbol}: ${error.message}")
                        val fallbackCached = existingCached
                            ?: swotRepository.getCachedSwot(stock.metadata.symbol, stock.metadata.companyName)
                        liveStatesFlow.update {
                            it + (
                                canonicalKey to SwotUiState.Error(
                                    message = error.localizedMessage ?: "Unable to generate SWOT analysis.",
                                    cachedAnalysis = fallbackCached
                                )
                            )
                        }
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "SWOT generation timed out for ${stock.metadata.symbol}")
                val fallbackCached = existingCached
                    ?: swotRepository.getCachedSwot(stock.metadata.symbol, stock.metadata.companyName)
                liveStatesFlow.update {
                    it + (
                        canonicalKey to SwotUiState.Error(
                            message = "SWOT analysis timed out. Please retry.",
                            cachedAnalysis = fallbackCached
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "SWOT generation error for ${stock.metadata.symbol}: ${e.message}")
                val fallbackCached = existingCached
                    ?: swotRepository.getCachedSwot(stock.metadata.symbol, stock.metadata.companyName)
                liveStatesFlow.update {
                    it + (
                        canonicalKey to SwotUiState.Error(
                            message = e.localizedMessage ?: "Unable to generate SWOT analysis.",
                            cachedAnalysis = fallbackCached
                        )
                    )
                }
            } finally {
                activeJobs.remove(canonicalKey)
            }
        }
        activeJobs[canonicalKey] = job
    }

    fun refreshStock(
        stock: IntradayStock,
        existingDeepData: StockDeepFinancialData? = null,
        existingNews: NewsSentimentSummary? = null
    ) {
        analyzeStock(
            stock = stock,
            existingDeepData = existingDeepData,
            existingNews = existingNews,
            forceRefresh = true
        )
    }

    fun clearError(symbol: String, companyName: String? = null) {
        val key = SwotAnalysisRepository.canonicalKeyForSymbol(symbol, companyName)
        liveStatesFlow.update { current ->
            val state = current[key]
            if (state is SwotUiState.Error) {
                val restored = state.cachedAnalysis?.let {
                    SwotUiState.Success(analysis = it, isFromCache = true)
                }
                if (restored != null) current + (key to restored) else current - key
            } else {
                current
            }
        }
    }

    private fun resolveCachedAnalysis(
        canonicalKey: String,
        currentState: SwotUiState?,
        stock: IntradayStock
    ): StockSwotAnalysis? {
        return (currentState as? SwotUiState.Success)?.analysis
            ?: (currentState as? SwotUiState.Error)?.cachedAnalysis
            ?: (currentState as? SwotUiState.Loading)?.cachedAnalysis
            ?: swotRepository.getMemoryCachedSwot(stock.metadata.symbol, stock.metadata.companyName)
            ?: swotRepository.observeCachedSwotMap().value[canonicalKey]
    }

    class Factory(
        private val swotRepository: SwotAnalysisRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SwotAnalysisViewModel(swotRepository = swotRepository) as T
        }
    }

    companion object {
        private const val TAG = "SwotAnalysisViewModel"
    }
}

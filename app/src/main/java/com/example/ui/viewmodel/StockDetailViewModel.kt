package com.example.ui.viewmodel

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.QualityFundamentalStock
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.StockFundamentalAiService
import com.example.data.remote.unwrapFirestoreError
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.LiveQuoteSnapshot
import com.example.data.repository.MarketRepository
import com.example.data.repository.MasterQualityRepository
import com.example.data.repository.QuoteHub
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.MarginScoreCalculator
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.ReturnScoreCalculator
import com.example.domain.indicator.SectorPeerMatcher
import com.example.domain.indicator.ShareholdingScoreCalculator
import com.example.domain.indicator.StockScores
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.indicator.TimeframeTechnicalSummary
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.AiFundamentalAnalysis
import com.example.domain.model.ChartCandleInterval
import com.example.domain.model.ChartDrawing
import com.example.domain.model.ChartDrawingPoint
import com.example.domain.model.ChartDrawingTool
import com.example.domain.model.ChartIndicatorSettings
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartStyle
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataFreshnessInfo
import com.example.domain.model.DataFreshnessLevel
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarginScoreRating
import com.example.domain.model.MarginScoreSummary
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PeerComparisonRow
import com.example.domain.model.PeriodReturnSummary
import com.example.domain.model.PivotLevels
import com.example.domain.model.PriceAlertType
import com.example.domain.model.ReturnScoreRating
import com.example.domain.model.ReturnScoreSummary
import com.example.domain.model.ScoreRating
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingScoreSummary
import com.example.domain.model.StockMetadata
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockPriceAlert
import com.example.domain.model.SwotUiState
import com.example.domain.model.TechnicalChartAnalysis
import com.example.domain.model.TechnicalIndicatorBreakdown
import com.example.domain.model.TechnicalSummary
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

sealed interface AiFundamentalUiState {
    data object Idle : AiFundamentalUiState
    data object Loading : AiFundamentalUiState
    data class Success(val analysis: AiFundamentalAnalysis) : AiFundamentalUiState
    data class Error(val message: String) : AiFundamentalUiState
}

@Stable
data class StockDetailUiState(
    val stock: IntradayStock? = null,
    val candles: List<OhlcCandle> = emptyList(),
    val sma20Series: List<Double> = emptyList(),
    val sma50Series: List<Double> = emptyList(),
    val ema10Series: List<Double> = emptyList(),
    val ema200Series: List<Double> = emptyList(),
    val rsi14Series: List<Double> = emptyList(),
    val macdLineSeries: List<Double> = emptyList(),
    val macdSignalSeries: List<Double> = emptyList(),
    val macdHistogramSeries: List<Double> = emptyList(),
    val activeTechnicals: TechnicalSummary? = null,
    val indicatorBreakdown: TechnicalIndicatorBreakdown? = null,
    val selectedPeriod: ChartPeriodTimeframe = ChartPeriodTimeframe.D1,
    val selectedInterval: ChartCandleInterval = ChartCandleInterval.M5,
    val periodReturn: PeriodReturnSummary? = null,
    val returnSummary: ReturnScoreSummary? = null,
    val shareholdingScore: ShareholdingScoreSummary = ShareholdingScoreSummary(),
    val marginSummary: MarginScoreSummary = MarginScoreSummary(),
    val chartAnalysis: TechnicalChartAnalysis? = null,
    val chartStyle: ChartStyle = ChartStyle.CANDLE,
    val showVwap: Boolean = false,
    val showSma20: Boolean = false,
    val showSma50: Boolean = false,
    val showEma10: Boolean = true,
    val showEma20: Boolean = true,
    val showEma50: Boolean = false,
    val showEma200: Boolean = false,
    val showVolume: Boolean = true,
    val showRsi: Boolean = false,
    val showMacd: Boolean = false,
    val showPivots: Boolean = true,
    val showPriceAxis: Boolean = true,
    val dailyPivots: PivotLevels? = null,
    val drawingTool: ChartDrawingTool = ChartDrawingTool.NONE,
    val drawings: List<ChartDrawing> = emptyList(),
    val pendingTrendlineStart: ChartDrawingPoint? = null,
    val isPinned: Boolean = false,
    val isLoadingChart: Boolean = false,
    val isFromCache: Boolean = false,
    val chartError: String? = null,
    val freshnessInfo: DataFreshnessInfo = DataFreshnessInfo(
        level = DataFreshnessLevel.STALE,
        label = DataFreshnessLevel.STALE.label,
        detail = "Syncing..."
    ),
    val deepFinancialData: StockDeepFinancialData? = null,
    val isLoadingFinancials: Boolean = true,
    val peerComparisons: List<PeerComparisonRow> = emptyList(),
    val isLoadingPeers: Boolean = true,
    val newsSummary: NewsSentimentSummary = NewsSentimentSummary(),
    val isLoadingNews: Boolean = true,
    val aiFundamentalState: AiFundamentalUiState = AiFundamentalUiState.Idle,
    val swotState: SwotUiState = SwotUiState.Idle,
    val priceAlerts: List<StockPriceAlert> = emptyList(),
    val alertFeedback: String? = null,
    val multiTimeframeTechnicals: Map<String, TimeframeTechnicalSummary> = emptyMap(),
    val isLoadingMultiTimeframeTs: Boolean = true
)

private data class ChartControls(
    val selectedPeriod: ChartPeriodTimeframe? = null,
    val selectedInterval: ChartCandleInterval? = null,
    val periodCandles: Map<ChartPeriodTimeframe, List<OhlcCandle>> = emptyMap(),
    val periodPrevClose: Map<ChartPeriodTimeframe, Double> = emptyMap(),
    val periodFromCache: Map<ChartPeriodTimeframe, Boolean> = emptyMap(),
    val periodFetchedAt: Map<ChartPeriodTimeframe, Long> = emptyMap(),
    val intervalCandles: Map<String, List<OhlcCandle>> = emptyMap(),
    val intervalPrevClose: Map<String, Double> = emptyMap(),
    val intervalFromCache: Map<String, Boolean> = emptyMap(),
    val intervalFetchedAt: Map<String, Long> = emptyMap(),
    val drawingTool: ChartDrawingTool = ChartDrawingTool.NONE,
    val drawings: List<ChartDrawing> = emptyList(),
    val pendingTrendlineStart: ChartDrawingPoint? = null,
    val isLoadingChart: Boolean = false,
    val chartError: String? = null
)

private data class ResearchControls(
    val deepFinancialData: StockDeepFinancialData? = null,
    val isLoadingFinancials: Boolean = true,
    val peerCandidateStocks: List<IntradayStock> = emptyList(),
    val peerOpmBySymbol: Map<String, Double> = emptyMap(),
    val isLoadingPeers: Boolean = true,
    val newsSummary: NewsSentimentSummary = NewsSentimentSummary(),
    val isLoadingNews: Boolean = true,
    val aiFundamentalState: AiFundamentalUiState = AiFundamentalUiState.Idle,
    val swotState: SwotUiState = SwotUiState.Idle,
    val alertFeedback: String? = null,
    val multiTimeframeTechnicals: Map<String, TimeframeTechnicalSummary> = emptyMap(),
    val isLoadingMultiTimeframeTs: Boolean = true
)

private data class StockResearchBundle(
    val research: ResearchControls,
    val alerts: List<StockPriceAlert>,
    val pdfBySymbol: Map<String, ShareholdingPdfMetric> = emptyMap(),
    val verifiedTickMillis: Long = 0L,
    val unifiedScores: Map<String, StockScores> = emptyMap(),
    val liveSnapshot: LiveQuoteSnapshot? = null
)

class StockDetailViewModel(
    private val symbol: String,
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository? = null,
    private val currentUserId: String? = null,
    private val enrichmentRepository: StockEnrichmentRepository = StockEnrichmentRepository(),
    private val aiService: StockFundamentalAiService = PortfolioAiRepository(),
    private val swotRepository: SwotAnalysisRepository = SwotAnalysisRepository(enrichmentRepository = enrichmentRepository),
    private val masterQualityRepository: MasterQualityRepository? = null
) : ViewModel() {

    private val controlsFlow = MutableStateFlow(ChartControls())
    private val researchFlow = MutableStateFlow(ResearchControls())
    private var activeLoadJob: Job? = null
    private var intervalLoadJob: Job? = null
    private var enrichmentJob: Job? = null
    private var newsRefreshJob: Job? = null
    private var aiJob: Job? = null
    private var swotJob: Job? = null
    private var drawingCounter = 0

    private val stockAlertsFlow = prefsRepository.priceAlerts.map { list ->
        list.filter { it.symbol.equals(symbol, ignoreCase = true) }
    }

    private val combinedResearchFlow = combine(
        researchFlow,
        stockAlertsFlow,
        enrichmentRepository.shareholdingPdfBySymbol,
        marketRepository.verifiedQuoteTickFlow,
        UnifiedScoreEngine.scores,
        QuoteHub.sharedLiveQuotes
    ) { args ->
        val research = args[0] as ResearchControls
        @Suppress("UNCHECKED_CAST")
        val alerts = args[1] as List<StockPriceAlert>
        @Suppress("UNCHECKED_CAST")
        val pdfMap = args[2] as Map<String, ShareholdingPdfMetric>
        val verifiedTick = args[3] as Long
        @Suppress("UNCHECKED_CAST")
        val unifiedScores = args[4] as Map<String, StockScores>
        @Suppress("UNCHECKED_CAST")
        val liveQuotesMap = args[5] as Map<String, LiveQuoteSnapshot>
        StockResearchBundle(
            research = research,
            alerts = alerts,
            pdfBySymbol = pdfMap,
            verifiedTickMillis = verifiedTick,
            unifiedScores = unifiedScores,
            liveSnapshot = QuoteHub.resolveLiveSnapshot(liveQuotesMap, symbol)
        )
    }

    val uiState: StateFlow<StockDetailUiState> = combine(
        marketRepository.observeStock(symbol),
        prefsRepository.watchlistSymbols,
        prefsRepository.chartIndicatorSettings,
        controlsFlow,
        combinedResearchFlow
    ) { rawStock, watchlist, savedSettings, controls, researchBundle ->
        val liveSnap = researchBundle.liveSnapshot
        val stock = if (rawStock != null && liveSnap != null) {
            rawStock.copy(
                lastPrice = if (liveSnap.ltp.isFinite() && liveSnap.ltp > 0.0) liveSnap.ltp else rawStock.lastPrice,
                changePercent = if (liveSnap.changePct.isFinite()) liveSnap.changePct else rawStock.changePercent,
                volume = if (liveSnap.volume > 0L) liveSnap.volume else rawStock.volume,
                dayHigh = if (liveSnap.dayHigh > 0.0) liveSnap.dayHigh else rawStock.dayHigh,
                dayLow = if (liveSnap.dayLow > 0.0) liveSnap.dayLow else rawStock.dayLow,
                exchangeTimestampMillis = liveSnap.exchangeTimestampMillis.takeIf { it > 0L } ?: rawStock.exchangeTimestampMillis,
                lastUpdatedMillis = liveSnap.fetchedAtMillis.takeIf { it > 0L } ?: rawStock.lastUpdatedMillis,
                isFromCache = if (liveSnap.fetchedAtMillis > 0L) false else rawStock.isFromCache,
                volumeVsWeekAvgPercent = liveSnap.vgPct ?: rawStock.volumeVsWeekAvgPercent,
                technicals = liveSnap.tsScore?.let { ts ->
                    rawStock.technicals.copy(technicalScore = ts)
                } ?: rawStock.technicals
            )
        } else {
            rawStock
        }
        val period = controls.selectedPeriod ?: savedSettings.resolvedPeriod()
        val activeInterval = controls.selectedInterval
            ?: (if (controls.selectedPeriod == null) savedSettings.resolvedInterval() else null)
            ?: period.defaultCandleInterval()
        val activeIntervalKey = marketRepository.chartIntervalCacheKey(period, activeInterval)
        val style = savedSettings.resolvedChartStyle()
        val periodFallbackCandles = controls.periodCandles[period] ?: if (period == ChartPeriodTimeframe.D1) {
            stock?.candles.orEmpty()
        } else {
            emptyList()
        }
        val rawCandles = if (controls.selectedInterval != null) {
            controls.intervalCandles[activeIntervalKey]?.takeIf { it.isNotEmpty() }
                ?: periodFallbackCandles
        } else {
            periodFallbackCandles
        }
        val prevClose = (if (controls.selectedInterval != null) {
            controls.intervalPrevClose[activeIntervalKey]
        } else {
            null
        }) ?: controls.periodPrevClose[period]
            ?: stock?.previousClose
            ?: rawCandles.firstOrNull()?.open
            ?: 0.0
        val livePrice = stock?.lastPrice ?: rawCandles.lastOrNull()?.close ?: 0.0
        val activeBucketSec = when (activeInterval) {
            ChartCandleInterval.M1 -> 60L
            ChartCandleInterval.M5 -> 300L
            ChartCandleInterval.M10 -> 600L
            ChartCandleInterval.M15 -> 900L
            ChartCandleInterval.M30 -> 1800L
            ChartCandleInterval.H1 -> 3600L
            ChartCandleInterval.D1 -> 86400L
            ChartCandleInterval.W1 -> 604800L
        }
        // Delta / incremental candle update: patch only the latest active candle from the live quote
        // tick instead of re-downloading full historical OHLC series every few seconds.
        val candles = if (stock != null && rawCandles.isNotEmpty() && livePrice > 0.0) {
            MarketRepository.patchCandlesWithLiveQuote(
                candles = rawCandles,
                livePrice = livePrice,
                liveVolume = stock.volume,
                intervalSeconds = activeBucketSec,
                nowMillis = stock.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        } else {
            rawCandles
        }

        val activeChartTf = when (controls.selectedInterval) {
            ChartCandleInterval.M1 -> ChartTimeframe.M1
            ChartCandleInterval.M5 -> ChartTimeframe.M5
            ChartCandleInterval.M10 -> ChartTimeframe.M10
            ChartCandleInterval.M15 -> ChartTimeframe.M15
            ChartCandleInterval.M30 -> ChartTimeframe.M30
            ChartCandleInterval.H1 -> ChartTimeframe.H1
            ChartCandleInterval.D1 -> ChartTimeframe.D1
            ChartCandleInterval.W1 -> ChartTimeframe.W1
            null -> if (period == ChartPeriodTimeframe.D1) ChartTimeframe.M5 else ChartTimeframe.D1
        }
        val resolvedBeta = researchBundle.research.deepFinancialData?.metrics?.beta
            ?: stock?.technicals?.beta
            ?: MultiTimeframeTechnicalCalculator.getCachedBeta(symbol)
        val technicals = if (stock != null && candles.isNotEmpty()) {
            TechnicalIndicators.compute(
                candles = candles,
                lastPrice = livePrice,
                dayHigh = if (period == ChartPeriodTimeframe.D1) stock.dayHigh else candles.maxOf { it.high },
                dayLow = if (period == ChartPeriodTimeframe.D1) stock.dayLow else candles.minOf { it.low },
                previousClose = prevClose.takeIf { it > 0.0 } ?: stock.previousClose,
                volumeVsWeekAvgPercent = stock.volumeVsWeekAvgPercent,
                symbol = symbol,
                timeframe = activeChartTf,
                beta = resolvedBeta
            )
        } else if (candles.isNotEmpty()) {
            TechnicalIndicators.compute(
                candles = candles,
                lastPrice = livePrice,
                dayHigh = candles.maxOf { it.high },
                dayLow = candles.minOf { it.low },
                previousClose = prevClose.takeIf { it > 0.0 } ?: candles.first().open,
                volumeVsWeekAvgPercent = 0.0,
                symbol = symbol,
                timeframe = activeChartTf,
                beta = resolvedBeta
            )
        } else {
            stock?.technicals
        }

        val breakdown = TechnicalIndicators.computeIndicatorBreakdown(
            candles = candles,
            lastPrice = livePrice,
            scannerFallbackScore = stock?.technicals?.technicalScore,
            symbol = symbol,
            includeVwap = activeChartTf.isIntraday,
            timeframeLabel = activeChartTf.label,
            beta = resolvedBeta
        )

        val closes = candles.map { it.close }
        val sma20 = if (closes.isNotEmpty()) TechnicalIndicators.computeSmaSeries(closes, 20) else emptyList()
        val sma50 = if (closes.isNotEmpty()) TechnicalIndicators.computeSmaSeries(closes, 50) else emptyList()
        val ema10 = if (closes.isNotEmpty()) TechnicalIndicators.computeEmaSeries(closes, 10) else emptyList()
        val ema200 = if (closes.isNotEmpty()) TechnicalIndicators.computeEmaSeries(closes, 200) else emptyList()
        val rsiSeries = if (closes.isNotEmpty()) TechnicalIndicators.computeRsiSeries(closes, 14) else emptyList()
        val macdSeries = TechnicalIndicators.computeMacdSeries(closes)

        val periodReturn = if (livePrice > 0.0) {
            TechnicalIndicators.computePeriodReturn(
                period = period,
                candles = candles,
                currentPrice = livePrice,
                previousClose = prevClose
            )
        } else null

        val chartAnalysis = TechnicalIndicators.computeChartAnalysis(
            period = period,
            candles = candles,
            currentPrice = livePrice,
            sma20 = sma20,
            sma50 = sma50,
            ema20 = technicals?.ema20Series.orEmpty(),
            ema50 = technicals?.ema50Series.orEmpty(),
            vwapSeries = technicals?.vwapSeries.orEmpty(),
            rsiSeries = rsiSeries,
            macd = macdSeries
        )

        val isFromCache = (if (controls.selectedInterval != null) {
            controls.intervalFromCache[activeIntervalKey]
        } else {
            null
        }) ?: controls.periodFromCache[period] ?: stock?.isFromCache ?: false
        val verifiedSymbolPollMillis = if (researchBundle.verifiedTickMillis >= 0L) {
            marketRepository.getVerifiedQuoteTimestamp(symbol)
        } else {
            0L
        }
        val effectiveUpdatedMillis = maxOf(
            stock?.lastUpdatedMillis ?: 0L,
            verifiedSymbolPollMillis,
            if (controls.selectedInterval != null) {
                controls.intervalFetchedAt[activeIntervalKey] ?: 0L
            } else {
                0L
            },
            controls.periodFetchedAt[period] ?: 0L
        )
        val rawFreshness = FinancialAnalysisCalculator.classifyFreshness(
            lastUpdatedMillis = effectiveUpdatedMillis,
            isFromCache = isFromCache
        )
        val updatedClock = Formatters.formatUpdatedTime(effectiveUpdatedMillis)
        val marketOpenNow = MarketHoursUtil.isIndianMarketOpen()
        val fetchedAgeMs = if (effectiveUpdatedMillis > 0L) {
            (System.currentTimeMillis() - effectiveUpdatedMillis).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val exchangeTs = marketRepository.getQuoteExchangeTimestamp(symbol)
            .takeIf { it > 0L } ?: effectiveUpdatedMillis
        val istClock = try {
            java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).apply {
                timeZone = MarketHoursUtil.IST_TIME_ZONE
            }.format(java.util.Date(effectiveUpdatedMillis))
        } catch (_: Throwable) {
            updatedClock
        }
        val freshnessInfo = when {
            effectiveUpdatedMillis <= 0L -> rawFreshness
            !marketOpenNow -> rawFreshness.copy(
                label = "CLOSED",
                detail = if (exchangeTs > 0L) Formatters.formatUpdatedTime(exchangeTs) else updatedClock
            )
            !isFromCache && fetchedAgeMs < 25_000L -> rawFreshness.copy(
                level = DataFreshnessLevel.REAL_TIME,
                label = "LIVE • $istClock IST",
                detail = ""
            )
            isFromCache -> rawFreshness.copy(
                level = DataFreshnessLevel.DELAYED,
                label = "CACHED • $updatedClock",
                detail = ""
            )
            else -> rawFreshness.copy(
                label = "DELAYED • $updatedClock",
                detail = ""
            )
        }

        val dailyRefCandles = controls.periodCandles[ChartPeriodTimeframe.W1]
            ?: controls.periodCandles[ChartPeriodTimeframe.M1]
            ?: emptyList()
        val dailyPivots = TechnicalIndicators.computeDailyClassicPivots(
            primaryCandles = candles,
            dailyReferenceCandles = dailyRefCandles,
            fallbackHigh = stock?.dayHigh ?: 0.0,
            fallbackLow = stock?.dayLow ?: 0.0,
            fallbackClose = stock?.previousClose ?: prevClose
        ) ?: technicals?.pivots

        val historicalDailyCandles = controls.periodCandles[ChartPeriodTimeframe.Y5]
            ?: controls.periodCandles[ChartPeriodTimeframe.Y1]
            ?: controls.periodCandles[ChartPeriodTimeframe.M6]
            ?: controls.periodCandles[ChartPeriodTimeframe.M3]
            ?: controls.periodCandles[ChartPeriodTimeframe.M1]
            ?: emptyList()
        val liveDayChangePct = stock?.changePercent
            ?: if (prevClose > 0.0 && livePrice > 0.0) ((livePrice - prevClose) / prevClose) * 100.0 else null
        val effectiveReturnSummary = stock?.let { s ->
            val base = s.returnSummary
            val merged = if (historicalDailyCandles.size >= 2) {
                ReturnScoreCalculator.mergeWithDailyCandles(
                    existing = base,
                    dailyCandles = historicalDailyCandles,
                    currentPrice = livePrice,
                    dayChangePercent = liveDayChangePct
                )
            } else {
                base
            }
            val liveUnifiedRet3Y = researchBundle.unifiedScores[UnifiedScoreEngine.normalizeSymbol(s.metadata.symbol)]?.rsSummary?.return3Y
                ?: researchBundle.unifiedScores[UnifiedScoreEngine.normalizeSymbol(symbol)]?.rsSummary?.return3Y
            val withUnifiedRet3Y = if (merged.return3Y == null && liveUnifiedRet3Y != null) {
                merged.copy(return3Y = liveUnifiedRet3Y)
            } else {
                merged
            }
            if (liveDayChangePct != null && withUnifiedRet3Y.return1D == null) {
                ReturnScoreCalculator.evaluate(
                    return1D = liveDayChangePct,
                    return1W = withUnifiedRet3Y.return1W,
                    return1M = withUnifiedRet3Y.return1M,
                    return3M = withUnifiedRet3Y.return3M,
                    return6M = withUnifiedRet3Y.return6M,
                    return1Y = withUnifiedRet3Y.return1Y,
                    return5Y = withUnifiedRet3Y.return5Y,
                    returnAll = withUnifiedRet3Y.returnAll,
                    return3Y = withUnifiedRet3Y.return3Y
                )
            } else {
                withUnifiedRet3Y
            }
        }

        val currentPdfKey = StockEnrichmentRepository.tickerKey(symbol)
        val cachedCurrentPdf = researchBundle.pdfBySymbol[currentPdfKey]
        val deepShareholdingScore = ShareholdingScoreCalculator.evaluate(
            researchBundle.research.deepFinancialData?.shareholding
        )
        val effectiveShareholdingScore = if (deepShareholdingScore.hasData) {
            deepShareholdingScore
        } else {
            ShareholdingScoreCalculator.evaluate(
                cachedCurrentPdf ?: stock?.shareholdingPdf
            )
        }
        if (effectiveShareholdingScore.hasData) {
            com.example.domain.indicator.UnifiedScoreEngine.publishShareholdingUpdates(
                mapOf((stock?.metadata?.symbol ?: symbol) to effectiveShareholdingScore)
            )
        }

        val currentSymUpper = (stock?.metadata?.symbol ?: symbol).uppercase()
        val peerOpms = researchBundle.research.peerCandidateStocks
            .asSequence()
            .filterNot { it.metadata.symbol.equals(currentSymUpper, ignoreCase = true) }
            .mapNotNull { candidate ->
                candidate.metadata.fundamentals.operatingMarginPct
                    ?: candidate.marginSummary.opmPct
                    ?: researchBundle.research.peerOpmBySymbol[candidate.metadata.symbol]
            }
            .toList()
        val resolvedSectorAvgOpm = MarginScoreCalculator.computePeerSectorOpm(peerOpms)
            ?: stock?.marginSummary?.sectorAvgOpmPct

        val deepMarginSummary = MarginScoreCalculator.evaluate(
            fundamentals = stock?.metadata?.fundamentals,
            deepMetrics = researchBundle.research.deepFinancialData?.metrics,
            pnlGrowthRows = researchBundle.research.deepFinancialData?.pnlGrowthRows.orEmpty(),
            sectorAvgOpmPct = resolvedSectorAvgOpm
        )
        val effectiveMarginSummary = if (deepMarginSummary.hasData) {
            deepMarginSummary
        } else {
            stock?.marginSummary ?: deepMarginSummary
        }

        val sortedPeerComparisons = buildSortedPeerComparisonRows(
            candidates = researchBundle.research.peerCandidateStocks,
            currentStock = stock,
            currentTechnicalScore = technicals?.technicalScore,
            currentReturnSummary = effectiveReturnSummary,
            currentShareholdingScore = effectiveShareholdingScore,
            currentMarginSummary = effectiveMarginSummary,
            pdfBySymbol = researchBundle.pdfBySymbol,
            unifiedScores = researchBundle.unifiedScores
        )

        StockDetailUiState(
            stock = stock,
            candles = candles,
            sma20Series = sma20,
            sma50Series = sma50,
            ema10Series = ema10,
            ema200Series = ema200,
            rsi14Series = rsiSeries,
            macdLineSeries = macdSeries.macdLine,
            macdSignalSeries = macdSeries.signalLine,
            macdHistogramSeries = macdSeries.histogram,
            activeTechnicals = technicals,
            indicatorBreakdown = breakdown,
            selectedPeriod = period,
            selectedInterval = activeInterval,
            periodReturn = periodReturn,
            returnSummary = effectiveReturnSummary,
            shareholdingScore = effectiveShareholdingScore,
            marginSummary = effectiveMarginSummary,
            chartAnalysis = chartAnalysis,
            chartStyle = style,
            showVwap = savedSettings.showVwap,
            showSma20 = savedSettings.showSma20,
            showSma50 = savedSettings.showSma50,
            showEma10 = savedSettings.showEma10,
            showEma20 = savedSettings.showEma20,
            showEma50 = savedSettings.showEma50,
            showEma200 = savedSettings.showEma200,
            showVolume = savedSettings.showVolume,
            showRsi = savedSettings.showRsi,
            showMacd = savedSettings.showMacd,
            showPivots = savedSettings.showPivots,
            showPriceAxis = savedSettings.showPriceAxis,
            dailyPivots = dailyPivots,
            drawingTool = controls.drawingTool,
            drawings = controls.drawings,
            pendingTrendlineStart = controls.pendingTrendlineStart,
            isPinned = symbol in watchlist,
            isLoadingChart = controls.isLoadingChart,
            isFromCache = isFromCache,
            chartError = controls.chartError,
            freshnessInfo = freshnessInfo,
            deepFinancialData = researchBundle.research.deepFinancialData,
            isLoadingFinancials = researchBundle.research.isLoadingFinancials,
            peerComparisons = sortedPeerComparisons,
            isLoadingPeers = researchBundle.research.isLoadingPeers,
            newsSummary = researchBundle.research.newsSummary,
            isLoadingNews = researchBundle.research.isLoadingNews,
            aiFundamentalState = researchBundle.research.aiFundamentalState,
            swotState = researchBundle.research.swotState,
            priceAlerts = researchBundle.alerts,
            alertFeedback = researchBundle.research.alertFeedback,
            multiTimeframeTechnicals = researchBundle.research.multiTimeframeTechnicals,
            isLoadingMultiTimeframeTs = researchBundle.research.isLoadingMultiTimeframeTs
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = StockDetailUiState(isLoadingChart = true)
        )

    init {
        viewModelScope.launch {
            val savedSettings = runCatching {
                prefsRepository.chartIndicatorSettings.first()
            }.getOrDefault(ChartIndicatorSettings())
            val initialPeriod = savedSettings.resolvedPeriod()
            val savedInterval = savedSettings.resolvedInterval()
            selectPeriod(initialPeriod, persistSelection = false)
            if (savedInterval != null && savedInterval != initialPeriod.defaultCandleInterval()) {
                selectCandleInterval(savedInterval, persistSelection = false)
            }
        }
        loadVerifiedResearchData(forceRefresh = false)
        loadMultiTimeframeTechnicals()
        hydrateCachedSwot()
        triggerReturn3YBackfillIfMissing()

        // Live real-time market-hours candle & indicator polling loop:
        // Refreshes every 7s in Live mode (default ON) or 30s in Saver mode while screen is visible
        // and app is foregrounded during NSE/BSE market hours. Stops immediately on background or exit.
        viewModelScope.launch {
            while (isActive) {
                if (!com.example.GrowApplication.isActivePollingAllowed()) {
                    com.example.GrowApplication.isActivePollingAllowedFlow.first { it }
                }
                val saverOn = runCatching { prefsRepository.getCachedDataSaverEnabledSync() }.getOrDefault(false)
                val marketOpen = MarketHoursUtil.isIndianMarketOpen()
                val waitMs = when {
                    !marketOpen -> 60_000L
                    saverOn -> 30_000L
                    else -> 7_000L
                }
                delay(waitMs)
                if (!com.example.GrowApplication.isActivePollingAllowed() || !MarketHoursUtil.isIndianMarketOpen()) continue
                val snapshot = controlsFlow.value
                val period = snapshot.selectedPeriod ?: continue
                val customInterval = snapshot.selectedInterval
                if (customInterval != null) {
                    if (customInterval.isIntraday) {
                        val key = marketRepository.chartIntervalCacheKey(period, customInterval)
                        marketRepository.fetchChartForInterval(symbol, period, customInterval, forceRefresh = true)
                            .onSuccess { data ->
                                if (data.candles.isNotEmpty() &&
                                    controlsFlow.value.selectedPeriod == period &&
                                    controlsFlow.value.selectedInterval == customInterval
                                ) {
                                    controlsFlow.update { state ->
                                        state.copy(
                                            intervalCandles = state.intervalCandles + (key to data.candles),
                                            intervalPrevClose = state.intervalPrevClose + (key to data.previousClose),
                                            intervalFromCache = state.intervalFromCache + (key to data.isFromCache),
                                            intervalFetchedAt = state.intervalFetchedAt + (key to data.fetchedAtMillis),
                                            chartError = null
                                        )
                                    }
                                    val liveVol = marketRepository.observeStock(symbol).first()?.volume ?: 0L
                                    com.example.data.repository.UnifiedVolumeGainerEngine.updateFromMultiTimeframeCandles(
                                        symbol = symbol,
                                        bars5m = if (customInterval == ChartCandleInterval.M5) data.candles else emptyList(),
                                        dailyBars = controlsFlow.value.periodCandles[ChartPeriodTimeframe.Y1].orEmpty(),
                                        liveVolume = liveVol
                                    )
                                    com.example.data.repository.MasterVolumeGainerHub.updateFromMultiTimeframeCandles(
                                        symbol = symbol,
                                        bars5m = if (customInterval == ChartCandleInterval.M5) data.candles else emptyList(),
                                        dailyBars = controlsFlow.value.periodCandles[ChartPeriodTimeframe.Y1].orEmpty()
                                    )
                                    if (customInterval == ChartCandleInterval.M1) {
                                        com.example.data.repository.MasterVolumeGainerHub.updateFromCandles(
                                            symbol = symbol,
                                            timeframe = com.example.domain.indicator.MvgTimeframe.M1,
                                            candles = data.candles,
                                            cascadeDerived = true
                                        )
                                    }
                                }
                            }
                    }
                } else if (period.isIntraday) {
                    marketRepository.fetchChartForPeriod(symbol, period, forceRefresh = true)
                        .onSuccess { data ->
                            if (data.candles.isNotEmpty() &&
                                controlsFlow.value.selectedPeriod == period &&
                                controlsFlow.value.selectedInterval == null
                            ) {
                                controlsFlow.update { state ->
                                    state.copy(
                                        periodCandles = state.periodCandles + (period to data.candles),
                                        periodPrevClose = state.periodPrevClose + (period to data.previousClose),
                                        periodFromCache = state.periodFromCache + (period to data.isFromCache),
                                        periodFetchedAt = state.periodFetchedAt + (period to data.fetchedAtMillis),
                                        chartError = null
                                    )
                                }
                            }
                        }
                }
            }
        }
    }

    private fun loadMultiTimeframeTechnicals(betaOverride: Double? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            researchFlow.update { it.copy(isLoadingMultiTimeframeTs = true) }
            val semaphore = kotlinx.coroutines.sync.Semaphore(6)
            val snapshot = marketRepository.observeStock(symbol).first()
            val livePrice = snapshot?.lastPrice?.takeIf { it > 0.0 }
            val resolvedBeta = betaOverride
                ?: researchFlow.value.deepFinancialData?.metrics?.beta
                ?: snapshot?.technicals?.beta
                ?: MultiTimeframeTechnicalCalculator.getCachedBeta(symbol)
            // Zero-waste multi-timeframe fetch:
            // Fetch 5m (range=5d) ONCE + 1D (range=1y) ONCE (skip 1m auto-fetch on open!).
            // Locally derive 10m, 15m, 30m, 1h from 5m and 1W from 1D on Dispatchers.Default.
            val specs = listOf(
                Triple("5m", ChartPeriodTimeframe.D1, ChartCandleInterval.M5),
                Triple("1D", ChartPeriodTimeframe.Y1, ChartCandleInterval.D1)
            )
            val fetchedByLabel = HashMap<String, Pair<TimeframeTechnicalSummary?, List<OhlcCandle>>>(8)
            val jobs = specs.map { (label, period, interval) ->
                async {
                    semaphore.withPermit {
                        val fetched = runCatching {
                            marketRepository.fetchChartForInterval(
                                symbol = symbol,
                                period = period,
                                interval = interval,
                                forceRefresh = false
                            )
                        }.getOrElse { e ->
                            if (e is CancellationException) throw e
                            Result.failure(e)
                        }
                        val candles = fetched.getOrNull()?.candles.orEmpty()
                        val evaluated = withContext(Dispatchers.Default) {
                            runCatching {
                                MultiTimeframeTechnicalCalculator.evaluate(
                                    timeframeLabel = label,
                                    rawCandles = candles,
                                    includeVwap = interval.isIntraday,
                                    symbol = symbol,
                                    livePriceOverride = livePrice,
                                    beta = resolvedBeta
                                )
                            }.getOrNull()
                        }
                        Triple(label, evaluated, candles)
                    }
                }
            }
            for (job in jobs) {
                val (label, summary, candles) = runCatching { job.await() }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    Triple<String?, TimeframeTechnicalSummary?, List<OhlcCandle>>(null, null, emptyList())
                }
                if (label != null) {
                    fetchedByLabel[label] = summary to candles
                }
            }
            // Derive 10m, 15m, 30m, 1h locally from 5m (range=5d) and 1W locally from 1D (0 extra HTTP calls)
            val dailyBars = fetchedByLabel["1D"]?.second.orEmpty()
            val bars5m = fetchedByLabel["5m"]?.second.orEmpty()
            val liveVolumeNow = snapshot?.volume ?: 0L
            // Populate 5m, 10m, 15m, 30m, 1H, Daily, and Weekly in UVGE from the exact same cached candles (0 extra HTTP calls)
            com.example.data.repository.UnifiedVolumeGainerEngine.updateFromMultiTimeframeCandles(
                symbol = symbol,
                bars5m = bars5m,
                dailyBars = dailyBars,
                liveVolume = liveVolumeNow
            )
            com.example.data.repository.MasterVolumeGainerHub.updateFromMultiTimeframeCandles(
                symbol = symbol,
                bars1m = fetchedByLabel["1m"]?.second.orEmpty(),
                bars5m = bars5m,
                dailyBars = dailyBars
            )
            // Ensure 1m candle volume benchmarks also populate for the currently viewed stock (OkHttp/memory cached)
            if (com.example.data.repository.MasterVolumeGainerHub.resolve(symbol, com.example.domain.indicator.MvgTimeframe.M1)?.hasData != true) {
                ensureVgTimeframeLoaded(com.example.data.repository.VgTimeframe.M1)
            }
            withContext(Dispatchers.Default) {
                if (bars5m.isNotEmpty()) {
                    val derivedIntraday = listOf(
                        "10m" to 600L,
                        "15m" to 900L,
                        "30m" to 1800L,
                        "1h" to 3600L
                    )
                    for ((tfLabel, bucketSec) in derivedIntraday) {
                        val resampled = TechnicalIndicators.resampleIntradayCandles(bars5m, bucketSec)
                        if (resampled.isNotEmpty()) {
                            runCatching {
                                MultiTimeframeTechnicalCalculator.evaluate(
                                    timeframeLabel = tfLabel,
                                    rawCandles = resampled,
                                    includeVwap = true,
                                    symbol = symbol,
                                    livePriceOverride = livePrice,
                                    beta = resolvedBeta
                                )
                            }.getOrNull()?.let { summary ->
                                fetchedByLabel[tfLabel] = summary to emptyList()
                            }
                        }
                    }
                }
                if (dailyBars.size >= 5) {
                    val weeklyBars = TechnicalIndicators.resampleWeeklyCandles(dailyBars)
                    if (weeklyBars.isNotEmpty()) {
                        runCatching {
                            MultiTimeframeTechnicalCalculator.evaluate(
                                timeframeLabel = "1W",
                                rawCandles = weeklyBars,
                                includeVwap = false,
                                symbol = symbol,
                                livePriceOverride = livePrice,
                                beta = resolvedBeta
                            )
                        }.getOrNull()?.let { summary ->
                            fetchedByLabel["1W"] = summary to emptyList()
                        }
                    }
                }
            }

            val results = LinkedHashMap<String, TimeframeTechnicalSummary>(8)
            for (tfLabel in MultiTimeframeTechnicalCalculator.TIMEFRAME_ORDER) {
                fetchedByLabel[tfLabel]?.first?.let { results[tfLabel] = it }
            }
            com.example.data.repository.TechnicalScoreHub.publishSummaries(
                symbol = symbol,
                summaries = results,
                fallbackRsi = snapshot?.technicals?.rsi14,
                fallbackMacdBullish = snapshot?.technicals?.isMacdBullish
            )
            researchFlow.update {
                it.copy(
                    multiTimeframeTechnicals = results,
                    isLoadingMultiTimeframeTs = false
                )
            }
        }
    }

    private val vgTfFetchTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun ensureVgTimeframeLoaded(tf: com.example.data.repository.VgTimeframe) {
        val currentSnap = com.example.data.repository.UnifiedVolumeGainerEngine
            .resolve(com.example.data.repository.UnifiedVolumeGainerEngine.snapshots.value, symbol)
            ?.forTimeframe(tf)
        if (currentSnap != null && currentSnap.hasData && currentSnap.availableMetricsCount >= 2) return
        val baseTf = when (tf) {
            com.example.data.repository.VgTimeframe.M1 -> com.example.data.repository.VgTimeframe.M1
            com.example.data.repository.VgTimeframe.D1,
            com.example.data.repository.VgTimeframe.W1 -> com.example.data.repository.VgTimeframe.D1
            else -> com.example.data.repository.VgTimeframe.M5
        }
        val key = "${symbol.trim().uppercase(java.util.Locale.US)}|${baseTf.key}"
        val now = System.currentTimeMillis()
        val lastAttempt = vgTfFetchTimestamps[key] ?: 0L
        if (now - lastAttempt < 60_000L) return
        vgTfFetchTimestamps[key] = now

        viewModelScope.launch(Dispatchers.IO) {
            val (period, interval) = when (baseTf) {
                com.example.data.repository.VgTimeframe.M1 -> ChartPeriodTimeframe.D1 to ChartCandleInterval.M1
                com.example.data.repository.VgTimeframe.D1 -> ChartPeriodTimeframe.Y1 to ChartCandleInterval.D1
                else -> ChartPeriodTimeframe.D1 to ChartCandleInterval.M5
            }
            val fetched = runCatching {
                marketRepository.fetchChartForInterval(
                    symbol = symbol,
                    period = period,
                    interval = interval,
                    forceRefresh = false
                )
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                Result.failure(e)
            }
            val candles = fetched.getOrNull()?.candles.orEmpty()
            if (candles.size >= 2) {
                val liveVol = marketRepository.observeStock(symbol).first()?.volume ?: 0L
                com.example.data.repository.UnifiedVolumeGainerEngine.updateForCandles(
                    symbol = symbol,
                    timeframe = baseTf,
                    candles = candles,
                    liveVolume = liveVol
                )
                val mvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(baseTf.key)
                if (mvgTf != null) {
                    com.example.data.repository.MasterVolumeGainerHub.updateFromCandles(
                        symbol = symbol,
                        timeframe = mvgTf,
                        candles = candles,
                        cascadeDerived = true
                    )
                }
            }
        }
    }

    fun loadVerifiedResearchData(forceRefresh: Boolean = true) {
        enrichmentJob?.cancel()
        enrichmentJob = viewModelScope.launch {
            val stock = marketRepository.observeStock(symbol).first()
            val peerCandidates = buildPeerCandidateStocks(stock)
            researchFlow.update {
                it.copy(
                    isLoadingFinancials = it.deepFinancialData == null || forceRefresh,
                    isLoadingNews = it.newsSummary.articles.isEmpty() || forceRefresh,
                    peerCandidateStocks = if (peerCandidates.isNotEmpty() && (it.peerCandidateStocks.size <= 1 || forceRefresh)) {
                        peerCandidates
                    } else {
                        it.peerCandidateStocks
                    },
                    isLoadingPeers = peerCandidates.size > 1
                )
            }
            val deepDeferred = async {
                runCatching {
                    enrichmentRepository.fetchDeepFinancialData(
                        symbol = symbol,
                        baseStock = stock,
                        forceRefresh = forceRefresh
                    )
                }.getOrNull()
            }
            val newsJob = launch {
                val news = runCatching {
                    enrichmentRepository.fetchCompanyNews(
                        symbol = symbol,
                        companyName = stock?.metadata?.companyName,
                        forceRefresh = forceRefresh
                    )
                }.getOrNull()
                researchFlow.update { state ->
                    state.copy(
                        newsSummary = news ?: state.newsSummary,
                        isLoadingNews = false
                    )
                }
            }
            val peerShareholdingDeferred = async {
                if (forceRefresh) {
                    runCatching {
                        enrichmentRepository.fetchShareholdingPdf(symbol, forceRefresh = true)
                    }
                }
                if (peerCandidates.isNotEmpty()) {
                    runCatching {
                        enrichmentRepository.hydrateShareholdingPdfBatch(
                            symbols = peerCandidates.map { it.metadata.symbol },
                            maxConcurrency = 3,
                            maxBatchSize = 10
                        )
                    }
                }
            }
            val peerOpmDeferred = async {
                val missingOpmPeers = peerCandidates
                    .filterNot { it.metadata.symbol.equals(symbol, ignoreCase = true) }
                    .filter { it.metadata.fundamentals.operatingMarginPct == null && it.marginSummary.opmPct == null }
                    .map { it.metadata.symbol }
                if (missingOpmPeers.isNotEmpty()) {
                    runCatching {
                        enrichmentRepository.fetchPeerOperatingMargins(
                            symbols = missingOpmPeers,
                            forceRefresh = forceRefresh
                        )
                    }.getOrDefault(emptyMap())
                } else {
                    emptyMap()
                }
            }
            val prevBeta = researchFlow.value.deepFinancialData?.metrics?.beta
                ?: MultiTimeframeTechnicalCalculator.getCachedBeta(symbol)
            val deep = deepDeferred.await()
            val newBeta = deep?.metrics?.beta?.takeIf { it.isFinite() }
            if (newBeta != null) {
                MultiTimeframeTechnicalCalculator.putCachedBeta(symbol, newBeta)
            }
            val arDeferred = async {
                runCatching {
                    enrichmentRepository.fetchLiveAnalystRating(symbol, forceRefresh = forceRefresh)
                }
            }
            val peerOpms = peerOpmDeferred.await()
            peerShareholdingDeferred.await()
            arDeferred.await()
            researchFlow.update { state ->
                state.copy(
                    deepFinancialData = deep ?: state.deepFinancialData,
                    peerOpmBySymbol = if (peerOpms.isNotEmpty()) state.peerOpmBySymbol + peerOpms else state.peerOpmBySymbol,
                    isLoadingFinancials = false,
                    isLoadingPeers = false
                )
            }
            if (newBeta != null && (prevBeta == null || kotlin.math.abs(newBeta - prevBeta) > 0.005)) {
                loadMultiTimeframeTechnicals(betaOverride = newBeta)
            }
            newsJob.join()
        }
    }

    fun refreshNewsAndFilings() {
        newsRefreshJob?.cancel()
        newsRefreshJob = viewModelScope.launch {
            val stock = uiState.value.stock ?: marketRepository.observeStock(symbol).first()
            researchFlow.update { it.copy(isLoadingNews = true) }
            val refreshed = runCatching {
                enrichmentRepository.fetchCompanyNews(
                    symbol = symbol,
                    companyName = stock?.metadata?.companyName,
                    forceRefresh = true
                )
            }.getOrNull()
            researchFlow.update { state ->
                state.copy(
                    newsSummary = refreshed ?: state.newsSummary,
                    isLoadingNews = false
                )
            }
        }
    }

    private fun buildSortedPeerComparisonRows(
        candidates: List<IntradayStock>,
        currentStock: IntradayStock?,
        currentTechnicalScore: Int?,
        currentReturnSummary: ReturnScoreSummary?,
        currentShareholdingScore: ShareholdingScoreSummary,
        currentMarginSummary: MarginScoreSummary,
        pdfBySymbol: Map<String, ShareholdingPdfMetric>,
        unifiedScores: Map<String, StockScores>
    ): List<PeerComparisonRow> {
        if (candidates.isEmpty()) return emptyList()
        val currentSym = currentStock?.metadata?.symbol ?: symbol

        fun medianOf(values: List<Double>): Double? {
            if (values.isEmpty()) return null
            val s = values.sorted()
            val mid = s.size / 2
            return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
        }

        val peerMedianPe = medianOf(candidates.mapNotNull {
            it.fundamentalSummary.metrics.peRatio.takeIf { v -> v.isFinite() && v > 0.0 && v != 22.0 && v < 400.0 }
        })
        val peerMedianRoe = medianOf(candidates.mapNotNull {
            it.fundamentalSummary.metrics.roePct.takeIf { v -> v.isFinite() && v != 0.0 && v != 14.0 && v > -100.0 && v < 200.0 }
        })
        val peerMedianRoce = medianOf(candidates.mapNotNull {
            it.fundamentalSummary.metrics.roicPct?.takeIf { v -> v.isFinite() && v > -100.0 && v < 200.0 }
        })
        val growthList = candidates.mapNotNull {
            val fm = it.fundamentalSummary.metrics
            (fm.profitTtmGrowthPct ?: fm.epsTtmGrowthPct ?: fm.salesTtmGrowthPct ?: fm.yoyGrowthPct.takeIf { g -> g != 0.0 })
                ?.takeIf { g -> g.isFinite() }
        }.sortedDescending()
        val topGrowthThreshold = growthList.getOrNull((growthList.size / 4).coerceAtMost(growthList.lastIndex))
            ?.coerceAtLeast(10.0)

        val preliminary = candidates.map { candidate ->
            val isCurrent = candidate.metadata.symbol.equals(currentSym, ignoreCase = true)
            val unified = UnifiedScoreEngine.resolve(unifiedScores, candidate.metadata.symbol)
            val fm = candidate.fundamentalSummary.metrics

            val ts = unified?.tsScore ?: if (isCurrent && currentTechnicalScore != null) {
                currentTechnicalScore
            } else {
                candidate.technicals.technicalScore
            }
            val fs = unified?.fsScore ?: if (isCurrent && currentStock != null) {
                currentStock.fundamentalSummary.fundamentalScore
            } else {
                candidate.fundamentalSummary.fundamentalScore
            }
            val rs = unified?.rsScore ?: if (isCurrent && currentReturnSummary != null) {
                currentReturnSummary.takeIf { it.hasAnyMultiPeriodData }?.returnScore
            } else {
                candidate.returnSummary.takeIf { it.hasAnyMultiPeriodData }?.returnScore
            }

            val peerKey = StockEnrichmentRepository.tickerKey(candidate.metadata.symbol)
            val peerPdf = pdfBySymbol[peerKey] ?: candidate.shareholdingPdf
            val fPct = if (unified != null) {
                unified.ssSummary.pdfQoqPct?.takeIf { it.isFinite() }
            } else {
                ShareholdingScoreCalculator.evaluate(peerPdf).pdfQoqPct?.takeIf { it.isFinite() }
            }
            val ss = if (unified != null) {
                unified.ssScore
            } else {
                ShareholdingScoreCalculator.evaluate(peerPdf).takeIf { it.hasData }?.score
            }
            val ms = unified?.msScore ?: if (isCurrent && currentMarginSummary.hasData) {
                currentMarginSummary.score
            } else {
                candidate.marginSummary.takeIf { it.hasData }?.score
            }
            val mas = unified?.masScore
            val marginDelta = if (isCurrent) {
                currentMarginSummary.marginDeltaPct ?: candidate.marginSummary.marginDeltaPct
            } else {
                candidate.marginSummary.marginDeltaPct
            }

            val growth = (fm.profitTtmGrowthPct ?: fm.epsTtmGrowthPct ?: fm.salesTtmGrowthPct ?: fm.yoyGrowthPct.takeIf { it != 0.0 })
                ?.takeIf { it.isFinite() }
            val roe = fm.roePct.takeIf { it.isFinite() && it != 0.0 && it != 14.0 && it > -100.0 && it < 200.0 }
            val roce = fm.roicPct?.takeIf { it.isFinite() && it > -100.0 && it < 200.0 }
            val pe = fm.peRatio.takeIf { it.isFinite() && it > 0.0 && it != 22.0 && it < 400.0 }

            val weightedTot = UnifiedScoreEngine.computeTotalScore(
                fsScore = fs,
                rsScore = rs,
                ssScore = ss,
                msScore = ms,
                masScore = mas,
                tsScore = ts,
                growthPct = growth,
                roePct = roe,
                rocePct = roce,
                fPercent = fPct,
                peRatio = pe,
                peerMedianPe = peerMedianPe
            )
            val composite = weightedTot?.toDouble() ?: computePeerCompositeScore(
                fs = fs,
                rs = rs,
                fPercent = fPct,
                ss = ss,
                ts = ts,
                ms = ms,
                mas = mas
            )
            val tot = weightedTot ?: composite.roundToInt().coerceIn(0, 100)

            PeerComparisonRow(
                symbol = candidate.metadata.symbol,
                ticker = candidate.metadata.ticker.ifBlank { candidate.metadata.symbol.substringBefore('.') },
                companyName = candidate.metadata.companyName.ifBlank { candidate.metadata.ticker },
                sector = candidate.metadata.sector,
                isCurrentStock = isCurrent,
                technicalScore = ts,
                fundamentalScore = fs,
                returnScore = rs,
                fPercent = fPct,
                shareholdingScore = ss,
                marginScore = ms,
                masScore = mas,
                totalScore = tot,
                compositeScore = composite,
                industry = candidate.metadata.sector,
                yoyGrowthPct = growth,
                roePct = roe,
                rocePct = roce,
                peRatio = pe,
                marginDeltaPct = marginDelta,
                changePct = candidate.changePercent.takeIf { it.isFinite() },
                volumeChangePct = when {
                    candidate.weekAvgVolume > 0L && candidate.volume > 0L ->
                        ((candidate.volume - candidate.weekAvgVolume).toDouble() / candidate.weekAvgVolume.toDouble()) * 100.0
                    candidate.oneDayAgoVolume > 0L && candidate.volume > 0L ->
                        ((candidate.volume - candidate.oneDayAgoVolume).toDouble() / candidate.oneDayAgoVolume.toDouble()) * 100.0
                    candidate.volumeVsWeekAvgPercent.isFinite() && candidate.volumeVsWeekAvgPercent != 0.0 ->
                        candidate.volumeVsWeekAvgPercent
                    else -> null
                },
                downFrom52WHighPct = if (candidate.week52High.isFinite() && candidate.week52High > 0.0 && candidate.lastPrice > 0.0) {
                    (((candidate.week52High - candidate.lastPrice) / candidate.week52High) * 100.0).coerceAtLeast(0.0)
                } else candidate.downFrom52WHighPercent.takeIf { it.isFinite() && it != 0.0 }?.let { kotlin.math.abs(it) },
                upFrom52WLowPct = if (candidate.week52Low.isFinite() && candidate.week52Low > 0.0 && candidate.lastPrice > 0.0) {
                    (((candidate.lastPrice - candidate.week52Low) / candidate.week52Low) * 100.0).coerceAtLeast(0.0)
                } else candidate.upFrom52WLowPercent.takeIf { it.isFinite() && it != 0.0 }?.coerceAtLeast(0.0),
                marketCapCr = candidate.metadata.marketCapCr.takeIf { it > 0L }
            )
        }.sortedWith(
            compareByDescending<PeerComparisonRow> { it.totalScore ?: -1 }
                .thenByDescending { it.compositeScore }
                .thenByDescending { it.fundamentalScore }
                .thenByDescending { it.returnScore ?: -1 }
                .thenByDescending { it.shareholdingScore ?: -1 }
                .thenByDescending { it.technicalScore }
        )

        return preliminary.mapIndexed { idx, row ->
            val tags = buildList {
                if (idx == 0 && (row.totalScore ?: 0) >= 50) {
                    add("Sector Leader")
                }
                if (topGrowthThreshold != null && row.yoyGrowthPct != null && row.yoyGrowthPct >= topGrowthThreshold) {
                    add("Top Growth")
                }
                if (peerMedianPe != null && row.peRatio != null && row.peRatio <= peerMedianPe * 0.90 && row.fundamentalScore >= 60) {
                    add("PE Quality")
                }
                if (row.marginDeltaPct != null && row.marginDeltaPct >= 0.5) {
                    add("Margin↑")
                }
                if (row.rocePct != null && row.rocePct >= 20.0 && (peerMedianRoce == null || row.rocePct >= peerMedianRoce)) {
                    add("ROCE High")
                } else if (row.roePct != null && row.roePct >= 18.0 && (peerMedianRoe == null || row.roePct >= peerMedianRoe)) {
                    add("ROE High")
                }
                if ((row.shareholdingScore ?: 0) >= 80 && (row.fPercent ?: 0.0) > 0.0) {
                    add("SS Accumulation")
                }
                if (row.technicalScore >= 65 && (row.returnScore ?: 0) >= 65) {
                    add("Momentum↑")
                }
            }.take(2)
            row.copy(tags = tags)
        }
    }

    private fun computePeerCompositeScore(
        fs: Int,
        rs: Int?,
        fPercent: Double?,
        ss: Int?,
        ts: Int,
        ms: Int? = null,
        mas: Int? = null
    ): Double {
        var weightedSum = fs * 0.25 + ts * 0.25
        var totalWeight = 0.50
        if (rs != null) {
            weightedSum += rs * 0.20
            totalWeight += 0.20
        }
        if (ms != null) {
            weightedSum += ms * 0.15
            totalWeight += 0.15
        }
        if (ss != null) {
            weightedSum += ss * 0.15
            totalWeight += 0.15
        }
        return if (totalWeight > 0.0) weightedSum / totalWeight else 0.0
    }

    private suspend fun buildPeerCandidateStocks(currentStock: IntradayStock?): List<IntradayStock> {
        val target = currentStock ?: return emptyList()
        val snapshotUniverse = runCatching { marketRepository.getFullUniverseSnapshot() }.getOrDefault(emptyList())
        val qualityRows = runCatching { masterQualityRepository?.getAllStocks().orEmpty() }.getOrDefault(emptyList())

        val qualityByKey = HashMap<String, QualityFundamentalStock>(qualityRows.size * 2)
        for (row in qualityRows) {
            val key = ExchangeDeduplicator.normalizeTicker(row.ticker, row.symbol)
            if (key.isNotBlank()) {
                qualityByKey[key] = row
            }
        }

        val mergedByKey = LinkedHashMap<String, IntradayStock>(snapshotUniverse.size + qualityRows.size)
        for (stock in snapshotUniverse) {
            val key = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
            val qRow = qualityByKey[key]
            val enrichedSector = stock.metadata.sector.trim().takeIf {
                it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) && !it.equals("Other", ignoreCase = true)
            } ?: qRow?.sector?.trim().orEmpty()
            val enriched = if (enrichedSector != stock.metadata.sector && enrichedSector.isNotBlank()) {
                stock.copy(metadata = stock.metadata.copy(sector = enrichedSector))
            } else {
                stock
            }
            if (key.isNotBlank()) {
                mergedByKey[key] = enriched
            }
        }

        for (row in qualityRows) {
            val key = ExchangeDeduplicator.normalizeTicker(row.ticker, row.symbol)
            if (key.isNotBlank() && key !in mergedByKey) {
                mergedByKey[key] = qualityRowToPeerFallbackStock(row)
            }
        }

        val targetKey = ExchangeDeduplicator.normalizeTicker(target.metadata.ticker, target.metadata.symbol)
        val targetSectorOverride = target.metadata.sector.trim().takeIf {
            it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) && !it.equals("Other", ignoreCase = true)
        } ?: qualityByKey[targetKey]?.sector

        return SectorPeerMatcher.selectPeers(
            target = target,
            targetSectorOverride = targetSectorOverride,
            fullUniverse = mergedByKey.values.toList(),
            maxPeers = 8,
            minPreferredPeers = 3
        )
    }

    private fun qualityRowToPeerFallbackStock(row: QualityFundamentalStock): IntradayStock {
        val mcapCategory = when {
            row.marketCapCr >= 20_000L -> MarketCapCategory.LARGE
            row.marketCapCr >= 5_000L -> MarketCapCategory.MID
            else -> MarketCapCategory.SMALL
        }
        val fundamentals = FundamentalMetrics(
            qoqGrowthPct = row.qoqGrowthPct,
            qoqYoyGrowthPct = row.qoqYoyGrowthPct,
            ttmGrowthPct = row.ttmGrowthPct,
            yoyGrowthPct = row.yoyGrowthPct,
            peRatio = row.pe,
            roePct = row.roe,
            salesQoqGrowthPct = row.salesGrowth,
            profitQoqGrowthPct = row.profitGrowth,
            operatingMarginPct = row.opm,
            netMarginPct = row.npm
        )
        val fsRating = when {
            row.fsScore >= 75 -> ScoreRating.STRONG_BUY
            row.fsScore >= 60 -> ScoreRating.BUY
            row.fsScore >= 40 -> ScoreRating.NEUTRAL
            row.fsScore >= 25 -> ScoreRating.SELL
            else -> ScoreRating.STRONG_SELL
        }
        val rsRating = when {
            row.rsScore >= 65 -> ReturnScoreRating.STRONG
            row.rsScore >= 40 -> ReturnScoreRating.MODERATE
            else -> ReturnScoreRating.WEAK
        }
        val msRating = when {
            row.msScore >= 75 -> MarginScoreRating.STRONG
            row.msScore >= 55 -> MarginScoreRating.GOOD
            row.msScore >= 35 -> MarginScoreRating.MODERATE
            else -> MarginScoreRating.WEAK
        }
        val hasReturns = row.return1W != null || row.return1M != null || row.return3M != null ||
            row.return6M != null || row.return1Y != null || row.return3Y != null || row.return5Y != null
        val rowQoqSplits = listOfNotNull(
            row.promoterQoqPct?.takeIf { it.isFinite() },
            row.fiiQoqPct?.takeIf { it.isFinite() },
            row.diiQoqPct?.takeIf { it.isFinite() }
        )
        val resolvedRowFPct = when {
            rowQoqSplits.isNotEmpty() -> rowQoqSplits.sum()
            row.pdfQoqPct != null && row.pdfQoqPct.isFinite() -> row.pdfQoqPct
            else -> null
        }
        val pdfMetric = if (resolvedRowFPct != null) {
            val resolvedLatest = row.pdfLatestPct?.takeIf { it.isFinite() }
                ?: listOfNotNull(row.promoterHolding, row.fiiHolding, row.diiHolding).takeIf { it.isNotEmpty() }?.sum()
                ?: 0.0
            ShareholdingPdfMetric(
                latestPdfPct = resolvedLatest,
                previousPdfPct = resolvedLatest - resolvedRowFPct,
                qoqChangePct = resolvedRowFPct,
                promoterLatestPct = row.promoterHolding,
                fiiLatestPct = row.fiiHolding,
                diiLatestPct = row.diiHolding,
                promoterQoqPct = row.promoterQoqPct,
                fiiQoqPct = row.fiiQoqPct,
                diiQoqPct = row.diiQoqPct
            )
        } else {
            null
        }
        val hasMargin = row.opm != null || row.npm != null || row.marginDeltaPct != null
        return IntradayStock(
            metadata = StockMetadata(
                symbol = row.symbol,
                ticker = row.ticker.ifBlank { row.symbol.substringBefore('.') },
                companyName = row.companyName.ifBlank { row.ticker },
                sector = row.sector,
                marketCapCategory = mcapCategory,
                marketCapCr = row.marketCapCr,
                fundamentals = fundamentals
            ),
            lastPrice = 0.0,
            previousClose = 0.0,
            openPrice = 0.0,
            dayHigh = 0.0,
            dayLow = 0.0,
            week52High = 0.0,
            week52Low = 0.0,
            volume = 0L,
            weekAvgVolume = 0L,
            volumeVsWeekAvgPercent = 0.0,
            downFrom52WHighPercent = 0.0,
            upFrom52WLowPercent = 0.0,
            change = 0.0,
            changePercent = 0.0,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                isMacdBullish = false,
                vwap = 0.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0,
                pivots = PivotLevels(0.0, 0.0, 0.0, 0.0, 0.0),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 50,
                technicalRating = ScoreRating.NEUTRAL
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = fundamentals,
                fundamentalScore = row.fsScore,
                fundamentalRating = fsRating
            ),
            lastUpdatedMillis = row.evaluatedAtMillis,
            isFromCache = true,
            shareholdingPdf = pdfMetric,
            returnSummary = ReturnScoreSummary(
                return1W = row.return1W,
                return1M = row.return1M,
                return3M = row.return3M,
                return6M = row.return6M,
                return1Y = row.return1Y,
                return3Y = row.return3Y,
                return5Y = row.return5Y,
                returnScore = row.rsScore,
                rating = rsRating,
                hasAnyMultiPeriodData = hasReturns
            ),
            marginSummary = MarginScoreSummary(
                score = row.msScore,
                rating = msRating,
                opmPct = row.opm,
                npmPct = row.npm,
                marginDeltaPct = row.marginDeltaPct,
                hasData = hasMargin
            )
        )
    }

    fun generateAiFundamentalAnalysis() {
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            val snapshotStock = uiState.value.stock
            if (snapshotStock == null) {
                researchFlow.update {
                    it.copy(aiFundamentalState = AiFundamentalUiState.Error("Wait for stock quote to finish loading before running AI analysis."))
                }
                return@launch
            }
            researchFlow.update { it.copy(aiFundamentalState = AiFundamentalUiState.Loading) }
            val result = aiService.analyzeStockFundamentals(
                stock = snapshotStock,
                deepData = researchFlow.value.deepFinancialData,
                newsSummary = researchFlow.value.newsSummary
            )
            result.onSuccess { analysis ->
                researchFlow.update {
                    it.copy(aiFundamentalState = AiFundamentalUiState.Success(analysis))
                }
            }.onFailure { err ->
                researchFlow.update {
                    it.copy(
                        aiFundamentalState = AiFundamentalUiState.Error(
                            err.message ?: "Unable to generate AI fundamental analysis."
                        )
                    )
                }
            }
        }
    }

    private fun hydrateCachedSwot() {
        viewModelScope.launch {
            val stock = marketRepository.observeStock(symbol).first()
            val cached = swotRepository.getCachedSwot(symbol, stock?.metadata?.companyName)
            if (cached != null && researchFlow.value.swotState is SwotUiState.Idle) {
                researchFlow.update {
                    it.copy(swotState = SwotUiState.Success(analysis = cached, isFromCache = true))
                }
            }
        }
    }

    fun generateSwotAnalysis(forceRefresh: Boolean = false) {
        swotJob?.cancel()
        swotJob = viewModelScope.launch {
            val snapshotStock = uiState.value.stock ?: marketRepository.observeStock(symbol).first()
            if (snapshotStock == null) {
                researchFlow.update {
                    it.copy(
                        swotState = SwotUiState.Error(
                            message = "Wait for stock quote to finish loading before running SWOT analysis."
                        )
                    )
                }
                return@launch
            }
            val currentSwot = researchFlow.value.swotState
            val existingCached = (currentSwot as? SwotUiState.Success)?.analysis
                ?: (currentSwot as? SwotUiState.Error)?.cachedAnalysis
                ?: swotRepository.getCachedSwot(snapshotStock.metadata.symbol, snapshotStock.metadata.companyName)

            researchFlow.update {
                it.copy(
                    swotState = SwotUiState.Loading(
                        cachedAnalysis = existingCached,
                        statusMessage = if (forceRefresh) {
                            "Refreshing financial statements, corporate announcements & SWOT..."
                        } else {
                            "Interpreting verified financials, shareholding & news for SWOT..."
                        }
                    )
                )
            }
            val result = swotRepository.getOrGenerateSwot(
                stock = snapshotStock,
                existingDeepData = researchFlow.value.deepFinancialData,
                existingNews = researchFlow.value.newsSummary.takeIf { it.articles.isNotEmpty() },
                forceRefresh = forceRefresh
            )
            result.onSuccess { outcome ->
                researchFlow.update {
                    it.copy(
                        swotState = SwotUiState.Success(
                            analysis = outcome.analysis,
                            isFromCache = outcome.isFromCache
                        )
                    )
                }
            }.onFailure { err ->
                researchFlow.update {
                    it.copy(
                        swotState = SwotUiState.Error(
                            message = err.message ?: "Unable to generate SWOT analysis.",
                            cachedAnalysis = existingCached
                        )
                    )
                }
            }
        }
    }

    fun createPriceAlert(targetPrice: Double, alertType: PriceAlertType) {
        if (!targetPrice.isFinite() || targetPrice <= 0.0) {
            researchFlow.update { it.copy(alertFeedback = "Enter a valid positive target price.") }
            return
        }
        viewModelScope.launch {
            val stock = uiState.value.stock
            val ticker = stock?.metadata?.ticker ?: symbol.substringBefore('.')
            val company = stock?.metadata?.companyName ?: ticker
            val alert = StockPriceAlert(
                id = UUID.randomUUID().toString(),
                symbol = symbol,
                ticker = ticker,
                companyName = company,
                targetPrice = targetPrice,
                alertType = alertType,
                isEnabled = true,
                isTriggered = false,
                createdAtMillis = System.currentTimeMillis()
            )
            prefsRepository.addPriceAlert(alert)
            researchFlow.update {
                it.copy(alertFeedback = "${alertType.label} alert armed at ₹${String.format(java.util.Locale.US, "%.2f", targetPrice)}")
            }
        }
    }

    fun togglePriceAlert(alertId: String) {
        viewModelScope.launch {
            prefsRepository.togglePriceAlertEnabled(alertId)
        }
    }

    fun rearmPriceAlert(alertId: String) {
        viewModelScope.launch {
            prefsRepository.rearmPriceAlert(alertId)
            researchFlow.update { it.copy(alertFeedback = "Price alert re-armed.") }
        }
    }

    fun deletePriceAlert(alertId: String) {
        viewModelScope.launch {
            prefsRepository.deletePriceAlert(alertId)
            researchFlow.update { it.copy(alertFeedback = "Price alert deleted.") }
        }
    }

    fun clearAlertFeedback() {
        researchFlow.update { it.copy(alertFeedback = null) }
    }

    fun selectPeriod(period: ChartPeriodTimeframe) {
        selectPeriod(period = period, persistSelection = true)
    }

    private fun selectPeriod(period: ChartPeriodTimeframe, persistSelection: Boolean) {
        if (persistSelection) {
            viewModelScope.launch {
                prefsRepository.updateChartIndicatorSettings {
                    it.copy(
                        selectedPeriodName = period.name,
                        selectedIntervalName = null
                    )
                }
            }
        }
        activeLoadJob?.cancel()
        intervalLoadJob?.cancel()
        activeLoadJob = viewModelScope.launch {
            val hasMemory = !controlsFlow.value.periodCandles[period].isNullOrEmpty()
            controlsFlow.update {
                it.copy(
                    selectedPeriod = period,
                    selectedInterval = null,
                    isLoadingChart = !hasMemory,
                    chartError = null,
                    pendingTrendlineStart = null
                )
            }

            // 1. Lazy instant load from Room / memory cache if available
            val cached = marketRepository.getCachedChartImmediately(symbol, period)
            if (cached != null && cached.candles.isNotEmpty()) {
                controlsFlow.update { state ->
                    state.copy(
                        periodCandles = state.periodCandles + (period to cached.candles),
                        periodPrevClose = state.periodPrevClose + (period to cached.previousClose),
                        periodFromCache = state.periodFromCache + (period to true),
                        periodFetchedAt = state.periodFetchedAt + (period to cached.fetchedAtMillis),
                        isLoadingChart = false
                    )
                }
            }

            // 2. Coalesced live fetch (with Room offline fallback)
            val result = marketRepository.fetchChartForPeriod(symbol, period)
            if (controlsFlow.value.selectedPeriod != period) return@launch
            result.onSuccess { data ->
                controlsFlow.update { state ->
                    state.copy(
                        periodCandles = if (data.candles.isNotEmpty()) {
                            state.periodCandles + (period to data.candles)
                        } else {
                            state.periodCandles
                        },
                        periodPrevClose = state.periodPrevClose + (period to data.previousClose),
                        periodFromCache = state.periodFromCache + (period to data.isFromCache),
                        periodFetchedAt = state.periodFetchedAt + (period to data.fetchedAtMillis),
                        isLoadingChart = false,
                        chartError = null
                    )
                }
            }.onFailure { err ->
                controlsFlow.update { state ->
                    state.copy(
                        isLoadingChart = false,
                        chartError = if (state.periodCandles[period].isNullOrEmpty()) {
                            err.message ?: "Could not load ${period.label} chart"
                        } else {
                            null
                        }
                    )
                }
            }

            // 3. Batch preload immediate neighbor periods only for non-1D views
            // (On 1D, the single 5m range=5d fetch already covers 1W locally with zero extra requests.)
            if (period != ChartPeriodTimeframe.D1) {
                val all = ChartPeriodTimeframe.entries
                val idx = all.indexOf(period)
                val neighbors = listOfNotNull(all.getOrNull(idx - 1), all.getOrNull(idx + 1))
                    .filter { it != ChartPeriodTimeframe.D1 }
                if (neighbors.isNotEmpty()) {
                    launch {
                        runCatching { marketRepository.preloadChartTimeframesBatch(symbol, neighbors) }
                    }
                }
            }
        }
    }

    fun selectCandleInterval(interval: ChartCandleInterval) {
        selectCandleInterval(interval, persistSelection = true)
    }

    private fun selectCandleInterval(interval: ChartCandleInterval, persistSelection: Boolean) {
        if (persistSelection) {
            viewModelScope.launch {
                prefsRepository.updateChartIndicatorSettings {
                    it.copy(selectedIntervalName = interval.name)
                }
            }
        }
        val currentState = controlsFlow.value
        val period = currentState.selectedPeriod ?: uiState.value.selectedPeriod
        val defaultInterval = period.defaultCandleInterval()
        val key = marketRepository.chartIntervalCacheKey(period, interval)

        // Immediately switch selected interval without triggering a loading spinner or clearing candles
        if (interval == defaultInterval && !currentState.periodCandles[period].isNullOrEmpty()) {
            intervalLoadJob?.cancel()
            controlsFlow.update { state ->
                state.copy(
                    selectedInterval = null,
                    chartError = null,
                    pendingTrendlineStart = null
                )
            }
            return
        }

        // On 1D, resample 10m / 15m / 30m STRICTLY in RAM from the single cached 5m (range=5d) bars:
        // zero extra network requests when switching between 5m / 10m / 15m / 30m!
        val isLocalD1Resample = period == ChartPeriodTimeframe.D1 &&
            (interval == ChartCandleInterval.M10 ||
                interval == ChartCandleInterval.M15 ||
                interval == ChartCandleInterval.M30)
        val base5mForD1 = currentState.periodCandles[ChartPeriodTimeframe.D1]
        if (isLocalD1Resample && !base5mForD1.isNullOrEmpty()) {
            intervalLoadJob?.cancel()
            val resampled = TechnicalIndicators.resampleIntradayCandles(base5mForD1, interval.bucketSeconds)
            if (resampled.isNotEmpty()) {
                controlsFlow.update { state ->
                    state.copy(
                        selectedInterval = interval,
                        intervalCandles = state.intervalCandles + (key to resampled),
                        intervalPrevClose = state.periodPrevClose[ChartPeriodTimeframe.D1]?.let {
                            state.intervalPrevClose + (key to it)
                        } ?: state.intervalPrevClose,
                        intervalFromCache = state.intervalFromCache + (key to true),
                        chartError = null,
                        pendingTrendlineStart = null
                    )
                }
                return
            }
        }

        // If interval is not yet in memory, try instant exact OHLC aggregation from any finer genuine series in memory
        val existingMem = currentState.intervalCandles[key]
        val resampledPreview = if (existingMem.isNullOrEmpty()) {
            findFinerGenuineSeries(currentState, period, interval)?.let { source ->
                resampleGenuineCandles(source, interval.bucketSeconds)
            }?.takeIf { it.size >= 2 }
        } else {
            null
        }

        controlsFlow.update { state ->
            state.copy(
                selectedInterval = interval,
                intervalCandles = if (resampledPreview != null && state.intervalCandles[key].isNullOrEmpty()) {
                    state.intervalCandles + (key to resampledPreview)
                } else {
                    state.intervalCandles
                },
                chartError = null,
                pendingTrendlineStart = null
            )
        }

        intervalLoadJob?.cancel()
        intervalLoadJob = viewModelScope.launch {
            // 1. Instant local Room/memory cache hydration
            val cached = marketRepository.getCachedChartForIntervalImmediately(symbol, period, interval)
            if (cached != null && cached.candles.isNotEmpty()) {
                controlsFlow.update { state ->
                    state.copy(
                        intervalCandles = state.intervalCandles + (key to cached.candles),
                        intervalPrevClose = state.intervalPrevClose + (key to cached.previousClose),
                        intervalFromCache = state.intervalFromCache + (key to true),
                        intervalFetchedAt = state.intervalFetchedAt + (key to cached.fetchedAtMillis)
                    )
                }
            }

            // 2. Silent background fetch for exact genuine Yahoo Finance candles at this granularity
            val result = marketRepository.fetchChartForInterval(symbol, period, interval)
            if (controlsFlow.value.selectedPeriod != period) return@launch
            result.onSuccess { data ->
                if (data.candles.isNotEmpty()) {
                    controlsFlow.update { state ->
                        state.copy(
                            intervalCandles = state.intervalCandles + (key to data.candles),
                            intervalPrevClose = state.intervalPrevClose + (key to data.previousClose),
                            intervalFromCache = state.intervalFromCache + (key to data.isFromCache),
                            intervalFetchedAt = state.intervalFetchedAt + (key to data.fetchedAtMillis),
                            chartError = null
                        )
                    }
                }
            }
        }
    }

    private fun findFinerGenuineSeries(
        state: ChartControls,
        period: ChartPeriodTimeframe,
        target: ChartCandleInterval
    ): List<OhlcCandle>? {
        val candidates = mutableListOf<Pair<Long, List<OhlcCandle>>>()
        state.periodCandles.forEach { (p, list) ->
            val bucket = p.defaultCandleInterval().bucketSeconds
            if (list.size >= 2 && bucket < target.bucketSeconds) {
                candidates += bucket to list
            }
        }
        state.intervalCandles.forEach { (k, list) ->
            val intervalName = k.substringAfter("__", "")
            val iv = ChartCandleInterval.entries.firstOrNull { it.name == intervalName }
            if (iv != null && list.size >= 2 && iv.bucketSeconds < target.bucketSeconds) {
                candidates += iv.bucketSeconds to list
            }
        }
        // Prefer the finest compatible intraday/daily series that matches intraday vs daily nature
        val sameMode = candidates.filter { (bucket, _) ->
            val isIntradaySource = bucket < 86_400L
            isIntradaySource == target.isIntraday
        }
        return (sameMode.ifEmpty { candidates })
            .maxByOrNull { (bucket, list) -> bucket * 10_000L + list.size }
            ?.second
    }

    private fun resampleGenuineCandles(
        source: List<OhlcCandle>,
        bucketSeconds: Long
    ): List<OhlcCandle> {
        if (source.isEmpty() || bucketSeconds <= 0L) return emptyList()
        val sorted = source.sortedBy { it.timestampSec }
        val grouped = LinkedHashMap<Long, MutableList<OhlcCandle>>()
        for (candle in sorted) {
            val bucketStart = (candle.timestampSec / bucketSeconds) * bucketSeconds
            grouped.getOrPut(bucketStart) { mutableListOf() }.add(candle)
        }
        return grouped.map { (bucketTs, group) ->
            OhlcCandle(
                timestampSec = bucketTs,
                open = group.first().open,
                high = group.maxOf { it.high },
                low = group.minOf { it.low },
                close = group.last().close,
                volume = group.sumOf { it.volume }
            )
        }
    }

    fun setChartStyle(style: ChartStyle) {
        viewModelScope.launch {
            prefsRepository.setChartStyle(style)
        }
    }

    fun toggleVwap() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showVwap = !it.showVwap) }
        }
    }

    fun toggleSma20() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showSma20 = !it.showSma20) }
        }
    }

    fun toggleSma50() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showSma50 = !it.showSma50) }
        }
    }

    fun toggleEma10() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showEma10 = !it.showEma10) }
        }
    }

    fun toggleEma20() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showEma20 = !it.showEma20) }
        }
    }

    fun toggleEma50() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showEma50 = !it.showEma50) }
        }
    }

    fun toggleEma200() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showEma200 = !it.showEma200) }
        }
    }

    fun toggleVolume() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showVolume = !it.showVolume) }
        }
    }

    fun toggleRsi() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showRsi = !it.showRsi) }
        }
    }

    fun toggleMacd() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showMacd = !it.showMacd) }
        }
    }

    fun togglePivots() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showPivots = !it.showPivots) }
        }
    }

    fun togglePriceAxis() {
        viewModelScope.launch {
            prefsRepository.updateChartIndicatorSettings { it.copy(showPriceAxis = !it.showPriceAxis) }
        }
    }

    fun resetChartDefaults() {
        viewModelScope.launch {
            prefsRepository.resetChartIndicatorSettings()
            selectPeriod(ChartPeriodTimeframe.D1, persistSelection = false)
        }
    }

    fun selectDrawingTool(tool: ChartDrawingTool) {
        controlsFlow.update {
            it.copy(
                drawingTool = tool,
                pendingTrendlineStart = null
            )
        }
    }

    fun onChartDrawingTap(candleIndex: Int, price: Double) {
        controlsFlow.update { state ->
            when (state.drawingTool) {
                ChartDrawingTool.NONE -> state
                ChartDrawingTool.HORIZONTAL_LINE -> {
                    val line = ChartDrawing.HorizontalLine(
                        id = "hl_${++drawingCounter}",
                        price = price
                    )
                    state.copy(drawings = state.drawings + line)
                }
                ChartDrawingTool.TRENDLINE -> {
                    val start = state.pendingTrendlineStart
                    if (start == null) {
                        state.copy(
                            pendingTrendlineStart = ChartDrawingPoint(candleIndex, price)
                        )
                    } else {
                        val line = ChartDrawing.TrendLine(
                            id = "tl_${++drawingCounter}",
                            start = start,
                            end = ChartDrawingPoint(candleIndex, price)
                        )
                        state.copy(
                            drawings = state.drawings + line,
                            pendingTrendlineStart = null
                        )
                    }
                }
            }
        }
    }

    fun undoLastDrawing() {
        controlsFlow.update { state ->
            when {
                state.pendingTrendlineStart != null -> state.copy(pendingTrendlineStart = null)
                state.drawings.isNotEmpty() -> state.copy(drawings = state.drawings.dropLast(1))
                else -> state
            }
        }
    }

    fun clearDrawings() {
        controlsFlow.update {
            it.copy(drawings = emptyList(), pendingTrendlineStart = null)
        }
    }

    fun toggleWatchlist() {
        viewModelScope.launch {
            val currentWatchlist = prefsRepository.watchlistSymbols.first()
            val nextPinned = symbol !in currentWatchlist
            prefsRepository.toggleWatchlist(symbol)
            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null) {
                try {
                    syncRepo.setWatchlistSymbol(uid, symbol, nextPinned)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    unwrapFirestoreError(e)
                }
            }
        }
    }

    private fun triggerReturn3YBackfillIfMissing() {
        viewModelScope.launch(Dispatchers.IO) {
            val currentStock = runCatching { marketRepository.observeStock(symbol).first() }.getOrNull()
            if (currentStock?.returnSummary?.return3Y?.isFinite() == true) return@launch
            val controls = controlsFlow.value
            val cachedLongCandles = controls.periodCandles[ChartPeriodTimeframe.Y5]
                ?: currentStock?.candles.orEmpty()
            val liveLtp = currentStock?.lastPrice ?: 0.0
            com.example.data.repository.Return3YBackfillEngine.backfillSingleSymbol(
                symbol = currentStock?.metadata?.symbol ?: symbol,
                liveLtp = liveLtp,
                localCandles = cachedLongCandles,
                dao = masterQualityRepository?.getDao(),
                snapshotDao = marketRepository.getSnapshotDao(),
                offlineCacheDao = marketRepository.getOfflineCacheDao(),
                onPersistedSnapshotPerf3Y = { sym, perf3Y ->
                    marketRepository.updateCachedPerf3y(sym, perf3Y)
                }
            )
        }
    }

    class Factory(
        private val symbol: String,
        private val marketRepository: MarketRepository,
        private val prefsRepository: UserPreferencesRepository,
        private val cloudSyncRepository: CloudSyncRepository? = null,
        private val currentUserId: String? = null,
        private val enrichmentRepository: StockEnrichmentRepository = StockEnrichmentRepository(),
        private val aiService: StockFundamentalAiService = PortfolioAiRepository(),
        private val swotRepository: SwotAnalysisRepository = SwotAnalysisRepository(enrichmentRepository = enrichmentRepository),
        private val masterQualityRepository: MasterQualityRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StockDetailViewModel(
                symbol = symbol,
                marketRepository = marketRepository,
                prefsRepository = prefsRepository,
                cloudSyncRepository = cloudSyncRepository,
                currentUserId = currentUserId,
                enrichmentRepository = enrichmentRepository,
                aiService = aiService,
                swotRepository = swotRepository,
                masterQualityRepository = masterQualityRepository
            ) as T
        }
    }
}
